package dev.moduled.manager.storage;

import static org.junit.Assert.*;
import android.app.Application;
import android.os.Bundle;
import dev.moduled.core.BridgeContract;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class)
public class ApplyRequestStoreTest {
    private static final String HOST = "com.zhiliaoapp.musically";
    private ApplyRequestStore store;

    @Before public void prepare() throws Exception {
        store = new ApplyRequestStore(RuntimeEnvironment.getApplication());
        store.begin(7, HOST, Set.of("test.one", "test.two"));
        store.launched(1000);
    }

    private Bundle report(String... ids) {
        Bundle report = new Bundle();
        report.putString(BridgeContract.KEY_APPLY_REQUEST, store.requestId());
        report.putLong(BridgeContract.KEY_GENERATION, 7);
        report.putString(BridgeContract.KEY_SESSION_ID, "new-session");
        report.putString(BridgeContract.KEY_PROCESS_NAME, HOST);
        report.putStringArrayList(BridgeContract.KEY_STARTED_MODULES, new ArrayList<>(List.of(ids)));
        return report;
    }

    @Test public void allEnabledModulesMustFinishLoadingAndReceiptSurvivesRecreation() {
        assertEquals(ApplyRequestStore.Outcome.WAITING, store.outcome());
        assertTrue(store.record(HOST, report("test.two", "test.one")));
        ApplyRequestStore restored = new ApplyRequestStore(RuntimeEnvironment.getApplication());
        assertTrue(restored.pending());
        assertEquals(1, restored.attempts());
        assertEquals(ApplyRequestStore.Outcome.LOADED, restored.outcome());
    }

    @Test public void partialOrUnexpectedModuleSetsAreFailures() throws Exception {
        assertTrue(store.record(HOST, report("test.one")));
        assertEquals(ApplyRequestStore.Outcome.FAILED, store.outcome());
        store.launched(2000);
        assertTrue(store.record(HOST, report("test.one", "test.two", "test.disabled")));
        assertEquals(ApplyRequestStore.Outcome.FAILED, store.outcome());
    }

    @Test public void safeModeNeverConfirmsSuccessfulApplication() {
        Bundle report = report("test.one", "test.two");
        report.putBoolean(BridgeContract.KEY_SAFE_MODE, true);
        assertTrue(store.record(HOST, report));
        assertEquals(ApplyRequestStore.Outcome.SAFE_MODE, store.outcome());
    }

    @Test public void rejectsOldGenerationWrongHostBackgroundProcessAndMissingSession() {
        Bundle report = report("test.one", "test.two");
        assertFalse(store.record("other.host", report));
        report.putLong(BridgeContract.KEY_GENERATION, 6);
        assertFalse(store.record(HOST, report));
        report.putLong(BridgeContract.KEY_GENERATION, 7);
        report.putString(BridgeContract.KEY_PROCESS_NAME, HOST + ":background");
        assertFalse(store.record(HOST, report));
        report.putString(BridgeContract.KEY_PROCESS_NAME, HOST);
        report.remove(BridgeContract.KEY_SESSION_ID);
        assertFalse(store.record(HOST, report));
        assertEquals(ApplyRequestStore.Outcome.WAITING, store.outcome());
    }

    @Test public void retryRejectsDelayedEarlierAttemptAndCompletedRequestCannotBeChanged() throws Exception {
        Bundle oldReport = report("test.one", "test.two");
        store.launched(2000);
        assertFalse(store.record(HOST, oldReport));
        assertEquals(2, store.attempts());
        assertTrue(store.record(HOST, report("test.one", "test.two")));
        assertTrue(store.record(HOST, report()));
        assertEquals(ApplyRequestStore.Outcome.LOADED, store.outcome());
        store.finish();
        assertFalse(store.pending());
        assertFalse(store.record(HOST, report()));
        assertNull(store.tokenFor(HOST, 7));
    }

    @Test public void disablingEveryModuleRequiresAnExplicitEmptyReport() throws Exception {
        store.begin(8, HOST, Set.of());
        store.launched(2000);
        assertEquals(ApplyRequestStore.Outcome.WAITING, store.outcome());
        Bundle report = report();
        report.putLong(BridgeContract.KEY_GENERATION, 8);
        assertTrue(store.record(HOST, report));
        assertEquals(ApplyRequestStore.Outcome.LOADED, store.outcome());
    }
}
