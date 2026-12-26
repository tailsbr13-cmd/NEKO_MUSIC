package br.neko.music

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import br.neko.music.data.database.*
import br.neko.music.media.Song
import br.neko.music.player.PlayerViewModel
import br.neko.music.presentation.components.ThemeDecor
import br.neko.music.presentation.screens.*
import br.neko.music.presentation.theme.*
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Desenha as telas e salva em build/visual para comparar a versão antiga com a nova, ponto a ponto. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "pt-rBR-w393dp-h851dp-xhdpi")
class VisualSnapshots {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    @get:Rule val chain: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
            shadowOf(app).declareComponentUnbindable(ComponentName(app, br.neko.music.player.PlaybackService::class.java))
            shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_AUDIO)
        }
    }).around(compose)

    private val dir = File(System.getProperty("user.dir"), "build/visual").apply { mkdirs() }
    private var n = 0
    private fun step(ms: Long) { compose.mainClock.advanceTimeBy(ms); shadowOf(android.os.Looper.getMainLooper()).idle() }
    private fun shot(name: String) {
        repeat(3) { Thread.sleep(60); shadowOf(android.os.Looper.getMainLooper()).idle(); compose.mainClock.advanceTimeByFrame() }
        compose.runOnUiThread {
            val v = compose.activity.window.decorView
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
            File(dir, "%03d_%s.png".format(++n, name)).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun all() {
        compose.mainClock.autoAdvance = false
        ThemeManager.init(app); ThemeManager.setMode(ThemeMode.MANUAL)
        val songs = (1L..30L).map { Song(it, Uri.parse("content://media/external/audio/media/$it"), "Música $it", "Artista ${it % 5}", "Álbum ${it % 7}", it % 7, 180_000 + it * 1000, "/storage/emulated/0/Music/P${it % 3}/m$it.mp3", it, false) }
        val dao = NekoDatabase.get(app).dao()
        runBlocking {
            dao.addFavorite(FavoriteEntity("a3", 1)); dao.insertPlaylist(PlaylistEntity(name = "Treino", createdAt = 1))
            for (s in songs.take(12)) repeat((13 - s.id).toInt()) { k -> dao.insertPlay(PlayEntity(0, s.key, s.title, s.artist, s.album, s.albumId, s.uri.toString(), s.path, false, 1_750_000_000_000 + s.id * 86_400_000 + k, 2025, 170_000, s.durationMs)) }
        }
        val vm = PlayerViewModel(app)
        @Suppress("UNCHECKED_CAST") fun <T> flow(name: String) = PlayerViewModel::class.java.getDeclaredField(name).apply { isAccessible = true }.get(vm) as MutableStateFlow<T>
        fun fill() { flow<List<Song>>("rawSongs").value = songs; flow<Boolean>("_scanned").value = true; flow<Boolean>("_scanning").value = false; flow<Song?>("_current").value = songs[2]
            flow<Long>("_position").value = 61_000; flow<Long>("_duration").value = 183_000; flow<List<Song>>("_queue").value = songs }
        var screen by mutableStateOf<(@Composable () -> Unit)?>(null); var id by mutableIntStateOf(0)
        compose.setContent { NekoTheme { Box(Modifier.fillMaxSize()) { key(id) { screen?.invoke() } } } }
        fun show(name: String, ms: Long = 700, c: @Composable () -> Unit) { compose.runOnUiThread { screen = c; id++ }; step(50); repeat(8) { Thread.sleep(40); shadowOf(android.os.Looper.getMainLooper()).idle() }; compose.runOnUiThread { fill() }; step(ms); shot(name) }
        fun tap(text: String, name: String, ms: Long = 700) { compose.onAllNodesWithText(text)[0].performClick(); step(ms); shot(name) }

        // espera a varredura inicial (vazia neste ambiente) terminar, para que ela não mude a primeira captura
        val end = System.currentTimeMillis() + 15_000
        while ((!vm.scanned.value || vm.scanning.value) && System.currentTimeMillis() < end) { Thread.sleep(30); shadowOf(android.os.Looper.getMainLooper()).idle() }
        val themes = Themes.permanent.map { it.id to { ThemeManager.preview(null); ThemeManager.setPermanent(it.id) } } + Themes.festive.map { it.spec.id to { ThemeManager.preview(it.spec.id) } }
        for ((t, apply) in themes) {
            compose.runOnUiThread { apply() }
            show("home_$t") { HomeScreen(vm, {}, {}) }
            show("player_$t") { PlayerScreen(vm, {}, {}) }
            show("config_$t") { SettingsScreen(vm, {}) }
            show("exportar_$t") { Box(Modifier.fillMaxSize()) { ExportPage(vm) } }
            show("decoracao_$t", 1500) { ThemeDecor() }
        }
        compose.runOnUiThread { ThemeManager.preview(null); ThemeManager.setPermanent("blue") }
        show("home") { HomeScreen(vm, {}, {}) }
        for (tab in listOf("ARTISTAS", "ÁLBUNS", "PLAYLISTS")) tap(tab, "home_aba_$tab")
        show("home2") { HomeScreen(vm, {}, {}) }; tap("ARTISTAS", "home_artistas"); tap("Artista 1", "home_grupo")
        show("equalizador") { EqualizerScreen(vm) {} }
        tap("Rock", "equalizador_rock")
        for (p in listOf("Permissões", "Temas", "Retrospectiva", "Biblioteca", "Importação/Exportação")) { show("config") { SettingsScreen(vm, {}) }; tap(p, "config_$p".replace("/", "_")) }
        tap("Importar músicas", "importar")
        show("exportar_vazio") { Box(Modifier.fillMaxSize()) { ExportPage(vm) } }
        compose.onAllNodesWithText("Selecionar tudo")[0].performClick(); step(300); shot("exportar_selecionado")
        show("cofre", 300) { VaultScreen {} }
        tap("1", "cofre_digito"); tap("OK", "cofre_curta")
        show("retrospectiva_abertura", 2600) { WrappedScreen(2025) {} }
        step(3000); shot("retro_1")
        repeat(7) { i -> compose.onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.8f, height * 0.9f)) }; step(2600); shot("retro_${i + 2}") }
        show("splash", 1500) { br.neko.music.presentation.splash.NekoSplash {} }
        println("VISUAL geradas: $n")
    }
}
