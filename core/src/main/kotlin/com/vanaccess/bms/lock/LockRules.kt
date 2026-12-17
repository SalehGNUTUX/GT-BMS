// SPDX-License-Identifier: GPL-3.0-or-later
package com.vanaccess.bms.lock

import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** The app lock's rules, without Android: the hash, the waits after wrong tries, the pattern's path. */
object LockRules {
    const val MIN = 4
    const val ROUNDS = 120_000
    private const val FREE_TRIES = 5

    /** The password or pattern itself is never kept, only this salted slow hash. */
    fun hash(secret: String, salt: ByteArray, rounds: Int = ROUNDS): ByteArray {
        val spec = PBEKeySpec(secret.toCharArray(), salt, rounds, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }

    fun same(a: ByteArray, b: ByteArray) = MessageDigest.isEqual(a, b)

    /** Wait after [fails] wrong tries in a row: none for the first four, then 1, 2, 4 … 60 minutes. */
    fun waitMs(fails: Int): Long =
        if (fails < FREE_TRIES) 0 else minOf(60L, 1L shl minOf(fails - FREE_TRIES, 6)) * 60_000L

    /**
     * What is left of a wait that ends at [until], by the time since the phone started (changing
     * the clock does not shorten it). A restart sets that time back to 0: at most the whole wait again.
     */
    fun leftMs(until: Long, now: Long, fails: Int): Long = (until - now).coerceIn(0, waitMs(fails))

    /** The pattern with [dot] (0–8, rows of three) reached: a dot passed over is taken on the way. */
    fun extend(path: List<Int>, dot: Int): List<Int> {
        if (dot !in 0..8 || dot in path) return path
        val last = path.lastOrNull() ?: return listOf(dot)
        val r = last / 3 + dot / 3; val c = last % 3 + dot % 3
        val mid = if (r % 2 == 0 && c % 2 == 0) r / 2 * 3 + c / 2 else -1
        return if (mid >= 0 && mid != last && mid !in path) path + mid + dot else path + dot
    }
}
