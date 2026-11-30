package dev.moduled.runtime;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class LaunchHealthMonitorTest {
    private final AtomicInteger calls = new AtomicInteger();

    private LaunchHealthMonitor monitor() {
        Application app = RuntimeEnvironment.getApplication();
        return new LaunchHealthMonitor(app, calls::incrementAndGet);
    }

    private void advance(long seconds) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds));
    }

    @Test public void onlyThirtySecondsOfForegroundMarksHealthyAndOnlyOnce() {
        LaunchHealthMonitor monitor = monitor();
        Activity activity = Robolectric.buildActivity(Activity.class).create().get();
        monitor.onActivityResumed(activity);
        advance(29);
        assertEquals(0, calls.get());
        advance(1);
        assertEquals(1, calls.get());
        monitor.onActivityResumed(activity);
        advance(60);
        assertEquals(1, calls.get());
    }

    @Test public void leavingForegroundCancelsTimerAndRequiresNewHealthyInterval() {
        LaunchHealthMonitor monitor = monitor();
        Activity activity = Robolectric.buildActivity(Activity.class).create().get();
        monitor.onActivityResumed(activity);
        advance(20);
        monitor.onActivityPaused(activity);
        advance(60);
        assertEquals(0, calls.get());
        monitor.onActivityResumed(activity);
        advance(29);
        assertEquals(0, calls.get());
        advance(1);
        assertEquals(1, calls.get());
    }

    @Test public void backgroundStartupAndDestroyedActivityNeverMarkHealthy() {
        LaunchHealthMonitor monitor = monitor();
        advance(60);
        assertEquals(0, calls.get());
        Activity activity = Robolectric.buildActivity(Activity.class).create().get();
        monitor.onActivityResumed(activity);
        monitor.onActivityDestroyed(activity);
        advance(60);
        assertEquals(0, calls.get());
    }

    @Test public void registrationObservesRealActivityLifecycle() {
        monitor().register();
        var controller = Robolectric.buildActivity(Activity.class).setup();
        advance(30);
        assertEquals(1, calls.get());
        controller.pause().stop().destroy();
    }
}
