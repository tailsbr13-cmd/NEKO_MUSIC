package br.neko.music

import android.Manifest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** O app abre, é recriado (modo escuro, idioma...) e fecha sem erro. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AppLaunchTest {
    @Test(timeout = 120_000) fun opensRecreatesAndCloses() {
        // Animações contínuas: o relógio de quadros fica parado, senão a espera do teste nunca termina
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        val app = RuntimeEnvironment.getApplication()
        // O serviço não responde neste ambiente: serve também para conferir que a tela funciona sem o player conectado
        shadowOf(app).declareComponentUnbindable(android.content.ComponentName(app, br.neko.music.player.PlaybackService::class.java))
        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_AUDIO)
        if (!androidx.work.WorkManager.isInitialized()) androidx.work.WorkManager.initialize(app, androidx.work.Configuration.Builder().build())
        val saved = android.os.Bundle()
        Robolectric.buildActivity(MainActivity::class.java).setup().saveInstanceState(saved).pause().stop().destroy()
        // recriada pelo sistema, com o estado guardado
        Robolectric.buildActivity(MainActivity::class.java).create(saved).start().restoreInstanceState(saved).resume().visible().pause().stop().destroy()
    }
}
