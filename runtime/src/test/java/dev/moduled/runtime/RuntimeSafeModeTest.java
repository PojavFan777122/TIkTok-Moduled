package dev.moduled.runtime;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Application;
import android.app.NotificationManager;
import android.os.Looper;
import dev.moduled.core.ModulePaths;
import dev.moduled.core.Snapshot;
import dev.moduled.core.SnapshotCodec;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

/** Local Android simulation only: never crashes or restarts an installed host. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class RuntimeSafeModeTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private Thread.UncaughtExceptionHandler original;
    private Application app;
    private File root;
    private int delegated;

    @Before public void setUp() throws Exception {
        original = Thread.getDefaultUncaughtExceptionHandler();
        app = RuntimeEnvironment.getApplication();
        root = folder.newFolder("host");
        RuntimeBootstrap.resetForTest();
    }

    @After public void tearDown() {
        Thread.setDefaultUncaughtExceptionHandler(original);
        RuntimeBootstrap.resetForTest();
    }

    private RuntimeBootstrap launch() {
        RuntimeBootstrap.resetForTest();
        // Mimic a fresh process's OS handler rather than chaining simulated sessions.
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> delegated++);
        return RuntimeBootstrap.init(RuntimeOptions.builder(app).storageRoot(root).build());
    }

    private void simulateCrash() {
        Thread.getDefaultUncaughtExceptionHandler().uncaughtException(
                Thread.currentThread(), new IllegalStateException("simulated startup failure"));
    }

    @Test public void twoJavaCrashesPersistAndThirdBootstrapSkipsAllModules() throws Exception {
        RuntimeBootstrap first = launch();
        assertFalse(first.isSafeMode());
        simulateCrash();
        // Multiple uncaught callbacks from the same dying process count as one launch.
        simulateCrash();
        assertEquals(1, first.safeMode().policy().consecutiveCrashCount());
        assertNotNull(first.crashReporter().readLatest());

        RuntimeBootstrap second = launch();
        assertFalse(second.isSafeMode());
        assertEquals(1, second.safeMode().policy().consecutiveCrashCount());
        simulateCrash();

        String hash = "0".repeat(64);
        String snapshot = SnapshotCodec.encode(new Snapshot(1, System.currentTimeMillis(), Arrays.asList(
                new Snapshot.ModuleEntry("dev.moduled.region", 1, hash, hash, true),
                new Snapshot.ModuleEntry("dev.moduled.inapp", 1, hash, hash, true),
                new Snapshot.ModuleEntry("dev.moduled.always_on_banner", 1, hash, hash, true))));
        assertTrue(CachedSnapshotSource.persist(root, snapshot).isOk());
        RuntimeBootstrap third = launch();
        assertTrue(third.isSafeMode());
        assertTrue(third.moduleStates().isEmpty());
        assertNotNull(third.snapshotData());
        assertTrue(third.snapshotData().modules.isEmpty());
        assertEquals(3, third.snapshotData().snapshot.activeSortedById().size());
        assertEquals("Safe mode must not erase the user's module settings", snapshot,
                new String(Files.readAllBytes(ModulePaths.activeSnapshot(root.toPath())),
                        StandardCharsets.UTF_8));
        assertEquals(3, delegated);
    }

    @Test public void safeModeBootstrapNotifiesAndExplicitResetCancelsWarning() {
        File state = new File(ModulePaths.snapshotsDir(root.toPath()).toFile(), "safe-mode.state");
        RuntimeLog log = new RuntimeLog(new File(root, "seed.log"), app.getPackageName());
        SafeModeController seed = SafeModeController.create(state, log);
        seed.recordCrashEvent("first");
        seed.recordCrashEvent("second");
        RuntimeBootstrap runtime = launch();
        assertTrue(runtime.isSafeMode());
        var activity = Robolectric.buildActivity(Activity.class).setup();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        NotificationManager manager = app.getSystemService(NotificationManager.class);
        assertNotNull(Shadows.shadowOf(manager).getNotification(SafeModeNotifier.NOTIFICATION_ID));
        runtime.resetSafeMode("test recovery");
        assertFalse(runtime.isSafeMode());
        assertNull(Shadows.shadowOf(manager).getNotification(SafeModeNotifier.NOTIFICATION_ID));
        assertFalse(SafeModeController.create(state, log).isSafeModeActive());
        activity.pause().stop().destroy();
    }
}
