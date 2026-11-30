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
        RuntimeBootstrap runtime = RuntimeBootstrap.get();
        if (runtime == null) {
            Toast.makeText(this, "Runtime unavailable. Close TikTok and open it again.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        RestartResult result = runtime.restartCoordinator().requestManualRestart("Apply module changes");
        Toast.makeText(this, result.message(), Toast.LENGTH_LONG).show();
        finish();
    }
}
