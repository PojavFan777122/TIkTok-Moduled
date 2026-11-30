package dev.moduled.patcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Выбор точки запуска runtime по фактическому анализу APK (ТЗ §7.2 PAT-08).
 *
 * <p>Порядок предпочтения: существующее {@code android:name} application класса
 * (его нужно сохранить — PAT-10), иначе стандартный {@code android.app.Application}.
 * В существующий Application внедряется вызов bootstrap после attachBaseContext.
 * Если своего Application нет, в manifest вставляется runtime Application.</p>
 */
public final class EntryPointAnalysis {

    /** Способ вставки, выбранный анализом. */
    public enum Strategy {
        /** В manifest есть пользовательский Application: оборачиваем его. */
        WRAP_EXISTING_APPLICATION,
        /** Bootstrap is inserted into the original Application's DEX. */
        INJECT_EXISTING_APPLICATION,
        /** Пользовательского Application нет: вставляем runtime напрямую. */
        INSERT_APPLICATION,
        /** Manifest не читается: патч невозможен. */
        UNSUPPORTED
    }

    public final Strategy strategy;
    public final String originalApplicationName;
    public final String runtimeClassName;
    public final List<String> requiredPermissions;
    public final List<String> notes;

    public EntryPointAnalysis(Strategy strategy, String originalApplicationName,
                              String runtimeClassName, List<String> requiredPermissions,
                              List<String> notes) {
        this.strategy = strategy;
        this.originalApplicationName = originalApplicationName;
        this.runtimeClassName = runtimeClassName;
        this.requiredPermissions = Collections.unmodifiableList(new ArrayList<>(requiredPermissions));
        this.notes = Collections.unmodifiableList(new ArrayList<>(notes));
    }

    public static EntryPointAnalysis from(ApkAnalysis analysis) {
        return from(analysis, null);
    }

    /**
     * Анализирует точку запуска, используя сохранённое имя Application, если
     * manifest уже содержит runtime. Это важно при повторном патче: manifest
     * закономерно указывает на runtime, а adapter.json хранит настоящий класс
     * хоста.
     */
    public static EntryPointAnalysis from(ApkAnalysis analysis,
                                          String restoredOriginalApplicationName) {
        List<String> notes = new ArrayList<>();
        List<String> permissions = new ArrayList<>();
        // Runtime требует INTERNET только если модули сами обращаются к сети;
        // на старте сеть не используется (RUN-03), поэтому разрешение хоста не
        // расширяется: патч не добавляет новых разрешений.
        String original = restoredOriginalApplicationName != null
                ? restoredOriginalApplicationName : analysis.applicationName;
        if (original != null && !original.isEmpty()) {
            if (original.startsWith(".")) {
                original = analysis.packageId + original;
            } else if (!original.contains(".")) {
                original = analysis.packageId + "." + original;
            }
        }
        Strategy strategy;
        if (original == null || original.isEmpty() || "android.app.Application".equals(original)) {
            strategy = Strategy.INSERT_APPLICATION;
            notes.add("Manifest <application> has no android:name: the runtime class will be inserted.");
        } else if (original.startsWith("dev.moduled.runtime.")) {
            strategy = Strategy.WRAP_EXISTING_APPLICATION;
            notes.add("Manifest already specifies the runtime class (" + original
                    + "): input previously modified (PAT-11).");
        } else {
            strategy = Strategy.INJECT_EXISTING_APPLICATION;
            notes.add("Existing Application preserved: " + original
                    + ". Bootstrap runs after attachBaseContext on the actual host instance.");
        }
        if (analysis.providerAuthorities.contains("dev.moduled.manager.bridge")) {
            notes.add("Bridge authority already declared in APK: no duplicate created.");
        }
        return new EntryPointAnalysis(strategy, original,
                strategy == Strategy.INJECT_EXISTING_APPLICATION ? original
                        : "dev.moduled.runtime.RuntimeApplication", permissions, notes);
    }

    public String toText() {
        StringBuilder sb = new StringBuilder();
        sb.append("Entry point: ").append(strategy).append('\n');
        sb.append("  runtime class: ").append(runtimeClassName).append('\n');
        if (originalApplicationName != null && !originalApplicationName.isEmpty()) {
            sb.append("  original Application: ").append(originalApplicationName).append('\n');
        }
        sb.append("  added permissions: ")
                .append(requiredPermissions.isEmpty() ? "(none)" : requiredPermissions)
                .append('\n');
        for (String note : notes) {
            sb.append("  note: ").append(note).append('\n');
        }
        return sb.toString();
    }
}
