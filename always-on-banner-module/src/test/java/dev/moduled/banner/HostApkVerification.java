package dev.moduled.banner;

import java.io.File;
import java.util.Set;

/** Optional local check against a real APK; does not launch or contact an Android device. */
public final class HostApkVerification {
    public static void main(String[] args) throws Exception {
        Set<String> readers = DexReaderDiscovery.findInApk(new File(args[0]));
        if (readers.size() != 1) {
            throw new IllegalStateException("Expected one experiment reader, found: " + readers);
        }
        System.out.println("Compatible experiment reader found by DEX structure: " + readers);
        System.out.println("Static metadata verification only; ART hooks and profile UI were not tested.");
    }
}
