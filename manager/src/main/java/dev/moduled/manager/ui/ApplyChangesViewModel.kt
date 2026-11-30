package dev.moduled.manager.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dev.moduled.manager.R
import dev.moduled.manager.TModulesApplication
import dev.moduled.manager.storage.ModuleStore
import dev.moduled.manager.storage.SnapshotStore
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ApplyChangesState(
    val busy: Boolean = false,
    val restartRequested: Boolean = false,
    val message: String? = null,
)

/** Publishes changes and optionally launches TikTok once; no runtime acknowledgement. */
class ApplyChangesViewModel(application: Application, private val saved: SavedStateHandle) : AndroidViewModel(application) {
    private val app = application as TModulesApplication
    private val mutableState = MutableStateFlow(ApplyChangesState(
        busy = saved.get<String>("host") != null,
        restartRequested = saved.get<String>("host") != null,
    ))
    val state = mutableState.asStateFlow()

    init {
        // An interrupted 1.0.1 verification must never resume after updating.
        app.getSharedPreferences("apply-changes", 0).edit().clear().apply()
    }

    fun apply() {
        if (state.value.busy) return
        mutableState.value = ApplyChangesState(busy = true)
        viewModelScope.launch {
            try {
                val restart = app.settings().restartAfterApply()
                val host = if (restart) withContext(Dispatchers.IO) {
                    PatchedTikTokStatus.findPatchedPackage(app)
                        ?: throw IOException(app.getString(R.string.modules_restart_not_installed))
                } else null
                val generation = withContext(Dispatchers.IO) {
                    val modules = ModuleStore(app.modulesRoot())
                    val snapshots = SnapshotStore(app.storageRoot())
                    val next = snapshots.buildNext(modules)
                    if (!next.isOk) throw IOException(app.getString(R.string.apply_prepare_failed))
                    val published = snapshots.publish(next.value())
                    if (!published.isOk) throw IOException(app.getString(R.string.apply_prepare_failed))
                    for (entry in next.value().modules) {
                        val current = modules.get(entry.id)
                        if (!current.isOk) continue
                        val record = current.value()
                        if (record.state.enabled == entry.enabled && record.manifest.versionCode == entry.versionCode &&
                            record.dexSha256 == entry.dexSha256 && record.configSha256 == entry.configSha256) {
                            if (!modules.markAppliedGeneration(entry.id, published.value()).isOk) {
                                throw IOException(app.getString(R.string.apply_prepare_failed))
                            }
                        }
                    }
                    published.value()
                }
                if (host == null) {
                    mutableState.value = ApplyChangesState(message = app.getString(R.string.apply_saved))
                } else {
                    saved["generation"] = generation
                    saved["host"] = host
                    mutableState.value = ApplyChangesState(busy = true, restartRequested = true)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                mutableState.value = ApplyChangesState(message = error.message ?: app.getString(R.string.apply_prepare_failed))
            }
        }
    }

    /** Called only while the manager is resumed. Consume the action before leaving the Activity. */
    fun restart(launch: (String, Long) -> HostRestartController.Result) {
        if (!state.value.restartRequested) return
        val host = saved.get<String>("host") ?: return
        val generation = saved.get<Long>("generation") ?: 0L
        saved.remove<String>("host")
        saved.remove<Long>("generation")
        mutableState.value = ApplyChangesState(busy = true)
        val message = try {
            val result = launch(host, generation)
            if (result.status == HostRestartController.Status.LAUNCHED) app.getString(R.string.apply_restart_requested)
            else HostRestartController.message(app, result)
        } catch (error: RuntimeException) {
            app.getString(R.string.modules_restart_failed, error.message.orEmpty())
        }
        mutableState.value = ApplyChangesState(message = message)
    }

    fun clearMessage(message: String) {
        if (state.value.message == message) mutableState.value = state.value.copy(message = null)
    }
}
