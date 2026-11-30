package dev.moduled.runtime;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import dev.moduled.core.BridgeContract;
import java.util.ArrayList;
import java.util.List;

/** Confirms completed onLoad calls, never just a successful bridge fetch. */
final class LoadReporter {
    static void report(Context context, SnapshotData data, List<ModuleRuntimeState> states,
                       String session, String process, boolean safeMode) {
        if (data == null || data.applyRequest == null) return;
        Bundle report = new Bundle();
        report.putString(BridgeContract.KEY_APPLY_REQUEST, data.applyRequest);
        report.putLong(BridgeContract.KEY_GENERATION, data.snapshot.generation);
        report.putString(BridgeContract.KEY_SESSION_ID, session);
        report.putString(BridgeContract.KEY_PROCESS_NAME, process);
        report.putBoolean(BridgeContract.KEY_SAFE_MODE, safeMode);
        ArrayList<String> started = new ArrayList<>();
        for (ModuleRuntimeState state : states) {
            if (state.state == ModuleRuntimeState.State.STARTED) started.add(state.moduleId);
        }
        report.putStringArrayList(BridgeContract.KEY_STARTED_MODULES, started);
        try {
            context.getContentResolver().call(Uri.parse("content://" + BridgeContract.AUTHORITY),
                    BridgeContract.METHOD_REPORT_LOAD, null, report);
        } catch (RuntimeException ignored) {
            // Reporting must never prevent TikTok from starting; the manager will time out.
        }
    }
}
