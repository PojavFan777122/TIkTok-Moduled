package dev.moduled.runtime;

import static org.junit.Assert.*;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import dev.moduled.core.*;
import java.io.File;
import java.io.FileNotFoundException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import org.junit.Before;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.rules.TemporaryFolder;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE)
public class BridgeSnapshotSourceTest {
    private static final String ID = "test.module";
    private static final String MANIFEST = "{\"id\":\"test.module\",\"name\":\"Test\","
            + "\"description\":\"Test module\",\"version\":\"1.0\",\"versionCode\":1,"
            + "\"apiVersion\":1,\"entrypoint\":\"test.Module\",\"targetPackages\":[\"com.zhiliaoapp.musically\"]}";
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private File root;
    private RuntimeLog log;
    private TestProvider provider;
    private Thread.UncaughtExceptionHandler originalHandler;

    @Before public void setUp() throws Exception {
        originalHandler = Thread.getDefaultUncaughtExceptionHandler();
        RuntimeBootstrap.resetForTest();
        root = folder.newFolder("host");
        log = new RuntimeLog(new File(root, "runtime.log"), "com.zhiliaoapp.musically");
        provider = new TestProvider(folder.newFolder("manager"));
        provider.config = "country=US\n".getBytes(StandardCharsets.UTF_8);
        provider.manifest = MANIFEST.getBytes(StandardCharsets.UTF_8);
        provider.publish(1, true);
        android.content.pm.ProviderInfo info = new android.content.pm.ProviderInfo();
        info.authority = BridgeContract.AUTHORITY;
        provider.attachInfo(RuntimeEnvironment.getApplication(), info);
        ShadowContentResolver.registerProviderInternal(BridgeContract.AUTHORITY, provider);
    }

    @After public void restore() {
        Thread.setDefaultUncaughtExceptionHandler(originalHandler);
        RuntimeBootstrap.resetForTest();
    }

    private Result<SnapshotData> load() {
        return new BridgeSnapshotSource(RuntimeEnvironment.getApplication(), root, log,
                "com.zhiliaoapp.musically", "com.zhiliaoapp.musically").load(false);
    }

    @Test public void firstLaunchImportsManifestDexAndConfigAndWorksOffline() throws Exception {
        Result<SnapshotData> loaded = load();
        assertTrue(loaded.errorMessage(), loaded.isOk());
        assertEquals(log.readEntries().toString(), 1, loaded.value().modules.size());
        assertEquals(ID, loaded.value().modules.get(0).manifest.id);
        assertArrayEquals(provider.config, loaded.value().modules.get(0).configBytes);
        Result<SnapshotData> cached = new CachedSnapshotSource(root, log).load(false);
        assertTrue(cached.errorMessage(), cached.isOk());
        assertEquals(1, cached.value().modules.size());
        assertArrayEquals(provider.config, cached.value().modules.get(0).configBytes);
    }

    @Test public void configChangesAreAppliedOnNextLoadAndCachedExactly() throws Exception {
        assertEquals(1, load().value().modules.size());
        provider.config = "country=JP\n".getBytes(StandardCharsets.UTF_8);
        provider.publish(2, true);
        Result<SnapshotData> next = load();
        assertEquals(2, next.value().snapshot.generation);
        assertArrayEquals(provider.config, next.value().modules.get(0).configBytes);
        assertArrayEquals(provider.config, new CachedSnapshotSource(root, log)
                .load(false).value().modules.get(0).configBytes);
    }

    @Test public void disabledModuleDoesNotReturnFromCache() throws Exception {
        assertEquals(1, load().value().modules.size());
        provider.publish(2, false);
        assertTrue(load().value().modules.isEmpty());
        assertTrue(new CachedSnapshotSource(root, log).load(false).value().modules.isEmpty());
    }

    @Test public void wrongManifestIdIsRejected() throws Exception {
        provider.manifest = MANIFEST.replace("test.module", "wrong.module").getBytes(StandardCharsets.UTF_8);
        provider.publish(1, true);
        assertTrue(load().value().modules.isEmpty());
    }

    @Test public void bridgeErrorIsNotReportedAsBadSnapshot() {
        provider.reject = true;
        Result<SnapshotData> loaded = load();
        assertFalse(loaded.isOk());
        assertEquals("BRIDGE_HOST_NOT_PATCHED", loaded.errorCode());
    }

    @Test public void mismatchedManifestVersionDoesNotPoisonWorkingOfflineManifest() throws Exception {
        assertEquals(1, load().value().modules.size());
        provider.manifest = MANIFEST.replace("\"versionCode\":1", "\"versionCode\":2")
                .getBytes(StandardCharsets.UTF_8);
        provider.publish(2, true);
        assertTrue(load().value().modules.isEmpty());
        Result<SnapshotData> cached = new CachedSnapshotSource(root, log).load(false);
        assertEquals(1, cached.value().modules.size());
        assertEquals(1, cached.value().modules.get(0).manifest.versionCode);
    }

    @Test public void damagedActiveSnapshotLoadsPreviousModules() throws Exception {
        assertEquals(1, load().value().modules.size());
        Files.copy(ModulePaths.activeSnapshot(root.toPath()), ModulePaths.previousSnapshot(root.toPath()));
        Files.write(ModulePaths.activeSnapshot(root.toPath()), "broken".getBytes(StandardCharsets.UTF_8));
        Result<SnapshotData> cached = new CachedSnapshotSource(root, log).load(false);
        assertTrue(cached.errorMessage(), cached.isOk());
        assertEquals(1, cached.value().modules.size());
    }

    @Test public void completedBootstrapReportsExactRequestGenerationAndSession() throws Exception {
        provider.publish(7, false);
        RuntimeBootstrap runtime = RuntimeBootstrap.init(RuntimeOptions.builder(RuntimeEnvironment.getApplication())
                .storageRoot(root).build());
        Bundle receipt = provider.receipt;
        assertNotNull(receipt);
        assertEquals("apply-token", receipt.getString(BridgeContract.KEY_APPLY_REQUEST));
        assertEquals(7, receipt.getLong(BridgeContract.KEY_GENERATION));
        assertEquals(runtime.log().sessionId(), receipt.getString(BridgeContract.KEY_SESSION_ID));
        assertEquals(RuntimeEnvironment.getApplication().getPackageName(), receipt.getString(BridgeContract.KEY_PROCESS_NAME));
        assertFalse(receipt.getBoolean(BridgeContract.KEY_SAFE_MODE));
        assertTrue(receipt.getStringArrayList(BridgeContract.KEY_STARTED_MODULES).isEmpty());
    }

    @Test public void preparationFailureIsNotReportedAsAStartedModule() throws Exception {
        provider.manifest = MANIFEST.replace("test.module", "wrong.module").getBytes(StandardCharsets.UTF_8);
        provider.publish(7, true);
        RuntimeBootstrap runtime = RuntimeBootstrap.init(RuntimeOptions.builder(RuntimeEnvironment.getApplication())
                .storageRoot(root).build());
        assertTrue(runtime.moduleStates().isEmpty());
        assertNotNull(provider.receipt);
        assertTrue(provider.receipt.getStringArrayList(BridgeContract.KEY_STARTED_MODULES).isEmpty());
    }

    @Test public void cachedFallbackCannotAcknowledgeCurrentApplyRequest() throws Exception {
        assertTrue(load().isOk());
        provider.reject = true;
        RuntimeBootstrap runtime = RuntimeBootstrap.init(RuntimeOptions.builder(RuntimeEnvironment.getApplication())
                .storageRoot(root).build());
        assertNotNull(runtime.snapshotData());
        assertNull(runtime.snapshotData().applyRequest);
        assertNull(provider.receipt);
    }

    @Test public void safeModeIsExplicitInLoadReceipt() {
        File state = new File(ModulePaths.snapshotsDir(root.toPath()).toFile(), "safe-mode.state");
        SafeModeController seed = SafeModeController.create(state, log);
        seed.recordCrashEvent("one");
        seed.recordCrashEvent("two");
        RuntimeBootstrap runtime = RuntimeBootstrap.init(RuntimeOptions.builder(RuntimeEnvironment.getApplication())
                .storageRoot(root).build());
        assertTrue(runtime.isSafeMode());
        assertNotNull(provider.receipt);
        assertTrue(provider.receipt.getBoolean(BridgeContract.KEY_SAFE_MODE));
    }

    private static final class TestProvider extends ContentProvider {
        final File source;
        byte[] config;
        byte[] manifest;
        String json;
        boolean reject;
        Bundle receipt;
        TestProvider(File source) { this.source = source; }
        void publish(long generation, boolean enabled) throws Exception {
            Files.write(new File(source, "dex").toPath(), TestDex.validHeader());
            Files.write(new File(source, "config").toPath(), config);
            Files.write(new File(source, "manifest").toPath(), manifest);
            json = SnapshotCodec.encode(new Snapshot(generation, System.currentTimeMillis(), Collections.singletonList(
                    new Snapshot.ModuleEntry(ID, 1, Hashing.sha256Hex(TestDex.validHeader()),
                            Hashing.sha256Hex(config), enabled))));
        }
        @Override public Bundle call(String method, String arg, Bundle extras) {
            if (BridgeContract.METHOD_REPORT_LOAD.equals(method)) {
                receipt = new Bundle(extras);
                Bundle accepted = new Bundle();
                accepted.putBoolean(BridgeContract.KEY_OK, true);
                return accepted;
            }
            Bundle response = new Bundle();
            response.putBoolean(BridgeContract.KEY_OK, !reject);
            response.putString(BridgeContract.KEY_ERROR_CODE, "BRIDGE_HOST_NOT_PATCHED");
            response.putString(BridgeContract.KEY_SNAPSHOT_JSON, json);
            response.putString(BridgeContract.KEY_APPLY_REQUEST, "apply-token");
            return response;
        }
        @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
            return ParcelFileDescriptor.open(new File(source, uri.getPathSegments().get(0)), ParcelFileDescriptor.MODE_READ_ONLY);
        }
        @Override public boolean onCreate() { return true; }
        @Override public String getType(Uri uri) { return "application/octet-stream"; }
        @Override public Cursor query(Uri uri, String[] p, String s, String[] a, String order) { return null; }
        @Override public Uri insert(Uri uri, ContentValues v) { throw new UnsupportedOperationException(); }
        @Override public int delete(Uri uri, String s, String[] a) { throw new UnsupportedOperationException(); }
        @Override public int update(Uri uri, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
    }
}
