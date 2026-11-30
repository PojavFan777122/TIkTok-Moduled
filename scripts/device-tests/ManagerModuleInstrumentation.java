package dev.moduled.devicetests;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import dev.moduled.core.Hashing;
import dev.moduled.core.Result;
import dev.moduled.core.Snapshot;
import dev.moduled.manager.BundledModules;
import dev.moduled.manager.TModulesApplication;
import dev.moduled.manager.storage.InstallOutcome;
import dev.moduled.manager.storage.ModuleRecord;
import dev.moduled.manager.storage.ModuleStore;
import dev.moduled.manager.storage.SnapshotStore;
import dev.moduled.manager.ui.HostRestartController;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Arrays;

/** Uses the manager's production installer; never writes module DEX directly. */
public final class ManagerModuleInstrumentation extends Instrumentation {
    private String action;
    @Override public void onCreate(Bundle args) {
        action = args == null ? "update-region" : args.getString("action", "update-region");
        super.onCreate(args);
        start();
    }

    private static <T> T require(Result<T> result) {
        if (!result.isOk()) throw new AssertionError(result.errorCode() + ": " + result.errorMessage());
        return result.value();
    }

    @Override public void onStart() {
        Bundle output = new Bundle();
        try {
            if ("restart-host".equals(action)) {
                Intent launch = getTargetContext().getPackageManager()
                        .getLaunchIntentForPackage(getTargetContext().getPackageName());
                if (launch == null) throw new AssertionError("Manager launcher unavailable");
                Activity activity = startActivitySync(launch);
                HostRestartController.Result[] result = new HostRestartController.Result[1];
                runOnMainSync(() -> result[0] = HostRestartController.restart(activity));
                if (result[0].status != HostRestartController.Status.LAUNCHED) {
                    throw new AssertionError("Restart request failed: " + result[0].status + "; " + result[0].detail);
                }
                // Keep the caller alive while the host authenticates getCallingPackage().
                android.os.SystemClock.sleep(5000);
                output.putString("stream", "PASS manager HostRestartController: " + result[0].status
                        + "; host=" + result[0].packageName + "\n");
                finish(Activity.RESULT_OK, output);
                return;
            }
            if (!"update-region".equals(action)) throw new AssertionError("Unknown action: " + action);
            TModulesApplication app = (TModulesApplication) getTargetContext().getApplicationContext();
            ModuleStore modules = new ModuleStore(app.modulesRoot());
            String id = "dev.moduled.region";
            byte[] config = require(modules.readConfig(id));
            ModuleRecord before = require(modules.get(id));
            InstallOutcome installed = require(BundledModules.install(app, app, "region-module.zip", true, false));
            ModuleRecord after = require(modules.get(id));
            if (after.manifest.versionCode != 3) throw new AssertionError("Expected region v3");
            if (!installed.update) throw new AssertionError("Expected an update of the installed module");
            if (!Arrays.equals(config, require(modules.readConfig(id)))) throw new AssertionError("Saved config changed");
            if (before.state.enabled != after.state.enabled) throw new AssertionError("Enabled state changed");
            SnapshotStore snapshots = new SnapshotStore(app.storageRoot());
            Snapshot next = require(snapshots.buildNext(modules));
            require(snapshots.publish(next));
            output.putString("stream", "PASS manager BundledModules.install: region "
                    + before.manifest.versionCode + " -> " + after.manifest.versionCode
                    + "; enabled=" + after.state.enabled + "; config preserved sha256=" + Hashing.sha256Hex(config)
                    + "; published generation=" + next.generation + "\n");
            finish(Activity.RESULT_OK, output);
        } catch (Throwable failure) {
            StringWriter trace = new StringWriter();
            failure.printStackTrace(new PrintWriter(trace));
            output.putString("stream", "FAIL: " + trace);
            finish(Activity.RESULT_CANCELED, output);
        }
    }
}
