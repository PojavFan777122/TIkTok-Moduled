package dev.moduled.manager.bridge;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Binder;
import dev.moduled.core.BridgeContract;
import dev.moduled.core.ModuleId;
import dev.moduled.core.Result;
import java.io.File;
import java.io.IOException;
import java.util.zip.ZipFile;

/**
 * Проверка вызывающей стороны моста (ТЗ §20.2).
 *
 * <p>Для каждой чувствительной операции проверяются UID вызывающего, его пакет и
 * наличие маркеров TModules в установленном APK. Патчер переподписывает host
 * своим сохранённым ключом, поэтому сертификат host отличается от сертификата
 * менеджера и не может использоваться как единственная проверка.</p>
 */
public final class BridgeGuard {

    private static final String[] PATCHED_HOST_PACKAGES = {
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill"
    };
    private static final String PLATFORM_MARKER = "assets/tmoduled/platform.marker";
    private static final String ADAPTER_METADATA = "assets/tmoduled/adapter.json";

    private BridgeGuard() {
    }

    public static Result<String> verifyCaller(Context context, String callingPackage) {
        int callingUid = Binder.getCallingUid();
        if (callingUid == android.os.Process.myUid()) {
            return Result.ok(context.getPackageName());
        }
        if (callingPackage == null || callingPackage.isEmpty()) {
            return Result.fail("BRIDGE_NO_CALLER", "Calling package unknown");
        }
        PackageManager pm = context.getPackageManager();
        String[] packages = pm.getPackagesForUid(callingUid);
        boolean uidMatches = false;
        if (packages != null) {
            for (String candidate : packages) {
                if (callingPackage.equals(candidate)) {
                    uidMatches = true;
                    break;
                }
            }
        }
        if (!uidMatches) {
            return Result.fail("BRIDGE_UID_MISMATCH",
                    "Package " + callingPackage + " does not match caller UID " + callingUid);
        }
        if (!isPatchedHost(context, callingPackage)) {
            return Result.fail("BRIDGE_HOST_NOT_PATCHED",
                    "The calling package is not a supported APK patched with TModules");
        }
        return Result.ok(callingPackage);
    }

    /** The host is re-signed by the patcher's persistent key, not the manager key. */
    static boolean isPatchedHost(Context context, String packageName) {
        boolean known = false;
        for (String candidate : PATCHED_HOST_PACKAGES) {
            if (candidate.equals(packageName)) {
                known = true;
                break;
            }
        }
        if (!known) {
            return false;
        }
        try {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(packageName, 0);
            if (info.sourceDir == null || info.sourceDir.isEmpty()) {
                return false;
            }
            try (ZipFile apk = new ZipFile(new File(info.sourceDir))) {
                return apk.getEntry(PLATFORM_MARKER) != null
                        && apk.getEntry(ADAPTER_METADATA) != null;
            }
        } catch (PackageManager.NameNotFoundException | IOException | RuntimeException ignored) {
            return false;
        }
    }

    /**
     * Проверяет параметр пути: мост не выбирает произвольный файл из
     * IPC-параметра (§20.2), а строит путь из валидированного ID модуля.
     */
    public static Result<String> verifyModuleId(String moduleId) {
        if (!ModuleId.isValid(moduleId)) {
            return Result.fail("BRIDGE_BAD_MODULE_ID",
                    "Invalid module ID in bridge request: " + moduleId);
        }
        return Result.ok(moduleId);
    }

    /** Разрешён только режим чтения: запись через мост не предусмотрена. */
    public static Result<Void> verifyReadOnly(String mode) {
        if (mode == null || !mode.contains("r") || mode.contains("w") || mode.contains("a")) {
            return Result.fail("BRIDGE_MODE_NOT_ALLOWED",
                    "Bridge provides read-only files; requested mode: " + mode);
        }
        return Result.ok(null);
    }

    public static String authority() {
        return BridgeContract.AUTHORITY;
    }
}
