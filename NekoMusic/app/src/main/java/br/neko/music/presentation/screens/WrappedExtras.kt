package br.neko.music.presentation.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.neko.music.R
import br.neko.music.data.database.NekoDatabase
import br.neko.music.presentation.theme.Neko
import br.neko.music.presentation.theme.ThemeManager
import br.neko.music.wrapped.WrappedPrefs
import kotlinx.coroutines.launch

/**
 * Aviso especial de dezembro no topo da tela principal. Só aparece em dezembro, se houver reproduções registradas
 * no ano e se o usuário ainda não abriu nem dispensou o aviso daquele ano. (Em modo desenvolvedor, usa a data simulada.)
 */
@Composable
fun WrappedBanner(onOpen: (Int) -> Unit, modifier: Modifier = Modifier) {
    val today = ThemeManager.today()
    if (today.monthValue != 12) return
    val year = today.year
    val ctx = LocalContext.current
    val dao = remember { NekoDatabase.get(ctx).dao() }
    val count by remember(year) { dao.playCount(year) }.collectAsStateWithLifecycle(0)
    var seen by remember(year) { mutableStateOf(WrappedPrefs.seen(ctx, year)) }
    if (seen || count == 0) return

    // entrada animada: desliza de cima, cresce e a Neko balança
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) }
    val bob = remember { Animatable(0f) }
    LaunchedEffect(Unit) { while (true) { bob.animateTo(1f, tween(800)); bob.animateTo(0f, tween(800)) } }

    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 6.dp)
            .graphicsLayer { alpha = enter.value; translationY = -60f * (1f - enter.value); val sc = 0.9f + 0.1f * enter.value; scaleX = sc; scaleY = sc }
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(Neko.Electric, Neko.Deep)))
            .border(1.5.dp, Brush.horizontalGradient(listOf(Neko.Cyan, Color.White, Neko.Cyan)), shape)
            .clickable { WrappedPrefs.markSeen(ctx, year); seen = true; onOpen(year) }
            .padding(start = 8.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(R.drawable.neko_wrapped), null, Modifier.size(56.dp).graphicsLayer { translationY = -6f * bob.value; rotationZ = -4f + 8f * bob.value })
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text("Sua retrospectiva chegou!", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
            Text("Descubra o que você escutou durante o ano", color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, lineHeight = 15.sp)
        }
        Text("✕", color = Color.White.copy(alpha = 0.8f), fontSize = 18.sp,
            modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).wrapContentSize(Alignment.Center).clickable { WrappedPrefs.markSeen(ctx, year); seen = true })
    }
}

/** Seção RETROSPECTIVA das configurações: acesso aos anos disponíveis e limpeza do histórico. */
@Composable
fun WrappedSettingsContent(onOpen: (Int) -> Unit) {
    val ctx = LocalContext.current
    val dao = remember { NekoDatabase.get(ctx).dao() }
    val years by remember { dao.playYears() }.collectAsStateWithLifecycle(emptyList())
    val total by remember { dao.totalPlayCount() }.collectAsStateWithLifecycle(0)
    val today = ThemeManager.today()
    val decemberNow = today.monthValue == 12
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }

    Text("O histórico fica só neste aparelho (sem conta, sem internet). $total reproduções registradas.", color = Neko.SteelGray, fontSize = 12.sp)
    Spacer(Modifier.height(8.dp))
    val shown = (years + if (decemberNow) listOf(today.year) else emptyList()).distinct().sortedDescending()
    if (shown.isEmpty()) Text("Nenhuma retrospectiva ainda. Ela fica disponível em dezembro, com o que você ouvir daqui para frente.", color = Neko.IceWhite, fontSize = 13.sp)
    shown.forEach { y ->
        val open = y < today.year || decemberNow
        SmallButton(if (open) "Ver retrospectiva $y" else "Retrospectiva $y — disponível em dezembro") { if (open) onOpen(y) }
        Spacer(Modifier.height(6.dp))
    }
    Spacer(Modifier.height(6.dp))
    SmallButton("Limpar histórico de reprodução") { confirm = true }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        containerColor = Neko.Deep,
        title = { Text("Limpar histórico?", color = Neko.IceWhite) },
        text = { Text("Todas as reproduções registradas e as retrospectivas serão apagadas deste aparelho. Isso não pode ser desfeito.", color = Neko.SteelGray) },
        confirmButton = { TextButton({ scope.launch { dao.clearHistory() }; confirm = false }) { Text("Apagar", color = Neko.Cyan) } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancelar", color = Neko.IceWhite) } },
    )
}
