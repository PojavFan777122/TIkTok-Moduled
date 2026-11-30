package dev.moduled.runtime;

import static org.junit.Assert.*;
import android.app.ActivityManager;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Process;
import dev.moduled.api.RestartResult;
import java.util.Collections;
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
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.shadows.ShadowProcess;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE)
public class RestartCoordinatorTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private Application app;
    private RuntimeLog log;
    private ComponentName launcher;

    @Before public void setUp() throws Exception {
        app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("tmoduled-restart", Context.MODE_PRIVATE).edit().clear().commit();
        ShadowProcess.setPid(42424);
        log = new RuntimeLog(folder.newFile("runtime.log"), app.getPackageName());
        setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);
    }

    private void setImportance(int importance) {
        ActivityManager.RunningAppProcessInfo process = new ActivityManager.RunningAppProcessInfo(
                app.getPackageName(), Process.myPid(), new String[] {app.getPackageName()});
        process.importance = importance;
        Shadows.shadowOf((ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE))
                .setProcesses(Collections.singletonList(process));
    }

    private void installLauncher() {
        launcher = new ComponentName(app.getPackageName(), "test.HostActivity");
        ShadowPackageManager pm = Shadows.shadowOf(app.getPackageManager());
        pm.addActivityIfNotPresent(launcher).exported = true;
        IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(Intent.CATEGORY_LAUNCHER);
        pm.addIntentFilterForActivity(launcher, filter);
        assertNotNull(app.getPackageManager().getLaunchIntentForPackage(app.getPackageName()));
    }

    private RestartCoordinator coordinator(Context context, boolean safeMode) {
        return new RestartCoordinator(context, new RestartRateLimiter(), log, safeMode);
    }

    @Test public void foregroundRequestStartsTrampolineWithoutKillingCallerPrematurely() {
        installLauncher();
        RestartResult result = coordinator(app, false).requestRestart("test", "config changed");
        assertEquals(result.message(), RestartResult.Status.SCHEDULED, result.status());
        Intent intent = Shadows.shadowOf(app).getNextStartedActivity();
        assertEquals(RestartTrampolineActivity.class.getName(), intent.getComponent().getClassName());
        assertEquals(Process.myPid(), intent.getIntExtra(RestartTrampolineActivity.EXTRA_PID, -1));
        assertFalse(ShadowProcess.wasKilled(Process.myPid()));
    }

    @Test public void safeModeAndBackgroundRequestsDoNotLaunchOrKillAnything() {
        installLauncher();
        assertEquals(RestartResult.Status.UNAVAILABLE,
                coordinator(app, true).requestRestart("test", "safe mode").status());
        setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_BACKGROUND);
        assertEquals(RestartResult.Status.MANUAL_REQUIRED,
                coordinator(app, false).requestRestart("test", "background").status());
        assertNull(Shadows.shadowOf(app).getNextStartedActivity());
        assertFalse(ShadowProcess.wasKilled(Process.myPid()));
    }

    @Test public void loopProtectionSurvivesCoordinatorRecreation() {
        installLauncher();
        for (int i = 0; i < 2; i++) {
            assertEquals(RestartResult.Status.SCHEDULED,
                    coordinator(app, false).requestRestart("test", "retry").status());
        }
        assertEquals(RestartResult.Status.RATE_LIMITED,
                coordinator(app, false).requestRestart("test", "loop").status());
    }

    @Test public void manualRestartsAreUnlimitedAndDoNotConsumeModuleBudget() {
        installLauncher();
        RestartCoordinator same = coordinator(app, false);
        for (int i = 0; i < 10; i++) {
            assertEquals(RestartResult.Status.SCHEDULED, same.requestManualRestart("edit " + i).status());
            assertNotNull(Shadows.shadowOf(app).getNextStartedActivity());
        }
        assertEquals(0, app.getSharedPreferences("tmoduled-restart", Context.MODE_PRIVATE)
                .getInt("requests", 0));
        assertEquals(RestartResult.Status.SCHEDULED, same.requestRestart("module", "first").status());
        assertEquals(RestartResult.Status.SCHEDULED, same.requestRestart("module", "second").status());
        assertEquals(RestartResult.Status.RATE_LIMITED, same.requestRestart("module", "third").status());
        assertEquals(RestartResult.Status.SCHEDULED, same.requestManualRestart("after limit").status());
    }

    @Test public void manualRestartsRemainAvailableInSafeModeWithoutClearingIt() {
        installLauncher();
        RestartCoordinator safe = coordinator(app, true);
        for (int i = 0; i < 4; i++) {
            assertEquals(RestartResult.Status.SCHEDULED, safe.requestManualRestart("manual").status());
        }
        assertEquals(RestartResult.Status.UNAVAILABLE, safe.requestRestart("module", "automatic").status());
    }

    @Test public void manualRestartStillRespectsAndroidLaunchRestrictions() {
        assertEquals(RestartResult.Status.MANUAL_REQUIRED,
                coordinator(app, false).requestManualRestart("no launcher").status());
        installLauncher();
        setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_BACKGROUND);
        assertEquals(RestartResult.Status.MANUAL_REQUIRED,
                coordinator(app, false).requestManualRestart("background").status());
        assertNull(Shadows.shadowOf(app).getNextStartedActivity());
        assertFalse(ShadowProcess.wasKilled(Process.myPid()));
    }

    @Test public void missingLauncherRequiresManualStart() {
        assertEquals(RestartResult.Status.MANUAL_REQUIRED,
                coordinator(app, false).requestRestart("test", "no launcher").status());
        assertNull(Shadows.shadowOf(app).getNextStartedActivity());
        assertFalse(ShadowProcess.wasKilled(Process.myPid()));
    }

    @Test public void deniedActivityLaunchDoesNotKillHost() {
        installLauncher();
        Context denied = new ContextWrapper(app) {
            @Override public void startActivity(Intent intent) { throw new SecurityException("denied"); }
        };
        assertEquals(RestartResult.Status.MANUAL_REQUIRED,
                coordinator(denied, false).requestRestart("test", "blocked").status());
        assertFalse(ShadowProcess.wasKilled(Process.myPid()));
    }

    @Test public void trampolineWaitsForResumeThenRelaunchesInFreshTask() {
        installLauncher();
        int oldPid = 43434;
        Intent request = new Intent(app, RestartTrampolineActivity.class)
                .putExtra(RestartTrampolineActivity.EXTRA_PID, oldPid);
        org.robolectric.android.controller.ActivityController<RestartTrampolineActivity> controller =
                Robolectric.buildActivity(RestartTrampolineActivity.class, request).create();
        assertFalse(ShadowProcess.wasKilled(oldPid));
        controller.start().resume();
        assertTrue(ShadowProcess.wasKilled(oldPid));
        Intent launch = Shadows.shadowOf(controller.get()).getNextStartedActivity();
        assertNotNull(launch);
        assertEquals(launcher, launch.getComponent());
        assertTrue((launch.getFlags() & Intent.FLAG_ACTIVITY_CLEAR_TASK) != 0);
    }

    @Test public void trampolineRejectsItsOwnPid() {
        installLauncher();
        Intent request = new Intent(app, RestartTrampolineActivity.class)
                .putExtra(RestartTrampolineActivity.EXTRA_PID, Process.myPid());
        RestartTrampolineActivity activity = Robolectric.buildActivity(RestartTrampolineActivity.class, request)
                .create().start().resume().get();
        assertTrue(activity.isFinishing());
        assertFalse(ShadowProcess.wasKilled(Process.myPid()));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    @Test public void externalRestartWithoutManagerCallerIsRejected() {
        RestartActivity activity = Robolectric.buildActivity(RestartActivity.class).create().start().resume().get();
        assertTrue(activity.isFinishing());
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        assertFalse(ShadowProcess.wasKilled(Process.myPid()));
    }
}
