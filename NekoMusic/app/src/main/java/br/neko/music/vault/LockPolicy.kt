package br.neko.music.vault

/**
 * Bloqueio temporário por tentativas erradas (parte pura, testável). O prazo usa o relógio que conta desde que o aparelho
 * foi ligado, então mudar a data/hora não libera novas tentativas. Depois de reiniciar o aparelho, a espera recomeça.
 */
data class LockState(val fails: Int = 0, val rounds: Int = 0, val untilElapsed: Long = 0L, val boot: Int = 0)

object LockPolicy {
    const val MAX_FAILS = 5
    private const val BASE_MS = 30_000L
    private const val MAX_MS = 15 * 60_000L

    /** 30 s, 1 min, 2 min... até 15 min. */
    fun waitMs(round: Int): Long = (BASE_MS shl (round - 1).coerceIn(0, 10)).coerceAtMost(MAX_MS)

    fun onFail(s: LockState, now: Long, boot: Int): LockState =
        if (s.fails + 1 < MAX_FAILS) s.copy(fails = s.fails + 1, untilElapsed = 0L, boot = boot)
        else LockState(0, s.rounds + 1, now + waitMs(s.rounds + 1), boot)

    /** Estado válido para este boot: se o aparelho reiniciou durante um bloqueio, a espera é contada de novo. */
    fun current(s: LockState, now: Long, boot: Int): LockState =
        if (s.untilElapsed > 0L && s.boot != boot) s.copy(untilElapsed = now + waitMs(s.rounds), boot = boot) else s

    fun remaining(s: LockState, now: Long): Long = (s.untilElapsed - now).coerceAtLeast(0L)
}
