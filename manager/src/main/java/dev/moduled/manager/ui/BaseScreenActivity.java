package dev.moduled.manager.ui;

import android.os.Bundle;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.navigation.NavigationBarView;
import com.google.android.material.color.MaterialColors;
import dev.moduled.manager.R;
import dev.moduled.manager.TModulesApplication;
import dev.moduled.ui.Insets;

/**
 * Каркас экрана TModules (ТЗ §21.2, §21.7): MaterialToolbar, edge-to-edge,
 * системные insets, минимальная ширина 360 dp достигается вертикальной
 * компоновкой без фиксированных горизонтальных размеров.
 */
public abstract class BaseScreenActivity extends AppCompatActivity {

    protected MaterialToolbar toolbar;
    protected FrameLayout content;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_screen);
        LinearLayout root = findViewById(R.id.screen_root);
        Insets.applySystemBars(root);
        toolbar = findViewById(R.id.toolbar);
        toolbar.setTitleCentered(false);
        content = findViewById(R.id.screen_content);
        if (showsUpNavigation()) {
            toolbar.setNavigationIcon(R.drawable.ic_arrow_back);
            toolbar.setNavigationIconTint(themeColor(
                    com.google.android.material.R.attr.colorOnSurfaceVariant));
            // Keep toolbar Up consistent with the system back dispatcher so child
            // screens can protect unsaved changes.
            toolbar.setNavigationOnClickListener(v ->
                    getOnBackPressedDispatcher().onBackPressed());
        }
        onCreateScreen(savedInstanceState);
        addBottomNavigation(root);
    }

    /** Return a menu ID for the selected bottom-navigation destination, or 0 for none. */
    protected int bottomNavigationSelection() {
        return 0;
    }

    private void addBottomNavigation(LinearLayout root) {
        int selected = bottomNavigationSelection();
        if (selected == 0) {
            return;
        }
        BottomNavigationView navigation = new BottomNavigationView(this);
        navigation.inflateMenu(R.menu.main_navigation);
        navigation.setLabelVisibilityMode(
                NavigationBarView.LABEL_VISIBILITY_LABELED);
        navigation.setBackgroundColor(themeColor(
                com.google.android.material.R.attr.colorSurfaceContainer));
        navigation.setItemActiveIndicatorColor(ColorStateList.valueOf(themeColor(
                com.google.android.material.R.attr.colorSecondaryContainer)));
        navigation.setElevation(0f);
        navigation.setSelectedItemId(selected);
        navigation.setOnItemSelectedListener(item -> {
            if (item.getItemId() == selected) {
                return true;
            }
            Class<?> destination;
            int id = item.getItemId();
            if (id == R.id.navigation_home) {
                destination = MainActivity.class;
            } else if (id == R.id.navigation_modules) {
                destination = ModulesActivity.class;
            } else if (id == R.id.navigation_catalog) {
                destination = CatalogActivity.class;
            } else if (id == R.id.navigation_settings) {
                destination = SettingsActivity.class;
            } else {
                return false;
            }
            openTopLevel(destination);
            overridePendingTransition(0, 0);
            return true;
        });
        root.addView(navigation, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    protected boolean showsUpNavigation() {
        return true;
    }

    protected abstract void onCreateScreen(Bundle savedInstanceState);

    protected TModulesApplication app() {
        return (TModulesApplication) getApplication();
    }

    /** Opens a top-level destination without duplicating it in the task stack. */
    protected void openTopLevel(Class<?> destination) {
        startActivity(new Intent(this, destination)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    /** Resolves a Material semantic color, including dynamic-color overlays. */
    protected int themeColor(int attribute) {
        return MaterialColors.getColor(this, attribute, 0);
    }

    /** Вертикальный прокручиваемый контейнер с отступами 16 dp. */
    protected LinearLayout scrollContent() {
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(16);
        column.setPadding(padding, padding, padding, padding);
        scroll.addView(column, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return column;
    }

    protected int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /** Кнопка высотой не менее 48 dp (§21.6). */
    protected com.google.android.material.button.MaterialButton button(String text,
                                                                       View.OnClickListener onClick) {
        com.google.android.material.button.MaterialButton button =
                new com.google.android.material.button.MaterialButton(this);
        button.setText(text);
        button.setMinHeight(dp(52));
        button.setCornerRadius(dp(16));
        int container = themeColor(com.google.android.material.R.attr.colorSecondaryContainer);
        int onContainer = themeColor(com.google.android.material.R.attr.colorOnSecondaryContainer);
        int onSurface = themeColor(com.google.android.material.R.attr.colorOnSurface);
        button.setBackgroundTintList(statefulColor(container,
                ColorUtils.setAlphaComponent(onSurface, 0x1F)));
        button.setTextColor(statefulColor(onContainer,
                ColorUtils.setAlphaComponent(onSurface, 0x61)));
        button.setOnClickListener(onClick);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(8);
        button.setLayoutParams(params);
        return button;
    }

    private ColorStateList statefulColor(int enabled, int disabled) {
        return new ColorStateList(
                new int[][] {new int[] {-android.R.attr.state_enabled}, new int[] {}},
                new int[] {disabled, enabled});
    }

    protected android.widget.TextView title(String text) {
        android.widget.TextView view = new android.widget.TextView(this);
        view.setText(text);
        view.setTextAppearance(R.style.Widget_Moduled_SectionTitle);
        ViewCompat.setAccessibilityHeading(view, true);
        view.setPadding(0, dp(16), 0, dp(8));
        return view;
    }

    protected android.widget.TextView body(String text) {
        android.widget.TextView view = new android.widget.TextView(this);
        view.setText(text);
        view.setTextAppearance(R.style.Widget_Moduled_Body);
        view.setFocusable(true);
        return view;
    }

    protected android.widget.TextView mono(String text) {
        android.widget.TextView view = new android.widget.TextView(this);
        view.setText(text);
        view.setTextAppearance(R.style.Widget_Moduled_MonoBody);
        view.setTextIsSelectable(true);
        view.setFocusable(true);
        return view;
    }
}
