package br.neko.music.vault

import org.junit.Assert.*
import org.junit.Test

class LockPolicyTest {
    private fun fail(s: LockState, n: Int, now: Long, boot: Int = 1) = (1..n).fold(s) { a, _ -> LockPolicy.onFail(a, now, boot) }

    @Test fun locksOnFifthFailure_andWaitGrows() {
        val four = fail(LockState(), 4, 1000); assertEquals(0L, LockPolicy.remaining(four, 1000))
        val first = fail(four, 1, 1000); assertEquals(30_000L, LockPolicy.remaining(first, 1000))
        val second = fail(first, 5, 50_000); assertEquals(60_000L, LockPolicy.remaining(second, 50_000))
        assertEquals(15 * 60_000L, LockPolicy.waitMs(40))
    }
    @Test fun rebootRestartsTheWait() {
        val s = fail(LockState(), 5, 900_000, boot = 1)
        assertEquals(30_000L, LockPolicy.remaining(LockPolicy.current(s, 5_000, 2), 5_000))
        assertEquals(s, LockPolicy.current(s, 910_000, 1))
    }
}
