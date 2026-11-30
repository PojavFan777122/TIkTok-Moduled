package dev.moduled.manager.ui

import android.os.Bundle
import android.os.Looper
import dev.moduled.core.BridgeContract
import dev.moduled.manager.R
import dev.moduled.manager.TModulesApplication
import dev.moduled.manager.storage.ApplyRequestStore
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
    private val host = "com.zhiliaoapp.musically"

    private fun await(condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        fail("Apply changes did not reach the expected state")
    }

    private fun pending(attempts: Int): ApplyRequestStore {
        val store = ApplyRequestStore(app)
        store.begin(7, host, setOf("test.module"))
        repeat(attempts) { store.launched(System.currentTimeMillis() - 60_000) }
        return store
    }

    private fun report(store: ApplyRequestStore, safeMode: Boolean = false, loaded: Boolean = true) {
        val report = Bundle().apply {
            putString(BridgeContract.KEY_APPLY_REQUEST, store.requestId())
            putLong(BridgeContract.KEY_GENERATION, 7)
            putString(BridgeContract.KEY_SESSION_ID, "session")
            putString(BridgeContract.KEY_PROCESS_NAME, host)
            putBoolean(BridgeContract.KEY_SAFE_MODE, safeMode)
            putStringArrayList(BridgeContract.KEY_STARTED_MODULES,
                ArrayList(if (loaded) listOf("test.module") else emptyList()))
        }
        assertTrue(store.record(host, report))
    }

    @Test fun restoresUnlaunchedRequestWithoutPublishingAnotherGeneration() {
        pending(0)
        val model = ApplyChangesViewModel(app)
        assertTrue(model.state.value.busy)
        assertTrue(model.state.value.restartRequested)
    }

    @Test fun missingConfirmationSchedulesOneRetryAndThenStops() {
        pending(1)
        val first = ApplyChangesViewModel(app)
        await { first.state.value.restartRequested }
        assertTrue(first.state.value.busy)
        assertEquals(app.getString(R.string.apply_retrying), first.state.value.message)
        // Simulate the persisted second launch, then recreate the manager process.
        val store = ApplyRequestStore(app)
        store.launched(System.currentTimeMillis() - 60_000)
        val restored = ApplyChangesViewModel(app)
        await { !restored.state.value.busy }
        assertFalse(restored.state.value.restartRequested)
        assertEquals(app.getString(R.string.apply_unconfirmed), restored.state.value.message)
        assertFalse(store.pending())
    }

    @Test fun moduleFailureRetriesAndSafeModeStopsWithoutRetry() {
        val store = pending(1)
        report(store, loaded = false)
        val first = ApplyChangesViewModel(app)
        await { first.state.value.restartRequested }
        store.launched(System.currentTimeMillis())
        report(store, safeMode = true)
        val restored = ApplyChangesViewModel(app)
        await { !restored.state.value.busy }
        assertEquals(app.getString(R.string.apply_safe_mode), restored.state.value.message)
        assertFalse(restored.state.value.restartRequested)
    }

    @Test fun onlySuccessfulReceiptShowsSuccessAndClearsPendingRequest() {
        val store = pending(1)
        report(store)
        val model = ApplyChangesViewModel(app)
        await { !model.state.value.busy }
        assertEquals(app.getString(R.string.apply_success), model.state.value.message)
        assertFalse(store.pending())
        model.clearMessage(model.state.value.message!!)
        assertNull(model.state.value.message)
    }

    @Test fun absentTikTokDoesNotReportSuccessOrQueueARestart() {
        val model = ApplyChangesViewModel(app)
        model.apply()
        await { !model.state.value.busy }
        assertEquals(app.getString(R.string.modules_restart_not_installed), model.state.value.message)
        assertFalse(model.state.value.restartRequested)
    }
}
