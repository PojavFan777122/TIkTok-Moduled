package dev.moduled.runtime;

import android.content.Context;
import android.content.Intent;
import android.os.Process;
import android.os.SystemClock;
import dev.moduled.api.RestartResult;

/**
 * Программный перезапуск хоста (ТЗ §19).
 *
 * <p>Порядок: сохранение состояния → согласование (ограничение частоты и safe
 * mode) → допустимое планирование запуска → завершение своего процесса. Это не
 * системный force stop и не гарантия остановки всех процессов. Фоновый запуск
 * Activity ограничен ОС, поэтому при отказе планирования возвращается
 * {@code MANUAL_REQUIRED} с инструкцией открыть приложение вручную.</p>
 *
 * <p>Перезапуск не сбрасывает счётчик сбоев и не обходит safe mode.</p>
 */
public final class RestartCoordinator {

    private final Context hostContext;
    private final RestartRateLimiter limiter;
    private final RuntimeLog log;
    private final boolean safeMode;

    public RestartCoordinator(Context hostContext, RestartRateLimiter limiter,
                              RuntimeLog log, boolean safeMode) {
        this.hostContext = hostContext;
        this.limiter = limiter;
        this.log = log;
        this.safeMode = safeMode;
    }

    public RestartResult requestRestart(String moduleId, String reason) {
        if (safeMode) {
            log.log(RuntimeEvent.RESTART_REJECTED, moduleId,
                    "Restart denied: safe mode is active");
            return RestartResult.of(RestartResult.Status.UNAVAILABLE,
                    "Restart unavailable in safe mode");
        }
        if (!limiter.allow(SystemClock.elapsedRealtime()) || !allowPersistedRequest()) {
            log.log(RuntimeEvent.RESTART_REJECTED, moduleId,
                    "Restart denied by rate limit (loop protection)");
            return RestartResult.of(RestartResult.Status.RATE_LIMITED,
                    "Too many restart requests; try again later");
        }
        log.log(RuntimeEvent.RESTART_REQUESTED, moduleId, "Restart requested: " + reason);

        RestartResult scheduled = scheduleRelaunch();
        if (scheduled.status() != RestartResult.Status.SCHEDULED) {
            return scheduled;
        }
        // The foreground trampoline stops this process after it has started.
        return scheduled;
    }

    /** Only the authenticated manager Activity calls this; never exposed through ModuleContext. */
    RestartResult requestManualRestart(String reason) {
        log.log(RuntimeEvent.RESTART_REQUESTED, "manager", "Manual restart requested: " + reason);
        // Manual restarts neither consume the module budget nor reset crash/safe-mode state.
        return scheduleRelaunch();
    }

    private RestartResult scheduleRelaunch() {
        try {
            android.app.ActivityManager.RunningAppProcessInfo process =
                    new android.app.ActivityManager.RunningAppProcessInfo();
            android.app.ActivityManager.getMyMemoryState(process);
            if (process.importance > android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) {
                return RestartResult.of(RestartResult.Status.MANUAL_REQUIRED,
                        "Restart requires a foreground host: open TikTok and retry");
            }
            Intent launch = hostContext.getPackageManager()
                    .getLaunchIntentForPackage(hostContext.getPackageName());
            if (launch == null) {
                return RestartResult.of(RestartResult.Status.MANUAL_REQUIRED,
                        "Launcher intent not found: open the app manually");
            }
            Intent trampoline = new Intent(hostContext, RestartTrampolineActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(RestartTrampolineActivity.EXTRA_PID, Process.myPid());
            hostContext.startActivity(trampoline);
            return RestartResult.of(RestartResult.Status.SCHEDULED,
                    "Restart scheduled; if blocked by the OS, open the app manually");
        } catch (RuntimeException e) {
            return RestartResult.of(RestartResult.Status.MANUAL_REQUIRED,
                    "Autostart blocked by the OS (" + e.getMessage() + "): open the app manually");
        }
    }

    private synchronized boolean allowPersistedRequest() {
        // Process restarts must not reset loop protection. Elapsed time also
        // lets us discard a previous boot's state when the clock goes backwards.
        android.content.SharedPreferences prefs = hostContext.getSharedPreferences(
                "tmoduled-restart", Context.MODE_PRIVATE);
        long now = SystemClock.elapsedRealtime();
        long start = prefs.getLong("windowStart", -1);
        int count = prefs.getInt("requests", 0);
        if (start < 0 || now < start || now - start >= 300_000L) {
            start = now;
            count = 0;
        }
        if (count >= 2) {
            return false;
        }
        return prefs.edit().putLong("windowStart", start).putInt("requests", count + 1).commit();
    }
}
