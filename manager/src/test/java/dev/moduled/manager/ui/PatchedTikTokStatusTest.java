package dev.moduled.manager.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import dev.moduled.patcher.RuntimePayload;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class PatchedTikTokStatusTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File apk(String... entries) throws IOException {
        File file = tmp.newFile();
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(file.toPath()))) {
            for (String entry : entries) {
                out.putNextEntry(new ZipEntry(entry));
                out.write("test".getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return file;
    }

    @Test
    public void ordinaryTikTokIsNotTreatedAsPatched() throws IOException {
        assertFalse(PatchedTikTokStatus.isPatchedApk(apk("AndroidManifest.xml", "classes.dex")));
    }

    @Test
    public void requiresBothTModulesMarkers() throws IOException {
        assertFalse(PatchedTikTokStatus.isPatchedApk(apk(RuntimePayload.ENTRY_ADAPTER)));
        assertFalse(PatchedTikTokStatus.isPatchedApk(apk(RuntimePayload.ENTRY_MARKER)));
        assertTrue(PatchedTikTokStatus.isPatchedApk(apk(
                RuntimePayload.ENTRY_ADAPTER, RuntimePayload.ENTRY_MARKER)));
    }

    @Test(expected = IOException.class)
    public void unreadableApkIsAnErrorNotAnAbsentInstallation() throws IOException {
        PatchedTikTokStatus.isPatchedApk(new File(tmp.getRoot(), "missing.apk"));
    }
}
