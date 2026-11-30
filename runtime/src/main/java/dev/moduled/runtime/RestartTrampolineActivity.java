package dev.moduled.runtime;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Process;
import android.widget.Toast;

/** Relaunches the host from a foreground process which survives the old process. */
public final class RestartTrampolineActivity extends Activity {
    static final String EXTRA_PID = "dev.moduled.runtime.restartPid";
    private boolean restarted;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (restarted) return;
        restarted = true;
        Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
        int oldPid = getIntent().getIntExtra(EXTRA_PID, -1);
        if (launch == null || oldPid <= 0 || oldPid == Process.myPid()) {
            finishAndRemoveTask();
            return;
        }
        try {
            // This Activity is not exported. Both processes belong to the host UID.
            Process.killProcess(oldPid);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(launch);
        } catch (RuntimeException failure) {
            Toast.makeText(this, "Open TikTok again to apply module changes.", Toast.LENGTH_LONG).show();
        } finally {
            finishAndRemoveTask();
            Process.killProcess(Process.myPid());
        }
    }
}
