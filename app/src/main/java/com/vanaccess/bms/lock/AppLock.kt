// SPDX-License-Identifier: GPL-3.0-or-later
package com.vanaccess.bms.lock

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.util.Base64
import com.vanaccess.bms.R
import java.security.SecureRandom

/**
 * Protection of the app and of chosen operations by a password or a pattern, and a fingerprint.
 * Kept in a file of its own, outside the backups and the exported settings: a backup never carries
 * the lock, and restoring one never removes it. Monitoring, alarms and notifications go on while locked.
 */
object AppLock {
    const val PASSWORD = "pw"
    const val PATTERN = "pattern"
    /** After a correct answer the next operations are not asked about again for this long. */
    private const val GRACE_MS = 60_000L

    enum class Guard(val key: String, val title: Int, val sub: Int, val byDefault: Boolean) {
        OPEN("open", R.string.guard_open, R.string.guard_open_sub, true),
        ADD("add", R.string.guard_add, R.string.guard_add_sub, true),
        REMOVE("remove", R.string.guard_remove, R.string.guard_remove_sub, true),
        LINK("link", R.string.guard_link, R.string.guard_link_sub, true),
        DELETE("delete", R.string.guard_delete, R.string.guard_delete_sub, true),
        DATA("data", R.string.guard_data, R.string.guard_data_sub, true),
        SETTINGS("settings", R.string.guard_settings, R.string.guard_settings_sub, false),
    }

    private fun p(c: Context) = c.applicationContext.getSharedPreferences("gt_bms_lock", Context.MODE_PRIVATE)
    private fun now() = SystemClock.elapsedRealtime()

    private var open = false                   // this run of the app was unlocked
    private var leftAt = 0L
    private var passedAt = Long.MIN_VALUE / 2

    fun kind(c: Context): String? = p(c).getString("kind", null)
    fun on(c: Context) = kind(c) != null
    fun guards(c: Context, g: Guard) = on(c) && p(c).getBoolean("guard_" + g.key, g.byDefault)
    fun setGuard(c: Context, g: Guard, v: Boolean) { open = true; p(c).edit().putBoolean("guard_" + g.key, v).apply() }

    fun relockMin(c: Context) = p(c).getInt("relock_min", 1)
    fun setRelockMin(c: Context, v: Int) = p(c).edit().putInt("relock_min", v).apply()
    fun bio(c: Context) = on(c) && p(c).getBoolean("bio", false)
    fun setBio(c: Context, v: Boolean) { if (!v) Bio.forget(); p(c).edit().putBoolean("bio", v).apply() }
    fun hideRecents(c: Context) = on(c) && p(c).getBoolean("hide_recents", true)
    fun setHideRecents(c: Context, v: Boolean) = p(c).edit().putBoolean("hide_recents", v).apply()
    /** A forgotten password may be removed with the phone's own screen lock. */
    fun recovery(c: Context) = on(c) && p(c).getBoolean("recovery", true) && phoneLock(c)
    fun setRecovery(c: Context, v: Boolean) = p(c).edit().putBoolean("recovery", v).apply()
    fun phoneLock(c: Context) = c.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceSecure == true

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)

    /** Slow on purpose: off the main thread. */
    fun set(c: Context, kind: String, secret: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val h = LockRules.hash(secret, salt)
        p(c).edit().putString("kind", kind).putString("salt", b64(salt)).putString("hash", b64(h)).putInt("rounds", LockRules.ROUNDS)
            .putInt("fails", 0).putLong("until", 0).commit()
        passed()
    }

    /** The lock is gone; what it protected and the other choices are remembered for the next one. */
    fun off(c: Context) {
        Bio.forget()
        p(c).edit().remove("kind").remove("salt").remove("hash").remove("rounds").putBoolean("bio", false)
            .putInt("fails", 0).putLong("until", 0).commit()
        passed()
    }

    fun waitLeftMs(c: Context) = LockRules.leftMs(p(c).getLong("until", 0), now(), p(c).getInt("fails", 0))

    /** Slow on purpose: off the main thread. The try is counted before it is checked, so killing the app gains nothing. */
    @Synchronized fun check(c: Context, secret: String): Boolean {
        if (waitLeftMs(c) > 0) return false
        val s = p(c)
        val salt = s.getString("salt", null) ?: return false
        val hash = s.getString("hash", null) ?: return false
        val fails = s.getInt("fails", 0) + 1
        s.edit().putInt("fails", fails).putLong("until", now() + LockRules.waitMs(fails)).commit()
        val ok = LockRules.same(Base64.decode(hash, Base64.NO_WRAP),
            LockRules.hash(secret, Base64.decode(salt, Base64.NO_WRAP), s.getInt("rounds", LockRules.ROUNDS)))
        if (ok) s.edit().putInt("fails", 0).putLong("until", 0).commit()
        return ok
    }

    fun bioPassed(c: Context) { p(c).edit().putInt("fails", 0).putLong("until", 0).apply(); passed() }

    /** The right answer was given (main or background thread). */
    fun passed() { open = true; leftAt = 0; passedAt = now() }
    fun inGrace() = now() - passedAt < GRACE_MS

    // ── Opening the app ──────────────────────────────────────────────────────

    /** The app went out of sight. */
    fun left() { if (open) leftAt = now() }

    fun mustUnlock(c: Context): Boolean {
        if (!guards(c, Guard.OPEN)) { open = true; leftAt = 0; return false }
        if (open && leftAt > 0 && now() - leftAt >= relockMin(c) * 60_000L) open = false
        return !open
    }

    /** Back in sight without having to unlock. */
    fun returned() { leftAt = 0 }

    // ── One operation ────────────────────────────────────────────────────────

    /** Runs [action] at once when [g] is not protected (or the owner answered a moment ago), else after the right answer. */
    fun guard(act: Activity?, g: Guard, action: () -> Unit) {
        if (act == null) return
        if (!guards(act, g) || inGrace()) action() else ask(act, action)
    }

    /** Always asks when there is a lock (the protection settings themselves). */
    fun ask(act: Activity, action: () -> Unit) {
        if (!on(act)) return action()
        LockPad.dialog(act, action)
    }
}
