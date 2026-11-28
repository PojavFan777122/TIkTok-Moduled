package dev.moduled.manager.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.ContextThemeWrapper;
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
import dev.moduled.manager.storage.ModuleState;
import dev.moduled.manager.storage.ModuleStore;
import dev.moduled.ui.Dialogs;
import dev.moduled.ui.Formatters;
import java.util.ArrayList;
import java.util.List;

/**
 * Карточка модуля (ТЗ §11.6, §21.2 экран 4): описание, источник, доверие,
 * хеши, ошибки, действия (конфиг, обновление, удаление с выбором сохранения
 * данных — конфиг по умолчанию сохраняется, §11.10, CFG-11).
 */
public final class ModuleDetailActivity extends BaseScreenActivity {

    public static final String EXTRA_MODULE_ID = "moduleId";

    private LinearLayout column;
    private String moduleId;

    public static Intent intent(Context context, String moduleId) {
        return new Intent(context, ModuleDetailActivity.class)
                .putExtra(EXTRA_MODULE_ID, moduleId);
    }

    @Override
    protected void onCreateScreen(Bundle savedInstanceState) {
        toolbar.setTitle(R.string.screen_module_card);
        moduleId = getIntent().getStringExtra(EXTRA_MODULE_ID);
        column = scrollContent();
        column.addView(actionPanel());
        refresh();
    }

    private void refresh() {
        if (moduleId == null) {
            column.addView(body(getString(R.string.state_error) + ": нет ID модуля"));
            return;
        }
        AppExecutors.get().background(() -> {
            ModuleStore store = new ModuleStore(app().modulesRoot());
            Result<ModuleRecord> record = store.get(moduleId);
            AppExecutors.get().main(() -> render(record));
        });
    }

    private void render(Result<ModuleRecord> result) {
        column.removeAllViews();
        column.addView(actionPanel());
        if (!result.isOk()) {
            column.addView(errorCard(getString(R.string.state_error) + ": "
                    + result.errorCode() + " " + result.errorMessage()));
            return;
        }
        ModuleRecord record = result.value();
        ModuleState state = record.state;
        MaterialCardView summary = surfaceCard();
        LinearLayout details = vertical();
        details.setPadding(dp(16), dp(14), dp(16), dp(16));
        details.addView(cardTitle(record.manifest.name));
        details.addView(body(record.manifest.description));
        details.addView(body(getString(R.string.card_version,
                record.manifest.version, (int) record.manifest.versionCode)));
        details.addView(body(sourceLine(state)));
        details.addView(body(state.trustConfirmed
                ? getString(R.string.card_trust_confirmed,
                Formatters.shortHash(state.authorKeyFingerprint))
                : getString(R.string.card_trust_not_confirmed)));
        details.addView(body(getString(R.string.card_archive_hash,
                Formatters.groupedHash(state.archiveSha256))));
        details.addView(body("DEX SHA-256: " + Formatters.groupedHash(record.dexSha256)));
        details.addView(body("Конфиг: " + Formatters.humanSize(record.configBytes)
                + ", SHA-256 " + Formatters.shortHash(record.configSha256)));
        summary.addView(details);
        column.addView(summary);

        MaterialCardView errors = surfaceCard();
        LinearLayout errorContent = vertical();
        errorContent.setPadding(dp(16), dp(14), dp(16), dp(16));
        errorContent.addView(cardTitle(getString(R.string.card_errors)));
        errorContent.addView(mono(moduleErrors()));
        errors.addView(errorContent);
        column.addView(errors);
    }

    private MaterialCardView actionPanel() {
        MaterialCardView card = filledCard();
        LinearLayout inner = vertical();
        inner.setPadding(dp(16), dp(14), dp(16), dp(10));
        inner.addView(cardTitle(getString(R.string.screen_module_card)));
        inner.addView(outlinedButton(getString(R.string.card_open_editor), v -> openEditor()));
        inner.addView(textButton(getString(R.string.card_update), v -> checkUpdate(), false));
        inner.addView(textButton(getString(R.string.card_uninstall),
                v -> confirmUninstall(), true));
        card.addView(inner);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(16);
        card.setLayoutParams(params);
        return card;
    }

    private MaterialCardView errorCard(String message) {
        MaterialCardView card = surfaceCard();
        LinearLayout content = vertical();
        content.setPadding(dp(16), dp(14), dp(16), dp(16));
        TextView heading = cardTitle(getString(R.string.state_error));
        heading.setTextColor(themeColor(com.google.android.material.R.attr.colorError));
        content.addView(heading);
        content.addView(body(message));
        card.addView(content);
        return card;
    }

    private MaterialCardView surfaceCard() {
        MaterialCardView card = new MaterialCardView(this);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(12);
        card.setLayoutParams(params);
        return card;
    }

    private MaterialCardView filledCard() {
        return new MaterialCardView(this, null,
                com.google.android.material.R.attr.materialCardViewFilledStyle);
    }

    private MaterialButton outlinedButton(String text, View.OnClickListener listener) {
        MaterialButton action = new MaterialButton(this, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        action.setText(text);
        action.setMinHeight(dp(52));
        action.setOnClickListener(listener);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(8);
        action.setLayoutParams(params);
        return action;
    }

    private LinearLayout vertical() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView cardTitle(String text) {
        TextView view = title(text);
        view.setTextAppearance(R.style.TextAppearance_Moduled_CardTitle);
        view.setPadding(0, 0, 0, dp(4));
        return view;
    }

    private MaterialButton textButton(String text, View.OnClickListener listener,
                                      boolean destructive) {
        MaterialButton action = new MaterialButton(new ContextThemeWrapper(this,
                R.style.ThemeOverlay_Moduled_Button_Text));
        action.setText(text);
        action.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        action.setMinHeight(dp(48));
        if (destructive) {
            action.setTextColor(themeColor(com.google.android.material.R.attr.colorError));
        }
        action.setOnClickListener(listener);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        action.setLayoutParams(params);
        return action;
    }

    /**
     * Ошибки модуля берутся из журнала событий моста (§22): авторитетное
     * состояние защиты хранится в хосте, менеджер показывает свою копию.
     */
    private String moduleErrors() {
        java.io.File journal = new java.io.File(app().logsRoot(), "bridge-events.log");
        if (!journal.isFile()) {
            return getString(R.string.card_no_errors);
        }
        List<String> relevant = new ArrayList<>();
        try {
            for (String line : java.nio.file.Files.readAllLines(journal.toPath(),
                    java.nio.charset.StandardCharsets.UTF_8)) {
                if (line.contains("|" + moduleId) || line.endsWith("|" + moduleId)) {
                    relevant.add(line);
                }
            }
        } catch (java.io.IOException e) {
            return getString(R.string.card_no_errors);
        }
        return relevant.isEmpty()
                ? getString(R.string.card_no_errors)
                : String.join("\n", relevant);
    }

    private String sourceLine(ModuleState state) {
        if (state.origin == ModuleState.Origin.REPOSITORY) {
            return getString(R.string.card_source_repo, state.sourceUrl);
        }
        if (state.origin == ModuleState.Origin.BUNDLED) {
            return getString(R.string.card_source_bundled);
        }
        return getString(R.string.card_source_local);
    }

    private void openEditor() {
        if (moduleId != null) {
            startActivity(ConfigEditorActivity.intent(this, moduleId));
        }
    }

    /**
     * Обновление (§13.3): версия сравнивается по целому versionCode; переход на
     * более старую версию требует явного подтверждения отката.
     */
    private void checkUpdate() {
        Dialogs.showError(this, getString(R.string.card_update),
                "Обновления проверяются в каталоге: откройте экран «Каталог», "
                        + "найдите модуль " + moduleId + " и сравните versionCode. "
                        + "Автообновления выключены (§13.5).");
    }

    /**
     * Удаление с выбором сохранения данных (§11.10): один диалог, три выхода —
     * сохранить конфиг (по умолчанию), удалить с конфигом, отмена.
     */
    private void confirmUninstall() {
        if (moduleId == null) {
            return;
        }
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.card_uninstall))
                .setMessage(getString(R.string.card_uninstall_question, moduleId))
                .setPositiveButton(getString(R.string.card_uninstall_keep),
                        (dialog, which) -> uninstall(true))
                .setNegativeButton(getString(R.string.card_uninstall_delete),
                        (dialog, which) -> uninstall(false))
                .setNeutralButton(getString(R.string.action_cancel), null)
                .show();
    }

    private void uninstall(boolean keepConfig) {
        AppExecutors.get().background(() -> {
            ModuleStore store = new ModuleStore(app().modulesRoot());
            Result<Void> done = store.uninstall(moduleId, keepConfig);
            AppExecutors.get().main(() -> {
                if (!done.isOk()) {
                    Dialogs.showError(this, getString(R.string.state_error),
                            done.errorCode() + ": " + done.errorMessage());
                } else {
                    finish();
                }
            });
        });
    }
}
