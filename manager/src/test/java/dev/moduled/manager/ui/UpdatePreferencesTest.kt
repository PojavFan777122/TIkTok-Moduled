package dev.moduled.manager.ui

import android.os.Looper
import dev.moduled.manager.TModulesApplication
import dev.moduled.manager.repo.HttpFetcher
import dev.moduled.manager.storage.SettingsStore
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = TModulesApplication::class)
class UpdatePreferencesTest {
    private class Transport : HttpFetcher {
        val calls = AtomicInteger()
        override fun fetch(url: String, maxBytes: Long, timeoutMs: Int, maxRedirects: Int, cancel: BooleanArray?): ByteArray {
            calls.incrementAndGet()
            return "[]".toByteArray()
        }
        override fun fetchToFile(url: String, target: File, maxBytes: Long, timeoutMs: Int, maxRedirects: Int, cancel: BooleanArray?): Long =
            throw AssertionError("Checking must not download an APK")
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        fail("Update check did not finish")
    }

    @Test fun disablingAutomaticChecksPreservesManualChecksAndSixHourLimit() {
        val app = RuntimeEnvironment.getApplication() as TModulesApplication
        app.settings().setBoolean(SettingsStore.KEY_AUTO_CHECK_UPDATES, false)
        val transport = Transport()
        val model = UpdateViewModel(transport)
        model.attach(app)
        assertEquals(0, transport.calls.get())
        model.check(automatic = true)
        assertEquals(0, transport.calls.get())
        model.check()
        await { model.state.value.checked && !model.state.value.busy }
        assertEquals(1, transport.calls.get())
        app.settings().setBoolean(SettingsStore.KEY_AUTO_CHECK_UPDATES, true)
        val recreated = UpdateViewModel(transport)
        recreated.attach(app)
        assertEquals(1, transport.calls.get())
        recreated.check()
        await { recreated.state.value.checked && !recreated.state.value.busy }
        assertEquals(2, transport.calls.get())
    }
}
