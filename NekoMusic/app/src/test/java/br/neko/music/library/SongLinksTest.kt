package br.neko.music.library

import org.junit.Assert.*
import org.junit.Test

class SongLinksTest {
    private fun s(key: String, title: String, path: String = "/m/$title.mp3", dur: Long = 200_000, artist: String = "A") = SongIdentity(key, path, title, artist, dur)
    private fun known(vararg l: SongIdentity) = l.associateBy { it.key }

    @Test fun firstScan_onlyRecords() {
        val p = SongLinks.plan(setOf("a1", "a9"), emptyMap(), listOf(s("a1", "X"), s("a2", "Y")))
        assertTrue(p.renames.isEmpty()); assertEquals(listOf("a1"), p.identities.map { it.key })
    }
    @Test fun nothingChanged_nothingToDo() {
        val x = s("a1", "X"); val p = SongLinks.plan(setOf("a1"), known(x), listOf(x))
        assertTrue(p.renames.isEmpty()); assertTrue(p.identities.isEmpty())
    }
    @Test fun swappedNumbers_areRelinked() {
        val p = SongLinks.plan(setOf("a1", "a2"), known(s("a1", "X"), s("a2", "Y")), listOf(s("a2", "X"), s("a1", "Y")))
        assertEquals(mapOf("a1" to "a2", "a2" to "a1"), p.renames)
    }
    @Test fun otherPhone_differentFolder_matchesByTags() {
        val p = SongLinks.plan(setOf("a1"), known(s("a1", "X", "/old/x.mp3")), listOf(s("a1", "Y"), s("a77", "X", "/new/faixa.mp3", 200_900)))
        assertEquals("a77", p.renames["a1"])
    }
    @Test fun numberNowBelongsToAnotherSong_neverPlaysTheWrongOne() {
        val p = SongLinks.plan(setOf("a1"), known(s("a1", "X")), listOf(s("a1", "Y", dur = 90_000)))
        assertTrue(p.renames.getValue("a1").startsWith(SongLinks.LOST))
        // quando a música volta, é encontrada de novo
        val lost = p.identities.single()
        assertEquals("a5", SongLinks.plan(setOf(lost.key), known(lost), listOf(s("a5", "X"))).renames[lost.key])
    }
    @Test fun editedTagsOrMovedFile_keepTheLink() {
        val old = s("a1", "X", "/m/x.mp3")
        assertTrue(SongLinks.plan(setOf("a1"), known(old), listOf(s("a1", "Novo título", "/m/x.mp3", 180_000))).renames.isEmpty())
        assertTrue(SongLinks.plan(setOf("a1"), known(old), listOf(s("a1", "Novo título", "/outra/x.mp3"))).renames.isEmpty())
    }
    @Test fun missingSong_orEmptyLibrary_isLeftAlone() {
        val k = known(s("a1", "X"))
        assertTrue(SongLinks.plan(setOf("a1"), k, listOf(s("a2", "Y"))).renames.isEmpty())
        assertTrue(SongLinks.plan(setOf("a1"), k, emptyList()).renames.isEmpty())
    }
    @Test fun ambiguousMatch_isNotGuessed() {
        val p = SongLinks.plan(setOf("a1"), known(s("a1", "X", "/v/x.mp3")), listOf(s("a2", "X", "/1/k.mp3"), s("a3", "X", "/2/k.mp3")))
        assertTrue(p.renames.isEmpty())
    }
}
