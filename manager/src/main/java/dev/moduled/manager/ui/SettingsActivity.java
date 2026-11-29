package dev.moduled.manager.ui;

import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.RadioGroup;
import android.widget.TextView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.radiobutton.MaterialRadioButton;
import dev.moduled.manager.R;
import dev.moduled.manager.storage.SettingsStore;
import dev.moduled.ui.Md3;
import dev.moduled.ui.Motion;
import dev.moduled.ui.ThemeApplier;
import dev.moduled.ui.ThemeMode;
import dev.moduled.ui.Widgets;

/**
 * Настройки (ТЗ §21.1 тема, §18.5 автокопирование отчёта, §22 журналирование).
 * Значения сохраняются атомарно через {@link SettingsStore}; тема применяется
 * сразу и сопровождается плавным пересозданием экрана.
 */
public final class SettingsActivity extends BaseScreenActivity {

    private boolean applying;

    @Override
    protected boolean showsUpNavigation() {
        return false;
    }

    @Override
    protected int bottomNavigationSelection() {
        return R.id.navigation_settings;
    }

    @Override
    protected void onCreateScreen(Bundle savedInstanceState) {
        toolbar.setTitle(R.string.screen_settings);
        toolbar.setSubtitle(R.string.settings_subtitle);
        LinearLayout column = scrollContent();
        column.setPadding(dp(16), dp(4), dp(16), dp(28));
        SettingsStore settings = app().settings();

        column.addView(aboutCard(), Widgets.matchWidth(this, 14));
        column.addView(themeCard(settings), Widgets.matchWidth(this, 14));
        column.addView(privacyCard(settings), Widgets.matchWidth(this, 14));
        column.addView(autoCopyCard(settings), Widgets.matchWidth(this, 14));
    }

    private MaterialCardView aboutCard() {
        MaterialCardView card = Widgets.heroCard(this);
        card.setBackground(heroBackground());
        LinearLayout content = Widgets.row(this);
        content.setPadding(dp(20), dp(18), dp(20), dp(18));
        content.addView(Widgets.iconBadge(this, R.drawable.ic_extension,
                        com.google.android.material.R.attr.colorSecondaryContainer,
                        com.google.android.material.R.attr.colorOnSecondaryContainer, 56),
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout labels = Widgets.column(this);
        labels.addView(Widgets.text(this, getString(R.string.app_name),
                R.style.TextAppearance_Moduled_HeroTitle,
                com.google.android.material.R.attr.colorOnPrimaryContainer));
        TextView version = Widgets.text(this, getString(R.string.settings_version),
                com.google.android.material.R.style.TextAppearance_Material3_BodySmall,
                com.google.android.material.R.attr.colorOnPrimaryContainer);
        version.setAlpha(0.8f);
        labels.addView(version);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        labelParams.leftMargin = dp(14);
        content.addView(labels, labelParams);
        card.addView(content);
        return card;
    }

    private MaterialCardView themeCard(SettingsStore settings) {
        MaterialCardView card = Widgets.card(this);
        LinearLayout content = Widgets.content(card);
        content.addView(Widgets.eyebrow(this, getString(R.string.settings_appearance)));
        content.addView(Widgets.title(this, getString(R.string.settings_theme)),
                Widgets.matchWidth(this, 12));

        MaterialButtonToggleGroup themeGroup = new MaterialButtonToggleGroup(this);
        themeGroup.setSingleSelection(true);
        themeGroup.setSelectionRequired(true);
        themeGroup.setOrientation(LinearLayout.HORIZONTAL);
        themeGroup.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        addThemeOption(themeGroup, ThemeMode.SYSTEM, R.string.settings_theme_system);
        addThemeOption(themeGroup, ThemeMode.LIGHT, R.string.settings_theme_light);
        addThemeOption(themeGroup, ThemeMode.DARK, R.string.settings_theme_dark);
        addThemeOption(themeGroup, ThemeMode.DYNAMIC, R.string.settings_theme_dynamic);

        ThemeMode current = ThemeMode.fromStorage(
                settings.getString(SettingsStore.KEY_THEME, ThemeMode.SYSTEM.name()));
        applying = true;
        for (int i = 0; i < themeGroup.getChildCount(); i++) {
            MaterialButton button = (MaterialButton) themeGroup.getChildAt(i);
            if (button.getTag() == current) {
                themeGroup.check(button.getId());
                break;
            }
        }
        applying = false;
        themeGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (applying || !isChecked) {
                return;
            }
            MaterialButton selected = group.findViewById(checkedId);
            if (selected == null) {
                return;
            }
            ThemeMode mode = (ThemeMode) selected.getTag();
            if (mode == current) {
                return;
            }
            settings.setString(SettingsStore.KEY_THEME, mode.name());
            ThemeApplier.apply(getApplication(), mode);
            // Плавная смена темы: пересоздание без «рывка» через короткое затухание.
            View root = findViewById(R.id.screen_root);
            if (root != null) {
                root.animate().alpha(0.35f).setDuration(Motion.SHORT_2)
                        .withEndAction(this::recreate).start();
            } else {
                recreate();
            }
        });
        content.addView(themeGroup, Widgets.matchWidth(this, 4));
        content.addView(Widgets.body(this, getString(R.string.settings_theme_note)),
                Widgets.matchWidth(this, 8));
        return card;
    }

    private MaterialCardView privacyCard(SettingsStore settings) {
        MaterialCardView card = Widgets.card(this);
        LinearLayout content = Widgets.content(card);
        content.addView(Widgets.eyebrow(this, getString(R.string.settings_privacy_eyebrow)));
        content.addView(Widgets.title(this, getString(R.string.settings_log_privacy)),
                Widgets.matchWidth(this, 4));
        content.addView(Widgets.body(this, getString(R.string.settings_privacy_note)),
                Widgets.matchWidth(this, 8));

        RadioGroup privacyGroup = new RadioGroup(this);
        privacyGroup.setOrientation(LinearLayout.VERTICAL);
        addPrivacyOption(privacyGroup, SettingsStore.LogPrivacy.MINIMAL,
                R.string.settings_privacy_minimal);
        addPrivacyOption(privacyGroup, SettingsStore.LogPrivacy.NORMAL,
                R.string.settings_privacy_normal);
        addPrivacyOption(privacyGroup, SettingsStore.LogPrivacy.VERBOSE,
                R.string.settings_privacy_verbose);
        SettingsStore.LogPrivacy privacy = settings.logPrivacy();
        applying = true;
        for (int i = 0; i < privacyGroup.getChildCount(); i++) {
            MaterialRadioButton radio = (MaterialRadioButton) privacyGroup.getChildAt(i);
            if (radio.getTag() == privacy) {
                radio.setChecked(true);
                break;
            }
        }
        applying = false;
        privacyGroup.setOnCheckedChangeListener((group, checkedId) -> {
            if (applying) {
                return;
            }
            MaterialRadioButton selected = group.findViewById(checkedId);
            if (selected != null) {
                settings.setLogPrivacy((SettingsStore.LogPrivacy) selected.getTag());
                Motion.pulse(selected);
            }
        });
        content.addView(privacyGroup, Widgets.matchWidth(this, 0));
        return card;
    }

    private MaterialCardView autoCopyCard(SettingsStore settings) {
        MaterialCardView card = Widgets.card(this);
        LinearLayout content = Widgets.content(card);

        MaterialSwitch autoCopy = new MaterialSwitch(this);
        autoCopy.setMinHeight(dp(48));
        autoCopy.setChecked(settings.autoCopyCrashReport());
        autoCopy.setText(getString(R.string.settings_auto_copy_crash));
        autoCopy.setOnCheckedChangeListener((view, checked) -> {
            settings.setBoolean(SettingsStore.KEY_AUTO_COPY_CRASH, checked);
            Motion.pulse(view);
        });
        content.addView(autoCopy);

        TextView note = Widgets.body(this, getString(R.string.settings_auto_copy_note));
        LinearLayout.LayoutParams noteParams = Widgets.matchWidth(this, 0);
        noteParams.topMargin = dp(4);
        content.addView(note, noteParams);
        return card;
    }

    private void addThemeOption(MaterialButtonToggleGroup group, ThemeMode mode, int labelRes) {
        MaterialButton button = new MaterialButton(this, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        // Программным дочерним view нужны явные ID для выбора в группе.
        button.setId(View.generateViewId());
        button.setText(labelRes);
        button.setTag(mode);
        button.setCheckable(true);
        button.setAllCaps(false);
        button.setMinHeight(dp(56));
        button.setMaxLines(2);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        button.setInsetTop(0);
        button.setInsetBottom(0);
        button.setPadding(dp(2), 0, dp(2), 0);
        group.addView(button, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    private void addPrivacyOption(RadioGroup group, SettingsStore.LogPrivacy privacy,
                                  int labelRes) {
        MaterialRadioButton radio = new MaterialRadioButton(this);
        radio.setId(View.generateViewId());
        radio.setText(labelRes);
        radio.setTag(privacy);
        radio.setMinHeight(dp(48));
        radio.setPadding(0, 0, 0, 0);
        radio.setTextColor(Md3.color(this,
                com.google.android.material.R.attr.colorOnSurface));
        group.addView(radio, Widgets.matchWidth(this, 0));
    }
}
