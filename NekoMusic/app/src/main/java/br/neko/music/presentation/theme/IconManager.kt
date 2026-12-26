package br.neko.music.presentation.theme

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Ícone de inicialização dinâmico via <activity-alias>. Cada alias do manifesto chamado
 * "br.neko.music.Launcher<Chave>" (ex.: LauncherChristmas) é um ícone possível; "LauncherDefault" é o padrão.
 * A chave vem de [ThemeSpec.iconKey], decidida pelo MESMO calendário/gerenciador de temas.
 *
 * Para uma nova festividade: (1) criar o alias no manifesto, (2) adicionar os mipmaps, (3) preencher iconKey no tema.
 * Nenhum código deste arquivo precisa mudar: os aliases são descobertos pelo PackageManager.
 */
object IconManager {
    private const val PREFIX = "br.neko.music.Launcher"
    private const val DEFAULT = "Default"

    private fun suffix(key: String?) = key?.replaceFirstChar { it.uppercase() } ?: DEFAULT

    private fun aliases(ctx: Context): Set<String> = runCatching {
        val flags = PackageManager.GET_ACTIVITIES or PackageManager.MATCH_DISABLED_COMPONENTS
        ctx.packageManager.getPackageInfo(ctx.packageName, flags).activities.orEmpty()
            .map { it.name }.filter { it.startsWith(PREFIX) }.toSet()
    }.getOrDefault(emptySet())

    private fun isOn(pm: PackageManager, c: ComponentName): Boolean = when (pm.getComponentEnabledSetting(c)) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
        else -> runCatching { pm.getActivityInfo(c, PackageManager.MATCH_DISABLED_COMPONENTS).enabled }.getOrDefault(false)
    }

    /** Ativa só o alias da chave pedida (ou o padrão, se a chave for nula/sem alias). Não reinicia o app (DONT_KILL_APP). */
    fun sync(ctx: Context, key: String?) {
        val all = aliases(ctx)
        if (all.isEmpty()) return
        val wanted = (PREFIX + suffix(key)).takeIf { it in all } ?: (PREFIX + DEFAULT)
        val pm = ctx.packageManager
        // 1º habilita o desejado, 2º desabilita o resto: nunca fica sem ícone no launcher
        val target = ComponentName(ctx.packageName, wanted)
        if (!isOn(pm, target)) pm.setComponentEnabledSetting(target, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        all.filter { it != wanted }.forEach { name ->
            val c = ComponentName(ctx.packageName, name)
            if (isOn(pm, c)) pm.setComponentEnabledSetting(c, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }

    /** Relê a data e aplica o ícone do tema em vigor. */
    fun syncNow(ctx: Context) {
        ThemeManager.init(ctx)
        ThemeManager.refreshDate()
        sync(ctx, ThemeManager.iconTarget())
    }

    /** Verificação periódica em segundo plano: troca o ícone na virada da festividade mesmo com o app fechado. */
    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<IconSyncWorker>(6, TimeUnit.HOURS).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("neko_icon_sync", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

class IconSyncWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        IconManager.syncNow(applicationContext)
        return Result.success()
    }
}
