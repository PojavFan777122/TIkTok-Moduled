package dev.moduled.ads;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.jf.dexlib2.AccessFlags;
import org.jf.dexlib2.Opcodes;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.iface.ClassDef;
import org.jf.dexlib2.iface.Field;
import org.jf.dexlib2.iface.Method;

/** Optional static acceptance against an actual APK; makes no changes to it. */
public final class HostApkVerification {
    private static final String CARD = "com.ss.android.ugc.aweme.search.pages.result.topsearch.core.model.SearchMixFeed";

    public static void main(String[] args) throws Exception {
        File apk = new File(args[0]);
        Set<String> targets = Set.of(AdBlockModule.AWEME, AdBlockModule.FEED, AdBlockModule.SEARCH,
                CARD, AdBlockModule.SETTINGS, AdBlockModule.GSON, AdBlockModule.TYPE_ADAPTER,
                AdBlockModule.REFLECTIVE_ADAPTER, AdBlockModule.COLLECTION_ADAPTER);
        Map<String, ClassDef> found = new LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(apk)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (!entry.getName().matches("classes(?:[0-9]+)?\\.dex")) continue;
                try (InputStream in = zip.getInputStream(entry)) {
                    DexBackedDexFile dex = new DexBackedDexFile(Opcodes.getDefault(), in.readAllBytes());
                    for (ClassDef type : dex.getClasses()) {
                        String name = type.getType().substring(1, type.getType().length() - 1).replace('/', '.');
                        if (targets.contains(name)) {
                            if (found.put(name, type) != null) throw new IllegalStateException("Duplicate target " + name);
                            System.out.println(entry.getName() + ": " + name);
                        }
                    }
                }
            }
        }
        if (!found.keySet().equals(targets)) {
            throw new IllegalStateException("Missing targets: " + difference(targets, found.keySet()));
        }
        requireMethod(found.get(AdBlockModule.AWEME), "isAd", "Z");
        requireField(found.get(AdBlockModule.AWEME), "_isAd", "Z");
        requireField(found.get(AdBlockModule.FEED), "items", "Ljava/util/List;");
        requireField(found.get(AdBlockModule.SEARCH), "mItems", "Ljava/util/List;");
        requireMethod(found.get(AdBlockModule.FEED), "getItems", "Ljava/util/List;");
        requireMethod(found.get(AdBlockModule.FEED), "setItems", "V", "Ljava/util/List;");
        requireMethod(found.get(CARD), "getAweme", "L" + AdBlockModule.AWEME.replace('.', '/') + ";");
        for (String name : List.of("getPreciseAd", "getAiAdCard")) {
            require(any(found.get(CARD), m -> m.getName().equals(name)
                    && m.getParameterTypes().isEmpty() && m.getReturnType().startsWith("L")), "No search marker " + name);
        }
        require(any(found.get(AdBlockModule.SETTINGS), m ->
                AccessFlags.STATIC.isSet(m.getAccessFlags()) && m.getReturnType().equals("Z")
                && m.getParameterTypes().equals(List.of("Ljava/lang/String;", "Z"))), "No boolean SettingsManager reader");
        String readerArgument = null;
        for (Method method : found.get(AdBlockModule.TYPE_ADAPTER).getMethods()) {
            if (method.getName().equals("read") && method.getParameterTypes().size() == 1
                    && method.getReturnType().equals("Ljava/lang/Object;")
                    && AccessFlags.ABSTRACT.isSet(method.getAccessFlags())) {
                require(readerArgument == null, "Ambiguous TypeAdapter.read");
                readerArgument = method.getParameterTypes().get(0).toString();
            }
        }
        require(readerArgument != null, "No TypeAdapter.read");
        final String parameter = readerArgument;
        for (String name : List.of(AdBlockModule.REFLECTIVE_ADAPTER, AdBlockModule.COLLECTION_ADAPTER)) {
            require(any(found.get(name), m -> m.getName().equals("read")
                    && m.getParameterTypes().equals(List.of(parameter))
                    && !AccessFlags.ABSTRACT.isSet(m.getAccessFlags())
                    && !AccessFlags.BRIDGE.isSet(m.getAccessFlags())), "No concrete adapter reader: " + name);
        }
        require(any(found.get(AdBlockModule.GSON), m -> m.getReturnType().equals("Ljava/lang/Object;")
                && m.getParameterTypes().size() == 2
                && m.getParameterTypes().get(1).equals("Ljava/lang/reflect/Type;")), "No typed Gson entrypoint");
        Set<String> readers = ExperimentReaderDiscovery.findInApk(apk);
        require(readers.size() == 1, "Expected one experiment reader, found " + readers);
        System.out.println("Experiment reader discovered by structure: " + readers);
        System.out.println("PASS: ad markers, feed accessors, raw search field, search cards, JSON adapters and flag readers.");
        System.out.println("Static APK metadata only. ART hooks and visible ad removal were not tested on a device.");
    }

    private static List<String> difference(Set<String> expected, Set<String> actual) {
        List<String> missing = new ArrayList<>(expected); missing.removeAll(actual); return missing;
    }

    private static void requireField(ClassDef type, String name, String descriptor) {
        for (Field field : type.getFields()) {
            if (field.getName().equals(name) && field.getType().equals(descriptor)
                    && !AccessFlags.STATIC.isSet(field.getAccessFlags())
                    && !AccessFlags.FINAL.isSet(field.getAccessFlags())) return;
        }
        throw new IllegalStateException("Missing compatible field " + type.getType() + "." + name);
    }

    private static void requireMethod(ClassDef type, String name, String returned, String... parameters) {
        require(any(type, m -> m.getName().equals(name) && m.getReturnType().equals(returned)
                && m.getParameterTypes().equals(Arrays.asList(parameters))
                && !AccessFlags.STATIC.isSet(m.getAccessFlags())
                && !AccessFlags.ABSTRACT.isSet(m.getAccessFlags())), "Missing method " + type.getType() + "." + name);
    }

    private static boolean any(ClassDef type, java.util.function.Predicate<Method> predicate) {
        for (Method method : type.getMethods()) if (predicate.test(method)) return true;
        return false;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
