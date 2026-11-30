package dev.moduled.manager.update;

import static org.junit.Assert.assertThrows;
import android.app.Application;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import java.io.IOException;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class)
public class UpdateApkVerifierTest {
    private PackageInfo info(String name, long version, int minSdk) {
        PackageInfo info = new PackageInfo();
        info.packageName = name;
        info.setLongVersionCode(version);
        info.applicationInfo = new ApplicationInfo();
        info.applicationInfo.minSdkVersion = minSdk;
        return info;
    }

    @Test public void acceptsHigherManagerVersionSupportedByDevice() throws Exception {
        UpdateApkVerifier.verifyPackage(info("dev.moduled.manager", 6, 28),
                info("dev.moduled.manager", 5, 28), 6, 28);
    }

    @Test public void rejectsDifferentPackageMissingMetadataAndUnsupportedAndroid() {
        PackageInfo installed = info("dev.moduled.manager", 5, 28);
        assertThrows(IOException.class, () -> UpdateApkVerifier.verifyPackage(null, installed, 6, 28));
        assertThrows(IOException.class, () -> UpdateApkVerifier.verifyPackage(info("other.app", 6, 28), installed, 6, 28));
        assertThrows(IOException.class, () -> UpdateApkVerifier.verifyPackage(info("dev.moduled.manager", 6, 29), installed, 6, 28));
    }

    @Test public void rejectsDowngradeSameVersionAndMetadataVersionMismatch() {
        PackageInfo installed = info("dev.moduled.manager", 5, 28);
        assertThrows(IOException.class, () -> UpdateApkVerifier.verifyPackage(info("dev.moduled.manager", 4, 28), installed, 4, 28));
        assertThrows(IOException.class, () -> UpdateApkVerifier.verifyPackage(info("dev.moduled.manager", 5, 28), installed, 5, 28));
        assertThrows(IOException.class, () -> UpdateApkVerifier.verifyPackage(info("dev.moduled.manager", 6, 28), installed, 7, 28));
    }

    @Test public void requiresExactlyTheInstalledSignerSet() throws Exception {
        Signature trusted = new Signature(new byte[]{1, 2});
        Signature foreign = new Signature(new byte[]{3, 4});
        UpdateApkVerifier.verifySigners(Set.of(trusted), new Signature[]{trusted});
        assertThrows(IOException.class, () -> UpdateApkVerifier.verifySigners(Set.of(foreign), new Signature[]{trusted}));
        assertThrows(IOException.class, () -> UpdateApkVerifier.verifySigners(Set.of(trusted, foreign), new Signature[]{trusted}));
        assertThrows(IOException.class, () -> UpdateApkVerifier.verifySigners(Set.of(), new Signature[]{}));
    }
}
