package br.neko.music.transfer

import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class NekoPackageTest {
    private fun tmp(): File = File.createTempFile("nekopkg", ".nekomusic").also { it.deleteOnExit() }
    private fun audio(seed: Int, n: Int = 5000) = ByteArray(n) { ((it * 31 + seed) % 251).toByte() }
    private fun track(name: String, data: ByteArray, cover: String? = null) =
        WriteTrack(name, name.substringBeforeLast('.'), "Artista", "Álbum", 1234, cover) { ByteArrayInputStream(data) }

    @Test fun displayName_removesPathsAndControl() {
        assertEquals("passwd.mp3", NekoPackage.displayName("../../etc/passwd.mp3"))
        assertEquals("a b.mp3", NekoPackage.displayName("a\u0000 b.mp3"))
        assertEquals("c.mp3", NekoPackage.displayName("C:\\x\\c.mp3"))
        assertTrue(NekoPackage.displayName("a".repeat(500) + ".mp3").length <= 104)
    }

    @Test fun entryNames() {
        assertTrue(NekoPackage.validEntryName("audio/001_a.mp3"))
        assertTrue(NekoPackage.validEntryName("covers/c001.jpg"))
        assertFalse(NekoPackage.validEntryName("../audio/a.mp3"))
        assertFalse(NekoPackage.validEntryName("audio/../x.mp3"))
        assertFalse(NekoPackage.validEntryName("audio/.."))
        assertTrue(NekoPackage.validEntryName("audio/001_a...mp3"))
        assertFalse(NekoPackage.validEntryName("/audio/a.mp3"))
        assertFalse(NekoPackage.validEntryName("audio/sub/a.mp3"))
        assertFalse(NekoPackage.validEntryName("evil.sh"))
        assertFalse(NekoPackage.validEntryName("audio/a b.mp3"))
    }

    @Test fun sha256_knownVector() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", NekoPackage.sha256Hex(ByteArrayInputStream("abc".toByteArray())))
    }

    @Test fun humanSize() {
        assertEquals("1 KB", NekoPackage.humanSize(10))
        assertEquals("2.0 MB", NekoPackage.humanSize(2L * 1024 * 1024).replace(',', '.'))
    }

    @Test fun roundTrip_preservesBytesMetadataAndCover() {
        val a = audio(1); val b = audio(2, 777); val cover = byteArrayOf(1, 2, 3, 4)
        val f = tmp()
        PackageWriter.write(f, "Minha Coleção", listOf(track("um.mp3", a, "k1"), track("dois.flac", b, "k1")), { if (it == "k1") cover else null })
        PackageReader.open(f).use { p ->
            assertEquals("Minha Coleção", p.manifest.name)
            assertEquals(2, p.manifest.tracks.size)
            val t0 = p.manifest.tracks[0]
            assertEquals("um.mp3", t0.fileName); assertEquals("Artista", t0.artist); assertEquals(1234, t0.durationMs)
            assertEquals(a.size.toLong(), t0.size)
            assertArrayEquals(cover, p.coverBytes(t0))
            assertEquals(p.manifest.tracks[0].cover, p.manifest.tracks[1].cover)   // capa compartilhada gravada uma vez
            val o = java.io.ByteArrayOutputStream(); p.extract(t0, o); assertArrayEquals(a, o.toByteArray())
            val o2 = java.io.ByteArrayOutputStream(); p.extract(p.manifest.tracks[1], o2); assertArrayEquals(b, o2.toByteArray())
        }
    }

    @Test fun writerFailure_deletesPartialFile() {
        val f = tmp()
        try { PackageWriter.write(f, "x", listOf(track("a.mp3", audio(1), "k")), { throw java.io.IOException("disco cheio") }); fail() } catch (e: java.io.IOException) { }
        assertFalse(f.exists())
    }

    @Test fun unreadableOrEmptyTracks_areSkippedAndListed() {
        val f = tmp()
        val halfway = object : java.io.InputStream() {   // falha no meio da leitura
            var n = 0
            override fun read(): Int { if (n++ > 300_000) throw java.io.IOException("cartão removido"); return n and 0x7F }
        }
        val r = PackageWriter.write(f, "x", listOf(
            track("boa.mp3", audio(1)), WriteTrack("sumiu.mp3", "Sumiu", "", "", 0, null) { throw java.io.FileNotFoundException() },
            track("vazia.mp3", ByteArray(0)), WriteTrack("meio.mp3", "Meio", "", "", 0, null) { halfway }, track("outra.mp3", audio(2)),
        ), { null })
        assertEquals(listOf("Sumiu", "vazia", "Meio"), r.skipped); assertEquals(2, r.written)
        PackageReader.open(f).use { p -> assertEquals(listOf("boa.mp3", "outra.mp3"), p.manifest.tracks.map { it.fileName }) }
    }

    @Test fun onlyUnreadableTracks_isAClearError() {
        val f = tmp()
        try { PackageWriter.write(f, "x", listOf(track("vazia.mp3", ByteArray(0))), { null }); fail() } catch (e: PackageException) { }
        assertFalse(f.exists())
    }

    /** Reticências no título inutilizavam o pacote inteiro até a 0.14.1. */
    @Test fun dotsInFileNames_surviveTheRoundTrip() {
        val names = listOf("Artista - Espera...mp3", "Wait.. What.mp3", "...mp3", "a.b.c.flac", "日本語…mp3".replace("…", "..") )
        val f = tmp()
        PackageWriter.write(f, "x", names.mapIndexed { i, n -> track(n, audio(i)) }, { null })
        PackageReader.open(f).use { p ->
            assertEquals("Artista - Espera...mp3".replace("...mp3", ".mp3"), p.manifest.tracks[0].fileName)
            assertEquals("musica.mp3", p.manifest.tracks[2].fileName)
            p.manifest.tracks.forEachIndexed { i, t -> val o = java.io.ByteArrayOutputStream(); p.extract(t, o); assertArrayEquals(audio(i), o.toByteArray()) }
        }
    }

    /** Pacotes que a 0.14.x criou com ".." no nome interno agora podem ser importados. */
    @Test fun oldPackageWithDotsInEntry_isRecovered() {
        val data = audio(4, 900); val f = tmp(); val e = "audio/001_Espera...mp3"
        val m = PkgManifest("x", 0, listOf(PkgTrack(e, "Espera...mp3", "Espera...", "", "", 0, 900, NekoPackage.sha256Hex(ByteArrayInputStream(data)), "audio/mpeg", null)))
        ZipOutputStream(f.outputStream()).use { z ->
            z.putNextEntry(ZipEntry(e)); z.write(data); z.closeEntry()
            z.putNextEntry(ZipEntry("manifest.json")); z.write(NekoPackage.encode(m).toByteArray()); z.closeEntry()
        }
        PackageReader.open(f).use { p -> val o = java.io.ByteArrayOutputStream(); p.extract(p.manifest.tracks[0], o); assertArrayEquals(data, o.toByteArray()) }
    }

    @Test fun packageDoesNotDependOnDeviceLanguage() {
        val before = java.util.Locale.getDefault()
        try {
            for (tag in listOf("ar-EG", "fa-IR", "pt-BR")) {
                java.util.Locale.setDefault(java.util.Locale.forLanguageTag(tag)); val f = tmp()
                PackageWriter.write(f, "x", listOf(track("a.mp3", audio(1), "k")), { byteArrayOf(1, 2, 3) })
                PackageReader.open(f).close()
            }
        } finally { java.util.Locale.setDefault(before) }
    }

    @Test fun tooManyTracks_isRefusedBeforeWriting() {
        val f = tmp()
        try { PackageWriter.write(f, "x", List(NekoPackage.MAX_TRACKS + 1) { track("a.mp3", audio(1, 5)) }, { null }); fail() } catch (e: PackageException) { }
    }

    @Test fun cancelDuringExtract_stopsInTheMiddle() {
        val f = tmp(); PackageWriter.write(f, "x", listOf(track("a.mp3", audio(1, 2_000_000))), { null })
        PackageReader.open(f).use { p ->
            val o = java.io.ByteArrayOutputStream()
            try { p.extract(p.manifest.tracks[0], o, isCancelled = { o.size() > 300_000 }); fail() } catch (e: java.util.concurrent.CancellationException) { }
            assertTrue(o.size() < 1_000_000)
        }
    }

    @Test fun cancel_deletesPartialFile() {
        val f = tmp()
        try { PackageWriter.write(f, "x", listOf(track("a.mp3", audio(1))), { null }, isCancelled = { true }); fail() } catch (e: java.util.concurrent.CancellationException) { }
        assertFalse(f.exists())
    }

    @Test fun corruptedAudio_isDetectedOnExtract() {
        val f = tmp(); val a = audio(3, 4000)
        PackageWriter.write(f, "x", listOf(track("a.mp3", a)), { null })
        // inverte um byte do áudio dentro do zip (nível 0 => bytes aparecem literalmente)
        val raw = f.readBytes(); val i = indexOf(raw, a.copyOfRange(100, 140)); assertTrue(i > 0)
        raw[i + 5] = (raw[i + 5].toInt() xor 0xFF).toByte(); f.writeBytes(raw)
        try {
            PackageReader.open(f).use { p -> p.extract(p.manifest.tracks[0], java.io.ByteArrayOutputStream()) }
            fail("deveria falhar")
        } catch (e: PackageException) { /* integridade ou CRC */ }
    }

    @Test fun notAZip_isRejectedWithoutCrash() {
        val f = tmp(); f.writeBytes("isso não é zip".toByteArray())
        try { PackageReader.open(f); fail() } catch (e: PackageException) { }
    }

    @Test fun zipSlipEntry_isRejected() {
        val f = tmp()
        ZipOutputStream(f.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("../../evil.mp3")); z.write(1); z.closeEntry()
            z.putNextEntry(ZipEntry("manifest.json")); z.write("{}".toByteArray()); z.closeEntry()
        }
        try { PackageReader.open(f); fail() } catch (e: PackageException) { assertTrue(e.message!!.contains("inseguro")) }
    }

    @Test fun missingManifest_isRejected() {
        val f = tmp()
        ZipOutputStream(f.outputStream()).use { z -> z.putNextEntry(ZipEntry("audio/001_a.mp3")); z.write(1); z.closeEntry() }
        try { PackageReader.open(f); fail() } catch (e: PackageException) { }
    }

    @Test fun manifestSizeMismatch_isRejected() {
        val f = tmp(); val sha = "a".repeat(64)
        val m = PkgManifest("x", 0, listOf(PkgTrack("audio/001_a.mp3", "a.mp3", "a", "", "", 0, 999, sha, "audio/mpeg", null)))
        ZipOutputStream(f.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("audio/001_a.mp3")); z.write(ByteArray(10)); z.closeEntry()
            z.putNextEntry(ZipEntry("manifest.json")); z.write(NekoPackage.encode(m).toByteArray()); z.closeEntry()
        }
        try { PackageReader.open(f); fail() } catch (e: PackageException) { }
    }

    // ---- manifesto
    private fun tr(entry: String = "audio/001_a.mp3", file: String = "a.mp3", size: Long = 10, sha: String = "b".repeat(64), cover: String? = null) =
        PkgTrack(entry, file, "t", "ar", "al", 1, size, sha, "audio/mpeg", cover)
    private fun enc(vararg t: PkgTrack) = NekoPackage.encode(PkgManifest("n", 1, t.toList()))
    private fun bad(json: String) { try { NekoPackage.parse(json); fail("deveria rejeitar: $json") } catch (e: PackageException) { } }

    @Test fun manifest_roundTrip() {
        val m = NekoPackage.parse(enc(tr(cover = "covers/c001.jpg")))
        assertEquals("n", m.name); assertEquals("covers/c001.jpg", m.tracks[0].cover)
    }
    @Test fun manifest_invalid() {
        bad("não é json")
        bad("""{"format":"outro","version":1,"tracks":[]}""")
        bad(enc(tr()).replace("\"version\":2", "\"version\":99"))
        bad(enc(tr()).replace("\"tracks\":[", "\"tracks\":[").replace("audio/001_a.mp3", "../x.mp3"))
        bad(enc(tr(file = "virus.exe", entry = "audio/001_virus.exe")))
        bad(enc(tr(file = "script.sh", entry = "audio/001_script.sh")))
        bad(enc(tr(sha = "xyz")))
        bad(enc(tr(size = 0)))
        bad(enc(tr(size = NekoPackage.MAX_TRACK_BYTES + 1)))
        bad(enc(tr(cover = "../c.jpg")))
        bad(enc(tr(), tr()))   // entrada repetida
        bad("""{"format":"nekomusic","version":1,"tracks":[]}""")
    }
    @Test fun manifest_tooManyTracks() {
        val many = (1..NekoPackage.MAX_TRACKS + 1).map { tr(entry = "audio/%05d.mp3".format(it)) }
        bad(NekoPackage.encode(PkgManifest("n", 1, many)))
    }

    // ---- compactação e compatibilidade
    @Test fun compressibleAudio_shrinks_incompressibleDoesNotGrowMuch() {
        val wav = ByteArray(400_000) { (it / 64 % 7).toByte() }                 // repetitivo, como um WAV com silêncio
        val rnd = ByteArray(400_000).also { java.util.Random(7).nextBytes(it) }  // como MP3/AAC: sem ganho
        val f = tmp()
        val original = PackageWriter.write(f, "x", listOf(track("a.wav", wav), track("b.mp3", rnd)), { null })
        assertEquals(800_000L, original.originalBytes)
        PackageReader.open(f).use { p ->
            assertEquals(NekoPackage.METHOD_DEFLATE, p.manifest.tracks[0].method)
            assertEquals(NekoPackage.METHOD_STORED, p.manifest.tracks[1].method)
        }
        assertTrue("pacote ${f.length()} deveria ser bem menor que o original", f.length() < 440_000)
        assertTrue(f.length() > 400_000)   // o áudio aleatório não encolhe e nada é perdido
        PackageReader.open(f).use { p ->
            val o = java.io.ByteArrayOutputStream(); p.extract(p.manifest.tracks[0], o); assertArrayEquals(wav, o.toByteArray())
            val o2 = java.io.ByteArrayOutputStream(); p.extract(p.manifest.tracks[1], o2); assertArrayEquals(rnd, o2.toByteArray())
        }
    }

    @Test fun sameCoverContent_isStoredOnce() {
        val cover = ByteArray(2000) { it.toByte() }
        val f = tmp()
        PackageWriter.write(f, "x", listOf(track("a.mp3", audio(1), "k1"), track("b.mp3", audio(2), "k2")), { cover })
        PackageReader.open(f).use { p ->
            assertEquals(p.manifest.tracks[0].cover, p.manifest.tracks[1].cover)
            assertArrayEquals(cover, p.coverBytes(p.manifest.tracks[1]))
        }
        java.util.zip.ZipFile(f).use { z -> assertEquals(1, z.entries().toList().count { it.name.startsWith("covers/") }) }
    }

    @Test fun manifestIsCompactAndCompressed() {
        val f = tmp()
        PackageWriter.write(f, "x", (1..200).map { track("musica$it.mp3", audio(it, 300)) }, { null })
        java.util.zip.ZipFile(f).use { z -> val m = z.getEntry("manifest.json"); assertTrue(m.compressedSize < m.size / 2) }
    }

    @Test fun legacyV1Package_stillImports() {
        // pacote como o da v0.14.0: version 1, sem campo "method", entradas gravadas com nível 0
        val data = audio(9, 3000); val sha = NekoPackage.sha256Hex(ByteArrayInputStream(data))
        val json = """{"format":"nekomusic","version":1,"app":"NEKO MUSIC","name":"Antigo","createdAt":1,"tracks":[{"entry":"audio/001_a.mp3","fileName":"a.mp3","title":"A","artist":"Ar","album":"Al","durationMs":1000,"size":3000,"sha256":"$sha","mime":"audio/mpeg","cover":null}]}"""
        val f = tmp()
        ZipOutputStream(f.outputStream()).use { z ->
            z.setLevel(java.util.zip.Deflater.NO_COMPRESSION)
            z.putNextEntry(ZipEntry("audio/001_a.mp3")); z.write(data); z.closeEntry()
            z.putNextEntry(ZipEntry("manifest.json")); z.write(json.toByteArray()); z.closeEntry()
        }
        PackageReader.open(f).use { p ->
            assertEquals("Antigo", p.manifest.name); assertNull(p.manifest.tracks[0].cover)
            val o = java.io.ByteArrayOutputStream(); p.extract(p.manifest.tracks[0], o); assertArrayEquals(data, o.toByteArray())
        }
    }

    @Test fun highRatioAudio_isNotRejected() {
        val silence = ByteArray(5_000_000)   // razão de compactação altíssima, mas legítima (WAV de silêncio)
        val f = tmp()
        PackageWriter.write(f, "x", listOf(track("s.wav", silence)), { null })
        PackageReader.open(f).use { p -> val o = java.io.ByteArrayOutputStream(); p.extract(p.manifest.tracks[0], o); assertEquals(5_000_000, o.size()) }
    }

    @Test fun entryLargerThanDeclared_isRejected() {
        val f = tmp(); val data = audio(1, 100); val sha = NekoPackage.sha256Hex(ByteArrayInputStream(data))
        val m = PkgManifest("x", 0, listOf(PkgTrack("audio/001_a.mp3", "a.mp3", "a", "", "", 0, 100, sha, "audio/mpeg", null)))
        ZipOutputStream(f.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("audio/001_a.mp3")); z.write(data); z.closeEntry()
            z.putNextEntry(ZipEntry("manifest.json")); z.write(NekoPackage.encode(m).toByteArray()); z.closeEntry()
        }
        PackageReader.open(f).use { p ->
            val wrong = p.manifest.tracks[0].copy(sha256 = "0".repeat(64))
            try { p.extract(wrong, java.io.ByteArrayOutputStream()); fail() } catch (e: PackageException) { }
        }
    }

    private fun indexOf(h: ByteArray, n: ByteArray): Int {
        outer@ for (i in 0..h.size - n.size) { for (j in n.indices) if (h[i + j] != n[j]) continue@outer; return i }
        return -1
    }
}
