package com.zulfakar.kidshome

import android.content.Context
import android.net.ConnectivityManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

/** A phone paired with this TV. Only a hash of its token is stored. */
data class PairedPhone(val name: String, val pairedAt: Long, val tokenHash: String)

/**
 * Pairing for the companion app: the parent opens "HP orang tua" on the TV, which shows a 6-digit code;
 * the phone sends that code and gets a random token for all later requests.
 */
object CompanionPairing {
    private const val PREFS = "companion"
    private const val CODE_TTL_MS = 10 * 60_000L
    private const val MAX_TRIES = 5
    private val random = SecureRandom()

    private data class Code(val value: String, val expiresAt: Long, var tries: Int = 0)

    @Volatile private var code: Code? = null

    private val _code = MutableStateFlow<String?>(null)
    /** The code to show on the TV, or null when pairing isn't open. */
    val shownCode: StateFlow<String?> = _code

    private val _lastPaired = MutableStateFlow<String?>(null)
    /** Name of the phone that paired most recently while the page is open (for a "connected" message). */
    val lastPaired: StateFlow<String?> = _lastPaired

    /** Opens pairing with a fresh code (called when the parent opens the page). */
    fun open() {
        val v = (random.nextInt(900_000) + 100_000).toString()
        code = Code(v, SystemClock.elapsedRealtime() + CODE_TTL_MS)
        _code.value = v
    }

    fun close() {
        code = null
        _code.value = null
        _lastPaired.value = null
    }

    /** Returns a new token if [entered] matches the code on screen; wrong guesses use up the code. */
    @Synchronized
    fun pair(ctx: Context, entered: String, phoneName: String): String? {
        val c = code ?: return null
        if (SystemClock.elapsedRealtime() > c.expiresAt) { close(); return null }
        if (entered.trim() != c.value) {
            c.tries++
            if (c.tries >= MAX_TRIES) open() // too many wrong tries: show a new code
            return null
        }
        val token = ByteArray(32).also { random.nextBytes(it) }
            .let { Base64.encodeToString(it, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING) }
        val phones = phones(ctx) + PairedPhone(phoneName.take(60).ifBlank { "HP" }, System.currentTimeMillis(), hash(token))
        save(ctx, phones)
        _lastPaired.value = phoneName
        open() // a new code for the next phone
        return token
    }

    fun isAuthorized(ctx: Context, authHeader: String?): Boolean {
        val token = authHeader?.removePrefix("Bearer ")?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val h = hash(token)
        return phones(ctx).any { MessageDigest.isEqual(it.tokenHash.toByteArray(), h.toByteArray()) }
    }

    fun phones(ctx: Context): List<PairedPhone> {
        val raw = prefs(ctx).getString("phones", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                PairedPhone(o.getString("name"), o.getLong("at"), o.getString("hash"))
            }
        }.getOrDefault(emptyList())
    }

    fun forgetAll(ctx: Context) = save(ctx, emptyList())

    /** Removes the phone that owns [authHeader]'s token (the phone unpairing itself). */
    fun forget(ctx: Context, authHeader: String?) {
        val token = authHeader?.removePrefix("Bearer ")?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val h = hash(token)
        save(ctx, phones(ctx).filterNot { MessageDigest.isEqual(it.tokenHash.toByteArray(), h.toByteArray()) })
    }

    private fun save(ctx: Context, phones: List<PairedPhone>) {
        val arr = JSONArray()
        phones.forEach { arr.put(JSONObject().put("name", it.name).put("at", it.pairedAt).put("hash", it.tokenHash)) }
        prefs(ctx).edit().putString("phones", arr.toString()).apply()
    }

    /** A stable id for this TV, so the phone can find it again after its IP address changes. */
    fun tvId(ctx: Context): String {
        val p = prefs(ctx)
        return p.getString("tvId", null) ?: UUID.randomUUID().toString().also { p.edit().putString("tvId", it).apply() }
    }

    fun tvName(ctx: Context): String =
        runCatching { Settings.Global.getString(ctx.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: Build.MODEL

    /** This TV's IPv4 address on the home network, for showing on screen. */
    fun ipAddress(ctx: Context): String? = runCatching {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        cm.getLinkProperties(cm.activeNetwork)?.linkAddresses
            ?.map { it.address }?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
    }.getOrNull()

    private fun hash(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // --- LAN discovery (mDNS / DNS-SD) ---

    private var registration: NsdManager.RegistrationListener? = null

    fun advertise(ctx: Context) {
        if (registration != null) return
        val nsd = ctx.getSystemService(NsdManager::class.java) ?: return
        val info = NsdServiceInfo().apply {
            serviceName = "Kids Home · ${tvName(ctx)}"
            serviceType = Config.COMPANION_SERVICE_TYPE
            port = Config.COMPANION_PORT
            setAttribute("id", tvId(ctx))
            setAttribute("v", "1")
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) { registration = null }
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) {}
        }
        registration = listener
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }.onFailure { registration = null }
    }

    fun stopAdvertising(ctx: Context) {
        val l = registration ?: return
        registration = null
        runCatching { ctx.getSystemService(NsdManager::class.java)?.unregisterService(l) }
    }
}
