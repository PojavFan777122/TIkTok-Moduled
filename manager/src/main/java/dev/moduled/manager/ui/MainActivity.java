package dev.moduled.manager.ui;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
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
    private TextView bridgeAuthority;
    private TextView snapshotValue;
    private TextView pendingValue;
    private Chip bridgeBadge;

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
        column.setPadding(dp(20), dp(16), dp(20), dp(24));

        column.addView(heroCard());
        addGap(column, 16);
        column.addView(statusCard());
        addGap(column, 20);
        column.addView(sectionHeading(getString(R.string.main_your_modules)));
        column.addView(metricsRow());
        addGap(column, 20);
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
            long generation = active.isOk() ? active.value().generation : 0L;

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
            if (!active.isOk()) {
                snapshotLine = "SNAPSHOT_MISSING".equals(active.errorCode())
                        ? getString(R.string.main_snapshot_none)
                        : getString(R.string.state_error) + ": " + active.errorCode();
            } else {
                long age = System.currentTimeMillis() - active.value().createdWallMs;
                snapshotLine = age > STALE_AFTER_MS
                        ? getString(R.string.main_snapshot_stale, Formatters.humanAge(age))
                        : getString(R.string.main_snapshot_age,
                        active.value().generation, Formatters.humanAge(age));
            }
            boolean stateAvailable = list.isOk();
            boolean pendingAvailable = stateAvailable && generation > 0;
            String pendingLine = !pendingAvailable
                    ? getString(R.string.main_state_unavailable)
                    : getString(pending ? R.string.main_pending_restart : R.string.main_no_pending);
            boolean startupFailed = app().startupError() != null;
            boolean bridgeRegistered = getPackageManager()
                    .resolveContentProvider(BridgeContract.AUTHORITY, 0) != null;
            boolean bridgeAvailable = stateAvailable && !startupFailed && bridgeRegistered;
            final int installedCount = installed;
            final int enabledCount = enabled;

            AppExecutors.get().main(() -> {
                snapshotValue.setText(snapshotLine);
                pendingValue.setText(pendingLine);
                pendingValue.setVisibility(View.VISIBLE);
                setMetricValue(installedValue, stateAvailable
                        ? Integer.toString(installedCount)
                        : getString(R.string.main_state_unavailable), stateAvailable);
                setMetricValue(enabledValue, stateAvailable
                        ? Integer.toString(enabledCount)
                        : getString(R.string.main_state_unavailable), stateAvailable);
                bridgeAuthority.setText(!stateAvailable
                        ? getString(R.string.main_state_unavailable)
                        : bridgeAvailable
                        ? getString(R.string.main_bridge_ready, BridgeContract.AUTHORITY)
                        : getString(R.string.main_bridge_unknown));
                setBridgeState(stateAvailable, bridgeAvailable);
            });
        });
    }

    private MaterialCardView heroCard() {
        MaterialCardView card = card(themeColor(
                com.google.android.material.R.attr.colorPrimaryContainer), 28);
        LinearLayout content = vertical();
        content.setPadding(dp(24), dp(22), dp(24), dp(22));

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
        patch.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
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
        MaterialCardView card = outlinedCard(themeColor(
                com.google.android.material.R.attr.colorSurfaceContainerHigh), 24);
        LinearLayout content = vertical();
        content.setPadding(dp(20), dp(18), dp(20), dp(18));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText(R.string.main_bridge_title);
        title.setTextAppearance(R.style.TextAppearance_Moduled_CardTitle);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        header.addView(title, titleParams);
        content.addView(header);

        bridgeBadge = statusChip();
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeParams.topMargin = dp(8);
        content.addView(bridgeBadge, badgeParams);

        bridgeAuthority = new TextView(this);
        bridgeAuthority.setText(R.string.main_state_unavailable);
        bridgeAuthority.setTextAppearance(R.style.TextAppearance_Moduled_Body);
        bridgeAuthority.setTextColor(themeColor(
                com.google.android.material.R.attr.colorOnSurfaceVariant));
        LinearLayout.LayoutParams authorityParams = wrapParams();
        authorityParams.topMargin = dp(4);
        content.addView(bridgeAuthority, authorityParams);

        snapshotValue = secondaryLine(getString(R.string.main_state_unavailable));
        content.addView(snapshotValue);
        pendingValue = secondaryLine(getString(R.string.main_state_unavailable));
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
        row.setBaselineAligned(false);
        row.addView(metricCard(R.string.main_metric_installed, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        ViewGroup.LayoutParams spacer = new LinearLayout.LayoutParams(dp(12), dp(1));
        row.addView(new View(this), spacer);
        row.addView(metricCard(R.string.main_metric_enabled, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return row;
    }

    private MaterialCardView metricCard(int label, boolean installed) {
        MaterialCardView card = card(themeColor(
                com.google.android.material.R.attr.colorSurfaceContainerLow), 20);
        LinearLayout content = vertical();
        content.setPadding(dp(18), dp(16), dp(18), dp(16));
        TextView value = new TextView(this);
        setMetricValue(value, getString(R.string.main_state_unavailable), false);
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
        MaterialCardView card = outlinedCard(themeColor(
                com.google.android.material.R.attr.colorSurface), 20);
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> openTopLevel(destination));

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(14), dp(16), dp(14));
        MaterialCardView iconContainer = card(themeColor(
                com.google.android.material.R.attr.colorSecondaryContainer), 16);
        iconContainer.setStrokeWidth(0);
        iconContainer.setContentPadding(dp(12), dp(12), dp(12), dp(12));
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setImageTintList(ColorStateList.valueOf(themeColor(
                com.google.android.material.R.attr.colorOnSecondaryContainer)));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        iconContainer.addView(icon, new ViewGroup.LayoutParams(dp(24), dp(24)));
        row.addView(iconContainer, new LinearLayout.LayoutParams(dp(48), dp(48)));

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

    private MaterialCardView outlinedCard(int background, int radiusDp) {
        MaterialCardView card = card(background, radiusDp);
        card.setStrokeColor(themeColor(com.google.android.material.R.attr.colorOutlineVariant));
        card.setStrokeWidth(dp(1));
        return card;
    }

    private Chip statusChip() {
        Chip chip = new Chip(this);
        chip.setText(R.string.main_state_unavailable);
        chip.setTextAppearance(R.style.TextAppearance_Moduled_StatusLabel);
        chip.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant));
        chip.setChipBackgroundColor(ColorStateList.valueOf(themeColor(
                com.google.android.material.R.attr.colorSurfaceContainerHighest)));
        chip.setChipStrokeWidth(0);
        chip.setCheckable(false);
        chip.setClickable(false);
        chip.setFocusable(false);
        chip.setMinHeight(dp(32));
        chip.setPadding(dp(4), 0, dp(4), 0);
        return chip;
    }

    private void setBridgeState(boolean stateAvailable, boolean available) {
        bridgeBadge.setText(!stateAvailable
                ? R.string.main_state_unavailable
                : available ? R.string.main_bridge_badge : R.string.main_bridge_unknown);
        bridgeBadge.setTextColor(themeColor(available
                ? com.google.android.material.R.attr.colorOnSecondaryContainer
                : com.google.android.material.R.attr.colorOnSurfaceVariant));
        bridgeBadge.setChipBackgroundColor(ColorStateList.valueOf(themeColor(available
                ? com.google.android.material.R.attr.colorSecondaryContainer
                : com.google.android.material.R.attr.colorSurfaceContainerHighest)));
    }

    private void setMetricValue(TextView value, String text, boolean available) {
        value.setText(text);
        value.setTextAppearance(available
                ? R.style.TextAppearance_Moduled_MetricValue
                : R.style.TextAppearance_Moduled_Body);
        value.setTextColor(themeColor(available
                ? com.google.android.material.R.attr.colorOnSurface
                : com.google.android.material.R.attr.colorOnSurfaceVariant));
    }

    private LinearLayout vertical() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private TextView sectionHeading(String label) {
        TextView heading = title(label);
        heading.setTextAppearance(R.style.TextAppearance_Moduled_SectionHeading);
        heading.setPadding(0, 0, 0, dp(8));
        LinearLayout.LayoutParams params = wrapParams();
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
