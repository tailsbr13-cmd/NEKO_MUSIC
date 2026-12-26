package br.neko.music.player

import androidx.media3.common.PlaybackException
import androidx.media3.common.Player

/** Decide se vale tentar a próxima faixa. Sem isto, "repetir tudo" com arquivos inválidos giraria para sempre. */
class SkipPolicy(private val max: Int = 25) {
    private var streak = 0

    /** @return true = pular para a próxima; false = parar (toda a fila, ou muitas seguidas, falhou). */
    fun onError(playedMs: Long, queueSize: Int): Boolean {
        if (playedMs >= MIN_PLAYED_MS) streak = 0      // a faixa chegou a tocar: não conta como sequência de falhas
        streak++
        return streak < minOf(max, queueSize)
    }
    fun reset() { streak = 0 }

    companion object { const val MIN_PLAYED_MS = 3_000L }
}

/** Arquivo inválido: pula para a próxima. Fica no SERVIÇO para valer também com o app fechado. */
class ErrorSkipper(private val player: Player) : Player.Listener {
    private val policy = SkipPolicy()
    private var startedAt = 0L
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    fun release() { player.removeListener(this); main.removeCallbacksAndMessages(null) }

    override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
        startedAt = player.currentPosition
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) policy.reset()   // nova fila escolhida pelo usuário
    }

    override fun onPlayerError(error: PlaybackException) {
        val again = policy.onError(player.currentPosition - startedAt, player.mediaItemCount)
        if (!again) return
        // Pequena espera: a sessão precisa entregar o erro à tela (que mostra o aviso) antes de a próxima faixa limpar esse estado
        main.postDelayed({
            if (player.playerError === error && player.hasNextMediaItem()) { player.seekToNextMediaItem(); player.prepare(); player.play() }
        }, 300)
    }
}
