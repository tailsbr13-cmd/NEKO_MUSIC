package br.neko.music.presentation.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.neko.music.media.Song
import br.neko.music.player.PlayerViewModel
import br.neko.music.presentation.components.CoverArt
import br.neko.music.presentation.components.formatTime
import br.neko.music.presentation.theme.Neko
import br.neko.music.transfer.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

enum class TransferSub { HOME, EXPORT, IMPORT }

@Composable
private fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(on) { view.keepScreenOn = on; onDispose { view.keepScreenOn = false } }
}

@Composable
private fun NekoButton(text: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Button(onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(8.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Neko.Cyan, contentColor = Neko.Navy, disabledContainerColor = Neko.Deep, disabledContentColor = Neko.SteelGray)) { Text(text, fontWeight = FontWeight.Bold) }

// ------------------------------------------------------------------ início: dois cartões
@Composable
fun TransferHome(onSub: (TransferSub) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TransferCard(Icons.Filled.FileDownload, "Importar músicas", "Adicione ao seu NEKO MUSIC músicas recebidas de outros usuários.") { onSub(TransferSub.IMPORT) }
        TransferCard(Icons.Filled.FileUpload, "Exportar músicas", "Selecione suas músicas e compartilhe com outros usuários.") { onSub(TransferSub.EXPORT) }
    }
}

@Composable
private fun TransferCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, desc: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(Neko.Deep.copy(alpha = 0.7f)).border(1.dp, Neko.Cyan.copy(alpha = 0.45f), shape)
        .clickable(onClick = onClick).heightIn(min = 96.dp).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(Neko.Cyan.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Neko.Cyan, modifier = Modifier.size(28.dp)) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Neko.IceWhite, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text(desc, color = Neko.SteelGray, fontSize = 13.sp, lineHeight = 18.sp)
        }
        Text("›", color = Neko.Cyan, fontSize = 26.sp)
    }
}

// ------------------------------------------------------------------ exportar
private sealed interface ExportState {
    data object Select : ExportState
    data class Working(val p: WriteProgress?) : ExportState
    data class Done(val r: ExportResult) : ExportState
    data class Error(val msg: String) : ExportState
}

@Composable
fun ExportPage(vm: PlayerViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val all by vm.songs.collectAsStateWithLifecycle()
    val songs = remember(all) { all.filter { PackageExporter.exportable(it) } }
    var query by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var name by rememberSaveable { mutableStateOf("Minha Coleção") }
    var state by remember { mutableStateOf<ExportState>(ExportState.Select) }
    var job by remember { mutableStateOf<Job?>(null) }
    val filtered = remember(songs, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) songs else songs.filter { it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.album.lowercase().contains(q) }
    }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val done = state as? ExportState.Done ?: return@rememberLauncherForActivityResult
        if (uri != null) scope.launch {
            runCatching { PackageExporter.saveTo(ctx, done.r.file, uri) }
                .onSuccess { android.widget.Toast.makeText(ctx, "Arquivo salvo.", android.widget.Toast.LENGTH_SHORT).show() }
                .onFailure { android.widget.Toast.makeText(ctx, "Não foi possível salvar: ${it.message}", android.widget.Toast.LENGTH_LONG).show() }
        }
    }
    KeepScreenOn(state is ExportState.Working)

    fun start() {
        val chosen = songs.filter { it.key in selected }
        if (chosen.isEmpty()) return
        state = ExportState.Working(null)
        job = scope.launch {
            state = try {
                ExportState.Done(PackageExporter.export(ctx, name, chosen) { p -> state = ExportState.Working(p) })
            } catch (e: CancellationException) { ExportState.Select }
            catch (e: PackageException) { ExportState.Error(e.message ?: "Falha na exportação.") }
            catch (e: Exception) { ExportState.Error("Falha na exportação: ${e.message ?: "erro inesperado"}") }
        }
    }

    when (val s = state) {
        is ExportState.Working -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Criando arquivo de exportação…", color = Neko.IceWhite, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Spacer(Modifier.height(16.dp))
            val p = s.p
            val frac = if (p == null || p.total == 0) 0f else (p.done.toFloat() / p.total)
            LinearProgressIndicator(progress = { frac }, Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)), color = Neko.Cyan, trackColor = Neko.Deep)
            Spacer(Modifier.height(10.dp))
            Text(if (p == null) "Preparando…" else "${p.done} de ${p.total} · ${p.title}", color = Neko.SteelGray, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(24.dp))
            NekoButton("Cancelar") { job?.cancel() }
        }
        is ExportState.Done -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Exportação concluída!", color = Neko.Cyan, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text("${s.r.count} ${if (s.r.count == 1) "música adicionada" else "músicas adicionadas"} ao pacote.", color = Neko.IceWhite)
            Text("Arquivo: ${s.r.displayName} (${NekoPackage.humanSize(s.r.bytes)})", color = Neko.IceWhite)
            if (s.r.originalBytes > 0) {
                val saved = ((1.0 - s.r.bytes.toDouble() / s.r.originalBytes) * 100).toInt()
                Text("Original: ${NekoPackage.humanSize(s.r.originalBytes)} → pacote: ${NekoPackage.humanSize(s.r.bytes)}" + if (saved >= 1) " (${saved}% menor)" else "", color = Neko.SteelGray, fontSize = 13.sp)
                if (saved < 1) Text("MP3, AAC e similares já são comprimidos, então o pacote fica do tamanho do original. A qualidade nunca é reduzida.", color = Neko.SteelGray, fontSize = 12.sp, lineHeight = 16.sp)
            }
            if (s.r.skipped > 0) Text("${s.r.skipped} ignoradas (formato não compatível).", color = Neko.SteelGray, fontSize = 13.sp)
            NekoButton("Compartilhar", modifier = Modifier.fillMaxWidth()) {
                runCatching { ctx.startActivity(PackageExporter.shareIntent(ctx, s.r.file)) }
                    .onFailure { android.widget.Toast.makeText(ctx, "Nenhum app disponível para compartilhar.", android.widget.Toast.LENGTH_SHORT).show() }
            }
            OutlinedButton({ saveLauncher.launch(s.r.displayName) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(8.dp)) { Text("Salvar no aparelho", color = Neko.Cyan) }
            TextButton({ state = ExportState.Select }) { Text("Voltar à seleção", color = Neko.SteelGray) }
        }
        is ExportState.Error -> Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Não foi possível exportar", color = Neko.IceWhite, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(s.msg, color = Neko.SteelGray)
            NekoButton("Voltar") { state = ExportState.Select }
        }
        // Tudo (campos, contador e músicas) fica dentro de UMA lista rolável: não há mais altura fixa competindo com a lista,
        // então em telas baixas / fonte grande / teclado aberto (ex.: Moto G8) a lista sempre pode rolar.
        ExportState.Select -> Column(Modifier.fillMaxSize().imePadding()) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                item(key = "header") {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Nome do pacote") }, colors = fieldColors())
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Buscar música, artista ou álbum") }, colors = fieldColors())
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${selected.size} selecionadas", color = Neko.IceWhite, fontFamily = FontFamily.Monospace, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            TextButton({ selected = selected + filtered.map { it.key } }) { Text("Selecionar tudo", color = Neko.Cyan, fontSize = 12.sp) }
                            TextButton({ selected = emptySet() }, enabled = selected.isNotEmpty()) { Text("Limpar", color = Neko.Cyan, fontSize = 12.sp) }
                        }
                        if (songs.isEmpty()) Text("Nenhuma música exportável na biblioteca.", color = Neko.SteelGray, modifier = Modifier.padding(vertical = 20.dp))
                    }
                }
                items(filtered, key = { it.key }) { song -> SelectRow(song, song.key in selected) { selected = if (song.key in selected) selected - song.key else selected + song.key } }
            }
            NekoButton("Criar arquivo de exportação (${selected.size})", selected.isNotEmpty(), Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) { start() }
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Neko.IceWhite, unfocusedTextColor = Neko.IceWhite, focusedBorderColor = Neko.Cyan, unfocusedBorderColor = Neko.SteelGray.copy(alpha = 0.5f),
    focusedLabelColor = Neko.Cyan, unfocusedLabelColor = Neko.SteelGray, cursorColor = Neko.Cyan,
    focusedPlaceholderColor = Neko.SteelGray, unfocusedPlaceholderColor = Neko.SteelGray,
)

@Composable
private fun SelectRow(song: Song, checked: Boolean, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, { onToggle() }, colors = CheckboxDefaults.colors(checkedColor = Neko.Cyan, checkmarkColor = Neko.Navy, uncheckedColor = Neko.SteelGray))
        CoverArt(song, Modifier.size(46.dp), px = 96)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, color = Neko.IceWhite, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, color = Neko.SteelGray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(formatTime(song.durationMs), color = Neko.SteelGray, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
    }
}

// ------------------------------------------------------------------ importar
private sealed interface ImportState {
    data object Idle : ImportState
    data class Busy(val p: ImportProgress, val importing: Boolean) : ImportState
    data class Review(val plan: ImportPlan) : ImportState
    data class Done(val s: ImportSummary) : ImportState
    data class Error(val msg: String) : ImportState
}

@Composable
fun ImportPage(vm: PlayerViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<ImportState>(ImportState.Idle) }
    var job by remember { mutableStateOf<Job?>(null) }
    var includeDups by remember { mutableStateOf(false) }
    var pendingPlan by remember { mutableStateOf<ImportPlan?>(null) }
    KeepScreenOn(state is ImportState.Busy)
    DisposableEffect(Unit) { onDispose { if (state !is ImportState.Done) PackageImporter.cancel(ctx, (state as? ImportState.Review)?.plan) } }

    fun runImport(plan: ImportPlan) {
        state = ImportState.Busy(ImportProgress("Preparando…", 0, 0, 0f), true)
        job = scope.launch {
            state = try {
                val s = PackageImporter.runImport(ctx, plan, includeDups) { p -> state = ImportState.Busy(p, true) }
                vm.refresh()   // só atualiza a biblioteca; nada é tocado automaticamente
                ImportState.Done(s)
            } catch (e: CancellationException) { PackageImporter.cancel(ctx, plan); vm.refresh(); ImportState.Idle }
            catch (e: PackageException) { ImportState.Error(e.message ?: "Falha na importação.") }
            catch (e: Exception) { ImportState.Error("Falha na importação: ${e.message ?: "erro inesperado"}") }
        }
    }

    val writePerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val p = pendingPlan; pendingPlan = null
        if (granted && p != null) runImport(p) else if (p != null) state = ImportState.Error("Sem permissão para gravar em Música. Conceda o acesso ao armazenamento e tente de novo.")
    }
    fun requestImport(plan: ImportPlan) {
        if (Build.VERSION.SDK_INT < 29 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingPlan = plan; writePerm.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else runImport(plan)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            state = ImportState.Busy(ImportProgress("Lendo o arquivo…", 0, 0, 0f), false)
            job = scope.launch {
                state = try {
                    ImportState.Review(PackageImporter.analyze(ctx, uri) { p -> state = ImportState.Busy(p, false) })
                } catch (e: CancellationException) { PackageImporter.clearCache(ctx); ImportState.Idle }
                catch (e: PackageException) { ImportState.Error(e.message ?: "Arquivo inválido.") }
                catch (e: Exception) { PackageImporter.clearCache(ctx); ImportState.Error("Não foi possível ler o arquivo: ${e.message ?: "erro inesperado"}") }
            }
        }
    }

    when (val s = state) {
        ImportState.Idle -> Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Escolha um arquivo .${NekoPackage.EXT} recebido de outro usuário. O pacote é verificado antes de qualquer música ser adicionada.", color = Neko.SteelGray, lineHeight = 20.sp)
            NekoButton("Escolher arquivo .nekomusic", modifier = Modifier.fillMaxWidth()) { picker.launch(arrayOf("*/*")) }
        }
        is ImportState.Busy -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(s.p.phase, color = Neko.IceWhite, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(progress = { s.p.fraction.coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)), color = Neko.Cyan, trackColor = Neko.Deep)
            if (s.p.total > 0) Text("${s.p.done} de ${s.p.total}", color = Neko.SteelGray, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(24.dp))
            NekoButton("Cancelar") { job?.cancel() }
        }
        is ImportState.Review -> ReviewContent(s.plan, includeDups, { includeDups = it },
            onImport = { requestImport(s.plan) }, onCancel = { PackageImporter.cancel(ctx, s.plan); state = ImportState.Idle })
        is ImportState.Done -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Importação concluída", color = Neko.Cyan, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text("${s.s.found} músicas encontradas.", color = Neko.IceWhite)
            Text("${s.s.imported} importadas com sucesso.", color = Neko.IceWhite)
            if (s.s.skippedDup > 0) Text("${s.s.skippedDup} ignoradas por já existirem.", color = Neko.IceWhite)
            if (s.s.failed.isNotEmpty()) {
                Text("${s.s.failed.size} com erro (nada foi alterado nas suas músicas):", color = Neko.IceWhite)
                s.s.failed.take(8).forEach { Text("• $it", color = Neko.SteelGray, fontSize = 12.sp) }
            }
            Text("As músicas já estão na sua biblioteca, na pasta Música/${PackageImporter.FOLDER}.", color = Neko.SteelGray, fontSize = 13.sp)
            NekoButton("Concluir") { state = ImportState.Idle }
        }
        is ImportState.Error -> Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Não foi possível importar", color = Neko.IceWhite, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(s.msg, color = Neko.SteelGray, lineHeight = 20.sp)
            Text("Suas músicas atuais não foram alteradas.", color = Neko.SteelGray, fontSize = 13.sp)
            NekoButton("Voltar") { state = ImportState.Idle }
        }
    }
}

@Composable
private fun ReviewContent(plan: ImportPlan, includeDups: Boolean, setInclude: (Boolean) -> Unit, onImport: () -> Unit, onCancel: () -> Unit) {
    val n = if (includeDups) plan.items.size else plan.newItems.size
    val artists = remember(plan) { plan.items.map { it.track.artist.ifBlank { "Artista desconhecido" } }.distinct() }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            item(key = "header") {
        Column(Modifier.padding(16.dp)) {
            Text(plan.name, color = Neko.Cyan, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${plan.items.size} músicas · ${artists.size} artistas · ${NekoPackage.humanSize(plan.neededBytes(includeDups))} de espaço", color = Neko.IceWhite, fontSize = 13.sp)
            Text(artists.take(6).joinToString(", ") + if (artists.size > 6) "…" else "", color = Neko.SteelGray, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (plan.dupCount > 0) {
                Text("${plan.dupCount} já existem na sua biblioteca ou se repetem no pacote.", color = Neko.IceWhite, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                Row(Modifier.clickable { setInclude(!includeDups) }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(includeDups, { setInclude(it) }, colors = CheckboxDefaults.colors(checkedColor = Neko.Cyan, checkmarkColor = Neko.Navy, uncheckedColor = Neko.SteelGray))
                    Text("Importar também as repetidas (como cópias)", color = Neko.SteelGray, fontSize = 12.sp)
                }
            }
        }
            }
            items(plan.items) { item ->
                val t = item.track
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    // decodifica fora da thread de UI (na lista, decodificar na UI trava a rolagem em aparelhos mais fracos)
                    val cover by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, t.entry) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching { plan.pkg.coverBytes(t)?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 })?.asImageBitmap() } }.getOrNull()
                        }
                    }
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)).background(Neko.Deep)) {
                        val cv = cover
                        if (cv != null) androidx.compose.foundation.Image(cv, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                        else androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(br.neko.music.R.drawable.neko_logo), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.title, color = if (item.dup == Dup.NONE) Neko.IceWhite else Neko.SteelGray, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(t.artist.ifBlank { "Artista desconhecido" } + " · " + formatTime(t.durationMs), color = Neko.SteelGray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (item.dup != Dup.NONE) Text(if (item.dup == Dup.EXISTING) "já existe" else "repetida", color = Neko.Cyan, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NekoButton(if (n == 0) "Nada novo para importar" else "Importar $n ${if (n == 1) "música" else "músicas"}", n > 0, Modifier.fillMaxWidth()) { onImport() }
            TextButton(onCancel, Modifier.fillMaxWidth()) { Text("Cancelar", color = Neko.SteelGray) }
        }
    }
}
