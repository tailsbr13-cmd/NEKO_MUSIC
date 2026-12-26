package br.neko.music.data.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** songKey = Song.key (ex.: "a123"), id da faixa no MediaStore. */
@Entity(tableName = "favorites")
data class FavoriteEntity(@PrimaryKey val songKey: String, val addedAt: Long)

@Entity(tableName = "playlists")
data class PlaylistEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val createdAt: Long)

@Entity(
    tableName = "playlist_songs",
    primaryKeys = ["playlistId", "songKey"], // impede a mesma música duas vezes na playlist
    foreignKeys = [ForeignKey(PlaylistEntity::class, ["id"], ["playlistId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("playlistId")],
)
data class PlaylistSongEntity(val playlistId: Long, val songKey: String, val addedAt: Long)

/** Identidade das faixas citadas em favoritos, playlists e histórico (ver SongLinks). */
@Entity(tableName = "song_identity")
data class SongIdentityEntity(@PrimaryKey val songKey: String, val path: String, val title: String, val artist: String, val durationMs: Long)

/** Resultado da consulta de playlists com contagem. */
data class PlaylistSummary(val id: Long, val name: String, val total: Int)

/**
 * Uma reprodução VÁLIDA (passou do mínimo de execução). Gravada só no aparelho, nunca enviada a lugar nenhum.
 * [year] é o ano local da reprodução (a retrospectiva de um ano usa só as linhas daquele ano).
 */
@Entity(tableName = "play_history", indices = [Index("year")])
data class PlayEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val songKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val uri: String,
    val path: String,
    val fromVideo: Boolean,
    val playedAt: Long,
    val year: Int,
    val listenedMs: Long,   // tempo efetivamente tocado (pausas não contam)
    val durationMs: Long,
)
