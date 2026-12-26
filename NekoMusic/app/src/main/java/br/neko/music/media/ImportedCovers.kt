package br.neko.music.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/**
 * Capas trazidas por pacotes .nekomusic, usadas quando o arquivo de áudio não tem capa incorporada.
 * A chave é o CAMINHO completo da faixa (e não só o nome do arquivo): músicas homônimas em outras pastas não herdam a capa.
 */
object ImportedCovers {
    private const val IMPORT_FOLDER = "NEKO MUSIC"
    private fun dir(ctx: Context) = File(ctx.filesDir, "imported_covers")

    fun nameFor(path: String): String =
        MessageDigest.getInstance("SHA-256").digest(path.toByteArray()).joinToString("") { "%02x".format(Locale.ROOT, it) }.take(40) + ".jpg"

    fun fileFor(ctx: Context, path: String) = File(dir(ctx), nameFor(path))

    /** Versões até a 0.14.1 guardavam pelo nome do arquivo; só vale para faixas dentro da pasta de importação. */
    private fun legacyFile(ctx: Context, song: Song) =
        if (song.folderName == IMPORT_FOLDER) File(dir(ctx), File(song.path).name + ".jpg") else null

    fun load(ctx: Context, song: Song, px: Int): Bitmap? = runCatching {
        if (song.path.isEmpty()) return null
        val f = fileFor(ctx, song.path).takeIf { it.isFile } ?: legacyFile(ctx, song)?.takeIf { it.isFile } ?: return null
        decodeBounded(px) { BitmapFactory.decodeFile(f.absolutePath, it) }
    }.getOrNull()

    fun delete(ctx: Context, song: Song) { runCatching { fileFor(ctx, song.path).delete(); legacyFile(ctx, song)?.delete() } }

    /**
     * Decodifica reduzindo ao tamanho de exibição. As dimensões são conferidas antes, então uma imagem gigante dentro de um
     * pacote malicioso não esgota a memória.
     */
    fun decodeBounded(px: Int, decode: (BitmapFactory.Options) -> Bitmap?): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        decode(o)
        if (o.outWidth <= 0 || o.outHeight <= 0 || o.outWidth > MAX_SIDE || o.outHeight > MAX_SIDE) return null
        return decode(BitmapFactory.Options().apply { inSampleSize = sampleSize(o.outWidth, o.outHeight, px) })
    }

    /** Maior potência de 2 que ainda deixa o menor lado com pelo menos [px]. */
    fun sampleSize(w: Int, h: Int, px: Int): Int { var s = 1; while (minOf(w, h) / (s * 2) >= px) s *= 2; return s }

    private const val MAX_SIDE = 4096
}
