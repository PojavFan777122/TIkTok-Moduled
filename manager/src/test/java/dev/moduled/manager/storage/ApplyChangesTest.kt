package dev.moduled.manager.storage

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import dev.moduled.manager.R
import dev.moduled.manager.TModulesApplication
import dev.moduled.manager.ui.ApplyChangesViewModel
import dev.moduled.manager.ui.HostRestartController
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = TModulesApplication::class)
class ApplyChangesTest {
    private val app get() = RuntimeEnvironment.getApplication() as TModulesApplication

    private fun await(condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        fail("Apply changes did not reach the expected state")
    }

    @Test fun firstApplyClearsPendingForEnabledAndDisabledModulesAndLaterChangesBecomePending() {
        app.settings().setBoolean(SettingsStore.KEY_RESTART_AFTER_APPLY, false)
        val modules = ModuleStore(app.modulesRoot())
        val packages = java.io.File(app.cacheDir, "packages").apply { mkdirs() }
        for (id in listOf("test.enabled", "test.disabled")) {
            val archive = TestModulePackage.buildValid(packages, "$id.zip", id, "1.0", 1)
            assertTrue(modules.install(InstallRequest.fromFile(archive).build()).isOk)
            assertTrue(modules.get(id).value().pendingApply(0))
        }
        assertTrue(modules.setEnabled("test.enabled", true).isOk)
        val config = "country=JP".toByteArray()
        assertTrue(modules.writeConfig("test.enabled", config).isOk)
        val model = ApplyChangesViewModel(app, SavedStateHandle())
        model.apply()
        await { !model.state.value.busy }
        assertEquals(app.getString(R.string.apply_saved), model.state.value.message)
        assertFalse(model.state.value.restartRequested)
        val generation = SnapshotStore(app.storageRoot()).currentGeneration()
        assertTrue(generation > 0)
        for (record in ModuleStore(app.modulesRoot()).list().value()) assertFalse(record.pendingApply(generation))
        assertArrayEquals(config, modules.readConfig("test.enabled").value())
        assertTrue(modules.get("test.enabled").value().state.enabled)
        assertTrue(modules.writeConfig("test.enabled", "country=US".toByteArray()).isOk)
        assertTrue(modules.get("test.enabled").value().pendingApply(generation))
        assertFalse(modules.get("test.disabled").value().pendingApply(generation))
        model.apply()
        await { !model.state.value.busy }
        val next = SnapshotStore(app.storageRoot()).currentGeneration()
        assertEquals(generation + 1, next)
        assertFalse(modules.get("test.enabled").value().pendingApply(next))
        assertFalse(modules.get("test.disabled").value().pendingApply(next))
        assertTrue(modules.setEnabled("test.enabled", false).isOk)
        assertTrue(modules.get("test.enabled").value().pendingApply(next))
    }

    @Test fun restartCompletesImmediatelyWithoutReceiptOrRetryAndIsConsumedOnce() {
        val host = "com.zhiliaoapp.musically"
        val launcher = ComponentName(host, "test.HostActivity")
        shadowOf(app.packageManager).apply {
            addActivityIfNotPresent(launcher).exported = true
            addIntentFilterForActivity(launcher, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        }
        val saved = SavedStateHandle(mapOf("host" to host, "generation" to 3L))
        val model = ApplyChangesViewModel(app, saved)
        var launches = 0
        val launch: (String, Long) -> HostRestartController.Result = { pkg, generation ->
            launches++
            assertEquals(3L, generation)
            HostRestartController.restart(app, pkg, generation)
        }
        model.restart(launch)
        assertEquals(1, launches)
        assertFalse(model.state.value.busy)
        assertFalse(model.state.value.restartRequested)
        assertEquals(app.getString(R.string.apply_restart_requested), model.state.value.message)
        model.restart(launch)
        assertEquals(1, launches)
        assertFalse(ApplyChangesViewModel(app, saved).state.value.restartRequested)
    }

    @Test fun upgradingDiscardsLegacyPendingVerification() {
        val prefs = app.getSharedPreferences("apply-changes", 0)
        prefs.edit().putBoolean("pending", true).putInt("attempts", 1).commit()
        val model = ApplyChangesViewModel(app, SavedStateHandle())
        assertFalse(model.state.value.busy)
        assertFalse(model.state.value.restartRequested)
        assertTrue(prefs.all.isEmpty())
    }

    @Test fun absentTikTokDoesNotPublishOrQueueARestart() {
        val model = ApplyChangesViewModel(app, SavedStateHandle())
        model.apply()
        await { !model.state.value.busy }
        assertEquals(app.getString(R.string.modules_restart_not_installed), model.state.value.message)
        assertFalse(model.state.value.restartRequested)
        assertEquals(0L, SnapshotStore(app.storageRoot()).currentGeneration())
    }

    @Test fun failedRestartEndsWithoutRetry() {
        val saved = SavedStateHandle(mapOf("host" to "missing.host", "generation" to 1L))
        val model = ApplyChangesViewModel(app, saved)
        model.restart { _, generation -> HostRestartController.restart(app, null, generation) }
        assertFalse(model.state.value.busy)
        assertFalse(model.state.value.restartRequested)
        assertEquals(app.getString(R.string.modules_restart_not_installed), model.state.value.message)
        model.clearMessage(model.state.value.message!!)
        assertNull(model.state.value.message)
    }
}
