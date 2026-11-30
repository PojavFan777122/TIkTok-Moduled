package dev.moduled.manager.ui;

import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import dev.moduled.core.Result;
import dev.moduled.manager.AppExecutors;
import dev.moduled.manager.R;
import dev.moduled.manager.storage.ModuleRecord;
import dev.moduled.manager.storage.ModuleStore;
import dev.moduled.ui.Clipboard;
import dev.moduled.ui.Md3;
import dev.moduled.ui.Motion;
import dev.moduled.ui.Widgets;
import java.util.List;

/**
 * Экран доступов (ТЗ §15.2, §21.2 экран 7). Три раздельных понятия, которые
 * нельзя смешивать:
 *
 * <ol>
 *   <li>возможности модуля — что заявлено в манифесте модуля;</li>
 *   <li>разрешения хоста — что разрешено патченному приложению;</li>
 *   <li>патч manifest — фактические изменения AndroidManifest.xml (diff).</li>
 * </ol>
 */
public final class AccessActivity extends BaseScreenActivity {

    /** Diff последнего патча, сохранённый PatcherActivity. */
    public static final String LAST_PATCH_DIFF_FILE = "last-patch-report.txt";

    private LinearLayout column;

    @Override
    protected void onCreateScreen(Bundle savedInstanceState) {
        toolbar.setTitle(R.string.screen_access);
        column = scrollContent();
        column.setPadding(dp(16), dp(4), dp(16), dp(28));

        column.addView(warningCard(), Widgets.matchWidth(this, 14));
        column.addView(hostPermissionsCard(), Widgets.matchWidth(this, 14));
        column.addView(capabilitiesCard(), Widgets.matchWidth(this, 14));
        column.addView(manifestDiffCard(), Widgets.matchWidth(this, 14));
    }

    private MaterialCardView warningCard() {
        MaterialCardView card = Widgets.card(this);
        LinearLayout content = Widgets.content(card);
        LinearLayout header = Widgets.row(this);
        header.setGravity(Gravity.TOP);
        header.addView(Widgets.iconBadge(this, R.drawable.ic_warning,
                        com.google.android.material.R.attr.colorErrorContainer,
                        com.google.android.material.R.attr.colorOnErrorContainer, 44),
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout labels = Widgets.column(this);
        labels.addView(Widgets.title(this, getString(R.string.access_warning_title)));
        TextView warning = Widgets.body(this, getString(R.string.access_dex_warning));
        LinearLayout.LayoutParams warningParams = Widgets.matchWidth(this, 0);
        warningParams.topMargin = dp(4);
        labels.addView(warning, warningParams);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        labelParams.leftMargin = dp(14);
        header.addView(labels, labelParams);
        content.addView(header);

        TextView shizuku = Widgets.body(this, getString(R.string.access_shizuku_note));
        LinearLayout.LayoutParams shizukuParams = Widgets.matchWidth(this, 0);
        shizukuParams.topMargin = dp(12);
        content.addView(shizuku, shizukuParams);

        content.addView(Widgets.label(this, getString(R.string.access_legend)),
                Widgets.matchWidth(this, 12));
        return card;
    }

    private MaterialCardView hostPermissionsCard() {
        MaterialCardView card = Widgets.card(this);
        LinearLayout content = Widgets.content(card);
        content.addView(Widgets.eyebrow(this, getString(R.string.access_eyebrow_host)));
        content.addView(Widgets.title(this, getString(R.string.access_host_permissions_title)),
                Widgets.matchWidth(this, 4));
        content.addView(Widgets.body(this, getString(R.string.access_host_permissions_note)),
                Widgets.matchWidth(this, 8));
                content.addView(Widgets.mono(this,
                        "android.permission.INTERNET\n"
                                + "TModules bridge: patched package + platform marker verification"),
                Widgets.matchWidth(this, 10));
        return card;
    }

    private MaterialCardView capabilitiesCard() {
        MaterialCardView card = Widgets.card(this);
        LinearLayout content = Widgets.content(card);
        content.addView(Widgets.eyebrow(this, getString(R.string.access_eyebrow_module)));
        content.addView(Widgets.title(this, getString(R.string.access_capabilities_title)),
                Widgets.matchWidth(this, 4));
        content.addView(Widgets.body(this, getString(R.string.access_capabilities_note)),
                Widgets.matchWidth(this, 8));

        final LinearLayout list = Widgets.column(this);
        content.addView(list, Widgets.matchWidth(this, 8));
        list.addView(Widgets.progress(this), Widgets.matchWidth(this, 0));

        AppExecutors.get().background(() -> {
            ModuleStore store = new ModuleStore(app().modulesRoot());
            Result<List<ModuleRecord>> listed = store.list();
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                list.removeAllViews();
                if (!listed.isOk() || listed.value().isEmpty()) {
                    list.addView(Widgets.body(this, getString(R.string.access_no_modules)));
                    return;
                }
                for (ModuleRecord record : listed.value()) {
                    list.addView(capabilityRow(record), Widgets.matchWidth(this, 6));
                    Motion.riseIn(list.getChildAt(list.getChildCount() - 1), 40L);
                }
            });
        });
        return card;
    }

    private View capabilityRow(ModuleRecord record) {
        MaterialCardView card = Widgets.softCard(this,
                com.google.android.material.R.attr.colorSurfaceContainerHigh);
        LinearLayout row = Widgets.row(this);
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        row.addView(Widgets.iconBadge(this,
                        record.state.enabled ? R.drawable.ic_check : R.drawable.ic_extension,
                        record.state.enabled
                                ? com.google.android.material.R.attr.colorSecondaryContainer
                                : com.google.android.material.R.attr.colorSurfaceContainerHighest,
                        record.state.enabled
                                ? com.google.android.material.R.attr.colorOnSecondaryContainer
                                : com.google.android.material.R.attr.colorOnSurfaceVariant, 36),
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout labels = Widgets.column(this);
        labels.addView(Widgets.subtitle(this, record.manifest.name));
        TextView details = Widgets.mono(this, record.id()
                + " · api " + record.manifest.apiVersion
                + " · " + getString(record.state.enabled
                ? R.string.modules_state_enabled : R.string.modules_state_disabled));
        details.setTextSize(10.5f);
        details.setAlpha(0.86f);
        labels.addView(details);
        TextView targets = Widgets.body(this, "targets: " + record.manifest.targetPackages);
        targets.setTextSize(10.5f);
        labels.addView(targets);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        labelParams.leftMargin = dp(12);
        row.addView(labels, labelParams);
        card.addView(row);
        return card;
    }

    private MaterialCardView manifestDiffCard() {
        MaterialCardView card = Widgets.card(this);
        LinearLayout content = Widgets.content(card);
        content.addView(Widgets.eyebrow(this, getString(R.string.access_eyebrow_patch)));
        content.addView(Widgets.title(this, getString(R.string.access_manifest_diff_title)),
                Widgets.matchWidth(this, 4));
        content.addView(Widgets.body(this, getString(R.string.access_manifest_diff_note)),
                Widgets.matchWidth(this, 8));

        final TextView diff = Widgets.mono(this, "");
        diff.setTextSize(11f);
        diff.setVisibility(View.GONE);
        final LinearLayout actions = Widgets.row(this);
        actions.setVisibility(View.GONE);
        actions.setPadding(0, dp(10), 0, 0);

        final MaterialButton toggle = Widgets.textButton(this,
                getString(R.string.access_show_diff), null);
        toggle.setOnClickListener(v -> {
            boolean expand = diff.getVisibility() != View.VISIBLE;
            Motion.toggleExpanded(diff, expand);
            Motion.setVisibleAnimated(actions, expand);
            toggle.setText(expand
                    ? getString(R.string.access_hide_diff)
                    : getString(R.string.access_show_diff));
        });
        content.addView(toggle, Widgets.matchWidth(this, 4));
        content.addView(diff, Widgets.matchWidth(this, 0));

        MaterialButton copy = Widgets.outlinedButton(this, getString(R.string.diagnostics_copy),
                v -> Clipboard.copyText(this, LAST_PATCH_DIFF_FILE, diff.getText().toString()));
        actions.addView(copy, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        content.addView(actions, Widgets.matchWidth(this, 0));

        AppExecutors.get().background(() -> {
            String text = readLastPatchReport();
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                diff.setText(text);
                if (getString(R.string.diagnostics_empty).contentEquals(text)) {
                    toggle.setEnabled(false);
                }
            });
        });
        return card;
    }

    /** Читает diff-отчёт последнего патча; при отсутствии/ошибке — пустое состояние. */
    private String readLastPatchReport() {
        java.io.File report = new java.io.File(app().storageRoot(), LAST_PATCH_DIFF_FILE);
        if (!report.isFile()) {
            return getString(R.string.diagnostics_empty);
        }
        try {
            return new String(java.nio.file.Files.readAllBytes(report.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return getString(R.string.diagnostics_empty) + ": " + e.getMessage();
        }
    }
}
