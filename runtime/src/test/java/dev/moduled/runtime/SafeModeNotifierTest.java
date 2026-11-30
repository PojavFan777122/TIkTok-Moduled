package dev.moduled.runtime;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.os.Looper;
import java.io.File;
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
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class SafeModeNotifierTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private Application app() { return RuntimeEnvironment.getApplication(); }
    private NotificationManager manager() { return app().getSystemService(NotificationManager.class); }

    @Test public void notificationHasRecoveryIntentAndCanBeCancelled() {
        assertTrue(SafeModeNotifier.postNotification(app()));
        Notification notification = Shadows.shadowOf(manager()).getNotification(SafeModeNotifier.NOTIFICATION_ID);
        assertNotNull(notification);
        assertEquals(SafeModeNotifier.TITLE, notification.extras.getString(Notification.EXTRA_TITLE));
        assertTrue(notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
                .contains("All modules are disabled"));
        assertEquals(SafeModeRecoveryActivity.class.getName(),
                Shadows.shadowOf(notification.contentIntent).getSavedIntent().getComponent().getClassName());
        assertEquals(NotificationManager.IMPORTANCE_HIGH,
                manager().getNotificationChannel(SafeModeNotifier.CHANNEL).getImportance());
        SafeModeNotifier.cancel(app());
        assertNull(Shadows.shadowOf(manager()).getNotification(SafeModeNotifier.NOTIFICATION_ID));
    }

    @Test public void disabledNotificationsAreReportedAsUnavailable() {
        Shadows.shadowOf(manager()).setNotificationsEnabled(false);
        assertFalse(SafeModeNotifier.postNotification(app()));
        assertNull(Shadows.shadowOf(manager()).getNotification(SafeModeNotifier.NOTIFICATION_ID));
    }

    @Test public void mutedChannelIsNotOverridden() {
        manager().createNotificationChannel(new NotificationChannel(SafeModeNotifier.CHANNEL,
                "Muted", NotificationManager.IMPORTANCE_NONE));
        assertFalse(SafeModeNotifier.postNotification(app()));
    }

    @Test public void blockedNotificationsShowRecoveryDialogOnlyOnce() throws Exception {
        Shadows.shadowOf(manager()).setNotificationsEnabled(false);
        RuntimeLog log = new RuntimeLog(new File(folder.getRoot(), "runtime.log"), app().getPackageName());
        SafeModeNotifier notifier = new SafeModeNotifier(app(), log);
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        notifier.onActivityResumed(activity);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        assertTrue(dialog.isShowing());
        assertEquals(SafeModeNotifier.MESSAGE, Shadows.shadowOf(dialog).getMessage().toString());
        dialog.dismiss();
        notifier.onActivityResumed(activity);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertSame(dialog, ShadowAlertDialog.getLatestAlertDialog());
        assertFalse(dialog.isShowing());
    }
}
