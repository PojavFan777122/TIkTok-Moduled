package dev.moduled.patcher;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Распознавание повторного патча (ТЗ §7.2 PAT-11).
 *
 * <p>Признаки: класс runtime в {@code android:name} application, объявленный
 * экран восстановления, asset {@code assets/tmoduled/adapter.json}, маркер
 * runtime в DEX. Любой из них означает, что вход уже изменён платформой.</p>
 */
public final class RepatchDetector {

    public static final class Verdict {
        public final boolean repatched;
        public final List<String> markers;

        Verdict(boolean repatched, List<String> markers) {
            this.repatched = repatched;
            this.markers = markers;
        }

        public String toText() {
            if (!repatched) {
                return "Input not modified by the platform: no markers found.";
            }
            StringBuilder sb = new StringBuilder("Input already modified by the platform. Markers:\n");
            for (String marker : markers) {
                sb.append("  • ").append(marker).append('\n');
            }
            sb.append("Repatching is idempotent: manifest changes ")
                    .append("are not duplicated, and marker entries are replaced with new versions.");
            return sb.toString();
        }
    }

    private RepatchDetector() {
    }

    public static Verdict detect(ApkAnalysis analysis, File apk) {
        List<String> markers = new ArrayList<>(analysis.markerEntries);
        if (EntryPointAnalysis.from(analysis).strategy
                == EntryPointAnalysis.Strategy.WRAP_EXISTING_APPLICATION
                && analysis.applicationName.startsWith("dev.moduled.runtime.")) {
            markers.add("android:name application = " + analysis.applicationName);
        }
        if (apk != null && ApkAnalyzer.dexContainsRuntimeMarker(apk)) {
                markers.add(ApkAnalyzer.MARKER_RUNTIME_CLASS + " found in DEX");
        }
        List<String> unique = new ArrayList<>();
        for (String marker : markers) {
            if (marker != null && !marker.isEmpty() && !unique.contains(marker)) {
                unique.add(marker);
            }
        }
        return new Verdict(!unique.isEmpty(), unique);
    }
}
