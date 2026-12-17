// SPDX-License-Identifier: GPL-3.0-or-later
package com.vanaccess.bms.lock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockRulesTest {
    @Test fun hashDependsOnSecretAndSalt() {
        val s = ByteArray(16) { it.toByte() }
        val h = LockRules.hash("0124", s, 1000)
        assertEquals(32, h.size)
        assertTrue(LockRules.same(h, LockRules.hash("0124", s, 1000)))
        assertFalse(LockRules.same(h, LockRules.hash("0125", s, 1000)))
        assertFalse(LockRules.same(h, LockRules.hash("0124", ByteArray(16), 1000)))
    }

    @Test fun waitsGrow() {
        assertEquals(listOf(0L, 0L, 1L, 2L, 4L, 32L, 60L, 60L), listOf(0, 4, 5, 6, 7, 10, 11, 99).map { LockRules.waitMs(it) / 60_000 })
    }

    @Test fun restartNeverShortensNorLengthens() {
        assertEquals(30_000L, LockRules.leftMs(90_000, 60_000, 5))
        assertEquals(0L, LockRules.leftMs(90_000, 95_000, 5))
        assertEquals(60_000L, LockRules.leftMs(9_000_000, 1_000, 5))     // the phone was restarted
    }

    @Test fun patternTakesTheDotItPasses() {
        assertEquals(listOf(0, 1, 2), LockRules.extend(listOf(0), 2))
        assertEquals(listOf(0, 4, 8), LockRules.extend(listOf(0), 8))
        assertEquals(listOf(0, 5), LockRules.extend(listOf(0), 5))        // a knight's move passes over nothing
        assertEquals(listOf(1, 0, 2), LockRules.extend(listOf(1, 0), 2))  // already used: jumped over
        assertEquals(listOf(0, 1), LockRules.extend(listOf(0, 1), 0))
    }
}
