package dev.moduled.patcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import dev.moduled.core.Result;
import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Требования установщика Android к структуре готового APK: несжатый
 * {@code resources.arsc}, выровненные native-библиотеки, наличие DEX.
 *
 * <p>Именно эти условия дают «There was a problem while parsing the package»
 * уже после успешной проверки подписи, поэтому они проверяются до публикации.</p>
 */
public class ApkStructureCheckTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void acceptsStoredArscAndDex() throws Exception {
        // ZipOutputStream не выравнивает записи, а установщик требует
        // выравнивания resources.arsc — прогоняем через ZipRewriter.
        File apk = rewrite(build(true, false, true));
        Result<ApkStructureCheck.Report> report = ApkStructureCheck.check(apk, 35);
        assertTrue(report.isOk());
        assertTrue(report.value().problems.toString(), report.value().installable());
        assertTrue(report.value().checks.toString().contains("resources.arsc"));
    }

    @Test
    public void rejectsCompressedArscForModernTargetSdk() throws Exception {
        File apk = build(false, false, true);
        Result<ApkStructureCheck.Report> report = ApkStructureCheck.check(apk, 35);
        assertTrue(report.isOk());
        assertFalse(report.value().installable());
        assertTrue(report.value().problems.toString(),
                report.value().problems.toString().contains("resources.arsc"));
    }

    @Test
    public void allowsCompressedArscForOldTargetSdk() throws Exception {
        File apk = build(false, false, true);
        Result<ApkStructureCheck.Report> report = ApkStructureCheck.check(apk, 25);
        assertTrue(report.isOk());
        assertTrue(report.value().problems.toString(), report.value().installable());
    }

    @Test
    public void rejectsMisalignedNativeLibrary() throws Exception {
        // ZipOutputStream не выравнивает записи: библиотека ляжет вплотную.
        File apk = build(true, true, true);
        Result<ApkStructureCheck.Report> report = ApkStructureCheck.check(apk, 35);
        assertTrue(report.isOk());
        assertFalse(report.value().installable());
        assertTrue(report.value().problems.toString(),
                report.value().problems.toString().contains("native"));
    }

    @Test
    public void rejectsMissingDex() throws Exception {
        File apk = build(true, false, false);
        Result<ApkStructureCheck.Report> report = ApkStructureCheck.check(apk, 35);
        assertTrue(report.isOk());
        assertFalse(report.value().installable());
        assertTrue(report.value().problems.toString(),
                report.value().problems.toString().contains("classes.dex"));
    }

    @Test
    public void rewriterAlignsAddedNativeLibraryOnPageBoundary() throws Exception {
        File source = build(true, false, true);
        byte[] library = new byte[4096];
        File output = folder.newFile("patched.apk");
        Result<Void> rewritten = ZipRewriter.rewrite(source, output, policyWithLibrary(library));
        assertTrue(rewritten.isOk());

        ZipRewriter.EntryLayout so = layoutOf(output, "lib/arm64-v8a/libtmoduled-hook.so");
        assertNotNull(so);
        assertTrue(so.isStored());
        assertEquals(0L, so.dataOffset % 16384);
        assertEquals(library.length, so.uncompressedSize);

        Result<ApkStructureCheck.Report> report = ApkStructureCheck.check(output, 35);
        assertTrue(report.isOk());
        assertTrue(report.value().problems.toString(), report.value().installable());
    }

    /** Пересборка без изменений: тот же путь, что у патчера (с выравниванием). */
    private File rewrite(File source) throws Exception {
        File output = new File(folder.getRoot(), "rewritten-" + source.getName());
        Result<Void> done = ZipRewriter.rewrite(source, output, policyWithLibrary(new byte[0]));
        assertTrue(done.isOk());
        return output;
    }

    private ZipRewriter.Policy policyWithLibrary(final byte[] library) {
        return new ZipRewriter.Policy() {
            @Override
            public boolean skip(String name) {
                return false;
            }

            @Override
            public byte[] replacement(String name) {
                return null;
            }

            @Override
            public List<ZipRewriter.NewEntry> additions() {
                if (library.length == 0) {
                    return java.util.Collections.emptyList();
                }
                return java.util.Collections.singletonList(
                        ZipRewriter.NewEntry.ofBytes("lib/arm64-v8a/libtmoduled-hook.so",
                                ZipEntry.STORED, library));
            }

            @Override
            public void onEntry(int processed, int total, String name) {
            }
        };
    }

    private ZipRewriter.EntryLayout layoutOf(File apk, String name) {
        Result<List<ZipRewriter.EntryLayout>> inspected = ZipRewriter.inspect(apk);
        assertTrue(inspected.isOk());
        for (ZipRewriter.EntryLayout layout : inspected.value()) {
            if (layout.name.equals(name)) {
                return layout;
            }
        }
        return null;
    }

    /** Минимальный APK: manifest, необязательные dex и native-библиотека. */
    private File build(boolean storeArsc, boolean withLibrary, boolean withDex)
            throws Exception {
        File apk = folder.newFile("host.apk");
        byte[] arsc = new byte[1024];
        byte[] library = new byte[4096];
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(apk))) {
            out.putNextEntry(new ZipEntry("AndroidManifest.xml"));
            out.write(TestAxml.manifest("com.example.host", 1, "1.0", null, null, null, 28, 35));
            out.closeEntry();
            if (withDex) {
                out.putNextEntry(new ZipEntry("classes.dex"));
                out.write(new byte[] {'d', 'e', 'x', '\n', '0', '3', '5', '\0'});
                out.closeEntry();
            }
            ZipEntry resources = new ZipEntry("resources.arsc");
            if (storeArsc) {
                resources.setMethod(ZipEntry.STORED);
                resources.setSize(arsc.length);
                resources.setCrc(crc(arsc));
            }
            out.putNextEntry(resources);
            out.write(arsc);
            out.closeEntry();
            if (withLibrary) {
                ZipEntry so = new ZipEntry("lib/arm64-v8a/libhost.so");
                so.setMethod(ZipEntry.STORED);
                so.setSize(library.length);
                so.setCrc(crc(library));
                out.putNextEntry(so);
                out.write(library);
                out.closeEntry();
            }
        }
        // Валидность архива проверяем сразу: тест не должен зависеть от записи.
        try (ZipFile zip = new ZipFile(apk)) {
            assertNotNull(zip.getEntry("AndroidManifest.xml"));
        }
        return apk;
    }

    private static long crc(byte[] data) {
        CRC32 crc = new CRC32();
        crc.update(data);
        return crc.getValue();
    }
}
