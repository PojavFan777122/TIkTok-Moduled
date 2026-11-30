package dev.moduled.manager.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;

public class PatcherDiagnosticsTest {

    @Test
    public void multilineFailureCannotOverflowLineLimit() {
        PatcherDiagnostics.BoundedLog log = new PatcherDiagnostics.BoundedLog(3, 1024);
        log.append("12:00:00", "one\ntwo\r\nthree\nfour");

        assertEquals(3, log.snapshot().size());
        assertTrue(log.snapshot().get(0).endsWith("two"));
        assertTrue(log.snapshot().get(2).endsWith("four"));
    }

    @Test
    public void hugeProviderErrorIsBoundedEvenWithoutNewlines() {
        PatcherDiagnostics.BoundedLog log = new PatcherDiagnostics.BoundedLog(4000, 64);
        log.append("12:00:00", "x".repeat(10000));

        List<String> snapshot = log.snapshot();
        assertEquals(1, snapshot.size());
        assertTrue(snapshot.get(0).length() + 1 <= 64);
        assertTrue(snapshot.get(0).endsWith("…"));
    }

    @Test
    public void snapshotsStayStableWhenNewStagesArrive() {
        PatcherDiagnostics.BoundedLog log = new PatcherDiagnostics.BoundedLog(2, 1024);
        log.append("12:00:00", "first");
        List<String> first = log.snapshot();
        log.append("12:00:01", "second\nthird");
        log.clear();

        assertEquals(1, first.size());
        assertTrue(first.get(0).endsWith("first"));
        assertTrue(log.snapshot().isEmpty());
    }

    @Test
    public void signingErrorsAndPemBodiesAreRedactedBeforeCopyAndReports() {
        String safe = PatcherDiagnostics.redactSensitiveDetail(
                "SIGN_FAILED: no space\nPASSWORD=do-not-copy\nalias private-alias\n"
                        + "-----BEGIN RSA PRIVATE KEY-----\nprivate-key-body\n"
                        + "-----END RSA PRIVATE KEY-----\nresources.arsc is compressed");

        assertTrue(safe.contains("no space"));
        assertTrue(safe.contains("resources.arsc is compressed"));
        assertFalse(safe.contains("do-not-copy"));
        assertFalse(safe.contains("private-alias"));
        assertFalse(safe.contains("private-key-body"));
    }

    @Test
    public void entryCountersDoNotCreateNewLogStages() {
        assertEquals(PatcherDiagnostics.stageKey("ZIP: 1/40"),
                PatcherDiagnostics.stageKey("ZIP: 20/40"));
        assertFalse(PatcherDiagnostics.stageKey("ZIP: 20/40")
                .equals(PatcherDiagnostics.stageKey("Signing APK")));
    }
}
