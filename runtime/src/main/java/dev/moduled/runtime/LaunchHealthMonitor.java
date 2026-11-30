package dev.moduled.runtime;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import java.util.HashSet;
import java.util.Set;

/** A launch is healthy only after an Activity stays in the foreground for 30 seconds. */
final class LaunchHealthMonitor implements Application.ActivityLifecycleCallbacks {
    static final long HEALTHY_FOREGROUND_MS = 30_000L;
    private final Application application;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<Activity> resumed = new HashSet<>();
    private final Runnable healthy;
    private boolean completed;

    LaunchHealthMonitor(Application application, Runnable onHealthy) {
        this.application = application;
        healthy = () -> {
            if (completed || resumed.isEmpty()) return;
            completed = true;
            onHealthy.run();
            application.unregisterActivityLifecycleCallbacks(this);
            resumed.clear();
        };
    }

    void register() {
        application.registerActivityLifecycleCallbacks(this);
    }

    @Override public void onActivityResumed(Activity activity) {
        if (completed || activity instanceof RestartActivity
                || activity instanceof RestartTrampolineActivity
                || activity instanceof SafeModeRecoveryActivity) return;
        boolean wasEmpty = resumed.isEmpty();
        resumed.add(activity);
        if (wasEmpty) handler.postDelayed(healthy, HEALTHY_FOREGROUND_MS);
    }

    @Override public void onActivityPaused(Activity activity) {
        resumed.remove(activity);
        if (resumed.isEmpty()) handler.removeCallbacks(healthy);
    }

    @Override public void onActivityDestroyed(Activity activity) { onActivityPaused(activity); }
    @Override public void onActivityCreated(Activity activity, Bundle state) {}
    @Override public void onActivityStarted(Activity activity) {}
    @Override public void onActivityStopped(Activity activity) {}
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
}
