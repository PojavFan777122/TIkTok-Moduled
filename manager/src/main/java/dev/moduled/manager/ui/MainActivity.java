package dev.moduled.manager.ui;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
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
import dev.moduled.ui.Md3;
import dev.moduled.ui.Motion;
import dev.moduled.ui.Widgets;
import java.util.List;

/**
 * Главный экран (ТЗ §21.2, экран 1): состояние моста и снимка, сводка модулей и
 * переходы по разделам. Чтения состояния выполняются в фоне (§23.1), а значения
 * на экране меняются анимированно, без «прыгающих» цифр.
 */
public final class MainActivity extends BaseScreenActivity {

    /** Порог «снимок устарел» совпадает с мостом (§20.3): 24 часа. */
    static final long STALE_AFTER_MS = 24L * 60 * 60 * 1000;

    private LinearLayout column;
    private TextView installedValue;
    private TextView enabledValue;
    private TextView bridgeAuthority;
    private TextView snapshotValue;
    private TextView pendingValue;
    private Chip bridgeBadge;

    private int lastInstalled = -1;
    private int lastEnabled = -1;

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
        column = scrollContent();
        column.setPadding(dp(16), dp(8), dp(16), dp(32));

        column.addView(heroCard(), Widgets.matchWidth(this, 16));
        column.addView(metricsRow(), Widgets.matchWidth(this, 18));
        column.addView(statusCard(), Widgets.matchWidth(this, 18));
        column.addView(sectionHeader(getString(R.string.main_explore)));
        column.addView(destinationCard(R.drawable.ic_build, R.string.main_open_patcher,
                R.string.main_patcher_supporting, PatcherActivity.class));
        column.addView(destinationCard(R.drawable.ic_extension, R.string.main_open_modules,
                R.string.main_modules_supporting, ModulesActivity.class));
        column.addView(destinationCard(R.drawable.ic_explore, R.string.main_open_catalog,
                R.string.main_catalog_supporting, CatalogActivity.class));
        column.addView(destinationCard(R.drawable.ic_security, R.string.main_open_access,
                R.string.main_access_supporting, AccessActivity.class));
        column.addView(destinationCard(R.drawable.ic_monitor_heart,
                R.string.main_open_diagnostics, R.string.main_diagnostics_supporting,
                DiagnosticsActivity.class));
        column.addView(destinationCard(R.drawable.ic_settings, R.string.main_open_settings,
                R.string.main_settings_supporting, SettingsActivity.class));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    // --- Hero ---------------------------------------------------------------

    private MaterialCardView heroCard() {
        MaterialCardView card = Widgets.heroCard(this);
        GradientDrawable background = heroBackground();
        card.setBackground(background);
        card.setCardBackgroundColor(Md3.color(this,
                com.google.android.material.R.attr.colorPrimaryContainer));

        LinearLayout content = Widgets.column(this);
        content.setPadding(dp(22), dp(22), dp(22), dp(18));

        TextView eyebrow = Widgets.eyebrow(this, getString(R.string.main_hero_eyebrow));
        eyebrow.setTextColor(themeColor(
                com.google.android.material.R.attr.colorOnPrimaryContainer));
        content.addView(eyebrow);

        TextView headline = Widgets.text(this, getString(R.string.main_hero_title),
                R.style.TextAppearance_Moduled_Display,
                com.google.android.material.R.attr.colorOnPrimaryContainer);
        LinearLayout.LayoutParams headlineParams = Widgets.matchWidth(this, 0);
        headlineParams.topMargin = dp(8);
        content.addView(headline, headlineParams);

        TextView description = Widgets.text(this, getString(R.string.main_hero_description),
                com.google.android.material.R.style.TextAppearance_Material3_BodyMedium,
                com.google.android.material.R.attr.colorOnPrimaryContainer);
        description.setAlpha(0.86f);
        description.setLineSpacing(0f, 1.2f);
        LinearLayout.LayoutParams descriptionParams = Widgets.matchWidth(this, 0);
        descriptionParams.topMargin = dp(8);
        content.addView(description, descriptionParams);

        LinearLayout actions = Widgets.row(this);
        MaterialButton patcher = Widgets.filledButton(this,
                getString(R.string.main_open_patcher), v ->
                        startActivity(new Intent(this, PatcherActivity.class)));
        patcher.setIconResource(R.drawable.ic_build);
        patcher.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        actions.addView(patcher, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        MaterialButton catalog = Widgets.tonalButton(this,
                getString(R.string.main_open_catalog), v -> openTopLevel(CatalogActivity.class));
        catalog.setIconResource(R.drawable.ic_explore);
        catalog.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        LinearLayout.LayoutParams catalogParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        catalogParams.leftMargin = dp(8);
        actions.addView(catalog, catalogParams);
        LinearLayout.LayoutParams actionParams = Widgets.matchWidth(this, 0);
        actionParams.topMargin = dp(18);
        content.addView(actions, actionParams);

        card.addView(content);
        return card;
    }

    private LinearLayout sectionHeader(String label) {
        TextView heading = Widgets.sectionHeader(this, label);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(10);
        params.bottomMargin = dp(8);
        heading.setLayoutParams(params);
        return heading;
    }

    // --- Метрики ------------------------------------------------------------

    private LinearLayout metricsRow() {
        LinearLayout row = Widgets.row(this);
        row.setBaselineAligned(false);
        row.setGravity(Gravity.TOP);

        LinearLayout installed = metricCard(R.string.main_metric_installed, true);
        row.addView(installed, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout enabled = metricCard(R.string.main_metric_enabled, false);
        LinearLayout.LayoutParams enabledParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        enabledParams.leftMargin = dp(12);
        row.addView(enabled, enabledParams);
        return row;
    }

    private LinearLayout metricCard(int labelRes, boolean installed) {
        MaterialCardView card = Widgets.filledCard(this);
        LinearLayout content = Widgets.column(this);
        content.setPadding(dp(18), dp(16), dp(18), dp(16));

        LinearLayout top = Widgets.row(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView value = Widgets.text(this, "—",
                R.style.TextAppearance_Moduled_MetricValue,
                com.google.android.material.R.attr.colorOnSurface);
        top.addView(value, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView icon = new ImageView(this);
        icon.setImageResource(installed ? R.drawable.ic_extension : R.drawable.ic_security);
        Md3.tint(icon, themeColor(installed
                ? com.google.android.material.R.attr.colorPrimary
                : com.google.android.material.R.attr.colorTertiary));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        top.addView(icon, new LinearLayout.LayoutParams(dp(20), dp(20)));
        content.addView(top);

        TextView caption = Widgets.label(this, getString(labelRes));
        LinearLayout.LayoutParams captionParams = Widgets.matchWidth(this, 0);
        captionParams.topMargin = dp(2);
        content.addView(caption, captionParams);

        if (installed) {
            installedValue = value;
        } else {
            enabledValue = value;
        }
        card.addView(content);
        return contentWrapper(card);
    }

    /** Оборачивает карточку в LinearLayout, чтобы row растягивал её по ширине. */
    private LinearLayout contentWrapper(MaterialCardView card) {
        LinearLayout wrapper = Widgets.column(this);
        wrapper.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return wrapper;
    }

    // --- Состояние ----------------------------------------------------------

    private MaterialCardView statusCard() {
        MaterialCardView card = Widgets.card(this);
        LinearLayout content = Widgets.content(card);

        LinearLayout header = Widgets.row(this);
        LinearLayout labels = Widgets.column(this);
        labels.addView(Widgets.title(this, getString(R.string.main_bridge_title)));
        TextView subtitle = Widgets.body(this, getString(R.string.main_state_unavailable));
        bridgeAuthority = subtitle;
        LinearLayout.LayoutParams subtitleParams = Widgets.matchWidth(this, 0);
        subtitleParams.topMargin = dp(2);
        labels.addView(subtitle, subtitleParams);
        header.addView(labels, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        bridgeBadge = Widgets.statusChip(this, getString(R.string.main_state_unavailable),
                com.google.android.material.R.attr.colorSurfaceContainerHighest,
                com.google.android.material.R.attr.colorOnSurfaceVariant);
        header.addView(bridgeBadge);
        content.addView(header);
        content.addView(Widgets.divider(this), Widgets.matchWidth(this, 0));

        snapshotValue = secondaryLine(getString(R.string.main_state_unavailable));
        content.addView(snapshotValue);

        pendingValue = secondaryLine(getString(R.string.main_state_unavailable));
        content.addView(pendingValue);

        if (app().startupError() != null) {
            TextView error = secondaryLine(getString(R.string.state_error) + ": "
                    + app().startupError());
            error.setTextColor(themeColor(com.google.android.material.R.attr.colorError));
            content.addView(error);
        }
        return card;
    }

    private TextView secondaryLine(String text) {
        TextView line = Widgets.body(this, text);
        LinearLayout.LayoutParams params = Widgets.matchWidth(this, 0);
        params.topMargin = dp(10);
        line.setLayoutParams(params);
        return line;
    }

    private MaterialCardView destinationCard(int iconRes, int titleRes, int summaryRes,
                                             Class<?> destination) {
        return Widgets.navigationCard(this, iconRes, getString(titleRes),
                getString(summaryRes), v -> openTopLevel(destination));
    }

    // --- Данные -------------------------------------------------------------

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
            boolean snapshotOk = active.isOk();
            if (!snapshotOk) {
                snapshotLine = "SNAPSHOT_MISSING".equals(active.errorCode())
                        ? getString(R.string.main_snapshot_none)
                        : getString(R.string.state_error) + ": " + active.errorCode();
            } else {
                long age = System.currentTimeMillis() - active.value().createdWallMs;
                snapshotLine = age > STALE_AFTER_MS
                        ? getString(R.string.main_snapshot_stale, dev.moduled.ui.Formatters.humanAge(age))
                        : getString(R.string.main_snapshot_age,
                        active.value().generation, dev.moduled.ui.Formatters.humanAge(age));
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

            final String snapshotText = snapshotLine;
            final String pendingText = pendingLine;
            final int installedCount = installed;
            final int enabledCount = enabled;

            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                setCounters(stateAvailable, installedCount, enabledCount);
                Motion.setVisibleAnimated(pendingValue, true);
                snapshotValue.setText(snapshotText);
                pendingValue.setText(pendingText);
                bridgeAuthority.setText(!stateAvailable
                        ? getString(R.string.main_state_unavailable)
                        : bridgeAvailable
                        ? getString(R.string.main_bridge_ready, BridgeContract.AUTHORITY)
                        : getString(R.string.main_bridge_unknown));
                setBridgeState(stateAvailable, bridgeAvailable);
            });
        });
    }

    /** Счётчики не «прыгают»: значение докручивается до нового. */
    private void setCounters(boolean available, int installed, int enabled) {
        if (!available) {
            installedValue.setText(R.string.main_state_unavailable);
            installedValue.setTextAppearance(
                    com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
            installedValue.setTextColor(themeColor(
                    com.google.android.material.R.attr.colorOnSurfaceVariant));
            enabledValue.setText(R.string.main_state_unavailable);
            enabledValue.setTextAppearance(
                    com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
            enabledValue.setTextColor(themeColor(
                    com.google.android.material.R.attr.colorOnSurfaceVariant));
            lastInstalled = -1;
            lastEnabled = -1;
            return;
        }
        installedValue.setTextAppearance(R.style.TextAppearance_Moduled_MetricValue);
        installedValue.setTextColor(themeColor(
                com.google.android.material.R.attr.colorOnSurface));
        enabledValue.setTextAppearance(R.style.TextAppearance_Moduled_MetricValue);
        enabledValue.setTextColor(themeColor(
                com.google.android.material.R.attr.colorOnSurface));
        if (lastInstalled != installed) {
            Motion.countTo(installedValue, Math.max(0, lastInstalled), installed);
            if (lastInstalled >= 0) {
                Motion.pulse(installedValue);
            }
            lastInstalled = installed;
        }
        if (lastEnabled != enabled) {
            Motion.countTo(enabledValue, Math.max(0, lastEnabled), enabled);
            if (lastEnabled >= 0) {
                Motion.pulse(enabledValue);
            }
            lastEnabled = enabled;
        }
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
}
