package dev.moduled.runtime;

import android.app.Application;
import android.util.Log;
import java.io.File;

/** Called from the host Application after attachBaseContext, before onCreate. */
public final class RuntimeEntryPoint {
    private RuntimeEntryPoint() { }

    public static void initialize(Application application) {
        try {
            String process = Application.getProcessName();
            if (process != null && !process.equals(application.getPackageName())) {
                return;
            }
            RuntimeBootstrap.init(RuntimeOptions.builder(application)
                    .storageRoot(new File(application.getFilesDir(), "tmoduled"))
                    .processName(process == null ? application.getPackageName() : process)
                    .mainProcess(true)
                    .hookBackend(new PineHookBackend())
                    .build());
        } catch (Throwable failure) {
            // Preserve host startup, but retain the actual failure for logcat.
            Log.e("TModules", "Runtime initialization failed", failure);
        }
    }
}
