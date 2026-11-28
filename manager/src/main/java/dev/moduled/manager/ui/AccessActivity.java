package dev.moduled.manager.ui;

import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.android.material.card.MaterialCardView;
import dev.moduled.core.Result;
import dev.moduled.manager.AppExecutors;
import dev.moduled.manager.R;
import dev.moduled.manager.storage.ModuleRecord;
import dev.moduled.manager.storage.ModuleStore;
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
        renderNotices();
        renderStaticSections();
        loadModuleCapabilities();
        loadManifestDiff();
    }

    private void renderNotices() {
        MaterialCardView card = surfaceCard(
                com.google.android.material.R.attr.colorSecondaryContainer, false);
        LinearLayout content = vertical();
        content.setPadding(dp(16), dp(14), dp(16), dp(14));
        content.addView(noticeText(getString(R.string.access_dex_warning)));
        TextView shizuku = noticeText(getString(R.string.access_shizuku_note));
        LinearLayout.LayoutParams params = wrapParams();
        params.topMargin = dp(8);
        content.addView(shizuku, params);
        card.addView(content);
        column.addView(card);
    }

    private void renderStaticSections() {
        LinearLayout section = section(getString(R.string.access_host_permissions_title));
        section.addView(supportingText(getString(R.string.access_host_permissions_note)));
        section.addView(codePanel("android.permission.INTERNET — единственный permission менеджера;\n"
                + "патч НЕ добавляет хосту новых разрешений (§7.2 PAT-09);\n"
                + "dev.moduled.manager.permission.BRIDGE (signature) — доступ к мосту."));
    }

    private void loadModuleCapabilities() {
        LinearLayout section = section(getString(R.string.access_capabilities_title));
        section.addView(supportingText(getString(R.string.access_capabilities_note)));
        LinearLayout capabilities = vertical();
        capabilities.setTag("capabilities");
        LinearLayout.LayoutParams listParams = wrapParams();
        listParams.topMargin = dp(8);
        section.addView(capabilities, listParams);
        AppExecutors.get().background(() -> {
            ModuleStore store = new ModuleStore(app().modulesRoot());
            Result<List<ModuleRecord>> listed = store.list();
            AppExecutors.get().main(() -> {
                LinearLayout target = column.findViewWithTag("capabilities");
                if (!listed.isOk() || listed.value().isEmpty()) {
                    target.addView(supportingText(getString(R.string.diagnostics_empty)));
                    return;
                }
                for (ModuleRecord record : listed.value()) {
                    target.addView(codePanel(record.id()
                            + " · apiVersion " + record.manifest.apiVersion
                            + " · entrypoint " + record.manifest.entrypoint
                            + " · targets " + record.manifest.targetPackages
                            + " · " + (record.state.enabled
                            ? getString(R.string.modules_state_enabled)
                            : getString(R.string.modules_state_disabled))));
                }
            });
        });
    }

    private void loadManifestDiff() {
        LinearLayout section = section(getString(R.string.access_manifest_diff_title));
        section.addView(supportingText(getString(R.string.access_manifest_diff_note)));
        LinearLayout diff = vertical();
        diff.setTag("manifest-diff");
        LinearLayout.LayoutParams diffParams = wrapParams();
        diffParams.topMargin = dp(8);
        section.addView(diff, diffParams);
        AppExecutors.get().background(() -> {
            String text = readLastPatchReport();
            AppExecutors.get().main(() -> {
                LinearLayout target = column.findViewWithTag("manifest-diff");
                target.addView(codePanel(text));
            });
        });
    }

    private LinearLayout section(String heading) {
        MaterialCardView card = surfaceCard(
                com.google.android.material.R.attr.colorSurfaceContainer, true);
        LinearLayout content = vertical();
        content.setPadding(dp(16), dp(14), dp(16), dp(16));
        TextView title = title(heading);
        title.setTextAppearance(R.style.TextAppearance_Moduled_CardTitle);
        title.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface));
        title.setPadding(0, 0, 0, dp(4));
        content.addView(title);
        card.addView(content);
        column.addView(card);
        return content;
    }

    private MaterialCardView surfaceCard(int backgroundAttribute, boolean outlined) {
        MaterialCardView card = new MaterialCardView(this);
        card.setCardBackgroundColor(themeColor(backgroundAttribute));
        card.setRadius(dp(20));
        card.setCardElevation(0);
        card.setUseCompatPadding(false);
        if (outlined) {
            card.setStrokeColor(themeColor(
                    com.google.android.material.R.attr.colorOutlineVariant));
            card.setStrokeWidth(dp(1));
        } else {
            card.setStrokeWidth(0);
        }
        LinearLayout.LayoutParams params = wrapParams();
        params.bottomMargin = dp(12);
        card.setLayoutParams(params);
        return card;
    }

    private MaterialCardView codePanel(String text) {
        MaterialCardView panel = surfaceCard(
                com.google.android.material.R.attr.colorSurfaceContainerHigh, true);
        panel.setRadius(dp(14));
        panel.setContentPadding(dp(12), dp(12), dp(12), dp(12));
        panel.addView(monoText(text), new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return panel;
    }

    private TextView noticeText(String text) {
        TextView view = body(text);
        view.setTextColor(themeColor(
                com.google.android.material.R.attr.colorOnSecondaryContainer));
        return view;
    }

    private TextView supportingText(String text) {
        TextView view = body(text);
        view.setTextColor(themeColor(
                com.google.android.material.R.attr.colorOnSurfaceVariant));
        return view;
    }

    private TextView monoText(String text) {
        TextView view = mono(text);
        view.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface));
        return view;
    }

    private LinearLayout vertical() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout.LayoutParams wrapParams() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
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
            return getString(R.string.diagnostics_empty);
        }
    }
}
