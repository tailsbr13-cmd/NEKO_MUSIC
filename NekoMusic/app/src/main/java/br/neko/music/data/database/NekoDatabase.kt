package br.neko.music.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [FavoriteEntity::class, PlaylistEntity::class, PlaylistSongEntity::class, PlayEntity::class], version = 2, exportSchema = false)
abstract class NekoDatabase : RoomDatabase() {
    abstract fun dao(): NekoDao

    companion object {
        /** 1 -> 2: só ACRESCENTA a tabela do histórico; favoritos e playlists existentes são preservados. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `play_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songKey` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT NOT NULL, `albumId` INTEGER NOT NULL, `uri` TEXT NOT NULL, `path` TEXT NOT NULL, `fromVideo` INTEGER NOT NULL, `playedAt` INTEGER NOT NULL, `year` INTEGER NOT NULL, `listenedMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_play_history_year` ON `play_history` (`year`)")
            }
        }

        @Volatile private var instance: NekoDatabase? = null
        fun get(ctx: Context): NekoDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(ctx.applicationContext, NekoDatabase::class.java, "neko.db").addMigrations(MIGRATION_1_2).build().also { instance = it }
        }
    }
}
