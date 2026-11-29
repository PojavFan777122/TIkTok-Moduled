package dev.moduled.patcher;

import dev.moduled.core.Result;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Проверка структуры готового APK требованиями установщика Android.
 *
 * <p>Проверка подписи ({@code ApkVerifier}) подтверждает только целостность и
 * корректность схем подписи. Android PackageParser при установке дополнительно
 * требует от самого архива:</p>
 * <ul>
 *   <li>{@code AndroidManifest.xml} присутствует и читается;</li>
 *   <li>{@code resources.arsc} не сжат (Android 11+, targetSdk 30+);</li>
 *   <li>{@code lib/**.so} выровнены на страницу памяти, если лежат несжатыми;</li>
 *   <li>нет дубликатов имён, абсолютных путей и сегментов {@code ..}.</li>
 * </ul>
 *
 * <p>Раньше эти условия не проверялись, и APK, который формально имел верную
 * подпись, отклонялся установщиком с сообщением «There was a problem while
 * parsing the package». Теперь причины собираются в отчёт патча.</p>
 */
public final class ApkStructureCheck {

    /** Требование 16 КБ-страниц: Android 15+ и библиотеки без извлечения. */
    private static final int NATIVE_PAGE_ALIGNMENT = 16384;
    private static final int ARSC_ALIGNMENT = 4;

    private ApkStructureCheck() {
    }

    /** Результат проверки: подтверждённые факты и причины отказа установщика. */
    public static final class Report {
        public final List<String> checks = new ArrayList<>();
        public final List<String> problems = new ArrayList<>();

        public boolean installable() {
            return problems.isEmpty();
        }
    }

    /**
     * @param targetSdk {@code android:targetSdkVersion} host-приложения: от него
     *                  зависит, запрещён ли сжатый {@code resources.arsc}
     *                  (Android 11+ отклоняет его начиная с targetSdk 30).
     */
    public static Result<Report> check(File apk, int targetSdk) {
        Result<List<ZipRewriter.EntryLayout>> inspected = ZipRewriter.inspect(apk);
        if (!inspected.isOk()) {
            return Result.fail(inspected.errorCode(), inspected.errorMessage());
        }
        Report report = new Report();
        List<ZipRewriter.EntryLayout> layouts = inspected.value();
        report.checks.add("Записей в APK: " + layouts.size());
        if (layouts.isEmpty()) {
            report.problems.add("APK не содержит записей");
            return Result.ok(report);
        }

        Set<String> names = new HashSet<>();
        ZipRewriter.EntryLayout manifest = null;
        ZipRewriter.EntryLayout arsc = null;
        int nativeLibraries = 0;
        int compressedNativeLibraries = 0;
        int misalignedNativeLibraries = 0;
        int dexEntries = 0;
        for (ZipRewriter.EntryLayout layout : layouts) {
            String name = layout.name;
            if (!names.add(name)) {
                report.problems.add("Дубликат записи в APK: " + name);
            }
            if (name.startsWith("/") || name.contains("../") || name.indexOf('\\') >= 0) {
                report.problems.add("Недопустимое имя записи: " + name);
            }
            if ("AndroidManifest.xml".equals(name)) {
                manifest = layout;
            } else if ("resources.arsc".equals(name)) {
                arsc = layout;
            }
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.startsWith("lib/") && lower.endsWith(".so")) {
                nativeLibraries++;
                if (layout.isStored()) {
                    if (layout.dataOffset % NATIVE_PAGE_ALIGNMENT != 0) {
                        misalignedNativeLibraries++;
                    }
                } else {
                    compressedNativeLibraries++;
                }
            } else if (lower.matches("classes(?:[2-9][0-9]*|1)?\\.dex")) {
                dexEntries++;
            }
        }

        if (manifest == null) {
            report.problems.add("В APK нет AndroidManifest.xml — установщик не сможет разобрать пакет");
        }
        if (arsc == null) {
            report.problems.add("В APK нет resources.arsc");
        } else {
            if (arsc.isStored()) {
                if (arsc.dataOffset % ARSC_ALIGNMENT != 0) {
                    report.problems.add("resources.arsc не выровнен на " + ARSC_ALIGNMENT
                            + " байта (смещение данных " + arsc.dataOffset + ')');
                } else {
                    report.checks.add("resources.arsc: " + arsc.uncompressedSize
                            + " байт, несжат, выровнен на " + ARSC_ALIGNMENT);
                }
            } else if (targetSdk >= 30) {
                report.problems.add("resources.arsc сжат, а targetSdk=" + targetSdk
                        + ": Android 11+ отклоняет такой APK");
            } else {
                report.checks.add("resources.arsc: " + arsc.uncompressedSize
                        + " байт, сжат (допустимо для targetSdk=" + targetSdk + ')');
            }
        }

        if (nativeLibraries == 0) {
            report.checks.add("Native-библиотек в APK нет");
        } else {
            report.checks.add("Native-библиотек: " + nativeLibraries
                    + ", из них сжатых: " + compressedNativeLibraries
                    + ", без выравнивания " + NATIVE_PAGE_ALIGNMENT + ": "
                    + misalignedNativeLibraries);
            if (misalignedNativeLibraries > 0) {
                report.problems.add(misalignedNativeLibraries
                        + " native-библиотек не выровнены на " + NATIVE_PAGE_ALIGNMENT
                        + " байт: на Android 15+ и при extractNativeLibs=false такой APK"
                        + " не устанавливается");
            }
        }
        if (dexEntries == 0) {
            report.problems.add("В APK нет classes.dex");
        } else {
            report.checks.add("DEX-файлов: " + dexEntries);
        }
        report.checks.add("Размер APK: " + apk.length() + " байт");
        return Result.ok(report);
    }
}
