package com.zulfakar.kidshome.companion

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.Calendar
import java.util.concurrent.Executors
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import javax.security.auth.x500.X500Principal

/**
 * Phone-as-remote over Android TV's built-in remote service (the protocol the Google TV app uses):
 * pairing on port 6467, keys on 6466, both TLS with a client certificate.
 * Written from the protocol description in androidtvremote2 (Apache-2.0); no code copied.
 */
class TvRemote(private val ctx: Context, private val tv: SavedTv) {
    enum class State { Idle, Connecting, Connected, NeedsPairing, Unreachable }
    data class Volume(val level: Int, val max: Int, val muted: Boolean)
    /** A text box focused on the TV that we can type into. */
    data class TextField(val imeCounter: Int, val fieldCounter: Int, val value: String, val label: String)

    private val _state = MutableStateFlow(State.Idle)
    val state: StateFlow<State> = _state
    val volume = MutableStateFlow<Volume?>(null)
    val textField = MutableStateFlow<TextField?>(null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writer = Executors.newSingleThreadExecutor()
    private var socket: SSLSocket? = null
    private var out: OutputStream? = null
    private var loop: Job? = null
    private var activeFeatures = 0

    // ---- session -------------------------------------------------------------------------

    /** Keeps a connection open (reconnecting after drops) until [stop]. */
    fun start() {
        if (loop?.isActive == true) return
        loop = scope.launch {
            var wait = 1_000L
            while (isActive) {
                if (!isPaired(ctx, tv.id)) { _state.value = State.NeedsPairing; return@launch }
                _state.value = State.Connecting
                try {
                    val s = connect(PORT_REMOTE)
                    socket = s
                    out = s.outputStream
                    wait = 1_000L
                    readSession(s.inputStream)
                } catch (e: PinMismatch) {
                    forget(ctx, tv.id); _state.value = State.NeedsPairing; return@launch
                } catch (e: javax.net.ssl.SSLHandshakeException) {
                    // The TV doesn't know our certificate (anymore): pair again.
                    Log.w(TAG, "handshake: ${e.message}")
                    forget(ctx, tv.id); _state.value = State.NeedsPairing; return@launch
                } catch (e: Exception) {
                    Log.d(TAG, "session ended: ${e.message}")
                }
                closeSocket()
                if (!isActive) break
                _state.value = State.Unreachable
                delay(wait)
                wait = (wait * 2).coerceAtMost(15_000L)
            }
        }
    }

    fun stop() {
        loop?.cancel()
        loop = null
        closeSocket()
        _state.value = State.Idle
    }

    private fun closeSocket() {
        runCatching { socket?.close() }
        socket = null
        out = null
        textField.value = null
    }

    private fun readSession(input: InputStream) {
        while (true) {
            val frame = readFrame(input)
            val msg = Proto.read(frame)
            when {
                msg.has(1) -> { // remote_configure
                    val supported = Proto.read(msg.bytes(1)).int(1)
                    activeFeatures = supported and WANTED_FEATURES
                    val info = Proto.Writer().int(3, 1).string(4, "1").string(5, "atvremote").string(6, "1.0.0")
                    send(Proto.Writer().message(1, Proto.Writer().int(1, activeFeatures).message(2, info)))
                }
                msg.has(2) -> { // remote_set_active
                    send(Proto.Writer().message(2, Proto.Writer().int(1, activeFeatures)))
                    _state.value = State.Connected
                }
                msg.has(8) -> { // ping → pong
                    val v = Proto.read(msg.bytes(8)).int(1)
                    send(Proto.Writer().message(9, Proto.Writer().int(1, v)))
                }
                msg.has(50) -> { // volume
                    val v = Proto.read(msg.bytes(50))
                    volume.value = Volume(v.int(7), v.int(6), v.int(8) != 0)
                }
                msg.has(20) -> { // ime key inject: a text box got focus
                    val m = Proto.read(msg.bytes(20))
                    val app = if (m.has(1)) Proto.read(m.bytes(1)) else null
                    val field = if (m.has(2)) Proto.read(m.bytes(2)) else null
                    val old = textField.value
                    textField.value = TextField(
                        imeCounter = app?.int(1)?.takeIf { it != 0 } ?: old?.imeCounter ?: 0,
                        fieldCounter = field?.int(1)?.takeIf { it != 0 } ?: old?.fieldCounter ?: 0,
                        value = field?.string(2) ?: "",
                        label = field?.string(6) ?: "",
                    )
                    synchronized(typeLock) { wanted = null; inFlightAt = 0 } // a new box: start from its text
                }
                msg.has(22) -> { // ime show request
                    val st = Proto.read(msg.bytes(22)).let { if (it.has(2)) Proto.read(it.bytes(2)) else null }
                    val old = textField.value
                    textField.value = TextField(old?.imeCounter ?: 0, st?.int(1)?.takeIf { it != 0 } ?: old?.fieldCounter ?: 0,
                        st?.string(2) ?: old?.value ?: "", st?.string(6)?.ifBlank { null } ?: old?.label ?: "")
                    onTvText()
                }
                msg.has(21) -> { // ime batch edit from the TV: only fills counters the focus message lacked
                    val b = Proto.read(msg.bytes(21))
                    val old = textField.value
                    if (old != null) textField.value = old.copy(
                        imeCounter = old.imeCounter.takeIf { it != 0 } ?: b.int(1),
                        fieldCounter = old.fieldCounter.takeIf { it != 0 } ?: b.int(2),
                    )
                }
            }
        }
    }

    /** Sends one key press. */
    fun key(code: Int) = send(Proto.Writer().message(10, Proto.Writer().int(1, code).int(2, DIRECTION_SHORT)))

    // Typing: the TV bumps the text box's counter after every edit and ignores edits that carry an
    // older one, so edits go one at a time: send, wait for the TV to echo its new text, send the rest.
    private val typeLock = Any()
    private var wanted: String? = null
    private var inFlightAt = 0L

    /** Makes the TV's focused text box read [text]. */
    fun setText(text: String) {
        synchronized(typeLock) { wanted = text }
        pump()
    }

    private fun pump() {
        synchronized(typeLock) {
            val target = wanted ?: return
            val f = textField.value ?: return
            if (inFlightAt != 0L && System.currentTimeMillis() - inFlightAt < 1_500) return
            val cur = f.value
            if (cur == target) { inFlightAt = 0; return }
            val same = cur.commonPrefixWith(target).length
            if (cur.length > same) {
                repeat(cur.length - same) { key(KEY_DEL) }
            } else {
                val add = target.substring(same)
                // start/end are the inserted text's length: the cursor ends up after it.
                val obj = Proto.Writer().int(1, add.length).int(2, add.length).string(3, add)
                val edit = Proto.Writer().int(1, 1).message(2, obj)
                send(Proto.Writer().message(21, Proto.Writer().int(1, f.imeCounter).int(2, f.fieldCounter).message(3, edit)))
            }
            inFlightAt = System.currentTimeMillis()
        }
        // If the TV never answers, try again.
        scope.launch { delay(1_600); pump() }
    }

    /** The TV reported its text box: the last edit landed, send what's still missing. */
    private fun onTvText() {
        synchronized(typeLock) { inFlightAt = 0 }
        pump()
    }

    private fun send(w: Proto.Writer) {
        val o = out ?: return
        val body = w.toByteArray()
        writer.execute {
            runCatching {
                synchronized(o) { o.write(Proto.varintBytes(body.size.toLong())); o.write(body); o.flush() }
            }.onFailure { runCatching { socket?.close() } }
        }
    }

    // ---- pairing -------------------------------------------------------------------------

    private var pairing: SSLSocket? = null

    /** Starts pairing: afterwards the TV shows a 6-character code. Blocking. */
    fun beginPairing() {
        stop()
        val s = connect(PORT_PAIRING, checkPin = false)
        pairing = s
        val o = s.outputStream
        val i = s.inputStream
        fun outer(field: Int, body: Proto.Writer) =
            Proto.Writer().int(1, 2).int(2, STATUS_OK).message(field, body)
        fun write(w: Proto.Writer) { val b = w.toByteArray(); o.write(Proto.varintBytes(b.size.toLong())); o.write(b); o.flush() }
        fun expect(field: Int) {
            val m = Proto.read(readFrame(i))
            if (m.int(2) != STATUS_OK) throw IOException("TV menolak pemasangan (${m.int(2)})")
            if (!m.has(field)) throw IOException("Balasan TV tidak dikenal")
        }
        write(outer(10, Proto.Writer().string(1, "atvremote").string(2, "Kids Home Companion (${Build.MODEL})")))
        expect(11)
        val enc = Proto.Writer().int(1, ENCODING_HEX).int(2, 6)
        write(outer(20, Proto.Writer().message(1, enc).int(3, ROLE_INPUT)))
        expect(20)
        write(outer(30, Proto.Writer().message(1, enc).int(2, ROLE_INPUT)))
        expect(31)
    }

    /** Finishes pairing with the code shown on the TV. Blocking; throws with a parent-friendly message. */
    fun finishPairing(code: String) {
        val s = pairing ?: throw IOException("Mulai pemasangan lagi")
        try {
            val c = code.trim().uppercase()
            if (!Regex("[0-9A-F]{6}").matches(c)) throw IOException("Kode terdiri dari 6 huruf/angka (0–9, A–F)")
            val server = s.session.peerCertificates[0] as X509Certificate
            val client = clientCert()
            val sha = MessageDigest.getInstance("SHA-256")
            listOf(client, server).forEach { cert ->
                val k = cert.publicKey as RSAPublicKey
                sha.update(unsigned(k.modulus)); sha.update(unsigned(k.publicExponent))
            }
            sha.update(c.substring(2).chunked(2).map { it.toInt(16).toByte() }.toByteArray())
            val secret = sha.digest()
            if ((secret[0].toInt() and 0xFF) != c.substring(0, 2).toInt(16)) throw IOException("Kode salah. Coba lagi.")
            val body = Proto.Writer().int(1, 2).int(2, STATUS_OK).message(40, Proto.Writer().bytes(1, secret)).toByteArray()
            s.outputStream.apply { write(Proto.varintBytes(body.size.toLong())); write(body); flush() }
            val reply = Proto.read(readFrame(s.inputStream))
            if (reply.int(2) != STATUS_OK || !reply.has(41)) throw IOException("Kode salah. Coba lagi.")
            prefs(ctx).edit().putBoolean("paired_${tv.id}", true).putString("pin_${tv.id}", fingerprint(server)).apply()
        } finally {
            runCatching { s.close() }
            pairing = null
        }
    }

    fun cancelPairing() {
        runCatching { pairing?.close() }
        pairing = null
        start() // back to "needs pairing" (or connected, if pairing already happened)
    }

    // ---- TLS -----------------------------------------------------------------------------

    private class PinMismatch : IOException("TV certificate changed")

    private fun connect(port: Int, checkPin: Boolean = true): SSLSocket {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        ensureKey(ks)
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, null) }
        val ssl = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, arrayOf(TrustAll), null) }
        val s = ssl.socketFactory.createSocket() as SSLSocket
        s.connect(InetSocketAddress(tv.host, port), 5_000)
        s.soTimeout = if (port == PORT_PAIRING) 60_000 else 0
        s.tcpNoDelay = true
        s.startHandshake()
        if (checkPin) {
            val pin = prefs(ctx).getString("pin_${tv.id}", null)
            val server = s.session.peerCertificates[0] as X509Certificate
            if (pin != null && pin != fingerprint(server)) { s.close(); throw PinMismatch() }
        }
        return s
    }

    private fun clientCert(): X509Certificate {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        ensureKey(ks)
        return ks.getCertificate(ALIAS) as X509Certificate
    }

    private object TrustAll : X509TrustManager {
        @android.annotation.SuppressLint("TrustAllX509TrustManager")
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        // The TV's certificate is self-signed; it is pinned after pairing (see connect).
        @android.annotation.SuppressLint("TrustAllX509TrustManager")
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    companion object {
        private const val TAG = "KidsRemote"
        private const val ALIAS = "tvremote"
        private const val PORT_REMOTE = 6466
        private const val PORT_PAIRING = 6467
        private const val STATUS_OK = 200
        private const val ENCODING_HEX = 3
        private const val ROLE_INPUT = 1
        private const val DIRECTION_SHORT = 3
        // ping | key | ime | power | volume | app link
        private const val WANTED_FEATURES = 1 or 2 or 4 or 32 or 64 or 512

        const val KEY_HOME = 3
        const val KEY_BACK = 4
        const val KEY_UP = 19
        const val KEY_DOWN = 20
        const val KEY_LEFT = 21
        const val KEY_RIGHT = 22
        const val KEY_OK = 23
        const val KEY_VOL_UP = 24
        const val KEY_VOL_DOWN = 25
        const val KEY_ENTER = 66
        const val KEY_DEL = 67
        const val KEY_PLAY_PAUSE = 85
        const val KEY_REWIND = 89
        const val KEY_FAST_FORWARD = 90
        const val KEY_MUTE = 164

        fun isPaired(ctx: Context, tvId: String) = prefs(ctx).getBoolean("paired_$tvId", false)

        fun forget(ctx: Context, tvId: String) =
            prefs(ctx).edit().remove("paired_$tvId").remove("pin_$tvId").apply()

        private fun prefs(ctx: Context) = ctx.getSharedPreferences("remote", Context.MODE_PRIVATE)

        private fun fingerprint(c: X509Certificate) =
            MessageDigest.getInstance("SHA-256").digest(c.encoded).joinToString("") { "%02x".format(it) }

        /** Big-endian bytes without the sign byte, as the pairing secret expects. */
        private fun unsigned(n: BigInteger): ByteArray = n.toByteArray().let { if (it.size > 1 && it[0] == 0.toByte()) it.copyOfRange(1, it.size) else it }

        private fun ensureKey(ks: KeyStore) {
            if (ks.containsAlias(ALIAS)) return
            val end = Calendar.getInstance().apply { add(Calendar.YEAR, 30) }.time
            val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(2048)
                .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1, KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE, KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1)
                .setCertificateSubject(X500Principal("CN=atvremote"))
                .setCertificateNotAfter(end)
                .build()
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").apply { initialize(spec) }.generateKeyPair()
        }

        private fun readFrame(input: InputStream): ByteArray {
            var len = 0L
            var shift = 0
            while (true) {
                val b = input.read()
                if (b < 0) throw IOException("closed")
                len = len or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) break
                shift += 7
                if (shift > 28) throw IOException("bad length")
            }
            if (len > 1_000_000) throw IOException("frame too large")
            val buf = ByteArray(len.toInt())
            var off = 0
            while (off < buf.size) {
                val n = input.read(buf, off, buf.size - off)
                if (n < 0) throw IOException("closed")
                off += n
            }
            return buf
        }
    }
}

/** Just enough protobuf to speak the remote protocol. */
object Proto {
    class Writer {
        private val b = ByteArrayOutputStream()
        private fun tag(field: Int, wire: Int) = raw(varintBytes(((field shl 3) or wire).toLong()))
        private fun raw(x: ByteArray) = apply { b.write(x) }
        fun int(field: Int, v: Int) = apply { tag(field, 0); raw(varintBytes(v.toLong() and 0xFFFFFFFFL)) }
        fun bytes(field: Int, v: ByteArray) = apply { tag(field, 2); raw(varintBytes(v.size.toLong())); raw(v) }
        fun string(field: Int, v: String) = bytes(field, v.toByteArray())
        fun message(field: Int, w: Writer) = bytes(field, w.toByteArray())
        fun toByteArray(): ByteArray = b.toByteArray()
    }

    class Message(private val fields: Map<Int, Any>) {
        fun has(f: Int) = fields.containsKey(f)
        fun int(f: Int) = (fields[f] as? Long)?.toInt() ?: 0
        fun bytes(f: Int) = fields[f] as? ByteArray ?: ByteArray(0)
        fun string(f: Int) = (fields[f] as? ByteArray)?.let { String(it) }
    }

    fun varintBytes(v: Long): ByteArray {
        val out = ByteArrayOutputStream()
        var x = v
        while (true) {
            if (x and 0x7FL.inv() == 0L) { out.write(x.toInt()); break }
            out.write(((x and 0x7F) or 0x80).toInt())
            x = x ushr 7
        }
        return out.toByteArray()
    }

    /** Parses one message; for repeated fields the last value wins (enough for us). */
    fun read(data: ByteArray): Message {
        val map = HashMap<Int, Any>()
        var i = 0
        fun varint(): Long {
            var r = 0L; var s = 0
            while (true) {
                val b = data[i++].toInt() and 0xFF
                r = r or ((b and 0x7F).toLong() shl s)
                if (b and 0x80 == 0) return r
                s += 7
            }
        }
        while (i < data.size) {
            val key = varint()
            val field = (key ushr 3).toInt()
            when ((key and 7).toInt()) {
                0 -> map[field] = varint()
                2 -> { val n = varint().toInt(); map[field] = data.copyOfRange(i, i + n); i += n }
                1 -> i += 8
                5 -> i += 4
                else -> return Message(map)
            }
        }
        return Message(map)
    }
}
