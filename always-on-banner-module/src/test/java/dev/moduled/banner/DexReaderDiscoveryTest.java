package dev.moduled.banner;

import static org.junit.Assert.*;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class DexReaderDiscoveryTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    private byte[] fixtures() throws IOException {
        return Files.readAllBytes(Path.of(System.getProperty("banner.readerFixtures")));
    }

    @Test
    public void findsRenamedReadersInRealDexAndExcludesIncompatibleClasses() throws Exception {
        assertEquals(Set.of(AlwaysOnBannerModuleTest.Reader.class.getName(),
                AlwaysOnBannerModuleTest.RenamedReader.class.getName()),
                DexReaderDiscovery.findInDex(fixtures()));
    }

    @Test
    public void referencedClassesWithoutDefinitionsAreNotCandidates() throws Exception {
        byte[] bytes = fixtures();
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(96, 0);
        assertTrue(DexReaderDiscovery.findInDex(bytes).isEmpty());
    }

    @Test
    public void readsMultidexArchivesAndDeduplicatesCandidates() throws Exception {
        Path apk = temporary.newFile("fixture.apk").toPath();
        byte[] bytes = fixtures();
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(apk))) {
            for (String name : new String[]{"classes.dex", "classes2.dex", "assets/ignore.dex"}) {
                out.putNextEntry(new ZipEntry(name));
                out.write(name.startsWith("assets") ? new byte[]{1, 2, 3} : bytes);
                out.closeEntry();
            }
        }
        assertEquals(DexReaderDiscovery.findInDex(bytes),
                DexReaderDiscovery.findInApk(apk.toFile()));
    }

    @Test
    public void rejectsTruncatedOrUnsupportedDexMetadata() throws Exception {
        byte[] bytes = fixtures();
        assertThrows(IOException.class, () -> DexReaderDiscovery.findInDex(new byte[0]));
        assertThrows(IOException.class, () -> DexReaderDiscovery.findInDex(
                Arrays.copyOf(bytes, bytes.length - 1)));
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(92, Integer.MAX_VALUE);
        assertThrows(IOException.class, () -> DexReaderDiscovery.findInDex(bytes));
    }
}
