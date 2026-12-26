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
    @Test fun opensRecreatesAndCloses() {
        val app = RuntimeEnvironment.getApplication()
        // O serviço não responde neste ambiente: serve também para conferir que a tela funciona sem o player conectado
        shadowOf(app).declareComponentUnbindable(android.content.ComponentName(app, br.neko.music.player.PlaybackService::class.java))
        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_AUDIO)
        if (!androidx.work.WorkManager.isInitialized()) androidx.work.WorkManager.initialize(app, androidx.work.Configuration.Builder().build())
        Robolectric.buildActivity(MainActivity::class.java).use { it.setup(); it.recreate(); it.pause().stop() }
    }
}
