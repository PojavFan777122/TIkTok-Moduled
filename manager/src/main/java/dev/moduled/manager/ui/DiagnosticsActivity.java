package dev.moduled.manager.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import dev.moduled.core.CrashReports;
import dev.moduled.core.Result;
import dev.moduled.core.Snapshot;
import dev.moduled.manager.AppExecutors;
import dev.moduled.manager.R;
import dev.moduled.manager.storage.SnapshotStore;
import dev.moduled.ui.Clipboard;
import dev.moduled.ui.Dialogs;
import dev.moduled.ui.Formatters;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Диагностика (ТЗ §16.4, §18, §22, §21.2 экран 8): журнал runtime, отчёты о
 * сбоях с кнопкой «Скопировать» (автокопирование — только по явному согласию,
 * §18.5), сведения о мосте и возрасте снимка, состояние safe mode, контур
 * B-001.
 */
public final class DiagnosticsActivity extends BaseScreenActivity {

    private static final int REQUEST_EXPORT_DIAGNOSTIC = 5101;

    /** Запрос перезапуска хоста передаётся с экрана модулей (§19). */
    public static final String EXTRA_RESTART_REQUEST = "restartRequest";

    private LinearLayout column;
    private String pendingExportName;
    private String pendingExportText;

    @Override
    protected void onCreateScreen(Bundle savedInstanceState) {
        toolbar.setTitle(R.string.screen_diagnostics);
        column = scrollContent();
        if (getIntent().getBooleanExtra(EXTRA_RESTART_REQUEST, false)) {
            column.addView(body(getString(R.string.modules_restart_host)
                    + ": перезапуск планируется runtime'ом хоста (§19); "
                    + "при недоступном механизме — инструкция запустить приложение вручную."));
        }
        column.addView(body(getString(R.string.diagnostics_crash_coverage)));
        renderBridgeInfo();
        renderSnapshot();
        renderRuntimeLog();
        renderCrashReports();
        renderB001();
    }

    private void renderBridgeInfo() {
        DiagnosticCard card = diagnosticCard(getString(R.string.diagnostics_bridge_info));
        setReport(card, "bridge-info", "authority: "
                + dev.moduled.core.BridgeContract.AUTHORITY + '\n'
                + "permission: " + dev.moduled.core.BridgeContract.PERMISSION + '\n'
                + "проверка вызывающего: UID + сертификат (signature), §20.2\n"
                + "пути к файлам: только из внутреннего реестра, не из IPC-параметров");
    }

    private void renderSnapshot() {
        DiagnosticCard card = diagnosticCard(getString(R.string.diagnostics_snapshot));
        AppExecutors.get().background(() -> {
            SnapshotStore store = new SnapshotStore(app().storageRoot());
            Result<Snapshot> active = store.active();
            long generation = store.currentGeneration();
            String text;
            if (active.isOk()) {
                long age = System.currentTimeMillis() - active.value().createdWallMs;
                text = "поколение: " + generation
                        + "\nвозраст: " + Formatters.humanAge(age)
                        + (age > MainActivity.STALE_AFTER_MS ? " (устарел)" : "")
                        + "\nмодулей в снимке: " + active.value().modules.size();
            } else {
                text = getString(R.string.main_snapshot_none);
            }
            AppExecutors.get().main(() -> setReport(card, "snapshot", text));
        });
    }

    private void renderRuntimeLog() {
        DiagnosticCard card = diagnosticCard(getString(R.string.diagnostics_runtime_log));
        AppExecutors.get().background(() -> {
            File logFile = new File(app().logsRoot(), "runtime.log");
            String text = readTail(logFile, 200);
            AppExecutors.get().main(() -> setReport(card, "runtime-log", text));
        });
    }

    private void renderCrashReports() {
        DiagnosticCard card = diagnosticCard(getString(R.string.diagnostics_crash_reports));
        TextView empty = body(getString(R.string.diagnostics_empty));
        empty.setVisibility(View.GONE);
        card.details.addView(empty);

        AppExecutors.get().background(() -> {
            CrashReports reports = app().crashReports();
            List<File> files = reports.reports();
            List<String> texts = new ArrayList<>();
            StringBuilder allReports = new StringBuilder();
            for (File file : files) {
                String text = readTail(file, 400);
                texts.add(text);
                if (allReports.length() > 0) {
                    allReports.append("\n\n");
                }
                allReports.append(file.getName()).append(":\n").append(text);
            }
            String exportText = allReports.toString();
            AppExecutors.get().main(() -> {
                if (files.isEmpty()) {
                    empty.setVisibility(View.VISIBLE);
                    return;
                }

                addActions(card, "crash-reports", exportText);
                for (int i = 0; i < files.size(); i++) {
                    File file = files.get(i);
                    String text = texts.get(i);
                    DiagnosticCard reportCard = diagnosticCard(file.getName(), false);
                    setReport(reportCard, file.getName(), text);
                    card.details.addView(reportCard.card);
                }
            });
        });
    }

    /**
     * B-001 (§18.6): журнал показывает, что исходный обработчик сбоев хоста
     * сохранён до передачи ему управления. Закрытие дефекта возможно только по
     * реальному stack trace с устройства (§25) — здесь честное состояние контура.
     */
    private void renderB001() {
        DiagnosticCard card = diagnosticCard(getString(R.string.diagnostics_b001));
        AppExecutors.get().background(() -> {
            boolean installed = CrashReports.verifyHandlerStillInstalled(app().crashHandler());
            String text = "Обработчик диагностики TModules: "
                    + (installed ? "установлен" : "не установлен (или заменён хостом)")
                    + "\nПроверка сбоев записи/замены handler хостом: выполняется при старте."
                    + "\nРеальный stack trace B-001 с устройства: НЕ ПОЛУЧЕН — дефект не закрыт,"
                    + "\nконтур диагностики поставлен (§18.6, §25).";
            AppExecutors.get().main(() -> setReport(card, "b001", text));
        });
    }

    private DiagnosticCard diagnosticCard(String label) {
        return diagnosticCard(label, true);
    }

    private DiagnosticCard diagnosticCard(String label, boolean addToColumn) {
        MaterialCardView card = new MaterialCardView(this);
        if (!addToColumn) {
            // Nested reports use a quiet filled surface inside the outlined section.
            card.setCardBackgroundColor(themeColor(
                    com.google.android.material.R.attr.colorSurfaceContainerHigh));
            card.setStrokeWidth(0);
        }

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(10), dp(12), dp(2));

        MaterialButton toggle = new MaterialButton(new ContextThemeWrapper(this,
                R.style.ThemeOverlay_Moduled_Button_Text));
        toggle.setTextAppearance(R.style.TextAppearance_Moduled_CardTitle);
        toggle.setMinHeight(dp(52));
        toggle.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
        toggle.setInsetTop(0);
        toggle.setInsetBottom(0);
        toggle.setText(label + "  ▾");
        toggle.setContentDescription(label + ", свернуто");

        LinearLayout details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setVisibility(View.GONE);

        DiagnosticCard result = new DiagnosticCard(card, details);
        toggle.setOnClickListener(v -> {
            result.expanded = !result.expanded;
            details.setVisibility(result.expanded ? View.VISIBLE : View.GONE);
            toggle.setText(label + (result.expanded ? "  ▴" : "  ▾"));
            toggle.setContentDescription(label
                    + (result.expanded ? ", развернуто" : ", свернуто"));
            toggle.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
        });
        toggle.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host,
                                                           AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setContentDescription(label
                        + (result.expanded ? ", развернуто" : ", свернуто"));
                info.addAction(result.expanded
                        ? AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE
                        : AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    info.setStateDescription(result.expanded ? "развернуто" : "свернуто");
                }
            }

            @Override
            public boolean performAccessibilityAction(View host, int action, Bundle args) {
                if ((action == AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND.getId()
                        && !result.expanded)
                        || (action == AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE
                        .getId() && result.expanded)) {
                    toggle.performClick();
                    return true;
                }
                return super.performAccessibilityAction(host, action, args);
            }
        });

        content.addView(toggle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(details, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(content, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardParams.bottomMargin = dp(12);
        if (addToColumn) {
            column.addView(card, cardParams);
        } else {
            card.setLayoutParams(cardParams);
        }
        return result;
    }

    private void setReport(DiagnosticCard card, String name, String text) {
        TextView report = mono(text);
        report.setPadding(dp(4), dp(8), dp(4), dp(12));
        card.details.addView(report, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addActions(card, name, text);
    }

    private void addActions(DiagnosticCard card, String name, String text) {
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);

        MaterialButton copy = actionButton(getString(R.string.diagnostics_copy),
                v -> Clipboard.copyText(this, name, text));
        MaterialButton export = actionButton(getString(R.string.diagnostics_export),
                v -> beginExport(name, text));
        actions.addView(copy, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams exportParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        exportParams.leftMargin = dp(8);
        actions.addView(export, exportParams);
        card.details.addView(actions, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private MaterialButton actionButton(String text, View.OnClickListener onClick) {
        MaterialButton button = new MaterialButton(this, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        button.setText(text);
        button.setMinHeight(dp(52));
        button.setOnClickListener(onClick);
        return button;
    }

    private void beginExport(String name, String text) {
        pendingExportName = name + ".txt";
        pendingExportText = text;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, pendingExportName);
        try {
            startActivityForResult(intent, REQUEST_EXPORT_DIAGNOSTIC);
        } catch (android.content.ActivityNotFoundException e) {
            pendingExportName = null;
            pendingExportText = null;
            Dialogs.showError(this, getString(R.string.state_error), e.getMessage());
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_EXPORT_DIAGNOSTIC) {
            return;
        }

        String name = pendingExportName;
        String text = pendingExportText;
        pendingExportName = null;
        pendingExportText = null;
        if (resultCode != RESULT_OK || data == null || data.getData() == null
                || text == null) {
            return;
        }

        Uri uri = data.getData();
        AppExecutors.get().background(() -> {
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) {
                    throw new IOException("не удалось открыть файл для записи");
                }
                out.write(text.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                AppExecutors.get().main(() -> Dialogs.showError(this,
                        getString(R.string.state_error),
                        "Экспорт " + name + " не удался: " + e.getMessage()));
            }
        });
    }

    private String readTail(File file, int maxLines) {
        if (file == null || !file.isFile()) {
            return getString(R.string.diagnostics_empty);
        }
        try {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            if (lines.size() > maxLines) {
                lines = lines.subList(lines.size() - maxLines, lines.size());
            }
            return String.join("\n", lines);
        } catch (IOException e) {
            return getString(R.string.state_error) + ": " + e.getMessage();
        }
    }

    private final class DiagnosticCard {
        final MaterialCardView card;
        final LinearLayout details;
        boolean expanded;

        DiagnosticCard(MaterialCardView card, LinearLayout details) {
            this.card = card;
            this.details = details;
        }
    }
}
