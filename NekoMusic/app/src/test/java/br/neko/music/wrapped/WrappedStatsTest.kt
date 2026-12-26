package br.neko.music.wrapped

import br.neko.music.data.database.PlayEntity
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WrappedStatsTest {
    private fun ms(y: Int, m: Int, d: Int) = LocalDateTime.of(y, m, d, 12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun ev(key: String, artist: String, album: String, albumId: Long, y: Int, m: Int, d: Int, listened: Long = 180_000, title: String = "T$key") =
        PlayEntity(songKey = key, title = title, artist = artist, album = album, albumId = albumId, uri = "content://x/$key", path = "/m/$key.mp3",
            fromVideo = false, playedAt = ms(y, m, d), year = y, listenedMs = listened, durationMs = 200_000)
    private val utc = ZoneOffset.UTC

    @Test fun minimumPlayRule() {
        assertEquals(30_000L, PlayRules.threshold(240_000))     // 30 s vence em faixas normais
        assertEquals(20_000L, PlayRules.threshold(40_000))      // metade vence em faixas curtas
        assertEquals(3_000L, PlayRules.threshold(4_000))        // piso
        assertEquals(30_000L, PlayRules.threshold(0))           // duração desconhecida
        assertFalse(PlayRules.isValid(29_999, 240_000))
        assertTrue(PlayRules.isValid(30_000, 240_000))
        assertTrue(PlayRules.isValid(20_000, 40_000))
    }

    @Test fun rankingsTotalsAndMonth() {
        val all = listOf(
            ev("a1", "X", "Alpha", 1, 2025, 6, 1),
            ev("a1", "X", "Alpha", 1, 2026, 3, 5), ev("a1", "X", "Alpha", 1, 2026, 3, 6), ev("a1", "X", "Alpha", 1, 2026, 12, 1),
            ev("a2", "Y", "Beta", 2, 2026, 3, 7), ev("a2", "Y", "Beta", 2, 2026, 4, 7),
            ev("a3", "X", "Alpha", 1, 2026, 5, 7),
        )
        val s = WrappedCalculator.compute(2026, all, utc)
        assertEquals(6, s.totalPlays)                       // o ano de 2025 não entra
        assertEquals(6 * 180_000L, s.totalListenedMs)
        assertEquals(3, s.distinctSongs); assertEquals(2, s.distinctArtists)
        assertEquals(listOf("a1", "a2", "a3"), s.topSongs.map { it.key })
        assertEquals(3, s.topSongs[0].plays)
        assertEquals("X", s.topArtists[0].name); assertEquals(4, s.topArtists[0].plays)
        assertEquals("Alpha", s.topAlbums[0].name); assertEquals(4, s.topAlbums[0].plays)
        assertEquals(3, s.topMonth!!.month)                 // março: 3 reproduções
        assertEquals(3, s.topMonth!!.plays)
    }

    @Test fun discoveriesWithPriorHistory() {
        val all = listOf(
            ev("a1", "X", "A", 1, 2025, 6, 1),
            ev("a1", "X", "A", 1, 2026, 3, 5), ev("a2", "Y", "B", 2, 2026, 3, 7), ev("a3", "X", "A", 1, 2026, 5, 7),
        )
        val s = WrappedCalculator.compute(2026, all, utc)
        assertFalse(s.discoveriesRelativeToStart)
        assertEquals(setOf("a2", "a3"), s.newSongs.map { it.key }.toSet())     // a1 já tinha sido ouvida em 2025
        assertEquals(listOf("Y"), s.newArtists.map { it.name })                // X já era conhecido
    }

    @Test fun discoveriesWithoutPriorHistoryIgnoreFirstTwoWeeks() {
        val all = listOf(
            ev("a1", "X", "A", 1, 2026, 1, 1), ev("a2", "Y", "B", 2, 2026, 1, 5), ev("a3", "Z", "C", 3, 2026, 2, 1),
        )
        val s = WrappedCalculator.compute(2026, all, utc)
        assertTrue(s.discoveriesRelativeToStart)
        assertEquals(listOf("a3"), s.newSongs.map { it.key })                  // só o que apareceu depois da janela de 14 dias
        assertEquals(listOf("Z"), s.newArtists.map { it.name })
    }

    @Test fun emptyYearAndYearIsolation() {
        val all = listOf(ev("a1", "X", "A", 1, 2025, 6, 1))
        val s = WrappedCalculator.compute(2026, all, utc)
        assertTrue(s.isEmpty); assertNull(s.topMonth); assertTrue(s.topSongs.isEmpty())
        assertEquals(1, WrappedCalculator.compute(2025, all, utc).totalPlays)  // anos anteriores continuam disponíveis
    }

    @Test fun formatting() {
        assertEquals("12 h 34 min", WrappedFormat.duration((12 * 60 + 34) * 60_000L))
        assertEquals("5 min", WrappedFormat.duration(5 * 60_000L))
        assertEquals("março", WrappedFormat.monthName(3))
        assertEquals("1 reprodução", WrappedFormat.plays(1)); assertEquals("3 reproduções", WrappedFormat.plays(3))
    }
}
