package br.neko.music.library

import br.neko.music.data.database.NekoDao
import br.neko.music.data.database.SongIdentityEntity
import br.neko.music.media.Song

/** Aplica o plano do [SongLinks] no banco depois de cada varredura da biblioteca. */
class LibraryLinker(private val dao: NekoDao) {
    suspend fun sync(songs: List<Song>) {
        if (songs.isEmpty()) return
        val used = dao.usedKeys().toSet()
        if (used.isEmpty()) return
        val known = dao.identities().associate { it.songKey to SongIdentity(it.songKey, it.path, it.title, it.artist, it.durationMs) }
        val plan = SongLinks.plan(used, known, songs.map { SongIdentity(it.key, it.path, it.title, it.artist, it.durationMs) })
        if (plan.renames.isEmpty() && plan.identities.isEmpty()) return
        dao.relink(plan.renames, plan.identities.map { SongIdentityEntity(it.key, it.path, it.title, it.artist, it.durationMs) })
        if (plan.renames.isNotEmpty()) {
            val byKey = songs.associateBy { it.key }
            plan.renames.values.forEach { k -> byKey[k]?.let { dao.refreshHistory(k, it.uri.toString(), it.path, it.albumId) } }   // capas da retrospectiva
        }
    }
}
