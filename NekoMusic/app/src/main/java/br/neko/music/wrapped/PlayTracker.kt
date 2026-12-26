package br.neko.music.wrapped

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import br.neko.music.data.database.NekoDao
import br.neko.music.data.database.PlayEntity
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * Registra o histórico de reprodução DENTRO do serviço de reprodução (que continua vivo em segundo plano e com a
 * tela bloqueada). Não depende da interface: nada é contado por abrir uma tela.
 *
 * Tempo ouvido = soma dos trechos em que o player está TOCANDO (relógio monotônico, só enquanto isPlaying).
 * Pausa, buffering e seeks não somam. Cada reprodução vira UMA linha quando atinge o mínimo ([PlayRules]); depois
 * o tempo da linha é atualizado (a cada 15 s, ao pausar e ao trocar de faixa), sem nunca criar outra linha.
 */
class PlayTracker(private val player: Player, private val dao: NekoDao) : Player.Listener {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))   // escritas em ordem

    private var item: MediaItem? = null
    private var accumulated = 0L          // ms já somados desta reprodução
    private var runningSince = -1L        // elapsedRealtime do início do trecho atual (-1 = parado)
    private var rowId: Deferred<Long>? = null
    private var durationMs = 0L

    private val tick = object : Runnable {
        override fun run() { evaluate(); if (runningSince >= 0) schedule() }
    }

    fun start() { player.addListener(this); item = player.currentMediaItem?.also { begin(it) }; if (player.isPlaying) onIsPlayingChanged(true) }

    fun release() { player.removeListener(this); main.removeCallbacks(tick); finish() }

    private fun listened(): Long = accumulated + if (runningSince >= 0) SystemClock.elapsedRealtime() - runningSince else 0L

    private fun begin(it: MediaItem) {
        item = it; accumulated = 0L; rowId = null
        durationMs = it.mediaMetadata.extras?.getLong("neko_duration") ?: 0L
        if (durationMs <= 0) durationMs = player.duration.takeIf { d -> d > 0 } ?: 0L
    }

    private fun finish() {
        if (runningSince >= 0) { accumulated += SystemClock.elapsedRealtime() - runningSince; runningSince = -1 }
        evaluate(forceUpdate = true)
        item = null; rowId = null; accumulated = 0L
    }

    /** Cria a linha ao atingir o mínimo; depois só atualiza o tempo dela. */
    private fun evaluate(forceUpdate: Boolean = false) {
        val it = item ?: return
        val ms = listened()
        if (rowId == null) {
            if (!PlayRules.isValid(ms, durationMs)) return
            val now = System.currentTimeMillis()
            val md = it.mediaMetadata; val ex = md.extras
            val e = PlayEntity(
                songKey = it.mediaId, title = md.title?.toString().orEmpty(), artist = md.artist?.toString().orEmpty(),
                album = md.albumTitle?.toString().orEmpty(), albumId = ex?.getLong("neko_album_id") ?: 0L,
                uri = ex?.getString("neko_uri").orEmpty(), path = ex?.getString("neko_path").orEmpty(),
                fromVideo = ex?.getBoolean("neko_video") ?: false, playedAt = now,
                year = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).year, listenedMs = ms, durationMs = durationMs,
            )
            rowId = scope.async { dao.insertPlay(e) }
        } else if (forceUpdate || ms > 0) {
            val id = rowId ?: return
            scope.launch { dao.updateListened(id.await(), ms) }
        }
    }

    private fun schedule() {
        main.removeCallbacks(tick)
        val wait = if (rowId == null) (PlayRules.threshold(durationMs) - listened()).coerceIn(500L, 15_000L) else 15_000L
        main.postDelayed(tick, wait)
    }

    // ---- eventos do player ----
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        main.removeCallbacks(tick)
        finish()
        if (mediaItem != null) {
            begin(mediaItem)
            if (player.isPlaying) { runningSince = SystemClock.elapsedRealtime(); schedule() }
        }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) {
            if (item == null) player.currentMediaItem?.let { begin(it) }
            if (runningSince < 0) runningSince = SystemClock.elapsedRealtime()
            schedule()
        } else {
            main.removeCallbacks(tick)
            if (runningSince >= 0) { accumulated += SystemClock.elapsedRealtime() - runningSince; runningSince = -1 }
            evaluate(forceUpdate = true)
        }
    }
}
