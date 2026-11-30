package dev.moduled.runtime;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Toast;
import dev.moduled.api.RestartResult;

/** A foreground restart request authenticated by Android's activity result caller. */
public final class RestartActivity extends Activity {
    private boolean requested;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!"dev.moduled.manager".equals(getCallingPackage())) {
            finish();
            return;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isFinishing() || requested) return;
        requested = true;
        String request = getIntent().getStringExtra(dev.moduled.core.BridgeContract.KEY_APPLY_REQUEST);
        RuntimeBootstrap runtime = RuntimeBootstrap.get();
        if (runtime == null) {
            if (request == null) {
                Toast.makeText(this, "Runtime unavailable. Close TikTok and open it again.", Toast.LENGTH_LONG).show();
            }
            finish();
            return;
        }
        SnapshotData current = runtime.snapshotData();
        if (request != null && current != null && request.equals(current.applyRequest)) {
            // A cold launch has already loaded this request and reported its result.
            finish();
            try {
                android.content.Intent launch = getPackageManager().getLaunchIntentForPackage(getPackageName());
                if (launch != null) startActivity(launch);
            } catch (RuntimeException error) {
                runtime.log().log(RuntimeEvent.RESTART_REJECTED, "manager",
                        "Could not open host launcher: " + error.getMessage());
            }
            return;
        }
        RestartResult result = runtime.restartCoordinator().requestManualRestart("Apply module changes");
        if (request == null) Toast.makeText(this, result.message(), Toast.LENGTH_LONG).show();
        finish();
    }
}
