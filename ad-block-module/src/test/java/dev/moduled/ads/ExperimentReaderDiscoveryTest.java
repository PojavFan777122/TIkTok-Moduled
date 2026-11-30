package dev.moduled.ads;

import static org.junit.Assert.*;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.jf.dexlib2.AccessFlags;
import org.jf.dexlib2.Opcodes;
import org.jf.dexlib2.immutable.ImmutableClassDef;
import org.jf.dexlib2.immutable.ImmutableMethod;
import org.jf.dexlib2.immutable.ImmutableMethodParameter;
import org.jf.dexlib2.writer.io.MemoryDataStore;
import org.jf.dexlib2.writer.pool.DexPool;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ExperimentReaderDiscoveryTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void renamedReaderIsFoundInRealDexMetadata() throws Exception {
        assertEquals(Set.of("updated.flags.Reader"), ExperimentReaderDiscovery.findInDex(dex("updated.flags.Reader", true)));
        assertTrue(ExperimentReaderDiscovery.findInDex(dex("updated.flags.Incomplete", false)).isEmpty());
    }

    @Test public void multidexSearchIgnoresAssetsAndReportsAmbiguityToTheCaller() throws Exception {
        File apk = temp.newFile("host.apk");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(apk.toPath()))) {
            for (String name : List.of("classes.dex", "classes2.dex", "assets/ignored.dex")) {
                zip.putNextEntry(new ZipEntry(name));
                zip.write(dex(name.equals("classes.dex") ? "one.Reader" : "two.Reader", true));
                zip.closeEntry();
            }
        }
        assertEquals(Set.of("one.Reader", "two.Reader"), ExperimentReaderDiscovery.findInApk(apk));
    }

    @Test public void malformedAndTruncatedMetadataAreRejected() throws Exception {
        assertThrows(IOException.class, () -> ExperimentReaderDiscovery.findInDex(new byte[12]));
        byte[] bytes = dex("valid.Reader", true);
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(96, Integer.MAX_VALUE);
        assertThrows(IOException.class, () -> ExperimentReaderDiscovery.findInDex(bytes));
    }

    static byte[] dex(String name, boolean complete) throws Exception {
        String owner = "L" + name.replace('.', '/') + ";";
        List<ImmutableMethod> methods = new ArrayList<>();
        for (java.lang.reflect.Method method : AdBlockModuleTest.Reader.class.getDeclaredMethods()) {
            if (!complete && method.getName().equals("e")) continue;
            List<ImmutableMethodParameter> parameters = new ArrayList<>();
            for (Class<?> parameter : method.getParameterTypes()) parameters.add(new ImmutableMethodParameter(descriptor(parameter, owner), null, null));
            int flags = AccessFlags.PUBLIC.getValue() | AccessFlags.NATIVE.getValue();
            if (Modifier.isStatic(method.getModifiers())) flags |= AccessFlags.STATIC.getValue();
            methods.add(new ImmutableMethod(owner, method.getName(), parameters,
                    descriptor(method.getReturnType(), owner), flags, null, null, null));
        }
        DexPool pool = new DexPool(Opcodes.getDefault());
        pool.internClass(new ImmutableClassDef(owner, AccessFlags.PUBLIC.getValue(),
                "Ljava/lang/Object;", null, null, null, null, methods));
        MemoryDataStore store = new MemoryDataStore(); pool.writeTo(store);
        return store.getData();
    }

    private static String descriptor(Class<?> type, String owner) {
        if (type == AdBlockModuleTest.Reader.class) return owner;
        if (type == String.class) return "Ljava/lang/String;";
        if (type == boolean.class) return "Z";
        if (type == int.class) return "I";
        if (type == long.class) return "J";
        if (type == float.class) return "F";
        if (type == double.class) return "D";
        throw new AssertionError(type);
    }
}
