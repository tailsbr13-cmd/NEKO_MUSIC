package br.neko.music.transfer

import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

/*
 * Formato ".nekomusic" = arquivo ZIP com estrutura fixa:
 *   manifest.json            metadados (formato, versão, nome, faixas com tamanho e SHA-256)
 *   audio/NNN_nome.ext       áudio ORIGINAL, byte a byte (sem converter nem recomprimir: nível 0)
 *   covers/cNNN.jpg          capas disponíveis (uma por álbum)
 * Esta parte é pura (sem Android) para poder ser testada na JVM.
 */

class PackageException(message: String) : Exception(message)

data class PkgTrack(
    val entry: String, val fileName: String, val title: String, val artist: String, val album: String,
    val durationMs: Long, val size: Long, val sha256: String, val mime: String, val cover: String?,
    val method: String = NekoPackage.METHOD_STORED,   // como o áudio foi gravado no ZIP (informativo; o método real vem do próprio ZIP)
)

data class PkgManifest(val name: String, val createdAt: Long, val tracks: List<PkgTrack>)

object NekoPackage {
    const val EXT = "nekomusic"
    const val FORMAT = "nekomusic"
    const val VERSION = 2   // 1 = pacotes da v0.14.0 (sem compactação); 2 = compactação adaptativa
    const val MANIFEST = "manifest.json"
    const val MAX_MANIFEST_BYTES = 8L * 1024 * 1024
    const val MAX_TRACKS = 5_000
    const val MAX_TRACK_BYTES = 4L * 1024 * 1024 * 1024
    const val MAX_COVER_BYTES = 8L * 1024 * 1024
    private const val MAX_ENTRIES = 2 * MAX_TRACKS + 8
    const val MAX_TOTAL_BYTES = 64L * 1024 * 1024 * 1024  // soma declarada; a extração também é limitada ao tamanho declarado de cada faixa
    const val METHOD_STORED = "stored"
    const val METHOD_DEFLATE = "deflate"

    /** Somente formatos de áudio conhecidos; nada executável entra por aqui. */
    val AUDIO_EXT = setOf("mp3", "m4a", "aac", "flac", "ogg", "oga", "opus", "wav", "wma", "amr", "awb", "3gp", "mp2", "mka")

    private val ENTRY_RE = Regex("^(audio|covers)/[A-Za-z0-9_.\\-]{1,120}$")
    private val HEX64 = Regex("^[0-9a-f]{64}$")

    fun extOf(name: String) = name.substringAfterLast('.', "").lowercase()

    fun mimeFor(ext: String) = when (ext) {
        "mp3", "mp2" -> "audio/mpeg"; "m4a" -> "audio/mp4"; "aac" -> "audio/aac"; "flac" -> "audio/flac"
        "ogg", "oga", "opus" -> "audio/ogg"; "wav" -> "audio/x-wav"; "wma" -> "audio/x-ms-wma"
        "amr" -> "audio/amr"; "awb" -> "audio/amr-wb"; "3gp" -> "audio/3gpp"; "mka" -> "audio/x-matroska"
        else -> "application/octet-stream"
    }

    /** Nome de entrada interno: só caracteres seguros (o nome real fica no manifesto). */
    fun entrySafe(name: String): String = name.map { if (it.isLetterOrDigit() && it.code < 128 || it in "._-") it else '_' }.joinToString("").take(80)

    /** Nome de arquivo para gravar no aparelho: sem separadores de pasta, sem caracteres de controle e com tamanho limitado. */
    fun displayName(name: String): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\')
            .filter { it.code >= 32 && it !in "\\/:*?\"<>|" }.trim().trim('.')
        val ext = extOf(base)
        val stem = base.dropLast(if (ext.isEmpty()) 0 else ext.length + 1).take(100).ifBlank { "musica" }
        return if (ext.isEmpty()) stem else "$stem.$ext"
    }

    fun validEntryName(e: String) = ENTRY_RE.matches(e) && !e.contains("..")

    fun sha256Hex(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256"); val buf = ByteArray(64 * 1024)
        while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        return md.digest().toHex()
    }
    internal fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    fun humanSize(b: Long): String = when {
        b >= 1L shl 30 -> "%.1f GB".format(b / (1024.0 * 1024 * 1024))
        b >= 1L shl 20 -> "%.1f MB".format(b / (1024.0 * 1024))
        else -> "${(b / 1024).coerceAtLeast(1)} KB"
    }

    fun encode(m: PkgManifest): String = JSONObject().apply {
        put("format", FORMAT); put("version", VERSION); put("name", m.name); put("createdAt", m.createdAt)
        put("tracks", JSONArray().also { arr ->
            m.tracks.forEach { t ->
                arr.put(JSONObject().apply {
                    // só grava o que não é redundante: mime sai da extensão; vazios e capa ausente ficam de fora
                    put("entry", t.entry); put("fileName", t.fileName); put("title", t.title)
                    if (t.artist.isNotEmpty()) put("artist", t.artist)
                    if (t.album.isNotEmpty()) put("album", t.album)
                    if (t.durationMs > 0) put("durationMs", t.durationMs)
                    put("size", t.size); put("sha256", t.sha256)
                    if (t.cover != null) put("cover", t.cover)
                    put("method", t.method)
                })
            }
        })
    }.toString()

    /** Lê e VALIDA o manifesto. Qualquer inconsistência vira uma [PackageException] com mensagem para o usuário. */
    fun parse(json: String): PkgManifest {
        val o = try { JSONObject(json) } catch (e: Exception) { throw PackageException("O manifesto do pacote está ilegível.") }
        if (o.optString("format") != FORMAT) throw PackageException("Este arquivo não é um pacote do NEKO MUSIC.")
        if (o.optInt("version", 0) !in 1..VERSION) throw PackageException("Este pacote foi criado por uma versão mais nova do NEKO MUSIC. Atualize o app para importá-lo.")
        val arr = o.optJSONArray("tracks") ?: throw PackageException("O pacote não contém a lista de músicas.")
        if (arr.length() == 0) throw PackageException("O pacote não contém músicas.")
        if (arr.length() > MAX_TRACKS) throw PackageException("O pacote tem músicas demais (máximo $MAX_TRACKS).")
        val seen = HashSet<String>()
        var total = 0L
        val tracks = (0 until arr.length()).map { i ->
            val t = arr.optJSONObject(i) ?: throw PackageException("Faixa ${i + 1} inválida no pacote.")
            val entry = t.optString("entry"); val fileName = displayName(t.optString("fileName"))
            if (!validEntryName(entry) || !entry.startsWith("audio/")) throw PackageException("O pacote contém um caminho de arquivo inseguro e foi recusado.")
            if (!seen.add(entry)) throw PackageException("O pacote repete o mesmo arquivo internamente.")
            if (extOf(fileName) !in AUDIO_EXT) throw PackageException("O pacote contém um arquivo que não é áudio compatível (${fileName.take(40)}).")
            val size = t.optLong("size", -1); val sha = t.optString("sha256").lowercase()
            if (size <= 0 || size > MAX_TRACK_BYTES) throw PackageException("Tamanho inválido para ${fileName.take(40)}.")
            if (!HEX64.matches(sha)) throw PackageException("Assinatura de integridade inválida para ${fileName.take(40)}.")
            val method = t.optString("method").let { if (it == METHOD_DEFLATE) METHOD_DEFLATE else METHOD_STORED }   // pacotes v1 não têm o campo
            total += size; if (total > MAX_TOTAL_BYTES) throw PackageException("O pacote declara mais dados do que o permitido.")
            val cover = if (t.isNull("cover")) null else t.optString("cover").takeIf { it.isNotEmpty() }
            if (cover != null && (!validEntryName(cover) || !cover.startsWith("covers/"))) throw PackageException("O pacote contém um caminho de capa inseguro e foi recusado.")
            PkgTrack(
                entry, fileName, t.optString("title").take(300).ifBlank { fileName.substringBeforeLast('.') }, t.optString("artist").take(300),
                t.optString("album").take(300), t.optLong("durationMs", 0).coerceAtLeast(0), size, sha,
                mimeFor(extOf(fileName)), cover, method,
            )
        }
        return PkgManifest(o.optString("name").take(120).ifBlank { "Pacote NEKO MUSIC" }, o.optLong("createdAt", 0), tracks)
    }
}

// ============================================================================ gravação
class WriteTrack(
    val fileName: String, val title: String, val artist: String, val album: String, val durationMs: Long,
    val coverKey: String?, val openAudio: () -> InputStream,
)

data class WriteProgress(val done: Int, val total: Int, val title: String, val fraction: Float)

object PackageWriter {
    private const val PROBE_BYTES = 256 * 1024

    /**
     * Compactação sem perdas e adaptativa: MP3/AAC/OGG/OPUS/FLAC já são comprimidos e quase não encolhem, então só se gasta
     * tempo de DEFLATE quando uma amostra do arquivo mostra ganho real (ex.: WAV). O áudio nunca é convertido.
     */
    internal fun shouldDeflate(ext: String, open: () -> InputStream): Boolean {
        if (ext == "wav") return true
        val sample = try { open().use { ins -> val b = ByteArray(PROBE_BYTES); var o = 0; while (o < b.size) { val r = ins.read(b, o, b.size - o); if (r < 0) break; o += r }; b.copyOf(o) } } catch (e: java.io.IOException) { return false }
        if (sample.size < 4096) return false
        val d = Deflater(6); d.setInput(sample); d.finish()
        val out = ByteArray(8192); var n = 0L
        while (!d.finished()) n += d.deflate(out)
        d.end()
        return n < sample.size * 0.95
    }

    /**
     * Gera o pacote em [out]. O áudio é copiado SEM alteração (ZIP com nível 0). Em qualquer falha o arquivo parcial é apagado.
     * [coverFor] devolve os bytes JPEG da capa de um álbum (ou null); cada capa é gravada uma única vez.
     */
    fun write(
        out: File, name: String, tracks: List<WriteTrack>, coverFor: (String) -> ByteArray?,
        isCancelled: () -> Boolean = { false }, onProgress: (WriteProgress) -> Unit = {},
    ): Long {   // devolve o tamanho original somado do áudio (para comparar com o tamanho do pacote)
        return try {
            ZipOutputStream(out.outputStream().buffered()).use { zip ->
                val covers = HashMap<String, String?>()
                var originalTotal = 0L
                val coverByHash = HashMap<String, String>()   // mesma imagem em álbuns diferentes é gravada uma vez só
                val entries = ArrayList<PkgTrack>()
                tracks.forEachIndexed { i, t ->
                    if (isCancelled()) throw PackageException("Exportação cancelada.")
                    val ext = NekoPackage.extOf(t.fileName)
                    val entry = "audio/%03d_%s".format(i + 1, NekoPackage.entrySafe(t.fileName).ifBlank { "musica.$ext" })
                    val deflate = shouldDeflate(ext, t.openAudio)
                    zip.setLevel(if (deflate) 6 else Deflater.NO_COMPRESSION)
                    zip.putNextEntry(ZipEntry(entry))
                    val md = MessageDigest.getInstance("SHA-256"); var size = 0L; var lastReport = 0L
                    t.openAudio().use { ins ->
                        val buf = ByteArray(128 * 1024)
                        while (true) {
                            val n = ins.read(buf); if (n < 0) break
                            zip.write(buf, 0, n); md.update(buf, 0, n); size += n
                            val now = System.nanoTime()
                            if (now - lastReport > 200_000_000L) {
                                lastReport = now
                                if (isCancelled()) throw PackageException("Exportação cancelada.")
                                onProgress(WriteProgress(i, tracks.size, t.title, 0f))
                            }
                        }
                    }
                    zip.closeEntry()
                    var coverEntry: String? = null
                    t.coverKey?.let { k ->
                        if (!covers.containsKey(k)) {
                            val bytes = coverFor(k)
                            if (bytes != null && bytes.size <= NekoPackage.MAX_COVER_BYTES) {
                                val h = NekoPackage.sha256Hex(ByteArrayInputStream(bytes))
                                covers[k] = coverByHash.getOrPut(h) {
                                    val ce = "covers/c%03d.jpg".format(coverByHash.size + 1)
                                    zip.setLevel(9); zip.putNextEntry(ZipEntry(ce)); zip.write(bytes); zip.closeEntry(); ce
                                }
                            } else covers[k] = null
                        }
                        coverEntry = covers[k]
                    }
                    originalTotal += size
                    entries += PkgTrack(entry, t.fileName, t.title, t.artist, t.album, t.durationMs, size, md.digest().let { with(NekoPackage) { it.toHex() } }, NekoPackage.mimeFor(ext), coverEntry, if (deflate) NekoPackage.METHOD_DEFLATE else NekoPackage.METHOD_STORED)
                    onProgress(WriteProgress(i + 1, tracks.size, t.title, 1f))
                }
                zip.setLevel(9)   // metadados (JSON) comprimem muito bem
                zip.putNextEntry(ZipEntry(NekoPackage.MANIFEST))
                zip.write(NekoPackage.encode(PkgManifest(name, System.currentTimeMillis(), entries)).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                originalTotal
            }
        } catch (e: Throwable) { out.delete(); throw e }
    }
}

// ============================================================================ leitura
class OpenPackage(val file: File, private val zip: ZipFile, val manifest: PkgManifest) : Closeable {
    fun coverBytes(t: PkgTrack): ByteArray? {
        val e = t.cover?.let { zip.getEntry(it) } ?: return null
        if (e.size <= 0 || e.size > NekoPackage.MAX_COVER_BYTES) return null
        return zip.getInputStream(e).use { it.readNBytesCompat(e.size.toInt()) }
    }

    /**
     * Copia o áudio da faixa para [out], limitando ao tamanho declarado e conferindo o SHA-256.
     * Qualquer divergência lança [PackageException] (quem chamou descarta o arquivo parcial).
     */
    fun extract(t: PkgTrack, out: OutputStream, onBytes: (Long) -> Unit = {}) {
        val e = zip.getEntry(t.entry) ?: throw PackageException("Arquivo ausente no pacote: ${t.fileName}")
        val md = MessageDigest.getInstance("SHA-256"); var n = 0L
        try {
            zip.getInputStream(e).use { ins ->
                val buf = ByteArray(128 * 1024)
                while (true) {
                    val r = ins.read(buf); if (r < 0) break
                    n += r
                    if (n > t.size) throw PackageException("${t.fileName} é maior do que o declarado no pacote.")
                    md.update(buf, 0, r); out.write(buf, 0, r); onBytes(n)
                }
            }
        } catch (ex: PackageException) { throw ex } catch (ex: java.io.IOException) { throw PackageException("${t.fileName} está corrompido no pacote.") }
        if (n != t.size) throw PackageException("${t.fileName} está incompleto no pacote.")
        if (with(NekoPackage) { md.digest().toHex() } != t.sha256) throw PackageException("A integridade de ${t.fileName} não confere (arquivo corrompido).")
    }

    override fun close() { runCatching { zip.close() } }
}

private fun InputStream.readNBytesCompat(n: Int): ByteArray { val b = ByteArray(n); var o = 0; while (o < n) { val r = read(b, o, n - o); if (r < 0) break; o += r }; return if (o == n) b else b.copyOf(o) }

object PackageReader {
    /** Abre e valida a estrutura inteira ANTES de extrair qualquer coisa. */
    fun open(file: File): OpenPackage {
        val zip = try { ZipFile(file) } catch (e: Exception) { throw PackageException("O arquivo está corrompido ou não é um pacote do NEKO MUSIC.") }
        try {
            if (zip.size() > 2 * NekoPackage.MAX_TRACKS + 8) throw PackageException("O pacote tem arquivos demais.")
            val names = HashSet<String>()
            val en = zip.entries()
            while (en.hasMoreElements()) {
                val e = en.nextElement()
                if (e.isDirectory) throw PackageException("Estrutura inesperada no pacote.")
                if (e.name != NekoPackage.MANIFEST && !NekoPackage.validEntryName(e.name)) throw PackageException("O pacote contém um caminho de arquivo inseguro e foi recusado.")
                if (!names.add(e.name)) throw PackageException("O pacote contém entradas repetidas.")
                if (e.method != ZipEntry.STORED && e.method != ZipEntry.DEFLATED) throw PackageException("O pacote usa um método de compactação não suportado.")
            }
            val m = zip.getEntry(NekoPackage.MANIFEST) ?: throw PackageException("Este arquivo não é um pacote do NEKO MUSIC (sem manifesto).")
            if (m.size <= 0 || m.size > NekoPackage.MAX_MANIFEST_BYTES) throw PackageException("Manifesto do pacote inválido.")
            val json = zip.getInputStream(m).use { it.readNBytesCompat(m.size.toInt()) }.toString(Charsets.UTF_8)
            val manifest = NekoPackage.parse(json)
            for (t in manifest.tracks) {
                val e = zip.getEntry(t.entry) ?: throw PackageException("Arquivo ausente no pacote: ${t.fileName}")
                if (e.size != t.size) throw PackageException("O tamanho de ${t.fileName} não confere com o manifesto.")
                if (e.method != ZipEntry.STORED && e.method != ZipEntry.DEFLATED) throw PackageException("O pacote usa um método de compactação não suportado.")
                t.cover?.let { c ->
                    val ce = zip.getEntry(c) ?: throw PackageException("Capa ausente no pacote.")
                    if (ce.size <= 0 || ce.size > NekoPackage.MAX_COVER_BYTES) throw PackageException("Capa inválida no pacote.")
                }
            }
            return OpenPackage(file, zip, manifest)
        } catch (e: Throwable) { runCatching { zip.close() }; throw e }
    }
}
