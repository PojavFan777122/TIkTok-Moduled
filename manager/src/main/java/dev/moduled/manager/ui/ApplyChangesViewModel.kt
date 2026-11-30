package dev.moduled.manager.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.moduled.manager.R
import dev.moduled.manager.TModulesApplication
import dev.moduled.manager.storage.ApplyRequestStore
import dev.moduled.manager.storage.ModuleStore
import dev.moduled.manager.storage.SnapshotStore
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ApplyChangesState(
    val busy: Boolean = false,
    val restartRequested: Boolean = false,
    val message: String? = null,
)

/** One activity-scoped operation survives navigation, rotation and manager process recreation. */
class ApplyChangesViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as TModulesApplication
    private val requests = ApplyRequestStore(app)
    private val mutableState = MutableStateFlow(ApplyChangesState(busy = requests.pending()))
    val state = mutableState.asStateFlow()
    private var monitor: Job? = null

    init {
        if (requests.pending()) {
            if (requests.attempts() == 0) mutableState.value = mutableState.value.copy(restartRequested = true)
            else watch()
        }
    }

    fun apply() {
        if (state.value.busy) return
        mutableState.value = ApplyChangesState(busy = true)
        viewModelScope.launch {
            try {
                val host = withContext(Dispatchers.IO) { PatchedTikTokStatus.findPatchedPackage(app) }
                    ?: throw IOException(app.getString(R.string.modules_restart_not_installed))
                withContext(Dispatchers.IO) {
                    val snapshots = SnapshotStore(app.storageRoot())
                    val next = snapshots.buildNext(ModuleStore(app.modulesRoot()))
                    if (!next.isOk) throw IOException(app.getString(R.string.apply_prepare_failed))
                    val published = snapshots.publish(next.value())
                    if (!published.isOk) throw IOException(app.getString(R.string.apply_prepare_failed))
                    requests.begin(published.value(), host,
                        next.value().activeSortedById().map { it.id }.toSet())
                }
                mutableState.value = ApplyChangesState(busy = true, restartRequested = true,
                    message = app.getString(R.string.apply_starting))
            } catch (error: IOException) {
                mutableState.value = ApplyChangesState(message = error.message)
            }
        }
    }

    /** Called only while the manager is resumed: Android forbids background activity launches. */
    suspend fun restart(launch: (String, String) -> HostRestartController.Result) {
        if (!state.value.restartRequested) return
        mutableState.value = state.value.copy(restartRequested = false)
        try {
            // A receipt may have arrived while waiting for the manager to return to foreground.
            val outcome = withContext(Dispatchers.IO) { requests.outcome() }
            if (outcome == ApplyRequestStore.Outcome.LOADED || outcome == ApplyRequestStore.Outcome.SAFE_MODE) {
                complete(if (outcome == ApplyRequestStore.Outcome.LOADED) R.string.apply_success else R.string.apply_safe_mode)
                return
            }
            withContext(Dispatchers.IO) { requests.launched(System.currentTimeMillis()) }
            val result = launch(requests.host(), requests.requestId())
            if (result.status != HostRestartController.Status.LAUNCHED) {
                finish(HostRestartController.message(app, result))
            } else watch()
        } catch (cancelled: CancellationException) {
            // The Activity may pause during disk I/O, before it can launch TikTok.
            if (requests.pending()) {
                if (requests.attempts() == 0) mutableState.value = state.value.copy(restartRequested = true)
                else watch()
            }
            throw cancelled
        } catch (_: IOException) {
            finish(app.getString(R.string.apply_prepare_failed))
        }
    }

    fun clearMessage(message: String) {
        if (state.value.message == message) mutableState.value = state.value.copy(message = null)
    }

    private fun watch() {
        monitor?.cancel()
        monitor = viewModelScope.launch {
            while (requests.pending()) {
                val outcome = withContext(Dispatchers.IO) { requests.outcome() }
                when (outcome) {
                    ApplyRequestStore.Outcome.LOADED -> { complete(R.string.apply_success); return@launch }
                    ApplyRequestStore.Outcome.SAFE_MODE -> { complete(R.string.apply_safe_mode); return@launch }
                    else -> Unit
                }
                val elapsed = System.currentTimeMillis() - requests.requestedAt()
                if (outcome == ApplyRequestStore.Outcome.FAILED || elapsed >= VERIFY_TIMEOUT_MS || elapsed < 0) {
                    if (requests.attempts() < MAX_ATTEMPTS) {
                        mutableState.value = state.value.copy(restartRequested = true,
                            message = app.getString(R.string.apply_retrying))
                    } else complete(R.string.apply_unconfirmed)
                    return@launch
                }
                delay(500)
            }
        }
    }

    private suspend fun complete(message: Int) {
        if (message == R.string.apply_success) withContext(Dispatchers.IO) {
            val active = SnapshotStore(app.storageRoot()).active()
            if (active.isOk && active.value().generation == requests.generation()) {
                val store = ModuleStore(app.modulesRoot())
                for (entry in active.value().modules) {
                    val current = store.get(entry.id)
                    if (current.isOk) {
                        val record = current.value()
                        if (record.state.enabled == entry.enabled && record.manifest.versionCode == entry.versionCode &&
                            record.dexSha256 == entry.dexSha256 && record.configSha256 == entry.configSha256) {
                            store.markAppliedGeneration(entry.id, requests.generation())
                        }
                    }
                }
            }
        }
        finish(app.getString(message))
    }

    private suspend fun finish(message: String) {
        val saved = withContext(Dispatchers.IO) { runCatching { requests.finish() }.isSuccess }
        mutableState.value = ApplyChangesState(message = if (saved) message else app.getString(R.string.apply_prepare_failed))
    }

    companion object {
        const val VERIFY_TIMEOUT_MS = 30_000L
        const val MAX_ATTEMPTS = 2
    }
}
