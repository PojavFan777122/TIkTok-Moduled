package dev.moduled.manager.ui;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import dev.moduled.patcher.RuntimePayload;
import java.io.File;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Detects an installed TikTok patched with TModules, not just any TikTok APK. */
public final class PatchedTikTokStatus {
    public enum State { INSTALLED, MISSING, UNKNOWN }

    private static final String[] PACKAGES = {
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill"
    };

    private PatchedTikTokStatus() {
    }

    /** Disk and package-manager work; call off the main thread. */
    public static State read(Context context) {
        boolean unreadable = false;
        for (String packageName : PACKAGES) {
            try {
                ApplicationInfo info = context.getPackageManager().getApplicationInfo(packageName, 0);
                if (info.sourceDir == null || info.sourceDir.isEmpty()) {
                    unreadable = true;
                } else if (isPatchedApk(new File(info.sourceDir))) {
                    return State.INSTALLED;
                }
            } catch (PackageManager.NameNotFoundException ignored) {
                // Absence is expected. Other variants may still be installed.
            } catch (IOException | RuntimeException e) {
                unreadable = true;
            }
        }
        return unreadable ? State.UNKNOWN : State.MISSING;
    }

    /** Returns the supported installed package whose APK contains TModules markers. */
    public static String findPatchedPackage(Context context) {
        for (String packageName : PACKAGES) {
            try {
                ApplicationInfo info = context.getPackageManager().getApplicationInfo(packageName, 0);
                if (info.sourceDir != null && !info.sourceDir.isEmpty()
                        && isPatchedApk(new File(info.sourceDir))) {
                    return packageName;
                }
            } catch (PackageManager.NameNotFoundException ignored) {
                // Try the other supported package.
            } catch (IOException | RuntimeException ignored) {
                // An unreadable APK is not a launchable patched host.
            }
        }
        return null;
    }

    static boolean isPatchedApk(File apk) throws IOException {
        try (ZipFile zip = new ZipFile(apk)) {
            ZipEntry marker = zip.getEntry(RuntimePayload.ENTRY_MARKER);
            ZipEntry adapter = zip.getEntry(RuntimePayload.ENTRY_ADAPTER);
            return marker != null && !marker.isDirectory()
                    && adapter != null && !adapter.isDirectory();
        }
    }
}
