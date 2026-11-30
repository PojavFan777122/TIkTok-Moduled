package dev.moduled.manager.ui;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import dev.moduled.manager.R;

/** Starts the patched host and exposes Android's manual force-stop fallback. */
public final class HostRestartController {

    public enum Status { LAUNCHED, NOT_INSTALLED, NO_LAUNCHER, FAILED }

    public static final class Result {
        public final Status status;
        public final String packageName;
        public final String detail;

        private Result(Status status, String packageName, String detail) {
            this.status = status;
            this.packageName = packageName;
            this.detail = detail;
        }
    }

    private HostRestartController() {
    }

    /**
     * Best-effort restart for a normal Android app. A normal app cannot
     * force-stop another foreground process, so the fallback is stated instead
     * of reporting a fake successful restart.
     */
    public static Result restart(Context context) {
        String packageName = PatchedTikTokStatus.findPatchedPackage(context);
        return restart(context, packageName, null);
    }

    public static Result restart(Context context, String packageName, String applyRequest) {
        if (packageName == null) {
            return new Result(Status.NOT_INSTALLED, null, null);
        }
        try {
            Intent restart = new Intent().setComponent(new ComponentName(packageName,
                    "dev.moduled.runtime.RestartActivity"))
                    .putExtra(dev.moduled.core.BridgeContract.KEY_APPLY_REQUEST, applyRequest);
            if (context instanceof Activity
                    && context.getPackageManager().resolveActivity(restart, 0) != null) {
                ((Activity) context).startActivityForResult(restart, 7301);
                return new Result(Status.LAUNCHED, packageName, null);
            }
            Intent launch = context.getPackageManager().getLaunchIntentForPackage(packageName);
            if (launch == null) {
                return new Result(Status.NO_LAUNCHER, packageName, null);
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            context.startActivity(launch);
            return new Result(Status.LAUNCHED, packageName, null);
        } catch (RuntimeException error) {
            return new Result(Status.FAILED, packageName,
                    error.getMessage());
        }
    }

    public static String message(Context context, Result result) {
        switch (result.status) {
            case LAUNCHED:
                return context.getString(R.string.modules_restart_launched);
            case NOT_INSTALLED:
                return context.getString(R.string.modules_restart_not_installed);
            case NO_LAUNCHER:
                return context.getString(R.string.modules_restart_no_launcher);
            case FAILED:
            default:
                return context.getString(R.string.modules_restart_failed,
                        result.detail == null ? "unknown error" : result.detail);
        }
    }

    /** Opens the system page where the user can perform the guaranteed force-stop. */
    public static boolean openAppSettings(Context context, String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return false;
        }
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + packageName));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static boolean openPatchedHostSettings(Context context) {
        return openAppSettings(context, PatchedTikTokStatus.findPatchedPackage(context));
    }
}
