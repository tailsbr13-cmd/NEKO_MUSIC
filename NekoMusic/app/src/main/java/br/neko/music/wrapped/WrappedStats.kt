package br.neko.music.wrapped

import br.neko.music.data.database.PlayEntity
import java.time.Instant
import java.time.ZoneId

/** Regra de contagem (pura, testável): reprodução válida = 30 s OU metade da faixa, o que ocorrer primeiro. */
object PlayRules {
    const val MIN_MS = 30_000L
    private const val FLOOR_MS = 3_000L       // faixas muito curtas: nunca menos que 3 s

    fun threshold(durationMs: Long): Long =
        if (durationMs <= 0) MIN_MS else minOf(MIN_MS, durationMs / 2).coerceAtLeast(FLOOR_MS)

    fun isValid(listenedMs: Long, durationMs: Long) = listenedMs >= threshold(durationMs)
}

data class RankedSong(
    val key: String, val title: String, val artist: String, val album: String, val albumId: Long,
    val uri: String, val path: String, val fromVideo: Boolean, val plays: Int, val listenedMs: Long,
)
data class RankedArtist(val name: String, val plays: Int, val listenedMs: Long, val cover: RankedSong)
data class RankedAlbum(val name: String, val artist: String, val plays: Int, val listenedMs: Long, val cover: RankedSong)
data class MonthStat(val month: Int, val listenedMs: Long, val plays: Int)

data class WrappedStats(
    val year: Int,
    val totalPlays: Int,
    val totalListenedMs: Long,
    val distinctSongs: Int,
    val distinctArtists: Int,
    val topSongs: List<RankedSong>,
    val topArtists: List<RankedArtist>,
    val topAlbums: List<RankedAlbum>,
    val newSongs: List<RankedSong>,
    val newArtists: List<RankedArtist>,
    val topMonth: MonthStat?,
    /** true quando não havia histórico de anos anteriores: "novidades" usam o início do registro como referência. */
    val discoveriesRelativeToStart: Boolean,
) {
    val isEmpty get() = totalPlays == 0
}

object WrappedCalculator {
    private const val BASELINE_DAYS = 14L
    const val UNKNOWN = "<unknown>"

    fun artistLabel(raw: String) = if (raw.isBlank() || raw == UNKNOWN) "Artista desconhecido" else raw.trim()

    private fun rank(list: List<PlayEntity>): List<RankedSong> = list.groupBy { it.songKey }.map { (k, v) ->
        val f = v.last()
        RankedSong(k, f.title, artistLabel(f.artist), f.album, f.albumId, f.uri, f.path, f.fromVideo, v.size, v.sumOf { it.listenedMs })
    }.sortedWith(compareByDescending<RankedSong> { it.plays }.thenByDescending { it.listenedMs }.thenBy { it.title.lowercase() })

    private fun artists(songs: List<RankedSong>): List<RankedArtist> = songs.groupBy { it.artist.lowercase() }.map { (_, v) ->
        RankedArtist(v.first().artist, v.sumOf { it.plays }, v.sumOf { it.listenedMs }, v.first())      // capa = faixa mais tocada do artista
    }.sortedWith(compareByDescending<RankedArtist> { it.plays }.thenByDescending { it.listenedMs }.thenBy { it.name.lowercase() })

    private fun albums(songs: List<RankedSong>): List<RankedAlbum> = songs.groupBy { it.album.lowercase() to it.albumId }.map { (_, v) ->
        RankedAlbum(v.first().album.ifBlank { "Álbum desconhecido" }, v.first().artist, v.sumOf { it.plays }, v.sumOf { it.listenedMs }, v.first())
    }.sortedWith(compareByDescending<RankedAlbum> { it.plays }.thenByDescending { it.listenedMs }.thenBy { it.name.lowercase() })

    /**
     * [all] = TODO o histórico (para saber o que é novidade); só as linhas de [year] entram nos números.
     * Novidade = faixa/artista cuja primeira reprodução registrada foi neste ano. Se não existe nenhum histórico
     * de anos anteriores (o app só começou a registrar agora), as primeiras [BASELINE_DAYS] dias do registro são
     * tratadas como "já conhecidas", para não chamar de descoberta tudo o que o usuário já ouvia antes.
     */
    fun compute(year: Int, all: List<PlayEntity>, zone: ZoneId = ZoneId.systemDefault()): WrappedStats {
        val ev = all.filter { it.year == year }
        val before = all.filter { it.year < year }
        val songs = rank(ev)
        val artistList = artists(songs)

        val cutoff = if (before.isEmpty() && all.isNotEmpty()) all.minOf { it.playedAt } + BASELINE_DAYS * 86_400_000L else Long.MIN_VALUE
        val knownSongs = before.map { it.songKey }.toSet()
        val knownArtists = before.map { it.artist.lowercase() }.toSet()
        val firstSong = ev.groupBy { it.songKey }.mapValues { (_, v) -> v.minOf { it.playedAt } }
        val firstArtist = ev.groupBy { it.artist.lowercase() }.mapValues { (_, v) -> v.minOf { it.playedAt } }
        val newSongs = songs.filter { it.key !in knownSongs && (firstSong[it.key] ?: 0L) > cutoff }
        val newArtists = artistList.filter { it.cover.artist.lowercase() !in knownArtists && (firstArtist[it.name.lowercase()] ?: 0L) > cutoff }

        val months = ev.groupBy { Instant.ofEpochMilli(it.playedAt).atZone(zone).monthValue }
            .map { (m, v) -> MonthStat(m, v.sumOf { it.listenedMs }, v.size) }
            .maxWithOrNull(compareBy<MonthStat> { it.listenedMs }.thenBy { it.plays })

        return WrappedStats(
            year = year, totalPlays = ev.size, totalListenedMs = ev.sumOf { it.listenedMs },
            distinctSongs = songs.size, distinctArtists = artistList.size,
            topSongs = songs.take(5), topArtists = artistList.take(5), topAlbums = albums(songs).take(5),
            newSongs = newSongs.take(5), newArtists = newArtists.take(5), topMonth = months,
            discoveriesRelativeToStart = before.isEmpty(),
        )
    }
}

object WrappedFormat {
    /** "12 h 34 min" / "34 min" / "45 s". */
    fun duration(ms: Long): String {
        val totalMin = ms / 60_000
        val h = totalMin / 60; val m = totalMin % 60
        return when {
            h > 0 -> "$h h ${m.toString().padStart(2, '0')} min"
            totalMin > 0 -> "$totalMin min"
            else -> "${ms / 1000} s"
        }
    }
    private val months = listOf("janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro")
    fun monthName(m: Int) = months.getOrElse(m - 1) { "" }
    fun plays(n: Int) = if (n == 1) "1 reprodução" else "$n reproduções"
}

fun RankedSong.toSong() = br.neko.music.media.Song(
    id = key.drop(1).toLongOrNull() ?: 0L, uri = android.net.Uri.parse(uri), title = title, artist = artist, album = album,
    albumId = albumId, durationMs = 0L, path = path, dateAdded = 0L, fromVideo = fromVideo,
)

/** Controle de "já viu / dispensou o aviso de dezembro", por ano. */
object WrappedPrefs {
    private fun p(ctx: android.content.Context) = ctx.applicationContext.getSharedPreferences("neko_wrapped", android.content.Context.MODE_PRIVATE)
    fun seen(ctx: android.content.Context, year: Int) = p(ctx).getBoolean("seen_$year", false)
    fun markSeen(ctx: android.content.Context, year: Int) { p(ctx).edit().putBoolean("seen_$year", true).apply() }
}
