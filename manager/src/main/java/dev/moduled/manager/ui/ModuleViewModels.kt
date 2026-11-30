package dev.moduled.manager.ui

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.moduled.core.Result
import dev.moduled.manager.BundledModules
import dev.moduled.manager.TModulesApplication
import dev.moduled.manager.storage.InstallOutcome
import dev.moduled.manager.storage.InstallRequest
import dev.moduled.manager.storage.ModuleRecord
import dev.moduled.manager.storage.ModuleStore
import dev.moduled.manager.storage.SnapshotStore
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ModulesUiState(
    val records: List<ModuleRecord> = emptyList(),
    val generation: Long = 0L,
    val loading: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    val installPrompt: ModulesInstallPrompt? = null,
    val filter: ModulesFilter = ModulesFilter.ALL
)

data class ModulesInstallPrompt(val moduleName: String, val details: String, val keyChanged: Boolean)
enum class ModulesFilter { ALL, ENABLED, DISABLED }

/** Owns module storage work so the list survives recomposition and tab changes. */
class ModulesViewModel : ViewModel() {
    private val _state = MutableStateFlow(ModulesUiState())
    val state: StateFlow<ModulesUiState> = _state.asStateFlow()
    private var app: TModulesApplication? = null
    private var pendingLocalArchive: File? = null
    private var pendingBundledAsset: String? = null

    fun attach(application: TModulesApplication) {
        if (app == null) app = application
        // The screen re-enters composition after detail/catalog mutations.
        refresh()
    }

    fun clearMessage() {
        _state.value = _state.value.copy(message = null, error = null)
    }

    fun setFilter(filter: ModulesFilter) {
        _state.value = _state.value.copy(filter = filter)
    }

    fun refresh() {
        val application = app ?: return
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch(Dispatchers.IO) {
            val store = ModuleStore(application.modulesRoot())
            val records = store.list()
            val generation = SnapshotStore(application.storageRoot()).currentGeneration()
            withContext(Dispatchers.Main.immediate) {
                if (records.isOk()) {
                    _state.value = _state.value.copy(
                        records = records.value().sortedBy { it.id() },
                        generation = generation,
                        loading = false,
                        error = null
                    )
                } else {
                    _state.value = _state.value.copy(
                        records = emptyList(), generation = generation, loading = false,
                        error = "${records.errorCode()}: ${records.errorMessage()}"
                    )
                }
            }
        }
    }

    fun setEnabled(record: ModuleRecord, enabled: Boolean, trustConfirmed: Boolean = false) {
        val application = app ?: return
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, error = null)
        viewModelScope.launch(Dispatchers.IO) {
            val store = ModuleStore(application.modulesRoot())
            var result: Result<Void> = Result.ok(null)
            if (enabled && trustConfirmed && !record.state.trustConfirmed) {
                result = store.setTrustConfirmed(record.id(), record.state.authorKeyFingerprint)
            }
            if (result.isOk()) result = store.setEnabled(record.id(), enabled)
            finishOperation(result, if (result.isOk()) "Module state changed" else null)
        }
    }

    fun disableAll() {
        val application = app ?: return
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, error = null)
        viewModelScope.launch(Dispatchers.IO) {
            val store = ModuleStore(application.modulesRoot())
            val listed = store.list()
            var failure: String? = null
            if (listed.isOk()) {
                listed.value().forEach { record ->
                    val result = store.setEnabled(record.id(), false)
                    if (!result.isOk() && failure == null) {
                        failure = "${result.errorCode()}: ${result.errorMessage()}"
                    }
                }
            } else {
                failure = "${listed.errorCode()}: ${listed.errorMessage()}"
            }
            withContext(Dispatchers.Main.immediate) {
                _state.value = _state.value.copy(
                    busy = false,
                    message = if (failure == null) "All modules disabled" else null,
                    error = failure
                )
                refresh()
            }
        }
    }

    fun bundledNames(onLoaded: (List<String>) -> Unit) {
        val application = app ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val names = BundledModules.list(application)
            withContext(Dispatchers.Main.immediate) { onLoaded(names) }
        }
    }

    fun installBundled(name: String, confirmReplace: Boolean = false, confirmNewKey: Boolean = false) {
        val application = app ?: return
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, error = null)
        viewModelScope.launch(Dispatchers.IO) {
            val result = BundledModules.install(
                application, application, name, confirmReplace, confirmNewKey
            )
            withContext(Dispatchers.Main.immediate) { finishInstall(result, bundledAsset = name) }
        }
    }

    fun installUri(resolver: ContentResolver, uri: Uri) {
        val application = app ?: return
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, error = null)
        viewModelScope.launch(Dispatchers.IO) {
            var archive: File? = null
            val result = try {
                val downloads = application.downloadsRoot()
                if (!downloads.isDirectory && !downloads.mkdirs()) {
                    Result.fail<InstallOutcome>("INSTALL_NO_DOWNLOAD_DIR", "Download directory unavailable")
                } else {
                    val target = File(downloads, "module-${System.currentTimeMillis()}.zip")
                    archive = target
                    resolver.openInputStream(uri).use { input ->
                        if (input == null) throw IOException("Content resolver returned null")
                        FileOutputStream(target).use { output ->
                            DocumentCopySupport.copy(
                                input, output, -1L,
                                dev.moduled.core.Limits.MAX_ARCHIVE_FILE_BYTES
                            )
                        }
                    }
                    ModuleStore(application.modulesRoot())
                        .install(InstallRequest.fromFile(target).build())
                }
            } catch (e: IOException) {
                archive?.delete()
                Result.fail<InstallOutcome>("INSTALL_READ_FAILED", "Could not read the file: ${e.message}")
            }
            withContext(Dispatchers.Main.immediate) { finishInstall(result, localArchive = archive) }
        }
    }

    fun confirmPendingInstall() {
        val application = app ?: return
        val prompt = _state.value.installPrompt ?: return
        val archive = pendingLocalArchive
        val bundled = pendingBundledAsset
        _state.value = _state.value.copy(busy = true, error = null, installPrompt = null)
        viewModelScope.launch(Dispatchers.IO) {
            val result = when {
                archive != null -> ModuleStore(application.modulesRoot()).install(
                    InstallRequest.fromFile(archive)
                        .confirmReplace(true)
                        .confirmNewKey(prompt.keyChanged)
                        .build()
                )
                bundled != null -> BundledModules.install(
                    application, application, bundled, true, prompt.keyChanged
                )
                else -> return@launch
            }
            withContext(Dispatchers.Main.immediate) {
                finishInstall(result, archive, bundled)
            }
        }
    }

    fun dismissPendingInstall() {
        pendingLocalArchive?.delete()
        pendingLocalArchive = null
        pendingBundledAsset = null
        _state.value = _state.value.copy(installPrompt = null)
    }

    fun applySnapshot() {
        val application = app ?: return
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, error = null)
        viewModelScope.launch(Dispatchers.IO) {
            val modules = ModuleStore(application.modulesRoot())
            val snapshots = SnapshotStore(application.storageRoot())
            val next = snapshots.buildNext(modules)
            val published = if (next.isOk()) snapshots.publish(next.value())
            else Result.fail<Long>(next.errorCode(), next.errorMessage())
            withContext(Dispatchers.Main.immediate) {
                if (published.isOk()) {
                    _state.value = _state.value.copy(
                        generation = published.value(), busy = false,
                        message = "Snapshot generation ${published.value()} published. Restart the host."
                    )
                    refresh()
                } else {
                    _state.value = _state.value.copy(
                        busy = false,
                        error = "${published.errorCode()}: ${published.errorMessage()}"
                    )
                }
            }
        }
    }

    private suspend fun finishOperation(result: Result<Void>, message: String?) {
        withContext(Dispatchers.Main.immediate) {
            _state.value = _state.value.copy(
                busy = false,
                message = if (result.isOk()) message else null,
                error = if (result.isOk()) null else "${result.errorCode()}: ${result.errorMessage()}"
            )
            refresh()
        }
    }

    private fun finishInstall(
        result: Result<InstallOutcome>,
        localArchive: File? = null,
        bundledAsset: String? = null
    ) {
        if (!result.isOk() && (result.errorCode() == "INSTALL_REQUIRES_CONFIRMATION" ||
                result.errorCode() == "INSTALL_KEY_CHANGED")) {
            pendingLocalArchive = localArchive
            pendingBundledAsset = bundledAsset
            _state.value = _state.value.copy(
                busy = false,
                installPrompt = ModulesInstallPrompt(
                    localArchive?.name ?: bundledAsset ?: "module",
                    result.errorMessage(),
                    result.errorCode() == "INSTALL_KEY_CHANGED"
                )
            )
            return
        }
        localArchive?.delete()
        pendingLocalArchive = null
        pendingBundledAsset = null
        _state.value = _state.value.copy(
            busy = false,
            message = if (result.isOk()) "Module installed and disabled" else null,
            error = if (result.isOk()) null else "${result.errorCode()}: ${result.errorMessage()}",
            installPrompt = null
        )
        refresh()
    }
}

data class ModuleDetailUiState(
    val record: ModuleRecord? = null,
    val errors: String = "No errors",
    val loading: Boolean = true,
    val busy: Boolean = false,
    val removed: Boolean = false,
    val message: String? = null,
    val error: String? = null
)

class ModuleDetailViewModel : ViewModel() {
    private val _state = MutableStateFlow(ModuleDetailUiState())
    val state: StateFlow<ModuleDetailUiState> = _state.asStateFlow()
    private var app: TModulesApplication? = null
    private var activeId: String? = null

    fun attach(application: TModulesApplication, moduleId: String) {
        app = application
        activeId = moduleId
        // Saving/resetting a config changes hashes and size outside this model.
        load()
    }

    fun reload() {
        if (app != null) load()
    }

    fun acknowledgeRemoval() {
        _state.value = _state.value.copy(removed = false)
    }

    fun uninstall(keepConfig: Boolean) {
        val application = app ?: return
        val id = activeId ?: return
        if (_state.value.busy) return
        _state.value = _state.value.copy(busy = true, error = null)
        viewModelScope.launch(Dispatchers.IO) {
            val result = ModuleStore(application.modulesRoot()).uninstall(id, keepConfig)
            withContext(Dispatchers.Main.immediate) {
                _state.value = _state.value.copy(
                    busy = false,
                    message = if (result.isOk()) "Module uninstalled" else null,
                    removed = result.isOk(),
                    error = if (result.isOk()) null else "${result.errorCode()}: ${result.errorMessage()}",
                    record = if (result.isOk()) null else _state.value.record
                )
            }
        }
    }

    private fun load() {
        val application = app ?: return
        val id = activeId ?: return
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch(Dispatchers.IO) {
            val store = ModuleStore(application.modulesRoot())
            val result = store.get(id)
            val errors = readErrors(application, id)
            withContext(Dispatchers.Main.immediate) {
                _state.value = if (result.isOk()) {
                    ModuleDetailUiState(record = result.value(), errors = errors, loading = false)
                } else {
                    ModuleDetailUiState(
                        errors = errors, loading = false,
                        error = "${result.errorCode()}: ${result.errorMessage()}"
                    )
                }
            }
        }
    }

    private fun readErrors(application: TModulesApplication, id: String): String {
        val journal = File(application.logsRoot(), "bridge-events.log")
        if (!journal.isFile) return "No errors"
        return try {
            val lines = journal.readLines().filter { it.contains("|$id") || it.endsWith("|$id") }
            if (lines.isEmpty()) "No errors" else lines.joinToString("\n")
        } catch (_: IOException) {
            "No errors"
        }
    }
}
