package br.neko.music.player

import org.junit.Assert.*
import org.junit.Test

class SkipPolicyTest {
    @Test fun wholeQueueInvalid_stopsAfterOneLap() {
        val p = SkipPolicy(); var skips = 0
        while (p.onError(0, 4)) { skips++; assertTrue(skips < 100) }
        assertEquals(3, skips)
    }
    @Test fun singleInvalidSong_doesNotLoop() = assertFalse(SkipPolicy().onError(0, 1))
    @Test fun longQueue_isLimited() { val p = SkipPolicy(25); var n = 0; while (p.onError(0, 5000)) n++; assertEquals(24, n) }
    @Test fun songThatPlayed_restartsTheCount() {
        val p = SkipPolicy(); assertTrue(p.onError(0, 3)); assertTrue(p.onError(0, 3)); assertTrue(p.onError(60_000, 3))
    }
}
