package br.neko.music.presentation

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import br.neko.music.presentation.components.blockTouchesBehind
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Rolagem e toques dentro de uma tela sobreposta (Configurações, Exportar, Player...). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h640dp-xhdpi")
class TouchBlockTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val chain: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
        }
    }).around(compose)

    private var behind = 0; private var clicks = 0
    private lateinit var list: LazyListState

    private fun screen(block: Modifier) = compose.setContent {
        list = rememberLazyListState()
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().clickable { behind++ })
            Box(Modifier.fillMaxSize().then(block)) {
                LazyColumn(Modifier.testTag("lista").fillMaxWidth().height(400.dp), list) { items(100) { BasicText("Faixa $it", Modifier.fillMaxWidth().height(48.dp).clickable { clicks++ }) } }
            }
        }
    }
    /** Dedo devagar: passos de 2 px, menores que a distância mínima de arraste. */
    private fun slowDrag(dir: Float) = compose.onNodeWithTag("lista").performTouchInput {
        down(center); repeat(150) { moveBy(Offset(0f, 2f * dir)) }; up()
    }
    private fun offset() = list.firstVisibleItemIndex * 10_000 + list.firstVisibleItemScrollOffset

    @Test fun slowDrag_scrollsDownAndUp() {
        screen(Modifier.blockTouchesBehind())
        slowDrag(-1f); compose.waitForIdle(); val down = offset(); assertTrue("não rolou para baixo", down > 0)
        slowDrag(1f); compose.waitForIdle(); assertTrue("não rolou para cima", offset() < down)
        assertEquals(0, clicks); assertEquals(0, behind)
    }
    @Test fun tapWithTinyFingerMovement_stillClicks() {
        screen(Modifier.blockTouchesBehind())
        compose.onNodeWithTag("lista").performTouchInput { down(center); moveBy(Offset(1f, 1f)); moveBy(Offset(0f, 1f)); up() }
        compose.waitForIdle(); assertEquals(1, clicks)
    }
    @Test fun touchesNeverReachTheScreenBehind() {
        screen(Modifier.blockTouchesBehind())
        compose.onRoot().performTouchInput { click(Offset(centerX, height - 10f)) }   // área vazia abaixo da lista
        compose.waitForIdle(); assertEquals(0, behind)
    }
    /** Documenta a causa do defeito: consumir os eventos, como era até a 0.14.1, cancela o arraste lento. */
    @Test fun consumingEvents_wasTheCauseOfTheStuckList() {
        screen(Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
        slowDrag(-1f); compose.waitForIdle(); assertEquals(0, offset())
    }
}
