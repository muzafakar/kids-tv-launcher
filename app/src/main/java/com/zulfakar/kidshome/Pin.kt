package com.zulfakar.kidshome

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom

/** Parent PIN, stored only as a salted SHA-256 hash, with a lockout after repeated wrong tries. */
object Pin {
    private const val MAX_TRIES = 5
    private const val LOCKOUT_MS = 60_000L

    fun isSet(ctx: Context) = ScreenTime.prefs(ctx).contains("pinHash")

    fun set(ctx: Context, pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        ScreenTime.prefs(ctx).edit()
            .putString("pinSalt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("pinHash", hash(salt, pin))
            .putInt("pinFails", 0)
            .apply()
    }

    /** Milliseconds left in a lockout, or 0 if the PIN may be tried now. */
    fun lockoutLeftMs(ctx: Context): Long =
        (ScreenTime.prefs(ctx).getLong("pinLockedUntil", 0) - System.currentTimeMillis()).coerceAtLeast(0)

    fun verify(ctx: Context, pin: String): Boolean {
        val p = ScreenTime.prefs(ctx)
        if (lockoutLeftMs(ctx) > 0) return false
        val salt = Base64.decode(p.getString("pinSalt", null) ?: return false, Base64.NO_WRAP)
        val ok = MessageDigest.isEqual(hash(salt, pin).toByteArray(), (p.getString("pinHash", "") ?: "").toByteArray())
        if (ok) {
            p.edit().putInt("pinFails", 0).apply()
        } else {
            val fails = p.getInt("pinFails", 0) + 1
            p.edit().apply {
                if (fails >= MAX_TRIES) {
                    putInt("pinFails", 0)
                    putLong("pinLockedUntil", System.currentTimeMillis() + LOCKOUT_MS)
                } else putInt("pinFails", fails)
            }.apply()
        }
        return ok
    }

    private fun hash(salt: ByteArray, pin: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt)
        return md.digest(pin.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
