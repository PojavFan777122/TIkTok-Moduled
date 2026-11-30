package dev.moduled.manager.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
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
import dev.moduled.ui.Md3;
import dev.moduled.ui.Motion;
import dev.moduled.ui.Widgets;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Диагностика (ТЗ §18, §21.2 экран 8, §22): журнал runtime, отчёты о сбоях с
 * кнопкой «Скопировать» (автокопирование — только по явному согласию, §18.5),
 * сведения о мосте, возраст снимка, состояние safe mode и контур B-001.
 *
 * <p>Секции раскрываются анимацией высоты: длинные технические отчёты не
 * выталкивают остальные карточки «рывком».</p>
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
        column.setPadding(dp(16), dp(4), dp(16), dp(28));

        if (getIntent().getBooleanExtra(EXTRA_RESTART_REQUEST, false)) {
            column.addView(restartNotice(), Widgets.matchWidth(this, 14));
        }
        column.addView(coverageCard(), Widgets.matchWidth(this, 14));
        renderBridgeInfo();
        renderSnapshot();
        renderRuntimeLog();
        renderCrashReports();
        renderB001();
        Motion.enterChildren(column, 0L, Motion.STAGGER);
    }

    private MaterialCardView restartNotice() {
        MaterialCardView card = Widgets.filledCard(this);
        LinearLayout content = Widgets.content(card);
        content.addView(Widgets.title(this, getString(R.string.modules_restart_host)));
        content.addView(Widgets.body(this,
                "restarts are scheduled by the host runtime (§19); when unavailable, "
                        + "instructions explain how to launch the app manually."),
                Widgets.matchWidth(this, 4));
        return card;
    }

    private MaterialCardView coverageCard() {
        MaterialCardView card = Widgets.filledCard(this);
        LinearLayout content = Widgets.row(this);
        content.setPadding(dp(16), dp(14), dp(16), dp(14));
        content.addView(Widgets.iconBadge(this, R.drawable.ic_info,
                        com.google.android.material.R.attr.colorSecondaryContainer,
                        com.google.android.material.R.attr.colorOnSecondaryContainer, 40),
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView note = Widgets.body(this, getString(R.string.diagnostics_crash_coverage));
        LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        noteParams.leftMargin = dp(12);
        content.addView(note, noteParams);
        card.addView(content);
        return card;
    }

    // --- Секции -------------------------------------------------------------

    private Accordion accordion(int iconRes, String title) {
        MaterialCardView card = Widgets.card(this);
        LinearLayout content = Widgets.column(this);
        content.setPadding(dp(8), dp(6), dp(8), dp(6));

        LinearLayout header = Widgets.row(this);
        header.setPadding(dp(8), dp(6), dp(4), dp(6));
        header.addView(Widgets.iconBadge(this, iconRes,
                        com.google.android.material.R.attr.colorSurfaceContainerHighest,
                        com.google.android.material.R.attr.colorOnSurfaceVariant, 36),
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView label = Widgets.title(this, title);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        labelParams.leftMargin = dp(12);
        header.addView(label, labelParams);

        ImageView arrow = new ImageView(this);
        arrow.setImageResource(R.drawable.ic_expand_more);
        Md3.tint(arrow, themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant));
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(arrow, new LinearLayout.LayoutParams(dp(24), dp(24)));

        LinearLayout details = Widgets.column(this);
        details.setPadding(dp(8), 0, dp(8), dp(8));
        details.setVisibility(View.GONE);

        Accordion accordion = new Accordion(card, header, details, arrow, title);
        header.setOnClickListener(v -> accordion.toggle());
        Motion.pressScale(header, 0.99f);
        content.addView(header, Widgets.matchWidth(this, 0));
        content.addView(details, Widgets.matchWidth(this, 0));
        card.addView(content);
        return accordion;
    }

    private void renderBridgeInfo() {
        Accordion accordion = accordion(R.drawable.ic_link,
                getString(R.string.diagnostics_bridge_info));
        setReport(accordion, "bridge-info", "authority: "
                + dev.moduled.core.BridgeContract.AUTHORITY + '\n'
                + "permission: none (exported provider with caller validation)\n"
                        + "caller verification: UID/package + TModules APK markers\n"
                        + "file paths: internal registry only, not IPC parameters");
    }

    private void renderSnapshot() {
        final Accordion accordion = accordion(R.drawable.ic_info,
                getString(R.string.diagnostics_snapshot));
        AppExecutors.get().background(() -> {
            SnapshotStore store = new SnapshotStore(app().storageRoot());
            Result<Snapshot> active = store.active();
            long generation = store.currentGeneration();
            String text;
            if (active.isOk()) {
                long age = System.currentTimeMillis() - active.value().createdWallMs;
                    text = "generation: " + generation
                            + "\nage: " + Formatters.humanAge(age)
                            + (age > MainActivity.STALE_AFTER_MS ? " (stale)" : "")
                            + "\nmodules in snapshot: " + active.value().modules.size();
            } else {
                text = getString(R.string.main_snapshot_none);
            }
            final String report = text;
            AppExecutors.get().main(() -> {
                if (!isFinishing()) {
                    setReport(accordion, "snapshot", report);
                }
            });
        });
    }

    private void renderRuntimeLog() {
        final Accordion accordion = accordion(R.drawable.ic_monitor_heart,
                getString(R.string.diagnostics_runtime_log));
        AppExecutors.get().background(() -> {
            File logFile = new File(app().logsRoot(), "runtime.log");
            String text = readTail(logFile, 200);
            AppExecutors.get().main(() -> {
                if (!isFinishing()) {
                    setReport(accordion, "runtime-log", text);
                }
            });
        });
    }

    private void renderCrashReports() {
        final Accordion accordion = accordion(R.drawable.ic_warning,
                getString(R.string.diagnostics_crash_reports));
        final TextView empty = Widgets.body(this, getString(R.string.diagnostics_empty));
        empty.setVisibility(View.GONE);
        accordion.details.addView(empty, Widgets.matchWidth(this, 0));

        AppExecutors.get().background(() -> {
            CrashReports reports = app().crashReports();
            List<File> files = reports.reports();
            List<String> texts = new ArrayList<>();
            StringBuilder all = new StringBuilder();
            for (File file : files) {
                String text = readTail(file, 400);
                texts.add(text);
                if (all.length() > 0) {
                    all.append("\n\n");
                }
                all.append(file.getName()).append(":\n").append(text);
            }
            final String exportText = all.toString();
            final List<String> reportTexts = new ArrayList<>(texts);
            final List<String> names = new ArrayList<>();
            for (File file : files) {
                names.add(file.getName());
            }
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (names.isEmpty()) {
                    empty.setVisibility(View.VISIBLE);
                    return;
                }
                addActions(accordion, "crash-reports", exportText);
                for (int i = 0; i < names.size(); i++) {
                    accordion.details.addView(reportBlock(names.get(i), reportTexts.get(i)),
                            Widgets.matchWidth(this, 8));
                }
            });
        });
    }

    /** Вложенный блок отчёта: только текст и действия копирования. */
    private View reportBlock(String name, String text) {
        MaterialCardView card = Widgets.softCard(this,
                com.google.android.material.R.attr.colorSurfaceContainerHigh);
        LinearLayout content = Widgets.column(this);
        content.setPadding(dp(12), dp(10), dp(12), dp(10));
        content.addView(Widgets.subtitle(this, name));
        TextView report = Widgets.mono(this, text);
        report.setTextSize(11f);
        content.addView(report, Widgets.matchWidth(this, 8));
        LinearLayout actions = Widgets.row(this);
        actions.addView(Widgets.textButton(this, getString(R.string.diagnostics_copy),
                        v -> Clipboard.copyText(this, name, text)),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        actions.addView(Widgets.textButton(this, getString(R.string.diagnostics_export),
                        v -> beginExport(name, text)),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        content.addView(actions, Widgets.matchWidth(this, 0));
        card.addView(content);
        return card;
    }

    /**
     * B-001 (§18.6): журнал показывает, что исходный обработчик сбоев хоста
     * сохранён до передачи ему управления. Закрытие дефекта возможно только по
     * реальному stack trace с устройства (§25) — здесь честное состояние.
     */
    private void renderB001() {
        final Accordion accordion = accordion(R.drawable.ic_security,
                getString(R.string.diagnostics_b001));
        AppExecutors.get().background(() -> {
            boolean installed = CrashReports.verifyHandlerStillInstalled(app().crashHandler());
            String text = "TModules diagnostics handler: "
                    + (installed ? "installed" : "not installed (or replaced by the host)")
                    + "\nChecks for write failures and host handler replacement run at startup."
                    + "\nActual B-001 device stack trace: NOT RECEIVED; issue remains open,"
                    + "\ndiagnostics are in place (§18.6, §25).";
            AppExecutors.get().main(() -> {
                if (!isFinishing()) {
                    setReport(accordion, "b001", text);
                }
            });
        });
    }

    private void setReport(Accordion accordion, String name, String text) {
        TextView report = Widgets.mono(this, text);
        report.setTextSize(11f);
        accordion.details.addView(report, Widgets.matchWidth(this, 4));
        addActions(accordion, name, text);
    }

    private void addActions(Accordion accordion, String name, String text) {
        LinearLayout actions = Widgets.row(this);
        actions.addView(Widgets.outlinedButton(this, getString(R.string.diagnostics_copy),
                        v -> Clipboard.copyText(this, name, text)),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        MaterialButton export = Widgets.outlinedButton(this,
                getString(R.string.diagnostics_export), v -> beginExport(name, text));
        LinearLayout.LayoutParams exportParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        exportParams.leftMargin = dp(8);
        actions.addView(export, exportParams);
        LinearLayout.LayoutParams actionParams = Widgets.matchWidth(this, 0);
        actionParams.topMargin = dp(8);
        accordion.details.addView(actions, actionParams);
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
        if (resultCode != RESULT_OK || data == null || data.getData() == null || text == null) {
            return;
        }
        Uri uri = data.getData();
        AppExecutors.get().background(() -> {
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) {
                        throw new IOException("Could not open the file for writing");
                }
                out.write(text.getBytes(StandardCharsets.UTF_8));
                AppExecutors.get().main(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    snack(getString(R.string.diagnostics_exported));
                });
            } catch (IOException e) {
                AppExecutors.get().main(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    Dialogs.showError(this, getString(R.string.state_error),
                            "Could not export " + name + ": " + e.getMessage());
                });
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

    /** Раскрывающаяся секция диагностики с анимированной высотой и шевроном. */
    private final class Accordion {
        final MaterialCardView card;
        final LinearLayout header;
        final LinearLayout details;
        final ImageView chevron;
        final String title;
        boolean expanded;

        Accordion(MaterialCardView card, LinearLayout header, LinearLayout details,
                  ImageView chevron, String title) {
            this.card = card;
            this.header = header;
            this.details = details;
            this.chevron = chevron;
            this.title = title;
        }

        void toggle() {
            expanded = !expanded;
            Motion.toggleExpanded(details, expanded);
            chevron.animate().rotation(expanded ? 180f : 0f)
                    .setDuration(Motion.MEDIUM_1)
                    .setInterpolator(Motion.standard())
                    .start();
        header.setContentDescription(title + (expanded ? ", expanded" : ", collapsed"));
        }
    }
}
