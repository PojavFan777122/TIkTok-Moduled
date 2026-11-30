package dev.moduled.runtime;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

/** Does not depend on any module, including the in-app manager disabled in safe mode. */
final class SafeModeNotifier implements Application.ActivityLifecycleCallbacks {
    static final String CHANNEL = "tmoduled-safe-mode";
    static final int NOTIFICATION_ID = 0x544d53;
    static final String TITLE = "TikTok Moduled: safe mode";
    static final String MESSAGE = "All modules are disabled for this launch. "
            + "Crash protection is active. Open recovery to review or exit safe mode.";
    private final Application application;
    private final RuntimeLog log;
    private boolean shown;

    SafeModeNotifier(Application application, RuntimeLog log) {
        this.application = application;
        this.log = log;
    }

    void register() {
        application.registerActivityLifecycleCallbacks(this);
    }

    static boolean postNotification(Context context) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(
                android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || !manager.areNotificationsEnabled()) return false;
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                "Module crash protection", NotificationManager.IMPORTANCE_HIGH));
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        if (channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE) {
            return false;
        }
        PendingIntent recovery = PendingIntent.getActivity(context, NOTIFICATION_ID,
                new Intent(context, SafeModeRecoveryActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        manager.notify(NOTIFICATION_ID, new Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(TITLE)
                .setContentText("Modules disabled. Tap for recovery.")
                .setStyle(new Notification.BigTextStyle().bigText(MESSAGE))
                .setContentIntent(recovery)
                .setAutoCancel(true)
                .build());
        return true;
    }

    static void cancel(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(NOTIFICATION_ID);
    }

    @Override public void onActivityResumed(Activity activity) {
        if (shown || activity instanceof RestartActivity
                || activity instanceof RestartTrampolineActivity) return;
        shown = true;
        application.unregisterActivityLifecycleCallbacks(this);
        activity.getWindow().getDecorView().post(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            try {
                if (postNotification(activity)) {
                    Toast.makeText(activity, "Safe mode: all modules are disabled.", Toast.LENGTH_LONG).show();
                    return;
                }
            } catch (RuntimeException error) {
                log.log(RuntimeEvent.SAFE_MODE_ACTIVE, null,
                        "Safe mode notification unavailable: " + error.getClass().getSimpleName());
            }
            // Android 13 permission denial or a muted channel must not hide crash protection.
            if (activity instanceof SafeModeRecoveryActivity) return;
            try {
                new AlertDialog.Builder(activity).setTitle(TITLE).setMessage(MESSAGE)
                        .setPositiveButton("Recovery", (dialog, which) -> activity.startActivity(
                                new Intent(activity, SafeModeRecoveryActivity.class)))
                        .setNegativeButton("Continue without modules", null).show();
            } catch (RuntimeException error) {
                log.log(RuntimeEvent.SAFE_MODE_ACTIVE, null, "Safe mode warning unavailable: " + error);
            }
        });
    }

    @Override public void onActivityCreated(Activity activity, Bundle state) {}
    @Override public void onActivityStarted(Activity activity) {}
    @Override public void onActivityPaused(Activity activity) {}
    @Override public void onActivityStopped(Activity activity) {}
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
    @Override public void onActivityDestroyed(Activity activity) {}
}
