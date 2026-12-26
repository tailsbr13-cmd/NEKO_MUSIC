package br.neko.music.player

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import br.neko.music.media.ImportedCovers
import br.neko.music.media.Song
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PlaybackServiceTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private fun song(i: Long) = Song(i, Uri.parse("content://media/$i"), "T$i", "A", "Al", 9, 1000 * i, "/m/$i.mp3", 5, false)

    @Test fun serviceStartsAndStops() { Robolectric.buildService(PlaybackService::class.java).create().destroy() }

    @Test fun queueSurvivesTheServiceBeingClosed() {
        val a = ResumeStore(ctx); a.save(ResumeQueue((1L..3L).map(::song), 1, 42_000)); a.release()
        var q: ResumeQueue? = null; val end = System.currentTimeMillis() + 5000
        while (q?.positionMs != 42_000L && System.currentTimeMillis() < end) { q = ResumeStore(ctx).load(); Thread.sleep(20) }
        assertEquals((1L..3L).map(::song), q!!.songs); assertEquals(1, q.index)
    }
    @Test fun songAndPlayerItemAreEquivalent() = assertEquals(song(4), songFromItem(song(4).toMediaItem()))

    @Test fun importedCoverBelongsToOneFileOnly() {
        assertNotEquals(ImportedCovers.nameFor("/Music/NEKO MUSIC/a.mp3"), ImportedCovers.nameFor("/Download/a.mp3"))
        assertEquals(4, ImportedCovers.sampleSize(512, 512, 128)); assertEquals(1, ImportedCovers.sampleSize(512, 512, 768))
    }
}
