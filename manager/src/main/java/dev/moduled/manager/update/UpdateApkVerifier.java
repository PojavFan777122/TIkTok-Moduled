package dev.moduled.manager.update;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import com.android.apksig.ApkVerifier;
import java.io.File;
import java.io.IOException;
import java.security.cert.CertificateEncodingException;
import java.util.HashSet;
import java.util.Set;

/** A different package/key must never turn a manager update into a reinstall. */
public final class UpdateApkVerifier {
    private UpdateApkVerifier() { }

    public static void verify(Context context, File apk, UpdateClient.Release release) throws IOException {
        if (apk.length() != release.sizeBytes || !UpdateClient.sha256(apk).equals(release.sha256)) {
            throw new IOException("Update APK changed after download");
        }
        PackageManager pm = context.getPackageManager();
        PackageInfo incoming = pm.getPackageArchiveInfo(apk.getAbsolutePath(), 0);
        try {
            PackageInfo installed = pm.getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
            verifyPackage(incoming, installed, release.versionCode, Build.VERSION.SDK_INT);
            ApkVerifier.Result verified = new ApkVerifier.Builder(apk)
                    .setMinCheckedPlatformVersion(Build.VERSION.SDK_INT)
                    .setMaxCheckedPlatformVersion(Build.VERSION.SDK_INT).build().verify();
            if (!verified.isVerified() || installed.signingInfo == null) {
                throw new IOException("Update APK signature could not be verified");
            }
            Set<Signature> actual = new HashSet<>();
            for (java.security.cert.X509Certificate certificate : verified.getSignerCertificates()) {
                actual.add(new Signature(certificate.getEncoded()));
            }
            verifySigners(actual, installed.signingInfo.getApkContentsSigners());
        } catch (PackageManager.NameNotFoundException | CertificateEncodingException
                 | com.android.apksig.apk.ApkFormatException | java.security.NoSuchAlgorithmException
                 | RuntimeException e) {
            throw new IOException("Could not verify manager update", e);
        }
    }

    static void verifyPackage(PackageInfo incoming, PackageInfo installed, long expectedVersion, int platform) throws IOException {
        if (incoming == null || !installed.packageName.equals(incoming.packageName)) {
            throw new IOException("This APK is not a manager update");
        }
        if (incoming.getLongVersionCode() != expectedVersion
                || incoming.getLongVersionCode() <= installed.getLongVersionCode()) {
            throw new IOException("Update APK has an unexpected version");
        }
        if (incoming.applicationInfo == null || incoming.applicationInfo.minSdkVersion > platform) {
            throw new IOException("This update requires a newer Android version");
        }
    }

    static void verifySigners(Set<Signature> actual, Signature[] installed) throws IOException {
        Set<Signature> expected = new HashSet<>(java.util.Arrays.asList(installed));
        if (expected.isEmpty() || !actual.equals(expected)) {
            throw new IOException("Update uses a different signing key. Your installed app and data were kept.");
        }
    }
}
