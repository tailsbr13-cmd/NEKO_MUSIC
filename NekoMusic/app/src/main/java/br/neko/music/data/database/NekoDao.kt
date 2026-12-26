package br.neko.music.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface NekoDao {
    // ----- Favoritos -----
    @Query("SELECT songKey FROM favorites ORDER BY addedAt DESC")
    fun favoriteKeys(): Flow<List<String>>
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addFavorite(f: FavoriteEntity)
    @Query("DELETE FROM favorites WHERE songKey = :key")
    suspend fun removeFavorite(key: String)

    // ----- Playlists -----
    @Query("SELECT p.id AS id, p.name AS name, COUNT(ps.songKey) AS total FROM playlists p " +
        "LEFT JOIN playlist_songs ps ON ps.playlistId = p.id GROUP BY p.id ORDER BY p.name COLLATE NOCASE")
    fun playlists(): Flow<List<PlaylistSummary>>
    @Insert
    suspend fun insertPlaylist(p: PlaylistEntity): Long
    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun renamePlaylist(id: Long, name: String)
    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addToPlaylist(e: PlaylistSongEntity)
    @Query("DELETE FROM playlist_songs WHERE playlistId = :pid AND songKey = :key")
    suspend fun removeFromPlaylist(pid: Long, key: String)
    /** Usado quando a música é excluída do aparelho. */
    @Query("DELETE FROM playlist_songs WHERE songKey = :key")
    suspend fun removeFromAllPlaylists(key: String)
    @Query("SELECT songKey FROM playlist_songs WHERE playlistId = :pid ORDER BY addedAt")
    fun playlistKeys(pid: Long): Flow<List<String>>

    // ----- Histórico de reprodução (retrospectiva) -----
    @Insert
    suspend fun insertPlay(p: PlayEntity): Long
    @Query("UPDATE play_history SET listenedMs = :ms WHERE id = :id")
    suspend fun updateListened(id: Long, ms: Long)
    @Query("SELECT * FROM play_history ORDER BY playedAt")
    suspend fun allPlays(): List<PlayEntity>
    @Query("SELECT DISTINCT year FROM play_history ORDER BY year DESC")
    fun playYears(): Flow<List<Int>>
    @Query("SELECT COUNT(*) FROM play_history WHERE year = :year")
    fun playCount(year: Int): Flow<Int>
    @Query("SELECT COUNT(*) FROM play_history")
    fun totalPlayCount(): Flow<Int>
    @Query("DELETE FROM play_history")
    suspend fun clearHistory()

    // ----- Identidade das faixas (mantém as referências corretas quando o MediaStore muda os números) -----
    @Query("SELECT songKey FROM favorites UNION SELECT songKey FROM playlist_songs UNION SELECT songKey FROM play_history")
    suspend fun usedKeys(): List<String>
    @Query("SELECT * FROM song_identity")
    suspend fun identities(): List<SongIdentityEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveIdentities(l: List<SongIdentityEntity>)
    @Query("DELETE FROM song_identity WHERE songKey = :key")
    suspend fun deleteIdentity(key: String)
    @Query("UPDATE OR REPLACE favorites SET songKey = :to WHERE songKey = :from")
    suspend fun moveFavorite(from: String, to: String)
    @Query("UPDATE OR REPLACE playlist_songs SET songKey = :to WHERE songKey = :from")
    suspend fun movePlaylistSong(from: String, to: String)
    @Query("UPDATE play_history SET songKey = :to WHERE songKey = :from")
    suspend fun moveHistory(from: String, to: String)
    @Query("UPDATE play_history SET uri = :uri, path = :path, albumId = :albumId WHERE songKey = :key")
    suspend fun refreshHistory(key: String, uri: String, path: String, albumId: Long)

    /**
     * Troca as chaves em duas etapas (antiga -> provisória -> nova), porque duas músicas podem ter trocado de número entre si.
     * Tudo numa transação: ou muda tudo, ou nada.
     */
    @Transaction
    suspend fun relink(renames: Map<String, String>, identities: List<SongIdentityEntity>) {
        suspend fun move(from: String, to: String) { moveFavorite(from, to); movePlaylistSong(from, to); moveHistory(from, to) }
        renames.keys.forEach { move(it, "tmp:$it"); deleteIdentity(it) }
        renames.forEach { (from, to) -> move("tmp:$from", to) }
        saveIdentities(identities)
    }
}
