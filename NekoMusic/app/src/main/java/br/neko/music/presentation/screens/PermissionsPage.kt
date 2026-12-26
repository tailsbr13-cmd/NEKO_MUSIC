package br.neko.music.presentation.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import br.neko.music.media.Permissions
import br.neko.music.presentation.theme.Neko

private enum class PermState(val label: String) { OK("Permitida"), DENIED("Não permitida"), ATTENTION("Necessita de atenção") }

internal fun Context.activity(): Activity? { var c: Context? = this; while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }; return null }
private fun Context.has(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

/** true quando a leitura da biblioteca foi negada e o Android não vai mais mostrar o pedido. */
internal fun Context.libraryBlocked(): Boolean {
    val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    return !has(p) && activity()?.shouldShowRequestPermissionRationale(p) == false
}

internal fun Context.openAppSettings() = startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

/** Categoria PERMISSÕES: status claro de cada acesso e atalho para a solicitação do Android ou para as configurações do sistema. */
@Composable
fun PermissionsPage() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }       // reavalia ao voltar das configurações do sistema

    // pedido de permissões em tempo de execução; se foi negada em definitivo, leva às configurações do app
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        tick++
        val denied = res.filterValues { !it }.keys
        val act = ctx.activity()
        if (denied.isNotEmpty() && act != null && denied.none { act.shouldShowRequestPermissionRationale(it) }) ctx.openAppSettings()
    }
    fun request(vararg p: String) = launcher.launch(arrayOf(*p))

    val refresh = tick          // lido aqui para reavaliar os status quando voltar das configurações do sistema
    if (refresh < 0) return
    val pm = ctx.getSystemService(PowerManager::class.java)
    val library = Permissions.hasLibrary(ctx)
    val notifPerm = Build.VERSION.SDK_INT < 33 || ctx.has(Manifest.permission.POST_NOTIFICATIONS)
    val notifOn = NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    val battery = pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true
    val fgs = ctx.has(Manifest.permission.FOREGROUND_SERVICE) && (Build.VERSION.SDK_INT < 34 || ctx.has(Manifest.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK))
    val mic = Permissions.hasMic(ctx)

    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PermRow("Biblioteca de músicas e arquivos", "Necessária para encontrar e tocar os áudios do aparelho.",
            if (library) PermState.OK else PermState.DENIED) {
            if (library) ctx.openAppSettings()
            else request(*(if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO)
                           else Permissions.library()))
        }
        PermRow("Notificações", "Mostram os controles da música na barra de notificações e na tela de bloqueio.",
            when { !notifPerm -> PermState.DENIED; !notifOn -> PermState.ATTENTION; else -> PermState.OK }) {
            if (!notifPerm) request(Manifest.permission.POST_NOTIFICATIONS)
            else ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        PermRow("Reprodução em segundo plano", if (battery) "Sem restrição de bateria: a música continua com a tela bloqueada."
                else "A economia de bateria do Android pode pausar a música. Toque para revisar.",
            if (battery) PermState.OK else PermState.ATTENTION) {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { ctx.openAppSettings() }
        }
        PermRow("Serviço de áudio", "Permite ao app manter o player ativo em segundo plano (concedida na instalação).",
            if (fgs) PermState.OK else PermState.DENIED) { ctx.openAppSettings() }
        PermRow("Análise de áudio (equalizador)", "Usada só para mostrar as frequências do que o próprio app toca. O microfone não é gravado.",
            if (mic) PermState.OK else PermState.DENIED) { if (mic) ctx.openAppSettings() else request(Manifest.permission.RECORD_AUDIO) }
        Text("Os controles do equalizador continuam na tela do player. Aqui ficam apenas as permissões que ele usa.", color = Neko.SteelGray, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun PermRow(title: String, desc: String, state: PermState, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val color = when (state) { PermState.OK -> Color(0xFF4ADE80); PermState.DENIED -> Color(0xFFFF6B6B); PermState.ATTENTION -> Color(0xFFFFC857) }
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Neko.Deep.copy(alpha = 0.55f)).border(1.dp, Neko.SteelGray.copy(alpha = 0.35f), shape)
            .clickable(onClick = onClick).heightIn(min = 72.dp).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Neko.IceWhite, fontWeight = FontWeight.SemiBold)
            Text(desc, color = Neko.SteelGray, fontSize = 12.sp, lineHeight = 16.sp)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Box(Modifier.size(9.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(6.dp))
                Text(state.label, color = color, fontFamily = FontFamily.Monospace, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text("›", color = Neko.Cyan, fontSize = 24.sp, modifier = Modifier.padding(start = 8.dp))
    }
}
