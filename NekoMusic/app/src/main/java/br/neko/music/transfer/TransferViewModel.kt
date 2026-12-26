package br.neko.music.transfer

import android.app.Application
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import br.neko.music.media.CoverLoader
import br.neko.music.media.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ExportState {
    data object Select : ExportState
    data class Working(val p: WriteProgress?) : ExportState
    data class Done(val r: ExportResult) : ExportState
    data class Error(val msg: String) : ExportState
}

sealed interface ImportState {
    data object Idle : ImportState
    data class Busy(val p: ImportProgress, val importing: Boolean) : ImportState
    data class Review(val plan: ImportPlan) : ImportState
    data class Done(val s: ImportSummary) : ImportState
    data class Error(val msg: String) : ImportState
}

/**
 * Dono das operações de importação e exportação. O trabalho não pertence à tela: recriá-la (modo escuro automático, idioma,
 * tamanho da fonte) ou voltar ao menu não interrompe o que já começou; ao reabrir a tela, o andamento ou o resumo está lá.
 */
class TransferViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()

    // ------------------------------------------------------------------ exportar
    private val _export = MutableStateFlow<ExportState>(ExportState.Select); val exportState: StateFlow<ExportState> = _export.asStateFlow()
    private var exportJob: Job? = null

    fun startExport(name: String, songs: List<Song>) {
        if (exportJob?.isActive == true) return
        _export.value = ExportState.Working(null)
        exportJob = viewModelScope.launch {
            _export.value = try {
                ExportState.Done(PackageExporter.export(ctx, name, songs) { _export.value = ExportState.Working(it) })
            } catch (e: CancellationException) { ExportState.Select }
            catch (e: PackageException) { ExportState.Error(e.message ?: "Falha na exportação.") }
            catch (e: Exception) { ExportState.Error("Falha na exportação: ${e.message ?: "erro inesperado"}") }
        }
    }
    fun cancelExport() { exportJob?.cancel() }
    fun resetExport() { _export.value = ExportState.Select }
    /** Ao sair da tela só o que já terminou é descartado; uma exportação em andamento continua. */
    fun leaveExport() { if (exportJob?.isActive != true) resetExport() }

    // ------------------------------------------------------------------ importar
    private val _import = MutableStateFlow<ImportState>(ImportState.Idle); val importState: StateFlow<ImportState> = _import.asStateFlow()
    private var importJob: Job? = null

    fun analyze(uri: Uri) {
        if (importJob?.isActive == true) return
        _import.value = ImportState.Busy(ImportProgress("Lendo o arquivo…", 0, 0, 0f), false)
        importJob = viewModelScope.launch {
            _import.value = try {
                ImportState.Review(PackageImporter.analyze(ctx, uri) { _import.value = ImportState.Busy(it, false) })
            } catch (e: CancellationException) { PackageImporter.clearCache(ctx); ImportState.Idle }
            catch (e: PackageException) { ImportState.Error(e.message ?: "Arquivo inválido.") }
            catch (e: Exception) { PackageImporter.clearCache(ctx); ImportState.Error("Não foi possível ler o arquivo: ${e.message ?: "erro inesperado"}") }
        }
    }

    fun startImport(plan: ImportPlan, includeDuplicates: Boolean, onLibraryChanged: () -> Unit) {
        if (importJob?.isActive == true) return
        _import.value = ImportState.Busy(ImportProgress("Preparando…", 0, 0, 0f), true)
        importJob = viewModelScope.launch {
            _import.value = try {
                ImportState.Done(PackageImporter.runImport(ctx, plan, includeDuplicates) { _import.value = ImportState.Busy(it, true) })
            } catch (e: CancellationException) {
                // informa o que já tinha entrado, em vez de voltar em silêncio
                if (plan.imported > 0) Toast.makeText(ctx, "Importação cancelada. ${plan.imported} de ${plan.items.size} músicas já tinham sido importadas e foram mantidas.", Toast.LENGTH_LONG).show()
                ImportState.Idle
            }
            catch (e: PackageException) { ImportState.Error(e.message ?: "Falha na importação.") }
            catch (e: Exception) { ImportState.Error("Falha na importação: ${e.message ?: "erro inesperado"}") }
            CoverLoader.forgetMissing()
            onLibraryChanged()
        }
    }
    fun cancelImport() { importJob?.cancel() }
    fun importDenied(plan: ImportPlan) {
        PackageImporter.cancel(ctx, plan)
        _import.value = ImportState.Error("Sem permissão para gravar em Música. Conceda o acesso ao armazenamento e tente de novo.")
    }
    fun resetImport() {
        (_import.value as? ImportState.Review)?.let { PackageImporter.cancel(ctx, it.plan) }
        _import.value = ImportState.Idle
    }
    fun leaveImport() { if (importJob?.isActive != true) resetImport() }

    override fun onCleared() { (_import.value as? ImportState.Review)?.let { PackageImporter.cancel(ctx, it.plan) } }
}
