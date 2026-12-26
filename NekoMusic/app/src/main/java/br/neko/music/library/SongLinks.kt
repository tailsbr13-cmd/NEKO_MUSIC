package br.neko.music.library

import kotlin.math.abs

/**
 * Identidade estável de uma faixa. O número que o MediaStore dá a cada arquivo só vale NAQUELE aparelho e naquele índice:
 * depois de restaurar um backup ou de o Android refazer o índice, o mesmo número pode ser de outra música.
 */
data class SongIdentity(val key: String, val path: String, val title: String, val artist: String, val durationMs: Long) {
    private val fileName get() = path.substringAfterLast('/')
    private fun sameLength(o: SongIdentity) = abs(durationMs - o.durationMs) <= 1_500

    /** Mesma faixa, tolerando UMA mudança comum: etiquetas editadas, arquivo movido ou arquivo renomeado. */
    fun matches(o: SongIdentity): Boolean =
        (path.isNotEmpty() && path == o.path) ||
            (sameLength(o) && (title.equals(o.title, true) && artist.equals(o.artist, true) || fileName.isNotEmpty() && fileName.equals(o.fileName, true)))
}

/** [renames]: chave antiga -> chave atual. [identities]: o que gravar para as próximas conferências. */
data class LinkPlan(val renames: Map<String, String>, val identities: List<SongIdentity>)

/** Parte pura (testável na JVM) que mantém favoritos, playlists e histórico ligados às músicas certas. */
object SongLinks {
    const val LOST = "lost:"

    /**
     * @param used chaves citadas em favoritos, playlists e histórico
     * @param known identidades gravadas em varreduras anteriores
     * @param library faixas existentes agora
     */
    fun plan(used: Set<String>, known: Map<String, SongIdentity>, library: List<SongIdentity>): LinkPlan {
        if (library.isEmpty()) return LinkPlan(emptyMap(), emptyList())   // sem permissão ou varredura falhou: não mexe em nada
        val byKey = library.associateBy { it.key }
        val byPath = library.filter { it.path.isNotEmpty() }.associateBy { it.path }
        val byTitle = library.groupBy { it.title.lowercase() to it.artist.lowercase() }
        val renames = LinkedHashMap<String, String>()
        val identities = ArrayList<SongIdentity>()
        for (key in used) {
            val id = known[key]
            val now = byKey[key]
            if (id == null) { if (now != null) identities += now; continue }       // primeira vez: só registra
            if (now != null && id.matches(now)) { if (now != id) identities += now; continue }
            // a chave sumiu ou agora é de outra música: procura a mesma faixa por caminho e, depois, por título + artista + duração
            val found = byPath[id.path]?.takeIf { it.matches(id) }
                ?: byTitle[id.title.lowercase() to id.artist.lowercase()].orEmpty().filter { it.matches(id) }.singleOrNull()
            when {
                found != null -> { renames[key] = found.key; identities += found }
                now != null -> {                                                       // a chave é de OUTRA música: não pode tocar a errada
                    val lost = LOST + Integer.toHexString((id.path + "|" + id.title + "|" + id.artist).hashCode()) + ":" + id.durationMs
                    renames[key] = lost; identities += id.copy(key = lost)
                }
                // só ausente (cartão removido, vídeos desligados): mantém como está
            }
        }
        return LinkPlan(renames, identities)
    }
}
