package br.neko.music.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import br.neko.music.data.database.*
import br.neko.music.library.LibraryLinker
import br.neko.music.media.Song
import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Abre bancos criados por versões antigas com o esquema atual: o Room confere cada tabela ao abrir. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DatabaseTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private fun song(id: Long, title: String) = Song(id, Uri.parse("content://media/$id"), title, "A", "Al", 1, 200_000, "/m/$title.mp3", 0, false)

    private fun oldDb(name: String, version: Int) {
        val f = ctx.getDatabasePath(name).apply { parentFile!!.mkdirs(); delete() }
        SQLiteDatabase.openOrCreateDatabase(f, null).use { d ->
            d.execSQL("CREATE TABLE `favorites` (`songKey` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`songKey`))")
            d.execSQL("CREATE TABLE `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
            d.execSQL("CREATE TABLE `playlist_songs` (`playlistId` INTEGER NOT NULL, `songKey` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`playlistId`, `songKey`), FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
            d.execSQL("CREATE INDEX `index_playlist_songs_playlistId` ON `playlist_songs` (`playlistId`)")
            if (version >= 2) {
                d.execSQL("CREATE TABLE `play_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songKey` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `albumId` INTEGER NOT NULL, `uri` TEXT NOT NULL, `path` TEXT NOT NULL, `fromVideo` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL, `year` INTEGER NOT NULL, `listenedMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL)")
                d.execSQL("CREATE INDEX `index_play_history_year` ON `play_history` (`year`)")
                d.execSQL("INSERT INTO play_history VALUES (1,'a1','X','A','Al',1,'u','p',0,5,2026,40000,200000)")
            }
            d.execSQL("INSERT INTO favorites VALUES ('a1', 10)"); d.execSQL("INSERT INTO playlists VALUES (7,'Minha',1)"); d.execSQL("INSERT INTO playlist_songs VALUES (7,'a1',1)")
            d.version = version
        }
    }

    @Test fun oldVersionsMigrateKeepingData() = runBlocking {
        for (v in 1..2) {
            oldDb("v$v.db", v)
            val db = Room.databaseBuilder(ctx, NekoDatabase::class.java, "v$v.db").addMigrations(NekoDatabase.MIGRATION_1_2, NekoDatabase.MIGRATION_2_3).build()
            assertEquals(listOf("a1"), db.dao().favoriteKeys().first())
            assertEquals(listOf("a1"), db.dao().playlistKeys(7).first())
            assertEquals(v - 1, db.dao().allPlays().size)
            assertTrue(db.dao().identities().isEmpty())
            db.close()
        }
    }

    @Test fun swappedMediaStoreNumbers_keepFavoritesPlaylistsAndHistory() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ctx, NekoDatabase::class.java).build(); val dao = db.dao(); val linker = LibraryLinker(dao)
        dao.addFavorite(FavoriteEntity("a1", 1))
        val pl = dao.insertPlaylist(PlaylistEntity(name = "P", createdAt = 0))
        dao.addToPlaylist(PlaylistSongEntity(pl, "a1", 1)); dao.addToPlaylist(PlaylistSongEntity(pl, "a2", 2))
        linker.sync(listOf(song(1, "X"), song(2, "Y")))
        linker.sync(listOf(song(2, "X"), song(1, "Y")))            // o índice foi refeito e os números trocaram
        assertEquals(listOf("a2"), dao.favoriteKeys().first())     // X continua favorita
        assertEquals(listOf("a2", "a1"), dao.playlistKeys(pl).first())
        db.close()
    }
}
