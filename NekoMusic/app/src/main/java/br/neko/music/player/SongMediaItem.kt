package br.neko.music.player

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import br.neko.music.media.Song
import org.json.JSONObject

/** Conversões entre a faixa da biblioteca, o item do player e o que fica salvo para a retomada. */
fun Song.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(key)
    .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
    .setUri(uri)
    .setMediaMetadata(
        MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album)
            .setArtworkUri(ArtUri.build(this))   // o NekoBitmapLoader resolve a capa (e o display Y2K) a partir daqui
            .setExtras(toExtras())
            .build()
    ).build()

private fun Song.toExtras() = Bundle().apply {
    putLong("neko_id", id); putString("neko_uri", uri.toString()); putLong("neko_album_id", albumId)
    putLong("neko_duration", durationMs); putString("neko_path", path); putLong("neko_date", dateAdded)
    putBoolean("neko_video", fromVideo)
}

fun songFromItem(item: MediaItem): Song? {
    val md = item.mediaMetadata
    val ex = md.extras ?: return null
    val u = ex.getString("neko_uri") ?: return null
    return Song(
        id = ex.getLong("neko_id"), uri = Uri.parse(u), title = md.title?.toString() ?: "", artist = md.artist?.toString() ?: "",
        album = md.albumTitle?.toString() ?: "", albumId = ex.getLong("neko_album_id"), durationMs = ex.getLong("neko_duration"),
        path = ex.getString("neko_path") ?: "", dateAdded = ex.getLong("neko_date"), fromVideo = ex.getBoolean("neko_video"),
    )
}

internal fun Song.toJson() = JSONObject().put("id", id).put("uri", uri.toString()).put("title", title).put("artist", artist).put("album", album)
    .put("albumId", albumId).put("duration", durationMs).put("path", path).put("date", dateAdded).put("video", fromVideo)

internal fun songFromJson(o: JSONObject) = Song(
    o.getLong("id"), Uri.parse(o.getString("uri")), o.optString("title"), o.optString("artist"), o.optString("album"),
    o.optLong("albumId"), o.optLong("duration"), o.optString("path"), o.optLong("date"), o.optBoolean("video"),
)
