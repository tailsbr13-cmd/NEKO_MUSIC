package br.neko.music.transfer

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import br.neko.music.media.CoverLoader
import br.neko.music.media.Song
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

data class ExportResult(val file: File, val displayName: String, val count: Int, val skipped: Int, val bytes: Long, val originalBytes: Long, val unreadable: List<String>)

object PackageExporter {
    /** Faixas que podem ir no pacote: áudio real (não vídeo MP4) com extensão compatível. */
    fun exportable(s: Song) = !s.fromVideo && NekoPackage.extOf(fileNameOf(s)) in NekoPackage.AUDIO_EXT

    private fun fileNameOf(s: Song) = s.path.substringAfterLast('/').ifBlank { s.title }

    fun cleanName(raw: String): String {
        val n = raw.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().trim('.').take(60)
        return n.ifBlank { "Minha Coleção" }
    }

    /** Cria o .nekomusic em cache/share. Roda em IO; o áudio é lido do arquivo original, sem conversão. */
    suspend fun export(ctx: Context, name: String, songs: List<Song>, onProgress: (WriteProgress) -> Unit): ExportResult = withContext(Dispatchers.IO) {
        val usable = songs.filter { exportable(it) }
        if (usable.isEmpty()) throw PackageException("Nenhuma das músicas selecionadas pode ser exportada.")
        val clean = cleanName(name)
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.filter { it.extension == NekoPackage.EXT }?.forEach { it.delete() }
        val out = File(dir, "$clean.${NekoPackage.EXT}")
        val free = dir.usableSpace
        val need = usable.sumOf { it.sizeGuess(ctx) }
        if (need > 0 && free < need + 16L * 1024 * 1024) throw PackageException("Espaço insuficiente para criar o pacote (precisa de ${NekoPackage.humanSize(need)}).")
        val ctxJob = currentCoroutineContext()
        val tracks = usable.map { s ->
            WriteTrack(fileNameOf(s), s.title, s.artist, s.album, s.durationMs, "${s.albumId}|${s.album}") {
                ctx.contentResolver.openInputStream(s.uri) ?: throw PackageException("Não foi possível abrir ${s.title}.")
            }
        }
        val byKey = HashMap<String, Song>().also { m -> usable.forEach { m.putIfAbsent("${it.albumId}|${it.album}", it) } }
        val written = try {
            PackageWriter.write(out, clean, tracks,
                coverFor = { k -> byKey[k]?.let { s -> runBlocking { CoverLoader.load(ctx, s, 512) }?.let { b -> ByteArrayOutputStream().also { o -> b.compress(Bitmap.CompressFormat.JPEG, 85, o) }.toByteArray() } } },
                isCancelled = { !ctxJob.isActive }, onProgress = onProgress)
        } catch (e: PackageException) { throw e }
        catch (e: java.io.IOException) { throw PackageException("Falha ao gravar o pacote: ${e.message ?: "erro de armazenamento"}") }
        ExportResult(out, out.name, written.written, songs.size - usable.size, out.length(), written.originalBytes, written.skipped)
    }

    private fun Song.sizeGuess(ctx: Context): Long = runCatching {
        ctx.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }
    }.getOrNull()?.takeIf { it > 0 } ?: 0L

    fun uriFor(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)

    fun shareIntent(ctx: Context, f: File): Intent {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"; putExtra(Intent.EXTRA_STREAM, uriFor(ctx, f))
            putExtra(Intent.EXTRA_SUBJECT, f.nameWithoutExtension); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "Compartilhar pacote NEKO MUSIC")
    }

    /** Copia o pacote para um destino escolhido pelo usuário (SAF CreateDocument). */
    suspend fun saveTo(ctx: Context, src: File, dest: Uri) = withContext(Dispatchers.IO) {
        ctx.contentResolver.openOutputStream(dest, "w")?.use { o -> src.inputStream().use { it.copyTo(o, 128 * 1024) } }
            ?: throw PackageException("Não foi possível gravar no local escolhido.")
    }
}
