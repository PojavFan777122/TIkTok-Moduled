package dev.moduled.manager.ui;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.widget.TextViewCompat;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import dev.moduled.core.BridgeContract;
import dev.moduled.core.Result;
import dev.moduled.core.Snapshot;
import dev.moduled.manager.AppExecutors;
import dev.moduled.manager.R;
import dev.moduled.manager.storage.ModuleRecord;
import dev.moduled.manager.storage.ModuleStore;
import dev.moduled.manager.storage.SnapshotStore;
import dev.moduled.ui.Formatters;
import java.util.List;

/**
 * Главный экран (ТЗ §21.2, экран 1): состояние моста и снимка, сводка модулей,
 * переходы на остальные экраны. Чтения состояния — в фоне (§23.1).
 */
public final class MainActivity extends BaseScreenActivity {

    /** Порог «снимок устарел» совпадает с мостом (§20.3): 24 часа. */
    static final long STALE_AFTER_MS = 24L * 60 * 60 * 1000;

    private TextView installedValue;
    private TextView enabledValue;
    private TextView snapshotValue;
    private TextView pendingValue;
    private TextView bridgeBadge;

    @Override
    protected boolean showsUpNavigation() {
        return false;
    }

    @Override
    protected int bottomNavigationSelection() {
        return R.id.navigation_home;
    }

    @Override
    protected void onCreateScreen(Bundle savedInstanceState) {
        toolbar.setTitle(R.string.screen_main);
        toolbar.setSubtitle(R.string.main_subtitle);
        LinearLayout column = scrollContent();
        column.setPadding(dp(20), dp(12), dp(20), dp(24));

        column.addView(heroCard());
        addGap(column, 18);
        column.addView(statusCard());
        addGap(column, 8);
        column.addView(sectionHeading(getString(R.string.main_your_modules)));
        column.addView(metricsRow());
        addGap(column, 8);
        column.addView(sectionHeading(getString(R.string.main_explore)));
        column.addView(destinationCard(R.drawable.ic_extension, R.string.main_open_modules,
                R.string.main_modules_supporting, ModulesActivity.class));
        column.addView(destinationCard(R.drawable.ic_explore, R.string.main_open_catalog,
                R.string.main_catalog_supporting, CatalogActivity.class));
        column.addView(destinationCard(R.drawable.ic_security, R.string.main_open_access,
                R.string.main_access_supporting, AccessActivity.class));
        column.addView(destinationCard(R.drawable.ic_monitor_heart,
                R.string.main_open_diagnostics, R.string.main_diagnostics_supporting,
                DiagnosticsActivity.class));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    private void refreshStatus() {
        AppExecutors.get().background(() -> {
            SnapshotStore snapshots = new SnapshotStore(app().storageRoot());
            ModuleStore modules = new ModuleStore(app().modulesRoot());
            Result<Snapshot> active = snapshots.active();
            Result<List<ModuleRecord>> list = modules.list();
            long generation = snapshots.currentGeneration();

            int installed = list.isOk() ? list.value().size() : 0;
            int enabled = 0;
            boolean pending = false;
            if (list.isOk()) {
                for (ModuleRecord record : list.value()) {
                    if (record.state.enabled) {
                        enabled++;
                    }
                    if (record.pendingApply(generation)) {
                        pending = true;
                    }
                }
            }

            String snapshotLine;
            if (generation <= 0 || !active.isOk()) {
                snapshotLine = getString(R.string.main_snapshot_none);
            } else {
                long age = System.currentTimeMillis() - active.value().createdWallMs;
                snapshotLine = age > STALE_AFTER_MS
                        ? getString(R.string.main_snapshot_stale, Formatters.humanAge(age))
                        : getString(R.string.main_snapshot_age,
                        (int) generation, Formatters.humanAge(age));
            }
            String pendingLine = getString(pending
                    ? R.string.main_pending_restart : R.string.main_no_pending);
            boolean stateAvailable = list.isOk();
            boolean bridgeAvailable = stateAvailable && app().startupError() == null;
            final int installedCount = installed;
            final int enabledCount = enabled;

            AppExecutors.get().main(() -> {
                snapshotValue.setText(snapshotLine);
                pendingValue.setText(stateAvailable ? pendingLine
                        : getString(R.string.main_state_unavailable));
                installedValue.setText(Integer.toString(installedCount));
                enabledValue.setText(Integer.toString(enabledCount));
                bridgeBadge.setText(bridgeAvailable
                        ? R.string.main_bridge_badge : R.string.main_bridge_unknown);
            });
        });
    }

    private MaterialCardView heroCard() {
        MaterialCardView card = card(themeColor(
                com.google.android.material.R.attr.colorPrimaryContainer), 28);
        LinearLayout content = vertical();
        content.setPadding(dp(22), dp(20), dp(22), dp(20));

        TextView eyebrow = new TextView(this);
        eyebrow.setText(R.string.main_hero_eyebrow);
        eyebrow.setTextAppearance(R.style.TextAppearance_Moduled_HeroEyebrow);
        content.addView(eyebrow);

        TextView headline = new TextView(this);
        headline.setText(R.string.main_hero_title);
        headline.setTextAppearance(R.style.TextAppearance_Moduled_HeroTitle);
        headline.setTextColor(themeColor(
                com.google.android.material.R.attr.colorOnPrimaryContainer));
        LinearLayout.LayoutParams headlineParams = wrapParams();
        headlineParams.topMargin = dp(8);
        content.addView(headline, headlineParams);

        TextView description = new TextView(this);
        description.setText(R.string.main_hero_description);
        description.setTextAppearance(R.style.TextAppearance_Moduled_Body);
        description.setTextColor(themeColor(
                com.google.android.material.R.attr.colorOnPrimaryContainer));
        LinearLayout.LayoutParams descriptionParams = wrapParams();
        descriptionParams.topMargin = dp(6);
        content.addView(description, descriptionParams);

        MaterialButton patch = button(getString(R.string.main_open_patcher),
                v -> startActivity(new Intent(this, PatcherActivity.class)));
        patch.setIconResource(R.drawable.ic_build);
        patch.setBackgroundTintList(ColorStateList.valueOf(themeColor(
                com.google.android.material.R.attr.colorPrimary)));
        patch.setTextColor(themeColor(com.google.android.material.R.attr.colorOnPrimary));
        patch.setIconTint(ColorStateList.valueOf(themeColor(
                com.google.android.material.R.attr.colorOnPrimary)));
        patch.setCornerRadius(dp(16));
        patch.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams patchParams = (LinearLayout.LayoutParams) patch.getLayoutParams();
        patchParams.topMargin = dp(18);
        content.addView(patch, patchParams);

        card.addView(content);
        return card;
    }

    private MaterialCardView statusCard() {
        MaterialCardView card = card(themeColor(
                com.google.android.material.R.attr.colorSurfaceVariant), 22);
        LinearLayout content = vertical();
        content.setPadding(dp(18), dp(16), dp(18), dp(16));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView dot = new TextView(this);
        dot.setText("●");
        dot.setTextColor(themeColor(com.google.android.material.R.attr.colorPrimary));
        dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        dot.setTextSize(18);
        dot.setGravity(Gravity.CENTER);
        header.addView(dot, new LinearLayout.LayoutParams(dp(28), dp(32)));

        TextView title = new TextView(this);
        title.setText(R.string.main_bridge_title);
        title.setTextAppearance(R.style.TextAppearance_Moduled_CardTitle);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        titleParams.leftMargin = dp(8);
        header.addView(title, titleParams);
        TextView ready = new TextView(this);
        ready.setText(R.string.main_bridge_badge);
        ready.setTextAppearance(R.style.TextAppearance_Moduled_StatusLabel);
        ready.setTextColor(themeColor(
                com.google.android.material.R.attr.colorOnSecondaryContainer));
        ready.setBackgroundResource(R.drawable.bg_status_badge);
        ready.setBackgroundTintList(ColorStateList.valueOf(
                themeColor(com.google.android.material.R.attr.colorSecondaryContainer)));
        bridgeBadge = ready;
        ready.setPadding(dp(10), dp(5), dp(10), dp(5));
        header.addView(ready);
        content.addView(header);

        TextView authority = new TextView(this);
        authority.setText(getString(R.string.main_bridge_ready, BridgeContract.AUTHORITY));
        authority.setTextAppearance(R.style.TextAppearance_Moduled_Body);
        authority.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant));
        LinearLayout.LayoutParams authorityParams = wrapParams();
        authorityParams.topMargin = dp(4);
        content.addView(authority, authorityParams);

        snapshotValue = secondaryLine(getString(R.string.main_snapshot_none));
        content.addView(snapshotValue);
        pendingValue = secondaryLine(getString(R.string.main_no_pending));
        content.addView(pendingValue);
        if (app().startupError() != null) {
            TextView error = secondaryLine(getString(R.string.state_error)
                    + ": " + app().startupError());
            error.setTextColor(themeColor(com.google.android.material.R.attr.colorError));
            content.addView(error);
        }
        card.addView(content);
        return card;
    }

    private LinearLayout metricsRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(metricCard(R.string.main_metric_installed, "0", true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        ViewGroup.LayoutParams spacer = new LinearLayout.LayoutParams(dp(12), dp(1));
        row.addView(new View(this), spacer);
        row.addView(metricCard(R.string.main_metric_enabled, "0", false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return row;
    }

    private MaterialCardView metricCard(int label, String initialValue, boolean installed) {
        MaterialCardView card = card(themeColor(com.google.android.material.R.attr.colorSurface), 20);
        LinearLayout content = vertical();
        content.setPadding(dp(18), dp(14), dp(18), dp(14));
        TextView value = new TextView(this);
        value.setText(initialValue);
        value.setTextAppearance(R.style.TextAppearance_Moduled_MetricValue);
        value.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface));
        content.addView(value);
        TextView caption = new TextView(this);
        caption.setText(label);
        caption.setTextAppearance(R.style.TextAppearance_Moduled_Body);
        caption.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant));
        LinearLayout.LayoutParams captionParams = wrapParams();
        captionParams.topMargin = dp(2);
        content.addView(caption, captionParams);
        if (installed) {
            installedValue = value;
        } else {
            enabledValue = value;
        }
        card.addView(content);
        return card;
    }

    private MaterialCardView destinationCard(int iconRes, int titleRes, int summaryRes,
                                             Class<?> destination) {
        MaterialCardView card = card(themeColor(
                com.google.android.material.R.attr.colorSurfaceVariant), 20);
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> openTopLevel(destination));

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        TextView icon = new TextView(this);
        icon.setBackgroundResource(R.drawable.bg_main_icon);
        icon.setBackgroundTintList(ColorStateList.valueOf(themeColor(
                com.google.android.material.R.attr.colorSecondaryContainer)));
        icon.setCompoundDrawablesRelativeWithIntrinsicBounds(iconRes, 0, 0, 0);
        TextViewCompat.setCompoundDrawableTintList(icon, ColorStateList.valueOf(themeColor(
                com.google.android.material.R.attr.colorOnSecondaryContainer)));
        icon.setGravity(Gravity.CENTER);
        row.addView(icon, new LinearLayout.LayoutParams(dp(48), dp(48)));

        LinearLayout labels = vertical();
        TextView title = new TextView(this);
        title.setText(titleRes);
        title.setTextAppearance(R.style.TextAppearance_Moduled_CardTitle);
        labels.addView(title);
        TextView summary = new TextView(this);
        summary.setText(summaryRes);
        summary.setTextAppearance(R.style.TextAppearance_Moduled_Body);
        summary.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant));
        labels.addView(summary);
        LinearLayout.LayoutParams labelsParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        labelsParams.leftMargin = dp(14);
        row.addView(labels, labelsParams);

        TextView arrow = new TextView(this);
        arrow.setText("›");
        arrow.setTextSize(28);
        arrow.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant));
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        arrow.setGravity(Gravity.CENTER);
        row.addView(arrow, new LinearLayout.LayoutParams(dp(32), dp(48)));
        card.addView(row);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(10);
        card.setLayoutParams(params);
        return card;
    }

    private MaterialCardView card(int background, int radiusDp) {
        MaterialCardView card = new MaterialCardView(this);
        card.setCardBackgroundColor(background);
        card.setRadius(dp(radiusDp));
        card.setCardElevation(0);
        card.setStrokeWidth(0);
        card.setUseCompatPadding(false);
        return card;
    }

    private LinearLayout vertical() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private TextView sectionHeading(String label) {
        TextView heading = title(label);
        heading.setTextAppearance(R.style.TextAppearance_Moduled_SectionHeading);
        LinearLayout.LayoutParams params = wrapParams();
        params.bottomMargin = dp(8);
        heading.setLayoutParams(params);
        return heading;
    }

    private TextView secondaryLine(String text) {
        TextView line = new TextView(this);
        line.setText(text);
        line.setTextAppearance(R.style.TextAppearance_Moduled_Body);
        line.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant));
        LinearLayout.LayoutParams params = wrapParams();
        params.topMargin = dp(4);
        line.setLayoutParams(params);
        return line;
    }

    private void addGap(LinearLayout column, int heightDp) {
        column.addView(new View(this), new LinearLayout.LayoutParams(1, dp(heightDp)));
    }

    private LinearLayout.LayoutParams wrapParams() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }
}
