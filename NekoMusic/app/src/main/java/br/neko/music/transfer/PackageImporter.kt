package br.neko.music.transfer

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import br.neko.music.media.ImportedCovers
import android.media.MediaScannerConnection
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

enum class Dup { NONE, EXISTING, IN_PACKAGE }
data class ImportItem(val track: PkgTrack, val dup: Dup)
class ImportPlan(val pkg: OpenPackage, val items: List<ImportItem>) {
    /** Faixas já gravadas por completo; continua valendo se a importação for interrompida no meio. */
    @Volatile var imported = 0
    val name get() = pkg.manifest.name
    val newItems get() = items.filter { it.dup == Dup.NONE }
    val dupCount get() = items.count { it.dup != Dup.NONE }
    fun neededBytes(includeDups: Boolean) = items.filter { includeDups || it.dup == Dup.NONE }.sumOf { it.track.size }
}
data class ImportProgress(val phase: String, val done: Int, val total: Int, val fraction: Float)
data class ImportSummary(val found: Int, val imported: Int, val skippedDup: Int, val failed: List<String>)

object PackageImporter {
    const val FOLDER = "NEKO MUSIC"
    private val SAFETY = 32L * 1024 * 1024

    private fun importDir(ctx: Context) = File(ctx.cacheDir, "import").apply { mkdirs() }
    fun clearCache(ctx: Context) { runCatching { importDir(ctx).listFiles()?.forEach { it.delete() } } }

    /** Copia o arquivo escolhido para o cache (com progresso), valida o pacote e procura repetidas. Nada é gravado na biblioteca. */
    suspend fun analyze(ctx: Context, uri: Uri, onProgress: (ImportProgress) -> Unit): ImportPlan = withContext(Dispatchers.IO) {
        val cr = ctx.contentResolver
        val display = cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) to c.getLong(1) else null
        }
        val fname = display?.first ?: uri.lastPathSegment.orEmpty()
        if (!fname.lowercase().endsWith("." + NekoPackage.EXT)) throw PackageException("Escolha um arquivo com a extensão .${NekoPackage.EXT}.")
        val size = display?.second ?: -1L
        val dir = importDir(ctx); clearCache(ctx)
        if (size > 0 && dir.usableSpace < size + SAFETY) throw PackageException("Espaço insuficiente no aparelho para ler o pacote (precisa de ${NekoPackage.humanSize(size)} temporários).")
        val tmp = File(dir, "pkg.tmp")
        try {
            onProgress(ImportProgress("Lendo o arquivo…", 0, 0, 0f))
            val input = cr.openInputStream(uri) ?: throw PackageException("Não foi possível abrir o arquivo escolhido.")
            input.use { ins -> tmp.outputStream().use { o ->
                val buf = ByteArray(128 * 1024); var n = 0L; var last = 0L
                while (true) {
                    val r = ins.read(buf); if (r < 0) break
                    o.write(buf, 0, r); n += r
                    val now = System.nanoTime()
                    if (now - last > 150_000_000L) { last = now; currentCoroutineContext().ensureActive(); onProgress(ImportProgress("Lendo o arquivo…", 0, 0, if (size > 0) (n.toFloat() / size).coerceIn(0f, 1f) else 0f)) }
                }
            } }
            onProgress(ImportProgress("Verificando o pacote…", 0, 0, 0f))
            val pkg = PackageReader.open(tmp)
            try {
                ImportPlan(pkg, detectDuplicates(ctx, pkg.manifest.tracks, onProgress))
            } catch (e: Throwable) { pkg.close(); throw e }
        } catch (e: PackageException) { tmp.delete(); throw e }
        catch (e: java.io.IOException) { tmp.delete(); throw PackageException("Não foi possível ler o arquivo: ${e.message ?: "erro de leitura"}") }
        catch (e: Throwable) { tmp.delete(); throw e }
    }

    /** Repetida = mesmo conteúdo (SHA-256). Só calcula o hash de arquivos da biblioteca com tamanho idêntico. */
    private suspend fun detectDuplicates(ctx: Context, tracks: List<PkgTrack>, onProgress: (ImportProgress) -> Unit): List<ImportItem> {
        val sizes = tracks.map { it.size }.toSet()
        val bySize = HashMap<Long, MutableList<Uri>>()
        runCatching {
            ctx.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.SIZE), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val sz = c.getLong(1)
                    if (sz in sizes) bySize.getOrPut(sz) { ArrayList() }.add(android.content.ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0)))
                }
            }
        }
        val hashCache = HashMap<Uri, String?>()
        val seen = HashSet<String>()
        return tracks.mapIndexed { i, t ->
            currentCoroutineContext().ensureActive()
            onProgress(ImportProgress("Procurando músicas repetidas…", i, tracks.size, i.toFloat() / tracks.size))
            val dup = when {
                !seen.add(t.sha256) -> Dup.IN_PACKAGE
                bySize[t.size].orEmpty().any { u -> hashCache.getOrPut(u) { runCatching { ctx.contentResolver.openInputStream(u)?.use { NekoPackage.sha256Hex(it) } }.getOrNull() } == t.sha256 } -> Dup.EXISTING
                else -> Dup.NONE
            }
            ImportItem(t, dup)
        }
    }

    /**
     * Extrai as faixas escolhidas. Cada faixa é verificada (tamanho + SHA-256) enquanto é gravada; em falha, o arquivo parcial
     * é removido e a faixa conta como erro. Nada existente é alterado ou apagado, e nomes iguais nunca sobrescrevem.
     */
    suspend fun runImport(ctx: Context, plan: ImportPlan, includeDuplicates: Boolean, onProgress: (ImportProgress) -> Unit): ImportSummary = withContext(Dispatchers.IO) {
        try {
            val chosen = plan.items.filter { includeDuplicates || it.dup == Dup.NONE }
            val skipped = plan.items.size - chosen.size
            val need = chosen.sumOf { it.track.size }
            val free = if (Build.VERSION.SDK_INT >= 29) Environment.getExternalStorageDirectory().usableSpace else musicRoot().usableSpace
            if (free < need + SAFETY) throw PackageException("Espaço insuficiente: são necessários ${NekoPackage.humanSize(need)} livres para importar.")
            val failed = ArrayList<String>(); var ok = 0
            val job = currentCoroutineContext()
            val cancelled = { !job.isActive }
            chosen.forEachIndexed { i, item ->
                job.ensureActive()
                val t = item.track
                onProgress(ImportProgress("Importando ${t.title}", i, chosen.size, i.toFloat() / chosen.size))
                try {
                    var last = 0L
                    val report = { n: Long ->
                        val now = System.nanoTime()
                        if (now - last > 100_000_000L) { last = now; onProgress(ImportProgress("Importando ${t.title}", i, chosen.size, (i + n.toFloat() / t.size) / chosen.size)) }
                    }
                    val finalPath = if (Build.VERSION.SDK_INT >= 29) insertQ(ctx, plan.pkg, t, cancelled, report) else insertLegacy(ctx, plan.pkg, t, cancelled, report)
                    saveCover(ctx, plan.pkg, t, finalPath)
                    plan.imported = ++ok
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: PackageException) { failed += "${t.title}: ${e.message}" }
                catch (e: Exception) { failed += "${t.title}: ${e.message ?: "erro ao gravar"}" }
            }
            ImportSummary(plan.items.size, ok, skipped, failed)
        } finally { cancel(ctx, plan) }   // fecha o pacote e apaga o temporário também em erro ou cancelamento
    }

    fun cancel(ctx: Context, plan: ImportPlan?) { runCatching { plan?.pkg?.close() }; clearCache(ctx) }

    private fun musicRoot() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)

    /** Tipo que o próprio Android associa à extensão; assim ele não acrescenta outra extensão ao nome (ex.: .opus, .3gp). */
    private fun mimeOf(t: PkgTrack): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(NekoPackage.extOf(t.fileName))?.takeIf { it.startsWith("audio/") } ?: t.mime

    /** Devolve o caminho final do arquivo (o MediaStore pode renomear para "nome (1).mp3" em vez de sobrescrever). */
    private fun insertQ(ctx: Context, pkg: OpenPackage, t: PkgTrack, isCancelled: () -> Boolean, onBytes: (Long) -> Unit): String {
        val cr = ctx.contentResolver
        val name = NekoPackage.displayName(t.fileName)
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name); put(MediaStore.Audio.Media.MIME_TYPE, mimeOf(t))
            put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/$FOLDER")
            put(MediaStore.Audio.Media.TITLE, t.title); put(MediaStore.Audio.Media.ARTIST, t.artist); put(MediaStore.Audio.Media.ALBUM, t.album)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = cr.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: throw PackageException("O Android recusou criar o arquivo.")
        try {
            (cr.openOutputStream(uri, "w") ?: throw PackageException("Não foi possível gravar o arquivo.")).use { pkg.extract(t, it, isCancelled, onBytes) }
            cr.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) { runCatching { cr.delete(uri, null, null) }; throw e }
        return runCatching { cr.query(uri, arrayOf(MediaStore.Audio.Media.DATA), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull().orEmpty()
    }

    private fun insertLegacy(ctx: Context, pkg: OpenPackage, t: PkgTrack, isCancelled: () -> Boolean, onBytes: (Long) -> Unit): String {
        val dir = File(musicRoot(), FOLDER)
        if (!dir.isDirectory && !dir.mkdirs()) throw PackageException("Não foi possível criar a pasta $FOLDER (verifique a permissão de armazenamento).")
        val clean = NekoPackage.displayName(t.fileName)
        var f = File(dir, clean); var n = 1
        while (f.exists()) { f = File(dir, "${clean.substringBeforeLast('.')} ($n).${NekoPackage.extOf(clean)}"); n++ }
        try { f.outputStream().use { pkg.extract(t, it, isCancelled, onBytes) } } catch (e: Throwable) { f.delete(); throw e }
        // registra já: se a importação for interrompida depois, esta faixa continua aparecendo na biblioteca
        MediaScannerConnection.scanFile(ctx, arrayOf(f.absolutePath), null, null)
        return f.absolutePath
    }

    /** Guarda a capa do pacote (validada) para o CoverLoader usar quando o arquivo não tiver capa incorporada. */
    private fun saveCover(ctx: Context, pkg: OpenPackage, t: PkgTrack, finalPath: String) {
        if (finalPath.isEmpty()) return
        runCatching {
            val bytes = pkg.coverBytes(t) ?: return
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            if (o.outWidth <= 0 || o.outHeight <= 0 || o.outWidth > 4096 || o.outHeight > 4096) return
            ImportedCovers.fileFor(ctx, finalPath).apply { parentFile?.mkdirs() }.writeBytes(bytes)
        }
    }
}
