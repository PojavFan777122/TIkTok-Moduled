package dev.moduled.manager.storage;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.ContentResolver;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.os.Bundle;
import dev.moduled.core.BridgeContract;
import dev.moduled.core.ModulePaths;
import dev.moduled.core.Result;
import dev.moduled.core.Snapshot;
import dev.moduled.core.SnapshotCodec;
import dev.moduled.manager.bridge.BridgeProvider;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;

/** Exercises the real bridge against the same storage layout used by the UI. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class)
public class BridgeProviderTest {
    private static final String ID = "test.module";
    private File storage;
    private ModuleStore modules;
    private SnapshotStore snapshots;
    private ContentResolver resolver;

    @Before public void setUp() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        storage = new File(app.getFilesDir(), "tmoduled");
        modules = new ModuleStore(new File(storage, "modules"));
        snapshots = new SnapshotStore(storage);
        File archive = TestModulePackage.buildValid(app.getCacheDir(), "module.zip", ID, "1.0", 1,
                "country=US\n".getBytes(StandardCharsets.UTF_8));
        Result<InstallOutcome> installed = modules.install(InstallRequest.fromFile(archive)
                .trustConfirmed(true).enableAfterInstall(true).build());
        assertTrue(installed.errorMessage(), installed.isOk());
        assertTrue(modules.setEnabled(ID, true).isOk());
        publish();
        BridgeProvider provider = new BridgeProvider();
        ProviderInfo info = new ProviderInfo();
        info.authority = BridgeContract.AUTHORITY;
        provider.attachInfo(app, info);
        ShadowContentResolver.registerProviderInternal(info.authority, provider);
        resolver = app.getContentResolver();
    }

    private void publish() {
        Result<Snapshot> next = snapshots.buildNext(modules);
        assertTrue(next.errorMessage(), next.isOk());
        assertTrue(snapshots.publish(next.value()).isOk());
    }

    private Snapshot bridgeSnapshot() {
        Bundle response = resolver.call(Uri.parse("content://" + BridgeContract.AUTHORITY),
                BridgeContract.METHOD_GET_SNAPSHOT, null, new Bundle());
        assertNotNull(response);
        assertTrue(response.toString(), response.getBoolean(BridgeContract.KEY_OK));
        Result<Snapshot> decoded = SnapshotCodec.decode(response.getString(BridgeContract.KEY_SNAPSHOT_JSON));
        assertTrue(decoded.errorMessage(), decoded.isOk());
        assertEquals(response.getLong(BridgeContract.KEY_GENERATION), decoded.value().generation);
        return decoded.value();
    }

    private byte[] read(String uri) throws Exception {
        try (InputStream input = resolver.openInputStream(Uri.parse(uri))) {
            assertNotNull(input);
            return input.readAllBytes();
        }
    }

    @Test public void bridgeServesPublishedModulesAndTheirFilesFromUiStorage() throws Exception {
        Snapshot snapshot = bridgeSnapshot();
        assertEquals(1, snapshot.modules.size());
        assertEquals(ID, snapshot.modules.get(0).id);
        assertTrue(snapshot.modules.get(0).enabled);
        assertArrayEquals(TestModulePackage.validDex(), read(BridgeContract.dexUri(ID)));
        assertArrayEquals(Files.readAllBytes(ModulePaths.descriptorFile(modules.root(), ID).value()),
                read(BridgeContract.manifestUri(ID)));
        assertEquals("country=US\n", new String(read(BridgeContract.configUri(ID)), StandardCharsets.UTF_8));
    }

    @Test public void bridgeSeesDisabledModuleInNextGeneration() {
        assertTrue(modules.setEnabled(ID, false).isOk());
        publish();
        Snapshot snapshot = bridgeSnapshot();
        assertEquals(2, snapshot.generation);
        assertFalse(snapshot.modules.get(0).enabled);
    }

    @Test public void bridgeReturnsSelectedPreviousSnapshotWhenActiveIsCorrupted() throws Exception {
        assertTrue(modules.setEnabled(ID, false).isOk());
        publish();
        Files.write(ModulePaths.activeSnapshot(storage.toPath()), "broken".getBytes(StandardCharsets.UTF_8));
        Snapshot snapshot = bridgeSnapshot();
        assertEquals(1, snapshot.generation);
        assertTrue(snapshot.modules.get(0).enabled);
    }

    @Test public void applyTokenAndLoadReceiptTravelThroughTheAuthenticatedBridge() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        ApplyRequestStore request = new ApplyRequestStore(app);
        request.begin(1, app.getPackageName(), java.util.Set.of(ID));
        request.launched(System.currentTimeMillis());
        Bundle snapshot = resolver.call(Uri.parse("content://" + BridgeContract.AUTHORITY),
                BridgeContract.METHOD_GET_SNAPSHOT, null, new Bundle());
        assertEquals(request.requestId(), snapshot.getString(BridgeContract.KEY_APPLY_REQUEST));
        Bundle receipt = new Bundle();
        receipt.putString(BridgeContract.KEY_APPLY_REQUEST, snapshot.getString(BridgeContract.KEY_APPLY_REQUEST));
        receipt.putLong(BridgeContract.KEY_GENERATION, snapshot.getLong(BridgeContract.KEY_GENERATION));
        receipt.putString(BridgeContract.KEY_PROCESS_NAME, app.getPackageName());
        receipt.putString(BridgeContract.KEY_SESSION_ID, "new-session");
        receipt.putStringArrayList(BridgeContract.KEY_STARTED_MODULES, new java.util.ArrayList<>(java.util.List.of(ID)));
        Bundle response = resolver.call(Uri.parse("content://" + BridgeContract.AUTHORITY),
                BridgeContract.METHOD_REPORT_LOAD, null, receipt);
        assertTrue(response.getBoolean(BridgeContract.KEY_OK));
        assertEquals(ApplyRequestStore.Outcome.LOADED, request.outcome());
        request.launched(System.currentTimeMillis());
        response = resolver.call(Uri.parse("content://" + BridgeContract.AUTHORITY),
                BridgeContract.METHOD_REPORT_LOAD, null, receipt);
        assertFalse(response.getBoolean(BridgeContract.KEY_OK));
        assertEquals(ApplyRequestStore.Outcome.WAITING, request.outcome());
    }
}
