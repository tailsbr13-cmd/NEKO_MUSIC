package br.neko.music.media

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Carrega a capa incorporada/álbum. Retorna null quando não existe (a UI usa a arte padrão do NEKO). */
object CoverLoader {
    /** Limite por MEMÓRIA (1/8 do que o app pode usar, até 48 MB), não por quantidade: uma capa grande vale por dezenas de pequenas. */
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).coerceAtMost(48L * 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = (value.allocationByteCount / 1024).coerceAtLeast(1)
    }
    /** Faixas sem capa nesta sessão: evita repetir a mesma busca a cada rolagem. Zerado quando a biblioteca muda. */
    private val missing: MutableSet<String> = ConcurrentHashMap.newKeySet()
    // Limita decodificações simultâneas: em aparelhos de entrada, dezenas de miniaturas em paralelo deixam a rolagem engasgada
    private val gate = Semaphore(4)

    suspend fun load(ctx: Context, song: Song, px: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (song.fromVideo) return@withContext null
        val k = "${song.key}@$px"
        cache.get(k)?.let { return@withContext it }
        if (song.key in missing) return@withContext null
        val bmp = try { gate.withPermit { embedded(ctx, song, px) } } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        val result = bmp ?: ImportedCovers.load(ctx, song, px)
        if (result != null) cache.put(k, result) else missing += song.key
        result
    }

    private fun embedded(ctx: Context, song: Song, px: Int): Bitmap? =
        if (Build.VERSION.SDK_INT >= 29) ctx.contentResolver.loadThumbnail(song.uri, Size(px, px), null)
        else {
            val art = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), song.albumId)
            ctx.contentResolver.openInputStream(art)?.use { BitmapFactory.decodeStream(it) }
        }

    fun forgetMissing() = missing.clear()
}
