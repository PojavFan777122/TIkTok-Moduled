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
        long generation = getIntent().getLongExtra(dev.moduled.core.BridgeContract.KEY_GENERATION, 0L);
        RuntimeBootstrap runtime = RuntimeBootstrap.get();
        if (runtime == null) {
            if (generation <= 0) {
                Toast.makeText(this, "Runtime unavailable. Close TikTok and open it again.", Toast.LENGTH_LONG).show();
            }
            finish();
            return;
        }
        SnapshotData current = runtime.snapshotData();
        if (generation > 0 && current != null && !current.stale && generation == current.snapshot.generation) {
            // A cold launch already read these changes; avoid an unnecessary second launch.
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
        if (generation <= 0) Toast.makeText(this, result.message(), Toast.LENGTH_LONG).show();
        finish();
    }
}
