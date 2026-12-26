package br.neko.music.media

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Carrega a capa incorporada/álbum. Retorna null quando não existe (a UI usa a arte padrão do NEKO). */
object CoverLoader {
    private val cache = LruCache<String, Bitmap>(60)
    // Limita decodificações simultâneas: em aparelhos de entrada, dezenas de miniaturas em paralelo deixam a rolagem engasgada
    private val gate = kotlinx.coroutines.sync.Semaphore(4)

    suspend fun load(ctx: Context, song: Song, px: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (song.fromVideo) return@withContext null
        val k = "${song.key}@$px"
        cache.get(k)?.let { return@withContext it }
        val bmp = try { gate.withPermit {
            if (Build.VERSION.SDK_INT >= 29) ctx.contentResolver.loadThumbnail(song.uri, Size(px, px), null)
            else {
                val art = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), song.albumId)
                ctx.contentResolver.openInputStream(art)?.use { BitmapFactory.decodeStream(it) }
            }
        } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        val result = bmp ?: runCatching {
            // capa trazida por um pacote .nekomusic (a faixa importada não tinha capa incorporada)
            val f = java.io.File(java.io.File(ctx.filesDir, "imported_covers"), java.io.File(song.path).name + ".jpg")
            if (f.isFile) {
                val o = BitmapFactory.Options().apply { inSampleSize = (512 / px).coerceAtLeast(1) }
                BitmapFactory.decodeFile(f.absolutePath, o)
            } else null
        }.getOrNull()
        result?.also { cache.put(k, it) }
    }
}
