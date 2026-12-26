package br.neko.music.presentation.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.Manifest
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import br.neko.music.presentation.theme.ThemeManager
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Security
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.border
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.neko.music.media.Permissions
import br.neko.music.player.PlayerViewModel
import br.neko.music.presentation.components.blockTouchesBehind
import br.neko.music.presentation.theme.Neko

private enum class SettingsPage(val title: String) {
    MENU("CONFIGURAÇÕES"), PERMISSIONS("PERMISSÕES"), THEMES("TEMAS"), WRAPPED("RETROSPECTIVA"), LIBRARY("BIBLIOTECA"), TRANSFER("IMPORTAÇÃO/EXPORTAÇÃO"), VAULT("SEGREDOS DA NEKO")
}

/** Menu de categorias; cada categoria abre a sua própria tela. Todas as opções anteriores continuam existindo, só reorganizadas. */
@Composable
fun SettingsScreen(vm: PlayerViewModel, onBack: () -> Unit, onOpenWrapped: (Int) -> Unit = {}) {
    var pageName by rememberSaveable { mutableStateOf(SettingsPage.MENU.name) }
    val page = SettingsPage.valueOf(pageName)
    var subName by rememberSaveable { mutableStateOf(TransferSub.HOME.name) }
    val sub = TransferSub.valueOf(subName)
    fun go(p: SettingsPage) { pageName = p.name; subName = TransferSub.HOME.name }
    // voltar: sub-tela de transferência -> início da transferência -> menu
    fun back() { if (page == SettingsPage.TRANSFER && sub != TransferSub.HOME) subName = TransferSub.HOME.name else go(SettingsPage.MENU) }
    BackHandler(enabled = page != SettingsPage.MENU) { back() }

    Box(Modifier.fillMaxSize().blockTouchesBehind().background(Neko.Background)) {
        if (page == SettingsPage.VAULT) {
            VaultScreen(onBack = { go(SettingsPage.MENU) })
        } else Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
                IconButton({ if (page == SettingsPage.MENU) onBack() else back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", tint = Neko.IceWhite) }
                Text(when { page == SettingsPage.TRANSFER && sub == TransferSub.IMPORT -> "IMPORTAR MÚSICAS"; page == SettingsPage.TRANSFER && sub == TransferSub.EXPORT -> "EXPORTAR MÚSICAS"; else -> page.title }, color = Neko.IceWhite, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            }
            if (page == SettingsPage.TRANSFER) Box(Modifier.weight(1f)) {
                when (sub) {
                    TransferSub.HOME -> TransferHome { subName = it.name }
                    TransferSub.EXPORT -> ExportPage(vm)
                    TransferSub.IMPORT -> ImportPage(vm)
                }
            } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                when (page) {
                    SettingsPage.MENU -> MenuPage(::go)
                    SettingsPage.PERMISSIONS -> PermissionsPage()
                    SettingsPage.THEMES -> ThemesPage()
                    SettingsPage.WRAPPED -> WrappedPage(onOpenWrapped)
                    SettingsPage.LIBRARY -> LibraryPage(vm)
                    SettingsPage.TRANSFER, SettingsPage.VAULT -> {}
                }
            }
        }
    }
}

// ---------------------------------------------------------------- menu
@Composable
private fun MenuPage(go: (SettingsPage) -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CategoryCard(Icons.Filled.Security, "Permissões", "Acessos do app e status de cada um", special = false) { go(SettingsPage.PERMISSIONS) }
        CategoryCard(Icons.Filled.Palette, "Temas", "Aparência, temas festivos e ícone do app", special = false) { go(SettingsPage.THEMES) }
        CategoryCard(Icons.Filled.History, "Retrospectiva", "Seu ano em música e o histórico de reprodução", special = false) { go(SettingsPage.WRAPPED) }
        CategoryCard(Icons.Filled.LibraryMusic, "Biblioteca", "Faixas, WhatsApp, vídeos MP4 e atualização", special = false) { go(SettingsPage.LIBRARY) }
        CategoryCard(Icons.Filled.ImportExport, "Importação/Exportação", "Compartilhe músicas entre usuários do NEKO MUSIC", special = false) { go(SettingsPage.TRANSFER) }
        CategoryCard(Icons.Filled.Lock, "Segredos da Neko", "Um espaço secreto protegido por senha", special = true) { go(SettingsPage.VAULT) }
    }
    // SOBRE: mantido exatamente como era
    Section("SOBRE") {
        val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?" }
        Text("NEKO MUSIC", color = Neko.IceWhite, fontWeight = FontWeight.Bold)
        // Easter egg de desenvolvedor: 7 toques na versão (só funciona em builds debuggáveis)
        var taps by remember { mutableStateOf(0) }
        val debuggable = (ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        Text("Versão $version", color = Neko.SteelGray, fontFamily = FontFamily.Monospace,
            modifier = Modifier.heightIn(min = 48.dp).wrapContentHeight(Alignment.CenterVertically).clickable(enabled = debuggable) {
                taps++
                if (taps >= 7) { taps = 0; ThemeManager.enableDevMode(true) }
            })
    }
}

@Composable
private fun CategoryCard(icon: ImageVector, title: String, desc: String, special: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed) 0.97f else 1f, tween(110), label = "card")
    val shape = RoundedCornerShape(16.dp)
    val bg = if (special) Brush.horizontalGradient(listOf(Color(0xFF14102E), Color(0xFF2A1458))) else Brush.horizontalGradient(listOf(Neko.Deep.copy(alpha = 0.7f), Neko.Electric.copy(alpha = 0.35f)))
    val edge = if (special) Color(0xFF8B5CF6) else Neko.Cyan.copy(alpha = 0.45f)
    Row(
        Modifier.fillMaxWidth().graphicsLayer { scaleX = sc; scaleY = sc }.clip(shape).background(bg).border(1.dp, edge, shape)
            .clickable(interactionSource = src, indication = null, onClick = onClick).heightIn(min = 76.dp).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(if (special) Color(0xFF8B5CF6).copy(alpha = 0.25f) else Neko.Cyan.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (special) Color(0xFFC4B5FD) else Neko.Cyan)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = if (special) Color.White else Neko.IceWhite, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(desc, color = if (special) Color.White.copy(alpha = 0.7f) else Neko.SteelGray, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Text("›", color = if (special) Color(0xFFC4B5FD) else Neko.Cyan, fontSize = 26.sp)
    }
}

// ---------------------------------------------------------------- páginas
@Composable
private fun ThemesPage() {
    Section("TEMAS PERMANENTES") { ThemePermanentContent() }
    Section("TEMAS FESTIVOS") { ThemeFestiveContent() }
    Section("AUTOMAÇÃO") { ThemeAutomationContent() }
    if (ThemeManager.devMode) Section("DESENVOLVEDOR") { ThemeDevContent() }
}

@Composable
private fun WrappedPage(onOpenWrapped: (Int) -> Unit) {
    Section("HISTÓRICO DE REPRODUÇÃO") {
        Text("Uma reprodução só entra no histórico depois de 30 segundos ouvidos (ou metade da faixa, o que vier primeiro). Ficam guardados no aparelho: música, artista, álbum, data e hora e o tempo ouvido. Nada sai do aparelho e não é preciso conta nem internet.",
            color = Neko.SteelGray, fontSize = 12.sp, lineHeight = 17.sp)
    }
    Section("RETROSPECTIVA") { WrappedSettingsContent(onOpenWrapped) }
}

@Composable
private fun LibraryPage(vm: PlayerViewModel) {
    val songs by vm.songs.collectAsStateWithLifecycle()
    val scanning by vm.scanning.collectAsStateWithLifecycle()
    val showWa by vm.showWhatsApp.collectAsStateWithLifecycle()
    val waCount by vm.whatsAppCount.collectAsStateWithLifecycle()
    val showMp4 by vm.showMp4.collectAsStateWithLifecycle()
    Section("BIBLIOTECA") {
        Text("${songs.size} faixas encontradas", color = Neko.IceWhite)
        Spacer(Modifier.height(8.dp))
        Button({ vm.refresh() }, enabled = !scanning, shape = RoundedCornerShape(6.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Neko.Cyan, contentColor = Neko.Navy)) {
            Text(if (scanning) "Atualizando…" else "Atualizar biblioteca")
        }
        Text("A atualização não interrompe a música que está tocando.", color = Neko.SteelGray, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Mostrar áudios do WhatsApp", color = Neko.IceWhite)
                Text(
                    "Mensagens de voz e áudios do WhatsApp e WhatsApp Business" + if (waCount > 0) " ($waCount no aparelho)" else "",
                    color = Neko.SteelGray, fontSize = 12.sp,
                )
            }
            Switch(
                checked = showWa, onCheckedChange = { vm.setShowWhatsApp(it) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Neko.Navy, checkedTrackColor = Neko.Cyan,
                    uncheckedThumbColor = Neko.SteelGray, uncheckedTrackColor = Neko.Deep,
                ),
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Mostrar áudios de vídeos (MP4)", color = Neko.IceWhite)
                Text("Inclui na biblioteca a faixa de áudio de arquivos de vídeo MP4", color = Neko.SteelGray, fontSize = 12.sp)
            }
            Switch(
                checked = showMp4, onCheckedChange = { vm.setShowMp4(it) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Neko.Navy, checkedTrackColor = Neko.Cyan,
                    uncheckedThumbColor = Neko.SteelGray, uncheckedTrackColor = Neko.Deep,
                ),
            )
        }
    }
}

@Composable
internal fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(title, color = Neko.Cyan, fontFamily = FontFamily.Monospace, fontSize = 12.sp, letterSpacing = 2.sp)
        Spacer(Modifier.height(8.dp))
        content()
    }
}
