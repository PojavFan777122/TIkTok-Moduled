package dev.moduled.manager.storage;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import dev.moduled.core.BridgeContract;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Durable request and receipt shared by the UI and authenticated runtime bridge. */
public final class ApplyRequestStore {
    private static final Object LOCK = new Object();
    public enum Outcome { WAITING, LOADED, FAILED, SAFE_MODE }
    private final SharedPreferences prefs;

    public ApplyRequestStore(Context context) {
        prefs = context.getSharedPreferences("apply-changes", Context.MODE_PRIVATE);
    }

    public void begin(long generation, String host, Set<String> expected) throws IOException {
        synchronized (LOCK) {
            save(prefs.edit().clear().putString("request", UUID.randomUUID().toString())
                    .putString("host", host).putLong("generation", generation)
                    .putStringSet("expected", new HashSet<>(expected)).putBoolean("pending", true));
        }
    }

    public boolean pending() { return prefs.getBoolean("pending", false); }
    public String host() { return prefs.getString("host", ""); }
    public String requestId() { return prefs.getString("request", ""); }
    public long generation() { return prefs.getLong("generation", -1); }
    public int attempts() { return prefs.getInt("attempts", 0); }
    public long requestedAt() { return prefs.getLong("requestedAt", 0); }

    public String tokenFor(String host, long generation) {
        synchronized (LOCK) {
            return pending() && host().equals(host) && prefs.getLong("generation", -1) == generation
                    ? prefs.getString("request", null) : null;
        }
    }

    /** Rotate the token before each restart so a delayed prior attempt cannot confirm this one. */
    public void launched(long now) throws IOException {
        synchronized (LOCK) {
            save(prefs.edit().putInt("attempts", attempts() + 1).putLong("requestedAt", now)
                    .putString("request", UUID.randomUUID().toString()).remove("outcome"));
        }
    }

    public boolean record(String caller, Bundle report) {
        synchronized (LOCK) {
            if (report == null) return false;
            String token = tokenFor(caller, report.getLong(BridgeContract.KEY_GENERATION, -1));
            String session = report.getString(BridgeContract.KEY_SESSION_ID);
            ArrayList<String> started = report.getStringArrayList(BridgeContract.KEY_STARTED_MODULES);
            if (token == null || !token.equals(report.getString(BridgeContract.KEY_APPLY_REQUEST))
                    || !caller.equals(report.getString(BridgeContract.KEY_PROCESS_NAME))
                    || session == null || session.isEmpty() || session.length() > 128
                    || started == null || started.size() > 1024) return false;
            Set<String> expected = prefs.getStringSet("expected", Collections.emptySet());
            Outcome outcome = report.getBoolean(BridgeContract.KEY_SAFE_MODE, false) ? Outcome.SAFE_MODE
                    : expected.equals(new HashSet<>(started)) ? Outcome.LOADED : Outcome.FAILED;
            // A duplicate receipt may not overwrite an already accepted result.
            if (prefs.contains("outcome")) return true;
            return prefs.edit().putString("outcome", outcome.name()).putString("session", session).commit();
        }
    }

    public Outcome outcome() {
        return Outcome.valueOf(prefs.getString("outcome", Outcome.WAITING.name()));
    }

    public void finish() throws IOException {
        synchronized (LOCK) { save(prefs.edit().putBoolean("pending", false)); }
    }

    private void save(SharedPreferences.Editor edit) throws IOException {
        if (!edit.commit()) throw new IOException("Could not save apply request");
    }
}
