package br.neko.music.presentation.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.neko.music.R
import br.neko.music.vault.VaultStore
import br.neko.music.vault.VerifyResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin

private enum class VaultPhase { CREATE, LOCKED, UNLOCKING, INSIDE }

private val VaultPurple = Color(0xFF8B5CF6)
private val VaultBlue = Color(0xFF3B6CFF)
private val MetalLight = Color(0xFFB9C2D6)
private val MetalMid = Color(0xFF5B6478)
private val MetalDark = Color(0xFF22283A)

/**
 * Segredos da Neko — primeira versão: interface do cofre, criação/validação de senha e animações.
 * NÃO guarda fotos, arquivos nem mensagens ainda; a tela deixa isso claro. A estrutura (fases, porta, teclado,
 * senha no Keystore) já está pronta para receber conteúdo no futuro.
 */
@Composable
fun VaultScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var phase by remember { mutableStateOf(if (VaultStore.hasPin(ctx)) VaultPhase.LOCKED else VaultPhase.CREATE) }
    val open = remember { Animatable(0f) }          // 0 = trancado/fechado, 1 = aberto
    val dial = remember { Animatable(0f) }          // ângulo do disco (graus)
    val shake = remember { Animatable(0f) }
    var pin1 by remember { mutableStateOf("") }
    var pin2 by remember { mutableStateOf("") }
    var focus by remember { mutableIntStateOf(0) }
    var msg by remember { mutableStateOf("") }
    var unverifiable by remember { mutableStateOf(false) }
    var lockLeft by remember { mutableLongStateOf(0L) }
    var checking by remember { mutableStateOf(false) }   // a senha é calculada em segundo plano; ignora toques repetidos no OK

    BackHandler { onBack() }

    // contagem regressiva do bloqueio temporário (após várias tentativas erradas)
    LaunchedEffect(phase) {
        if (phase != VaultPhase.LOCKED) return@LaunchedEffect
        while (true) { lockLeft = VaultStore.lockRemainingMs(ctx); delay(500) }
    }

    suspend fun doShake() { for (i in 0 until 4) { shake.animateTo(if (i % 2 == 0) 14f else -14f, tween(50)) }; shake.animateTo(0f, tween(50)) }

    suspend fun unlockAnimation() {
        phase = VaultPhase.UNLOCKING
        dial.animateTo(dial.value + 540f, tween(900, easing = FastOutSlowInEasing))
        open.animateTo(1f, tween(1000, easing = FastOutSlowInEasing))
    }

    fun digit(d: Char) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch { dial.animateTo(dial.value + 36f, tween(120)) }
        msg = ""
        if (phase == VaultPhase.CREATE && focus == 1) { if (pin2.length < VaultStore.MAX_LEN) pin2 += d }
        else if (pin1.length < VaultStore.MAX_LEN) pin1 += d
    }
    fun backspace() {
        if (phase == VaultPhase.CREATE && focus == 1) pin2 = pin2.dropLast(1) else pin1 = pin1.dropLast(1)
    }
    fun ok() {
        if (checking) return
        if (phase == VaultPhase.CREATE) {
            if (focus == 0) {
                if (pin1.length < VaultStore.MIN_LEN) { msg = "Use de ${VaultStore.MIN_LEN} a ${VaultStore.MAX_LEN} números."; scope.launch { doShake() } } else { focus = 1; msg = "" }
            } else if (pin2 != pin1) {
                msg = "As senhas não coincidem. Digite a confirmação de novo."; pin2 = ""; scope.launch { doShake() }
            } else {
                val pin = pin1
                checking = true
                scope.launch {
                    val saved = runCatching { withContext(Dispatchers.Default) { VaultStore.setPin(ctx, pin) } }
                    checking = false
                    saved.onFailure { msg = "Não foi possível salvar a senha neste aparelho."; return@launch }
                    msg = "Cofre configurado! Sua senha foi salva com segurança."
                    pin1 = ""; pin2 = ""
                    unlockAnimation(); delay(900); phase = VaultPhase.INSIDE
                }
            }
        } else if (phase == VaultPhase.LOCKED) {
            if (lockLeft > 0) return
            if (pin1.length < VaultStore.MIN_LEN) { msg = "Digite sua senha."; return }
            val pin = pin1
            checking = true
            scope.launch {
                val result = withContext(Dispatchers.Default) { VaultStore.verify(ctx, pin) }
                checking = false
                when (result) {
                    VerifyResult.OK -> { pin1 = ""; msg = "Cofre aberto."; unlockAnimation(); delay(600); phase = VaultPhase.INSIDE }
                    VerifyResult.WRONG -> { pin1 = ""; lockLeft = VaultStore.lockRemainingMs(ctx); msg = "Senha incorreta. Tente novamente."; doShake() }
                    VerifyResult.UNVERIFIABLE -> { pin1 = ""; unverifiable = true }
                }
            }
        }
    }

    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF05060F), Color(0xFF0B0A1E), Color(0xFF150B30)))),
    ) {
        // brilho de fundo pulsando devagar
        val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(0.25f, 0.5f, infiniteRepeatable(tween(2600), RepeatMode.Reverse), label = "p")
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Brush.radialGradient(listOf(VaultPurple.copy(alpha = pulse * 0.5f), Color.Transparent), center = Offset(size.width / 2, size.height * 0.28f), radius = size.width * 0.9f),
                radius = size.width * 0.9f, center = Offset(size.width / 2, size.height * 0.28f))
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("‹", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).wrapContentSize(Alignment.Center).clickable { onBack() })
                Text("SEGREDOS DA NEKO", color = VaultPurple, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
            }

            Box(Modifier.padding(top = 4.dp).graphicsLayer { translationX = shake.value * density }) {
                VaultDoor(open = open.value, dial = dial.value, lit = phase == VaultPhase.UNLOCKING || phase == VaultPhase.INSIDE, size = if (phase == VaultPhase.INSIDE) 220 else 190)
            }

            when (phase) {
                VaultPhase.CREATE -> {
                    Text("Bem-vindo aos Segredos da Neko.", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
                    Text("Este é um espaço especial. Para continuar, configure uma senha de acesso.", color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 28.dp, vertical = 6.dp))
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        PinField("Senha", pin1.length, focus == 0) { focus = 0 }
                        PinField("Confirmar", pin2.length, focus == 1) { focus = 1 }
                    }
                    Message(msg)
                    Keypad(onDigit = ::digit, onBack = ::backspace, onOk = ::ok)
                }
                VaultPhase.LOCKED -> {
                    Text("Cofre trancado", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                    Text("Digite sua senha para entrar.", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
                    PinField(null, pin1.length, true) {}
                    if (unverifiable) {
                        Text("Não foi possível verificar a senha neste aparelho (a chave de segurança foi perdida, por exemplo após restaurar um backup). Como o cofre ainda não guarda conteúdo, você pode redefini-lo.",
                            color = Color(0xFFFFB86B), fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 28.dp, vertical = 10.dp))
                        VaultButton("Redefinir cofre") { VaultStore.reset(ctx); unverifiable = false; msg = ""; phase = VaultPhase.CREATE }
                    } else {
                        Message(if (lockLeft > 0) "Muitas tentativas. Aguarde ${(lockLeft + 999) / 1000} s." else msg)
                        Keypad(onDigit = ::digit, onBack = ::backspace, onOk = ::ok)
                    }
                }
                VaultPhase.UNLOCKING -> Message(msg.ifEmpty { "Abrindo…" }, big = true)
                VaultPhase.INSIDE -> {
                    Text("Você está dentro dos Segredos da Neko.", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 19.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
                    Column(
                        Modifier.padding(horizontal = 22.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.06f))
                            .border(1.dp, VaultPurple.copy(alpha = 0.5f), RoundedCornerShape(16.dp)).padding(16.dp),
                    ) {
                        Text("Primeira versão", color = VaultPurple, fontFamily = FontFamily.Monospace, fontSize = 12.sp, letterSpacing = 2.sp)
                        Text("O cofre, a senha e as animações já funcionam. Ainda não é possível guardar fotos, arquivos ou mensagens aqui — nada é protegido por ele por enquanto. Novos recursos virão nas próximas versões.",
                            color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                    Spacer(Modifier.height(16.dp))
                    VaultButton("Trancar cofre") {
                        scope.launch {
                            open.animateTo(0f, tween(800, easing = FastOutSlowInEasing))
                            dial.animateTo(dial.value - 360f, tween(500))
                            pin1 = ""; msg = ""; phase = VaultPhase.LOCKED
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
        }
        // Neko discreta no canto
        Image(painterResource(R.drawable.neko_sleep_1), null, Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(8.dp).size(64.dp).graphicsLayer { alpha = 0.28f })
    }
}

// ---------------------------------------------------------------- peças
@Composable private fun Message(text: String, big: Boolean = false) {
    Text(text, color = if (text.contains("incorreta") || text.contains("não coincid") || text.contains("Muitas") || text.contains("Use de")) Color(0xFFFF8A8A) else Color(0xFF9FE8FF),
        fontSize = if (big) 16.sp else 13.sp, fontWeight = if (big) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.Center,
        modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp).heightIn(min = 24.dp))
}

@Composable private fun PinField(label: String?, len: Int, active: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(onClick = onClick)) {
        if (label != null) Text(label, color = if (active) VaultPurple else Color.White.copy(alpha = 0.6f), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        Row(
            Modifier.padding(top = 3.dp).clip(shape).background(Color.Black.copy(alpha = 0.4f)).border(if (active) 2.dp else 1.dp, if (active) VaultPurple else Color.White.copy(alpha = 0.25f), shape).padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (i in 0 until 6) Box(Modifier.size(11.dp).clip(CircleShape).background(if (i < len) Color(0xFF9FE8FF) else Color.White.copy(alpha = 0.15f)))
        }
    }
}

@Composable private fun VaultButton(text: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Text(text, color = Color.White, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        modifier = Modifier.padding(horizontal = 22.dp).widthIn(min = 200.dp).heightIn(min = 52.dp).clip(shape)
            .background(Brush.horizontalGradient(listOf(VaultBlue, VaultPurple))).clickable(onClick = onClick).wrapContentHeight(Alignment.CenterVertically).padding(horizontal = 20.dp))
}

@Composable private fun Keypad(onDigit: (Char) -> Unit, onBack: () -> Unit, onOk: () -> Unit) {
    val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "OK"))
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                row.forEach { k ->
                    KeyButton(k, accent = k == "OK") { when (k) { "⌫" -> onBack(); "OK" -> onOk(); else -> onDigit(k[0]) } }
                }
            }
        }
    }
}

/** Tecla metálica com relevo; encolhe um pouco ao ser pressionada. */
@Composable private fun KeyButton(label: String, accent: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.9f else 1f, tween(90), label = "key")
    Box(
        Modifier.size(64.dp).graphicsLayer { scaleX = sc; scaleY = sc }.clip(CircleShape)
            .background(if (accent) Brush.verticalGradient(listOf(VaultPurple, VaultBlue)) else Brush.verticalGradient(listOf(Color(0xFF59627A), Color(0xFF2A3045))))
            .border(1.5.dp, Brush.verticalGradient(listOf(MetalLight, MetalDark)), CircleShape)
            .clickable(interactionSource = src, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Color.White, fontSize = if (label.length > 1 || label == "⌫") 18.sp else 24.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace) }
}

/** Cofre desenhado em Canvas: moldura metálica, porta redonda com disco giratório e trincos; a porta abre em 3D. */
@Composable
private fun VaultDoor(open: Float, dial: Float, lit: Boolean, size: Int) {
    val density = LocalDensity.current.density
    Box(Modifier.size(size.dp)) {
        // interior (aparece quando a porta abre)
        Canvas(Modifier.fillMaxSize()) {
            frame()
            val c = center; val r = this.size.minDimension * 0.34f
            drawCircle(Color(0xFF05060F), r * 1.02f, c)
            drawCircle(Brush.radialGradient(listOf(VaultPurple.copy(alpha = 0.15f + 0.85f * open), VaultBlue.copy(alpha = 0.1f + 0.4f * open), Color.Transparent), center = c, radius = r), r, c)
        }
        // porta
        Canvas(
            Modifier.fillMaxSize().graphicsLayer {
                rotationY = -105f * open
                transformOrigin = TransformOrigin(0.12f, 0.5f)
                cameraDistance = 14f * density
                alpha = if (open > 0.97f) 0f else 1f
            }
        ) { door(dial, open, lit) }
    }
}

private fun DrawScope.frame() {
    val s = size.minDimension
    drawRoundRect(Brush.linearGradient(listOf(MetalLight, MetalMid, MetalDark), Offset(0f, 0f), Offset(s, s)), cornerRadius = CornerRadius(s * 0.12f))
    drawRoundRect(Color(0xFF0C0F1C), Offset(s * 0.05f, s * 0.05f), Size(s * 0.9f, s * 0.9f), CornerRadius(s * 0.09f))
    drawRoundRect(Brush.linearGradient(listOf(MetalMid, MetalDark)), Offset(s * 0.05f, s * 0.05f), Size(s * 0.9f, s * 0.9f), CornerRadius(s * 0.09f), style = Stroke(s * 0.012f))
    for (ix in listOf(0.08f, 0.92f)) for (iy in listOf(0.08f, 0.92f)) {          // rebites
        drawCircle(MetalLight, s * 0.014f, Offset(s * ix, s * iy)); drawCircle(MetalDark, s * 0.007f, Offset(s * ix, s * iy))
    }
}

private fun DrawScope.door(dial: Float, open: Float, lit: Boolean) {
    val s = size.minDimension
    val c = center
    val r = s * 0.34f
    frame()
    // trincos laterais: recuam ao abrir
    val bolt = s * 0.05f * (1f - 0.8f * open)
    for (a in listOf(0f, 90f, 180f, 270f)) rotate(a, c) {
        drawRoundRect(Brush.verticalGradient(listOf(MetalLight, MetalMid)), Offset(c.x - s * 0.04f, c.y - r - s * 0.01f - bolt - s * 0.04f), Size(s * 0.08f, s * 0.07f + bolt), CornerRadius(s * 0.015f))
    }
    // painel da porta
    drawCircle(Brush.radialGradient(listOf(Color(0xFF8D97AD), Color(0xFF444C62), Color(0xFF1B2030)), center = Offset(c.x - r * 0.3f, c.y - r * 0.3f), radius = r * 1.6f), r, c)
    drawCircle(Brush.sweepGradient(listOf(MetalLight, MetalDark, MetalLight, MetalDark, MetalLight), c), r, c, style = Stroke(s * 0.018f))
    drawCircle(VaultPurple.copy(alpha = 0.55f), r * 0.86f, c, style = Stroke(s * 0.006f))
    // marcas do disco (giram com a senha)
    rotate(dial, c) {
        for (i in 0 until 24) {
            val a = Math.toRadians(i * 15.0)
            val len = if (i % 6 == 0) 0.1f else 0.05f
            drawLine(if (i % 6 == 0) Color(0xFF9FE8FF) else MetalLight.copy(alpha = 0.7f),
                Offset(c.x + (sin(a) * r * 0.82f).toFloat(), c.y - (cos(a) * r * 0.82f).toFloat()),
                Offset(c.x + (sin(a) * r * (0.82f - len)).toFloat(), c.y - (cos(a) * r * (0.82f - len)).toFloat()), s * 0.007f)
        }
    }
    // volante com 3 raios
    rotate(dial * 0.5f, c) {
        for (a in listOf(0f, 120f, 240f)) rotate(a, c) {
            drawRoundRect(Brush.horizontalGradient(listOf(MetalLight, MetalMid)), Offset(c.x - s * 0.014f, c.y - r * 0.5f), Size(s * 0.028f, r * 0.5f), CornerRadius(s * 0.01f))
            drawCircle(MetalLight, s * 0.024f, Offset(c.x, c.y - r * 0.5f))
        }
    }
    drawCircle(Brush.radialGradient(listOf(MetalLight, MetalDark), center = Offset(c.x - 4f, c.y - 4f), radius = s * 0.07f), s * 0.06f, c)
    // luz de estado: vermelha (trancado) -> ciano (destrancado)
    val led = if (lit) Color(0xFF5CF2FF) else Color(0xFFFF5C6C)
    drawCircle(led.copy(alpha = 0.3f), s * 0.045f, Offset(c.x, c.y + r * 0.62f))
    drawCircle(led, s * 0.02f, Offset(c.x, c.y + r * 0.62f))
}
