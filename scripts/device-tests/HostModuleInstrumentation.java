package dev.moduled.devicetests;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.telephony.TelephonyManager;
import dalvik.system.DexClassLoader;
import dev.moduled.api.*;
import dev.moduled.core.*;
import dev.moduled.runtime.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipEntry;

/** Runs in the installed host; does not replace its APK or saved module configs. */
public final class HostModuleInstrumentation extends Instrumentation {
    private Bundle arguments = new Bundle();
    private final AtomicBoolean started = new AtomicBoolean();
    private final Properties options = new Properties();

    @Override public Application newApplication(ClassLoader loader, String className, Context context)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        try (InputStream input = getContext().getAssets().open("device-options.properties")) {
            options.load(input);
        } catch (IOException failure) {
            throw new IllegalStateException("Device test options unavailable", failure);
        }
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(15000);
                if (started.get()) return;
                File log = new File(context.getFilesDir(), "tmoduled/logs/runtime.log");
                if (log.isFile()) {
                    List<String> lines = Files.readAllLines(log.toPath(), StandardCharsets.UTF_8);
                    for (String line : lines.subList(Math.max(0, lines.size() - 70), lines.size())) emit(line);
                }
                for (Map.Entry<Thread, StackTraceElement[]> entry : Thread.getAllStackTraces().entrySet()) {
                    if (!entry.getKey().getName().equals("main")
                            && !entry.getKey().getName().contains("Instr")) continue;
                    emit("STARTUP THREAD: " + entry.getKey());
                    for (StackTraceElement frame : entry.getValue()) emit("  at " + frame);
                }
                emit("Framework runner has not entered onStart; running checks from the startup observer");
                onStart();
            } catch (Throwable failure) {
                emit("Watchdog error: " + failure);
            }
        }, "tmoduled-startup-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
        return super.newApplication(loader, className, context);
    }

    @Override public void onCreate(Bundle args) {
        arguments = args == null ? new Bundle() : args;
        super.onCreate(args);
        emit("Instrumentation onCreate");
        new Thread(this::onStart, "tmoduled-module-checks").start();
    }

    private void emit(String message) {
        Bundle output = new Bundle();
        output.putString("stream", message + "\n");
        sendStatus(0, output);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    @Override public void onStart() {
        if (!started.compareAndSet(false, true)) return;
        Bundle result = new Bundle();
        try {
            Context host = getTargetContext();
            emit("DEVICE: API=" + android.os.Build.VERSION.SDK_INT + "; ABI=" + android.os.Build.CPU_ABI);
            RuntimeBootstrap runtime = RuntimeBootstrap.get();
            check(runtime != null, "Host bootstrap did not initialize RuntimeBootstrap");
            RuntimeDiagnostics diagnostics = runtime.diagnostics();
            emit(diagnostics.toReport());
            check(!diagnostics.safeMode, "Host is in safe mode; inspect crash history before resetting");
            String restartSince = options.getProperty("restartSince", "");
            if (!restartSince.isEmpty()) verifyManagerRestart(host, diagnostics, Long.parseLong(restartSince));
            Snapshot snapshot;
            if (Boolean.parseBoolean(options.getProperty("offline"))) {
                check(diagnostics.snapshotStale && diagnostics.snapshotOrigin.startsWith("cache:"),
                        "Offline startup did not use the local cache");
                File active = ModulePaths.activeSnapshot(new File(host.getFilesDir(), "tmoduled").toPath()).toFile();
                snapshot = SnapshotCodec.decode(new String(Files.readAllBytes(active.toPath()), StandardCharsets.UTF_8)).value();
                emit("PASS offline startup: " + diagnostics.snapshotOrigin);
            } else {
                Bundle response = host.getContentResolver().call(Uri.parse("content://" + BridgeContract.AUTHORITY),
                        BridgeContract.METHOD_GET_SNAPSHOT, null, new Bundle());
                check(response != null && response.getBoolean(BridgeContract.KEY_OK), "Bridge failed: " + response);
                snapshot = SnapshotCodec.decode(response.getString(BridgeContract.KEY_SNAPSHOT_JSON)).value();
            }
            check(snapshot.generation == diagnostics.snapshotGeneration, "Host did not load the current manager generation");
            String expectedGeneration = options.getProperty("generation", "");
            check(expectedGeneration.isEmpty() || Long.parseLong(expectedGeneration) == snapshot.generation,
                    "Unexpected snapshot generation: " + snapshot.generation);
            for (Snapshot.ModuleEntry entry : snapshot.modules) {
                ModuleRuntimeState state = null;
                for (ModuleRuntimeState candidate : runtime.moduleStates()) {
                    if (entry.id.equals(candidate.moduleId)) state = candidate;
                }
                if (!entry.enabled) {
                    check(state == null, "Disabled module was loaded: " + state);
                    emit("PASS disabled module absent: " + entry.id);
                    continue;
                }
                check(state != null && state.isRunnable(), "Enabled module did not start: " + entry.id + "; " + state);
                File configFile = ModulePaths.configFile(new File(host.getFilesDir(), "tmoduled").toPath(), entry.id).value().toFile();
                byte[] bytes = configFile.isFile() ? Files.readAllBytes(configFile.toPath()) : new byte[0];
                check(entry.configSha256.equalsIgnoreCase(Hashing.sha256Hex(bytes)), "Cached config differs from the published snapshot");
                emit("PASS installed " + state + "; versionCode=" + entry.versionCode + "; hooks=" + state.hooksInstalled);
            }
            String country = options.getProperty("country", "");
            if (!country.isEmpty()) {
                TelephonyManager telephony = (TelephonyManager) host.getSystemService(Context.TELEPHONY_SERVICE);
                check(country.equals(telephony.getSimCountryIso()), "Installed SIM hook did not apply " + country);
                check(country.equals(telephony.getNetworkCountryIso()), "Installed network hook did not apply " + country);
                int installedHooks = 0;
                for (ModuleRuntimeState state : runtime.moduleStates()) {
                    if ("dev.moduled.region".equals(state.moduleId)) installedHooks = state.hooksInstalled;
                }
                check(installedHooks > 0, "Installed region did not register ART hooks");
                emit("PASS installed ART config: SIM=" + country + "; network=" + country + "; hooks=" + installedHooks);
            }
            if (!Boolean.parseBoolean(options.getProperty("diagnosticsOnly"))) {
                for (String module : new String[]{"sample-module", "inapp-manager", "region-module", "clipboard-module"}) {
                    checkModule(module, host);
                }
            }
            result.putString("stream", "PASS: installed snapshot and module checks completed\n");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable failure) {
            StringWriter trace = new StringWriter();
            failure.printStackTrace(new PrintWriter(trace));
            result.putString("stream", "FAIL: " + trace);
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private void verifyManagerRestart(Context host, RuntimeDiagnostics diagnostics, long since) throws IOException {
        File log = new File(host.getFilesDir(), "tmoduled/logs/runtime.log");
        String requestSession = null;
        String completedSession = null;
        Set<String> startedModules = new HashSet<>();
        for (String line : Files.readAllLines(log.toPath(), StandardCharsets.UTF_8)) {
            String[] fields = line.split("\\|", 7);
            if (fields.length != 7 || !fields[2].equals(host.getPackageName())) continue;
            long timestamp;
            try { timestamp = Long.parseLong(fields[0]); } catch (NumberFormatException ignored) { continue; }
            if (timestamp < since) continue;
            if (fields[4].equals("RESTART_REQUESTED") && fields[5].equals("manager")) {
                requestSession = fields[3];
                completedSession = null;
                startedModules.clear();
            } else if (requestSession != null && !fields[3].equals(requestSession)
                    && !fields[3].equals(diagnostics.sessionId)) {
                if (fields[4].equals("MODULE_STARTED")) startedModules.add(fields[3] + ":" + fields[5]);
                if (fields[4].equals("BOOTSTRAP_DONE")) completedSession = fields[3];
            }
        }
        check(requestSession != null, "No manager restart request recorded after " + since);
        check(completedSession != null, "Restarted host did not complete a fresh bootstrap before this verification launch");
        for (ModuleRuntimeState state : diagnostics.moduleStates) {
            if (state.isRunnable()) check(startedModules.contains(completedSession + ":" + state.moduleId),
                    "Restarted host did not start " + state.moduleId);
        }
        emit("PASS manager restart bootstrap: session=" + requestSession + " -> " + completedSession);
    }

    private void checkModule(String name, Context host) throws Exception {
        Map<String, byte[]> files = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(getContext().getAssets().open(name + ".zip"))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                ByteArrayOutputStream data = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int count;
                while ((count = zip.read(buffer)) != -1) data.write(buffer, 0, count);
                files.put(entry.getName(), data.toByteArray());
            }
        }
        ModuleManifest manifest = ManifestValidator.validate(files.get("module.json")).value();
        File directory = new File(host.getCodeCacheDir(), "tmoduled-device-tests/" + name);
        check(directory.isDirectory() || directory.mkdirs(), "Cannot create test DEX directory");
        File dex = new File(directory, "classes.dex");
        if (dex.exists()) check(dex.delete(), "Cannot replace previous test DEX");
        try (FileOutputStream output = new FileOutputStream(dex)) {
            check(dex.setReadOnly(), "Cannot protect test DEX");
            output.write(files.get("classes.dex"));
        }
        ClassLoader loader = new DexClassLoader(dex.getPath(), directory.getPath(), null, host.getClassLoader());
        TModule module = (TModule) Class.forName(manifest.entrypoint, true, loader).getDeclaredConstructor().newInstance();
        byte[] config = files.get("default-config.txt");
        if (name.equals("region-module")) {
            config = "enabled=true\nregion=JP\nsimCountry=JP\nlanguage=ja\nfakeSim=true\n"
                    .getBytes(StandardCharsets.UTF_8);
        }
        final byte[] configBytes = config == null ? new byte[0] : config;
        RuntimeLog log = new RuntimeLog(new File(directory, "verification.log"), host.getPackageName());
        PineHookBackend backend = new PineHookBackend();
        BackendHookApi hooks = new BackendHookApi(backend, log, manifest.id);
        HostInfo info = RuntimeOptions.builder(host).build().hostInfo;
        ModuleLogger logger = new ModuleLogger() {
            public void log(Level level, String message) { emit(manifest.id + " " + level + ": " + message); }
            public void log(Level level, String message, Throwable throwable) { log(level, message + ": " + throwable); }
        };
        ModuleContext context = new ModuleContext() {
            public Context hostContext() { return host.getApplicationContext(); }
            public ClassLoader hostClassLoader() { return host.getClassLoader(); }
            public ClassLoader moduleClassLoader() { return loader; }
            public String moduleId() { return manifest.id; }
            public String moduleVersion() { return manifest.version; }
            public long moduleVersionCode() { return manifest.versionCode; }
            public int apiVersion() { return 1; }
            public String runtimeVersion() { return RuntimeVersion.VERSION; }
            public String processName() { return host.getPackageName(); }
            public boolean isMainProcess() { return true; }
            public File dataDirectory() { return directory; }
            public ConfigSnapshot config() { return new RuntimeConfigSnapshot(configBytes, Hashing.sha256Hex(configBytes), 1); }
            public ModuleLogger log() { return logger; }
            public HookApi hooks() { return hooks; }
            public HostInfo host() { return info; }
            public RestartResult requestRestart(String reason) {
                return RestartResult.of(RestartResult.Status.UNAVAILABLE, "Test does not restart the host");
            }
        };
        try {
            module.onLoad(context);
            if (name.equals("sample-module")) {
                check(Boolean.TRUE.equals(module.getClass().getMethod("isLoaded").invoke(module)), "Sample did not load");
            } else if (name.equals("inapp-manager")) {
                check(Boolean.FALSE.equals(module.getClass().getMethod("isReadOnly").invoke(module)), "In-app manager bridge unavailable");
            } else if (name.equals("region-module")) {
                check(hooks.installedCount() > 0, "No ART hooks installed: " + backend.unavailabilityReason());
                TelephonyManager telephony = (TelephonyManager) host.getSystemService(Context.TELEPHONY_SERVICE);
                check("jp".equals(telephony.getSimCountryIso()), "SIM country interception failed");
                check("jp".equals(telephony.getNetworkCountryIso()), "Network country interception failed");
                check("ja".equals(Locale.getDefault().getLanguage()), "Locale did not change");
                emit("PASS actual ART: SIM=jp; network=jp; hooks=" + hooks.installedCount());
            } else if (name.equals("clipboard-module")) {
                Intent launch = host.getPackageManager().getLaunchIntentForPackage(host.getPackageName());
                check(launch != null, "Host has no launcher");
                CountDownLatch resumed = new CountDownLatch(1);
                AtomicReference<Throwable> failure = new AtomicReference<>();
                Application application = (Application) host.getApplicationContext();
                Application.ActivityLifecycleCallbacks observer = new Application.ActivityLifecycleCallbacks() {
                    public void onActivityCreated(Activity activity, Bundle state) { }
                    public void onActivityStarted(Activity activity) { }
                    public void onActivityResumed(Activity activity) {
                        // Android permits clipboard reads only once the window gains focus.
                        activity.getWindow().getDecorView().postDelayed(new Runnable() {
                            private int attempts;
                            public void run() {
                                if (!activity.hasWindowFocus() && ++attempts < 50) {
                                    activity.getWindow().getDecorView().postDelayed(this, 100);
                                    return;
                                }
                                try {
                                    check(activity.hasWindowFocus(), "Host window never gained focus");
                                    ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                                    check(clipboard.hasPrimaryClip() && "hello world".contentEquals(
                                            clipboard.getPrimaryClip().getItemAt(0).getText()), "Clipboard was not updated");
                                } catch (Throwable error) {
                                    failure.set(error);
                                } finally {
                                    resumed.countDown();
                                }
                            }
                        }, 100);
                    }
                    public void onActivityPaused(Activity activity) { }
                    public void onActivityStopped(Activity activity) { }
                    public void onActivitySaveInstanceState(Activity activity, Bundle state) { }
                    public void onActivityDestroyed(Activity activity) { }
                };
                application.registerActivityLifecycleCallbacks(observer);
                try {
                    host.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    check(resumed.await(30, TimeUnit.SECONDS), "No host Activity resumed within 30 seconds");
                    check(failure.get() == null, "Clipboard lifecycle check failed: " + failure.get());
                    emit("PASS clipboard after real Activity resume: hello world");
                } finally {
                    application.unregisterActivityLifecycleCallbacks(observer);
                }
            }
            emit("PASS packaged DEX " + manifest.id);
        } finally {
            module.onUnload();
        }
    }
}
