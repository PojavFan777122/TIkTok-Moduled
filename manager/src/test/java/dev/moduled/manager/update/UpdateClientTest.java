package dev.moduled.manager.update;

import static org.junit.Assert.*;

import dev.moduled.core.JsonWriter;
import dev.moduled.manager.repo.HttpFetcher;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class UpdateClientTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private static final String HASH = "a".repeat(64);

    private Map<String, Object> release(long version, boolean prerelease) {
        Map<String, Object> asset = new LinkedHashMap<>();
        asset.put("name", "tmoduled-manager-" + version + ".apk");
        asset.put("state", "uploaded");
        asset.put("size", 3L);
        asset.put("digest", "sha256:" + HASH);
        asset.put("browser_download_url", "https://github.com/" + UpdateClient.REPOSITORY
                + "/releases/download/v" + version + "/tmoduled-manager-" + version + ".apk");
        Map<String, Object> release = new LinkedHashMap<>();
        release.put("draft", false);
        release.put("prerelease", prerelease);
        release.put("tag_name", "v" + version);
        release.put("body", "Notes");
        release.put("assets", List.of(asset));
        return release;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asset(Map<String, Object> release) {
        return ((List<Map<String, Object>>) release.get("assets")).get(0);
    }

    private UpdateClient.Release select(Map<String, Object> release) throws IOException {
        return UpdateClient.select(JsonWriter.writeValue(List.of(release)), 5);
    }

    @Test public void choosesHighestStableNumericVersionRegardlessOfApiOrder() throws Exception {
        String json = JsonWriter.writeValue(List.of(release(7, false), release(10, true), release(9, false)));
        UpdateClient.Release selected = UpdateClient.select(json, 6);
        assertEquals(9, selected.versionCode);
        assertEquals("v9", selected.versionName);
        assertEquals(HASH, selected.sha256);
        assertNull(UpdateClient.select(json, 10));
    }

    @Test public void ignoresDraftsOldVersionsAndUnrelatedTestApks() throws Exception {
        Map<String, Object> draft = release(20, false);
        draft.put("draft", true);
        Map<String, Object> testBuild = release(21, true);
        asset(testBuild).put("name", "debug-manager-debug.apk");
        assertNull(UpdateClient.select(JsonWriter.writeValue(List.of(draft, testBuild, release(5, false))), 5));
        assertNull(UpdateClient.select("[]", 5));
    }

    @Test public void ignoresIncompleteOversizedAndUnhashedAssets() throws Exception {
        for (Map.Entry<String, Object> mutation : Map.<String, Object>of(
                "digest", "sha256:bad", "size", UpdateClient.MAX_APK_BYTES + 1,
                "state", "new", "name", "tmoduled-manager-9999999999.apk").entrySet()) {
            Map<String, Object> release = release(6, false);
            asset(release).put(mutation.getKey(), mutation.getValue());
            assertNull(select(release));
        }
        Map<String, Object> missingHash = release(6, false);
        asset(missingHash).remove("digest");
        assertNull(select(missingHash));
    }

    @Test public void rejectsForeignHostsRepositoriesQueryAndMismatchedAssetNames() throws Exception {
        for (String url : List.of(
                "https://example.com/tmoduled-manager-6.apk",
                "https://github.com/attacker/repo/releases/download/v6/tmoduled-manager-6.apk",
                "https://github.com/" + UpdateClient.REPOSITORY + "/releases/download/v6/tmoduled-manager-6.apk?token=x",
                "https://github.com/" + UpdateClient.REPOSITORY + "/releases/download/v6/tmoduled-manager-7.apk")) {
            Map<String, Object> release = release(6, false);
            asset(release).put("browser_download_url", url);
            assertNull(select(release));
        }
    }

    @Test public void invalidApiDataIsReportedAsCheckFailure() {
        for (String json : List.of("{", "{}", "null", "[1] garbage")) {
            assertThrows(IOException.class, () -> UpdateClient.select(json, 5));
        }
    }

    private final class Transport implements HttpFetcher {
        byte[] data = new byte[]{1, 2, 3};
        boolean fail;
        long requestedLimit;
        @Override public byte[] fetch(String url, long limit, int timeout, int redirects, boolean[] cancel) throws IOException {
            assertEquals(UpdateClient.RELEASES_URL, url);
            if (fail) throw new IOException("offline");
            return data;
        }
        @Override public long fetchToFile(String url, File file, long limit, int timeout, int redirects, boolean[] cancel) throws IOException {
            requestedLimit = limit;
            Files.write(file.toPath(), data);
            if (fail) throw new IOException("connection interrupted");
            return data.length;
        }
    }

    @Test public void checksPublishedApiWithoutCredentialsAndReportsNetworkFailure() throws Exception {
        Transport transport = new Transport();
        transport.data = JsonWriter.writeValue(List.of(release(6, false))).getBytes(StandardCharsets.UTF_8);
        assertEquals(6, new UpdateClient(transport).check(5, new AtomicBoolean()).versionCode);
        transport.fail = true;
        assertThrows(IOException.class, () -> new UpdateClient(transport).check(5, new AtomicBoolean()));
    }

    @Test public void verifiedDownloadUsesExactSizeAndStreamingHash() throws Exception {
        Transport transport = new Transport();
        File reference = temp.newFile();
        Files.write(reference.toPath(), transport.data);
        Map<String, Object> release = release(6, false);
        asset(release).put("digest", "sha256:" + UpdateClient.sha256(reference));
        File folder = temp.newFolder();
        File apk = new UpdateClient(transport).download(select(release), folder, new AtomicBoolean());
        assertEquals(3, transport.requestedLimit);
        assertArrayEquals(transport.data, Files.readAllBytes(apk.toPath()));
    }

    @Test public void corruptTruncatedAndInterruptedDownloadsLeaveNoInstallableFile() throws Exception {
        for (int scenario = 0; scenario < 3; scenario++) {
            Transport transport = new Transport();
            if (scenario == 1) transport.data = new byte[]{1};
            if (scenario == 2) transport.fail = true;
            File folder = temp.newFolder();
            assertThrows(IOException.class, () -> new UpdateClient(transport).download(
                    select(release(6, false)), folder, new AtomicBoolean()));
            assertEquals(0, folder.list().length);
        }
    }

    @Test public void cancellationDoesNotLeaveAnApk() throws Exception {
        Transport transport = new Transport();
        File folder = temp.newFolder();
        assertThrows(IOException.class, () -> new UpdateClient(transport).download(
                select(release(6, false)), folder, new AtomicBoolean(true)));
        assertEquals(0, folder.list().length);
    }
}
