package br.neko.music.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import br.neko.music.media.Song
import java.io.File
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

class ResumeQueue(val songs: List<Song>, val index: Int, val positionMs: Long)

/**
 * Guarda a última fila e a posição para o botão do fone/Bluetooth retomar a música quando o serviço já foi encerrado.
 * Fica em cacheDir: não entra no backup (os endereços só valem neste aparelho) e pode ser descartado sem prejuízo.
 */
class ResumeStore(ctx: Context) {
    private val file = File(ctx.cacheDir, "last_queue.json")
    private val io = Executors.newSingleThreadExecutor()

    fun save(q: ResumeQueue) = io.execute {
        runCatching {
            val o = JSONObject().put("index", q.index).put("position", q.positionMs).put("songs", JSONArray().also { a -> q.songs.forEach { a.put(it.toJson()) } })
            val tmp = File(file.path + ".tmp"); tmp.writeText(o.toString())
            if (!tmp.renameTo(file)) tmp.delete()
        }
    }

    fun load(): ResumeQueue? = runCatching {
        val o = JSONObject(file.readText()); val a = o.getJSONArray("songs")
        val songs = (0 until a.length()).map { songFromJson(a.getJSONObject(it)) }
        if (songs.isEmpty()) null else ResumeQueue(songs, o.optInt("index").coerceIn(songs.indices), o.optLong("position").coerceAtLeast(0))
    }.getOrNull()

    /** [load] fora da thread principal; [done] é chamado na thread de leitura. */
    fun loadAsync(done: (ResumeQueue?) -> Unit) = io.execute { done(load()) }

    fun release() { io.shutdown() }   // termina o que já estava na fila antes de encerrar
}

/** Observa o player e salva a fila quando ela muda, ao trocar de faixa e ao pausar. */
class ResumeRecorder(private val player: Player, private val store: ResumeStore) : Player.Listener {
    private val main = Handler(Looper.getMainLooper())
    private val task = Runnable { saveNow() }

    fun start() = player.addListener(this)
    fun release() { player.removeListener(this); main.removeCallbacks(task); saveNow() }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) = later()
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = later()
    override fun onIsPlayingChanged(isPlaying: Boolean) { if (!isPlaying) later() }

    private fun later() { main.removeCallbacks(task); main.postDelayed(task, 800) }

    private fun saveNow() {
        val n = player.mediaItemCount
        if (n == 0) return
        val cur = player.currentMediaItemIndex.coerceIn(0, n - 1)
        val from = (cur - MAX / 2).coerceIn(0, (n - MAX).coerceAtLeast(0))   // filas enormes: guarda uma janela em volta da faixa atual
        var index = 0; val songs = ArrayList<Song>()
        for (i in from until minOf(n, from + MAX)) { if (i == cur) index = songs.size; songFromItem(player.getMediaItemAt(i))?.let { songs += it } }
        if (songs.isNotEmpty()) store.save(ResumeQueue(songs, index.coerceAtMost(songs.lastIndex), player.currentPosition.coerceAtLeast(0)))
    }

    private companion object { const val MAX = 500 }
}
