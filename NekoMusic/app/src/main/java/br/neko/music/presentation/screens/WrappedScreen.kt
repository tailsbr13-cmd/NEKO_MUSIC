package br.neko.music.presentation.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.neko.music.R
import br.neko.music.data.database.NekoDatabase
import br.neko.music.presentation.components.CoverArt
import br.neko.music.presentation.components.blockTouchesBehind
import br.neko.music.presentation.theme.Neko
import br.neko.music.wrapped.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

private enum class Page { TOTALS, TOP_SONGS, TOP_ARTIST, TOP_ARTISTS, ALBUMS, DISCOVER, MONTH, FINAL, EMPTY }

private fun wSeg(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)
private fun wSmooth(x: Float) = x * x * (3f - 2f * x)
private fun wRnd(i: Int, k: Int): Float { val x = sin(i * 12.9898f + k * 78.233f) * 43758.547f; return x - kotlin.math.floor(x) }

/** Experiência "O que você escutou durante o ano?": abertura cinematográfica + sequência de telas estilo histórias. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WrappedScreen(year: Int, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var intro by rememberSaveable { mutableStateOf(true) }
    val stats by produceState<WrappedStats?>(null, year) {
        value = withContext(Dispatchers.IO) { WrappedCalculator.compute(year, NekoDatabase.get(ctx).dao().allPlays()) }
    }
    LaunchedEffect(year) { WrappedPrefs.markSeen(ctx, year) }

    Box(Modifier.fillMaxSize().blockTouchesBehind().background(Neko.Background)) {
        val s = stats
        when {
            s == null -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Neko.Cyan)
            intro -> { BackHandler { onClose() }; WrappedIntro(onDone = { intro = false }) }
            else -> WrappedPages(s, onClose)
        }
    }
}

// ============================================================================ abertura
@Composable
private fun WrappedIntro(onDone: () -> Unit) {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(4600, easing = LinearEasing)); onDone() }
    val cfg = LocalConfiguration.current
    val d = LocalDensity.current.density
    val wPx = cfg.screenWidthDp * d
    val hPx = cfg.screenHeightDp * d

    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onDone() } }) {   // toque pula a abertura
        // transição: círculo de luz que revela a tela
        Canvas(Modifier.fillMaxSize()) {
            val t = wSmooth(wSeg(p.value, 0f, 0.2f))
            drawRect(Color.Black)
            val path = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, size.maxDimension * 0.85f * t)) }
            clipPath(path) { drawRect(Neko.Background) }
            // partículas luminosas
            val a = wSeg(p.value, 0.1f, 0.3f) * (1f - wSeg(p.value, 0.88f, 1f))
            for (i in 0 until 26) {
                val tw = 0.4f + 0.6f * kotlin.math.abs(sin(p.value * 30f * (0.5f + wRnd(i, 3)) + i))
                val c = Offset(wRnd(i, 0) * size.width, size.height - ((p.value * (0.4f + wRnd(i, 1)) * 1.2f + wRnd(i, 2)) % 1f) * size.height)
                drawCircle(Neko.Cyan.copy(alpha = 0.18f * a * tw), 9.dp.toPx(), c)
                drawCircle(Color.White.copy(alpha = 0.8f * a * tw), 1.6.dp.toPx() * (0.6f + wRnd(i, 4)), c)
            }
        }
        // notas musicais subindo
        for (i in 0 until 12) {
            Text(
                if (i % 2 == 0) "♪" else "♫", color = if (i % 3 == 0) Neko.Cyan else if (i % 3 == 1) Color.White else Neko.Electric.copy(alpha = 1f),
                fontSize = (22 + 18 * wRnd(i, 5)).sp,
                modifier = Modifier.graphicsLayer {
                    val start = 0.18f + i * 0.035f
                    val u = wSeg(p.value, start, start + 0.45f)
                    translationX = wRnd(i, 0) * wPx * 0.85f + sin(u * 6f + i) * 18f * d
                    translationY = hPx * (0.85f - 0.7f * u)
                    alpha = sin(PI.toFloat() * u).coerceIn(0f, 1f) * (1f - wSeg(p.value, 0.88f, 1f))
                },
            )
        }
        // Neko
        Image(
            painterResource(R.drawable.neko_wrapped), null,
            Modifier.align(Alignment.Center).size(240.dp).graphicsLayer {
                val inT = wSmooth(wSeg(p.value, 0.12f, 0.4f))
                val s = 0.6f + 0.4f * inT + 0.02f * sin(p.value * 40f)
                scaleX = s; scaleY = s
                translationY = -70f * d * wSeg(p.value, 0.4f, 0.6f) - 40f * d
                alpha = wSeg(p.value, 0.12f, 0.28f) * (1f - wSeg(p.value, 0.88f, 1f))
                rotationZ = 4f * sin(p.value * 18f)
            },
        )
        // frase
        Text(
            "O que você escutou\ndurante o ano?", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 32.sp,
            textAlign = TextAlign.Center, lineHeight = 38.sp,
            modifier = Modifier.align(Alignment.Center).padding(top = 300.dp).padding(horizontal = 24.dp).graphicsLayer {
                val a = wSeg(p.value, 0.45f, 0.58f) * (1f - wSeg(p.value, 0.86f, 1f))
                alpha = a; translationY = (1f - wSmooth(wSeg(p.value, 0.45f, 0.62f))) * 40f * d
            },
        )
        Text("toque para pular", color = Color.White.copy(alpha = 0.45f), fontSize = 11.sp, fontFamily = FontFamily.Monospace,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 18.dp))
    }
}

// ============================================================================ sequência de telas
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WrappedPages(s: WrappedStats, onClose: () -> Unit) {
    val pages = remember(s) {
        if (s.isEmpty) listOf(Page.EMPTY)
        else listOf(Page.TOTALS, Page.TOP_SONGS, Page.TOP_ARTIST, Page.TOP_ARTISTS, Page.ALBUMS, Page.DISCOVER, Page.MONTH, Page.FINAL)
    }
    val pager = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    fun go(i: Int) { if (i in pages.indices) scope.launch { pager.animateScrollToPage(i) } }
    BackHandler { if (pager.currentPage > 0) go(pager.currentPage - 1) else onClose() }

    Box(Modifier.fillMaxSize()) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { idx ->
            val page = pages[idx]
            val active = pager.currentPage == idx
            val accent = lerp(Neko.Cyan, Neko.Electric, idx / 8f)
            Box(
                Modifier.fillMaxSize()
                    .drawBehind {
                        drawRect(Brush.verticalGradient(listOf(Neko.Deep, Neko.Navy)))
                        drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.38f), Color.Transparent), center = Offset(size.width * (if (idx % 2 == 0) 0.85f else 0.15f), size.height * 0.2f), radius = size.width), radius = size.width, center = Offset(size.width * (if (idx % 2 == 0) 0.85f else 0.15f), size.height * 0.2f))
                    }
                    .pointerInput(pages.size) {            // toque: esquerda volta, resto avança (arrastar continua passando de página)
                        detectTapGestures { o ->
                            if (o.x < size.width * 0.3f) go(pager.currentPage - 1) else if (pager.currentPage == pages.lastIndex) Unit else go(pager.currentPage + 1)
                        }
                    }
            ) {
                Column(
                    Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 64.dp).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when (page) {
                        Page.TOTALS -> TotalsPage(s, active)
                        Page.TOP_SONGS -> TopSongsPage(s, active)
                        Page.TOP_ARTIST -> TopArtistPage(s, active)
                        Page.TOP_ARTISTS -> TopArtistsPage(s, active)
                        Page.ALBUMS -> AlbumsPage(s, active)
                        Page.DISCOVER -> DiscoverPage(s, active)
                        Page.MONTH -> MonthPage(s, active)
                        Page.FINAL -> FinalPage(s, active, onClose)
                        Page.EMPTY -> EmptyPage(s, onClose)
                    }
                }
            }
        }

        // barra de progresso (estilo histórias) + voltar + fechar
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                pages.indices.forEach { i ->
                    val fill by animateFloatAsState(if (i <= pager.currentPage) 1f else 0f, tween(300), label = "seg")
                    Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.22f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(fill).background(Neko.Cyan))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("‹", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).wrapContentSize(Alignment.Center)
                        .clickable { if (pager.currentPage > 0) go(pager.currentPage - 1) else onClose() })
                Text("RETROSPECTIVA ${s.year}", color = Color.White.copy(alpha = 0.7f), fontFamily = FontFamily.Monospace, fontSize = 12.sp, letterSpacing = 2.sp, modifier = Modifier.weight(1f))
                Text("✕", color = Color.White, fontSize = 20.sp,
                    modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).wrapContentSize(Alignment.Center).clickable { onClose() })
            }
        }
    }
}

// ---------------------------------------------------------------- utilidades de animação
@Composable
private fun Modifier.appear(active: Boolean, delayMs: Int = 0): Modifier {
    val t by animateFloatAsState(if (active) 1f else 0f, tween(if (active) 650 else 120, delayMillis = if (active) delayMs else 0, easing = FastOutSlowInEasing), label = "appear")
    return this.graphicsLayer { alpha = t; translationY = (1f - t) * 48f; val sc = 0.92f + 0.08f * t; scaleX = sc; scaleY = sc }
}

@Composable
private fun CountUp(target: Long, active: Boolean, format: (Long) -> String, size: Int = 56, color: Color = Color.White) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(active) { if (active) { a.snapTo(0f); a.animateTo(1f, tween(1500, easing = FastOutSlowInEasing)) } else a.snapTo(0f) }
    Text(format((target * a.value).toLong()), color = color, fontSize = size.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center)
}

@Composable private fun Title(text: String, active: Boolean) =
    Text(text, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 28.sp, lineHeight = 33.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 12.dp).appear(active))

@Composable private fun Mascot(res: Int, active: Boolean, size: Int = 120, delay: Int = 600) {
    val bob = remember { Animatable(0f) }
    LaunchedEffect(active) { if (active) while (true) { bob.animateTo(1f, tween(900, easing = FastOutSlowInEasing)); bob.animateTo(0f, tween(900, easing = FastOutSlowInEasing)) } }
    Image(painterResource(res), null, Modifier.size(size.dp).appear(active, delay).graphicsLayer { translationY = -8f * bob.value })
}

private fun fmtInt(n: Long) = "%,d".format(n).replace(',', '.')

// ---------------------------------------------------------------- páginas
@Composable private fun TotalsPage(s: WrappedStats, a: Boolean) {
    Title("Em ${s.year} você ouviu", a)
    CountUp(s.totalPlays.toLong(), a, { fmtInt(it) }, 72, Neko.Cyan)
    Text("reproduções", color = Color.White, fontSize = 20.sp, modifier = Modifier.appear(a, 200))
    Spacer(Modifier.height(18.dp))
    Text("dedicando", color = Color.White.copy(alpha = 0.75f), fontSize = 15.sp, modifier = Modifier.appear(a, 400))
    CountUp(s.totalListenedMs, a, { WrappedFormat.duration(it) }, 38)
    Spacer(Modifier.height(18.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.appear(a, 700)) {
        StatBox(s.distinctSongs, "músicas diferentes", Modifier.weight(1f))
        StatBox(s.distinctArtists, "artistas diferentes", Modifier.weight(1f))
    }
    Spacer(Modifier.height(14.dp))
    Mascot(R.drawable.neko_dance_2, a, 110, 900)
}

@Composable private fun StatBox(n: Int, label: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.1f)).border(1.dp, Neko.Cyan.copy(alpha = 0.4f), RoundedCornerShape(16.dp)).padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$n", color = Neko.Cyan, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
        Text(label, color = Color.White, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

@Composable private fun RankRow(pos: Int, song: RankedSong, a: Boolean, delay: Int, trailing: String, sub: String = song.artist, big: Boolean = false) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).appear(a, delay).clip(shape)
            .background(if (big) Brush.horizontalGradient(listOf(Neko.Cyan.copy(alpha = 0.35f), Neko.Electric.copy(alpha = 0.35f))) else Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.09f), Color.White.copy(alpha = 0.09f))))
            .border(if (big) 2.dp else 1.dp, if (big) Neko.Cyan else Color.White.copy(alpha = 0.15f), shape).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$pos", color = if (pos == 1) Neko.Cyan else Color.White.copy(alpha = 0.8f), fontSize = if (big) 34.sp else 24.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace, modifier = Modifier.width(36.dp))
        CoverArt(song.toSong(), Modifier.size(if (big) 72.dp else 54.dp), px = 192)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (big) 17.sp else 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(trailing, color = Neko.Cyan, fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable private fun TopSongsPage(s: WrappedStats, a: Boolean) {
    Title("Suas 5 músicas\nmais tocadas", a)
    s.topSongs.forEachIndexed { i, song -> RankRow(i + 1, song, a, 150 + i * 140, "${song.plays}×", big = i == 0) }
    Spacer(Modifier.height(8.dp))
    Text("A campeã foi tocada ${WrappedFormat.plays(s.topSongs.first().plays)}.", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.appear(a, 950))
}

@Composable private fun TopArtistPage(s: WrappedStats, a: Boolean) {
    val art = s.topArtists.first()
    Text("Seu artista favorito do ano", color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp, modifier = Modifier.padding(top = 10.dp).appear(a))
    Spacer(Modifier.height(14.dp))
    Box(Modifier.appear(a, 250)) {
        CoverArt(art.cover.toSong(), Modifier.size(210.dp), px = 512)
    }
    Spacer(Modifier.height(16.dp))
    Text(art.name, color = Neko.Cyan, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, lineHeight = 36.sp, modifier = Modifier.appear(a, 500))
    Spacer(Modifier.height(8.dp))
    CountUp(art.plays.toLong(), a, { "${fmtInt(it)} reproduções" }, 22)
    Text("${WrappedFormat.duration(art.listenedMs)} ouvindo suas músicas", color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp, modifier = Modifier.appear(a, 800))
    Spacer(Modifier.height(10.dp))
    Mascot(R.drawable.neko_dance_4, a, 100, 1000)
}

@Composable private fun TopArtistsPage(s: WrappedStats, a: Boolean) {
    Title("Seus 5 artistas\nmais ouvidos", a)
    s.topArtists.forEachIndexed { i, art ->
        RankRow(i + 1, art.cover.copy(title = art.name), a, 150 + i * 140, "${art.plays}×", sub = WrappedFormat.duration(art.listenedMs) + " ouvindo", big = i == 0)
    }
}

@Composable private fun AlbumsPage(s: WrappedStats, a: Boolean) {
    Title("Seus álbuns\nmais escutados", a)
    s.topAlbums.forEachIndexed { i, al ->
        RankRow(i + 1, al.cover.copy(title = al.name), a, 150 + i * 140, "${al.plays}×", sub = al.artist, big = i == 0)
    }
}

@Composable private fun DiscoverPage(s: WrappedStats, a: Boolean) {
    Title("Suas descobertas\nde ${s.year}", a)
    if (s.newSongs.isEmpty() && s.newArtists.isEmpty()) {
        Text("Ainda não há novidades registradas neste ano.", color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center, modifier = Modifier.appear(a, 200))
    } else {
        if (s.newArtists.isNotEmpty()) {
            Text("ARTISTAS NOVOS", color = Neko.Cyan, fontFamily = FontFamily.Monospace, fontSize = 12.sp, letterSpacing = 2.sp, modifier = Modifier.appear(a, 150))
            s.newArtists.take(3).forEachIndexed { i, art -> RankRow(i + 1, art.cover.copy(title = art.name), a, 250 + i * 120, "${art.plays}×", sub = WrappedFormat.plays(art.plays)) }
        }
        if (s.newSongs.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text("MÚSICAS NOVAS", color = Neko.Cyan, fontFamily = FontFamily.Monospace, fontSize = 12.sp, letterSpacing = 2.sp, modifier = Modifier.appear(a, 600))
            s.newSongs.take(3).forEachIndexed { i, song -> RankRow(i + 1, song, a, 700 + i * 120, "${song.plays}×") }
        }
    }
    if (s.discoveriesRelativeToStart)
        Text("O NEKO MUSIC começou a registrar seu histórico recentemente; por isso, só aparecem como novidade faixas e artistas que surgiram depois dos primeiros 14 dias de registro.",
            color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp).appear(a, 1100))
}

@Composable private fun MonthPage(s: WrappedStats, a: Boolean) {
    val m = s.topMonth ?: return
    Text("Seu mês mais musical", color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp, modifier = Modifier.padding(top = 16.dp).appear(a))
    Spacer(Modifier.height(10.dp))
    Text(WrappedFormat.monthName(m.month).uppercase(), color = Neko.Cyan, fontSize = 44.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp, modifier = Modifier.appear(a, 250))
    Spacer(Modifier.height(14.dp))
    CountUp(m.listenedMs, a, { WrappedFormat.duration(it) }, 40)
    Text("ouvindo música", color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp, modifier = Modifier.appear(a, 500))
    Spacer(Modifier.height(10.dp))
    CountUp(m.plays.toLong(), a, { "${fmtInt(it)} reproduções" }, 24, Neko.Cyan)
    Spacer(Modifier.height(18.dp))
    Mascot(R.drawable.neko_dance_5, a, 150, 800)
}

@Composable private fun FinalPage(s: WrappedStats, a: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier.fillMaxWidth().appear(a).clip(shape).background(Brush.verticalGradient(listOf(Neko.Electric.copy(alpha = 0.55f), Neko.Deep.copy(alpha = 0.9f))))
            .border(2.dp, Neko.Cyan, shape).padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.neko_logo), null, Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)))
            Spacer(Modifier.width(8.dp))
            Text("NEKO MUSIC", color = Color.White, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        }
        Text("Sua retrospectiva musical", color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
        Text("${s.year}", color = Neko.Cyan, fontSize = 54.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
        Mascot(R.drawable.neko_dance_3, a, 130, 300)
        FinalLine("Música mais tocada", s.topSongs.firstOrNull()?.title ?: "—")
        FinalLine("Artista favorito", s.topArtists.firstOrNull()?.name ?: "—")
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Column(Modifier.weight(1f)) { Text("Tempo ouvindo", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp); Text(WrappedFormat.duration(s.totalListenedMs), color = Neko.Cyan, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp) }
            Column(Modifier.weight(1f)) { Text("Reproduções", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp); Text(fmtInt(s.totalPlays.toLong()), color = Neko.Cyan, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp) }
        }
        Text("Esse foi o seu ano em música. Obrigado por compartilhar tantos momentos com o NEKO MUSIC!", color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 14.dp))
    }
    Spacer(Modifier.height(14.dp))
    val btn = RoundedCornerShape(12.dp)
    Text(if (busy) "Gerando imagem…" else "Compartilhar como imagem", color = Neko.Navy, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(btn).background(Neko.Cyan).clickable(enabled = !busy) {
            busy = true
            scope.launch {
                val colors = ShareColors(
                    bgTop = Neko.Deep.toArgb(), bgMid = lerp(Neko.Deep, Neko.Navy, 0.5f).toArgb(), bgBottom = Neko.Navy.toArgb(),
                    accent = Neko.Cyan.toArgb(), text = Color.White.toArgb(), muted = Color.White.copy(alpha = 0.7f).toArgb(), panel = Color.Black.copy(alpha = 0.35f).toArgb(),
                )
                try { WrappedShare.share(ctx, WrappedShare.render(ctx, s, colors), s.year) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { android.widget.Toast.makeText(ctx, "Não foi possível compartilhar a imagem.", android.widget.Toast.LENGTH_LONG).show() }
                busy = false
            }
        }.wrapContentHeight(Alignment.CenterVertically))
    Spacer(Modifier.height(8.dp))
    Text("Fechar", color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onClose() }.wrapContentHeight(Alignment.CenterVertically))
}

@Composable private fun FinalLine(label: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(label, color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
        Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable private fun EmptyPage(s: WrappedStats, onClose: () -> Unit) {
    Spacer(Modifier.height(40.dp))
    Image(painterResource(R.drawable.neko_sleep_1), null, Modifier.size(150.dp))
    Text("Ainda não há reproduções registradas em ${s.year}", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 14.dp))
    Text("O NEKO MUSIC só conta o que foi realmente ouvido (mínimo de 30 segundos ou metade da faixa) depois que o histórico foi ativado. Músicas escutadas antes disso não podem ser recuperadas.",
        color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp, textAlign = TextAlign.Center)
    Spacer(Modifier.height(20.dp))
    Text("Fechar", color = Neko.Navy, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).background(Neko.Cyan).clickable { onClose() }.wrapContentHeight(Alignment.CenterVertically))
}
