package dev.moduled.manager.ui;

import android.content.res.ColorStateList;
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
import dev.moduled.ui.ThemeApplier;
import dev.moduled.ui.ThemeMode;

/**
 * Настройки (ТЗ §21.1 тема, §18.5 автокопирование отчёта, §22 журналирование).
 * Все значения сохраняются атомарно через {@link SettingsStore}; изменение темы
 * применяется сразу, но не пересоздаёт экраны принудительно — новые значения
 * подхватываются при следующем открытии.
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
        LinearLayout column = scrollContent();
        column.setPadding(dp(20), dp(16), dp(20), dp(24));
        SettingsStore settings = app().settings();

        column.addView(themeCard(settings));
        column.addView(privacyCard(settings));
        column.addView(autoCopyCard(settings));
        column.addView(aboutCard());
    }

    private MaterialCardView themeCard(SettingsStore settings) {
        MaterialCardView card = sectionCard();
        LinearLayout content = cardContent();
        content.addView(cardTitle(getString(R.string.settings_theme)));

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
            settings.setString(SettingsStore.KEY_THEME, mode.name());
            ThemeApplier.apply(getApplication(), mode);
            recreate();
        });
        content.addView(themeGroup, fullWidthParams(dp(12)));
        card.addView(content);
        return card;
    }

    private MaterialCardView privacyCard(SettingsStore settings) {
        MaterialCardView card = sectionCard();
        LinearLayout content = cardContent();
        content.addView(cardTitle(getString(R.string.settings_log_privacy)));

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
            }
        });
        content.addView(privacyGroup, fullWidthParams(0));
        card.addView(content);
        return card;
    }

    private MaterialCardView autoCopyCard(SettingsStore settings) {
        MaterialCardView card = sectionCard();
        LinearLayout content = cardContent();

        MaterialSwitch autoCopy = new MaterialSwitch(this);
        autoCopy.setMinHeight(dp(48));
        autoCopy.setChecked(settings.autoCopyCrashReport());
        autoCopy.setText(getString(R.string.settings_auto_copy_crash));
        autoCopy.setOnCheckedChangeListener((view, checked) ->
                settings.setBoolean(SettingsStore.KEY_AUTO_COPY_CRASH, checked));
        content.addView(autoCopy);

        TextView note = body(getString(R.string.settings_auto_copy_note));
        note.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant));
        content.addView(note, fullWidthParams(dp(4)));
        card.addView(content);
        return card;
    }

    private MaterialCardView aboutCard() {
        MaterialCardView card = sectionCard();
        LinearLayout content = cardContent();
        content.addView(cardTitle(getString(R.string.settings_about)));
        TextView about = body(getString(R.string.settings_about_body));
        about.setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant));
        content.addView(about);
        card.addView(content);
        return card;
    }

    private void addThemeOption(MaterialButtonToggleGroup group, ThemeMode mode, int labelRes) {
        MaterialButton button = new MaterialButton(this);
        // Программным дочерним view нужны явные ID для выбора в группе.
        button.setId(View.generateViewId());
        button.setText(labelRes);
        button.setTag(mode);
        button.setCheckable(true);
        button.setMinHeight(dp(54));
        button.setMaxLines(2);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        button.setInsetTop(0);
        button.setInsetBottom(0);
        button.setPadding(dp(2), 0, dp(2), 0);
        button.setStrokeWidth(dp(1));
        button.setStrokeColor(themeStateColors(
                com.google.android.material.R.attr.colorPrimary,
                com.google.android.material.R.attr.colorOutline));
        button.setBackgroundTintList(themeStateColors(
                com.google.android.material.R.attr.colorPrimary,
                com.google.android.material.R.attr.colorSurface));
        button.setTextColor(themeStateColors(
                com.google.android.material.R.attr.colorOnPrimary,
                com.google.android.material.R.attr.colorOnSurfaceVariant));
        group.addView(button, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
    }

    private void addPrivacyOption(RadioGroup group, SettingsStore.LogPrivacy privacy,
                                  int labelRes) {
        MaterialRadioButton radio = new MaterialRadioButton(this);
        radio.setId(View.generateViewId());
        radio.setText(labelRes);
        radio.setTag(privacy);
        radio.setMinHeight(dp(48));
        radio.setPadding(0, 0, 0, 0);
        group.addView(radio, fullWidthParams(0));
    }

    private MaterialCardView sectionCard() {
        MaterialCardView card = new MaterialCardView(this);
        card.setCardBackgroundColor(themeColor(
                com.google.android.material.R.attr.colorSurfaceContainer));
        card.setRadius(dp(20));
        card.setCardElevation(0);
        card.setStrokeColor(themeColor(com.google.android.material.R.attr.colorOutlineVariant));
        card.setStrokeWidth(dp(1));
        card.setUseCompatPadding(false);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(12);
        card.setLayoutParams(params);
        return card;
    }

    private LinearLayout cardContent() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(14), dp(16), dp(12));
        return content;
    }

    private TextView cardTitle(String text) {
        TextView view = title(text);
        view.setTextAppearance(R.style.TextAppearance_Moduled_CardTitle);
        view.setPadding(0, 0, 0, dp(6));
        return view;
    }

    private LinearLayout.LayoutParams fullWidthParams(int topMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = topMargin;
        return params;
    }

    private ColorStateList themeStateColors(int checkedAttribute, int uncheckedAttribute) {
        return new ColorStateList(
                new int[][] {{android.R.attr.state_checked}, {}},
                new int[] {themeColor(checkedAttribute), themeColor(uncheckedAttribute)});
    }
}
