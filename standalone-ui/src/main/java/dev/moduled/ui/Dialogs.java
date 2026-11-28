package dev.moduled.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.util.Locale;

/**
 * MD3-диалоги платформы (ТЗ §21.1, §6.4, §6.5).
 *
 * <p>Все подтверждения формулируются с последствиями: пользователь видит, что
 * произойдёт, а не просто «Да/Нет». Диалог несохранённых изменений всегда даёт
 * три выхода — сохранить, выйти без сохранения, отменить выход (CFG-08).</p>
 */
public final class Dialogs {

    private static final int TECHNICAL_DETAILS_THRESHOLD = 240;
    private static final int MAX_DISPLAYED_DETAILS_CHARS = 20_000;

    private Dialogs() {
    }

    /** Действие с необратимыми или рискованными последствиями. */
    public static void confirmWithConsequences(Context context, String title, String message,
                                               String consequences, String confirmLabel,
                                               Runnable onConfirm) {
        String body = message + "\n\nПоследствия: " + consequences;
        new MaterialAlertDialogBuilder(context)
                .setTitle(title)
                .setMessage(body)
                .setNegativeButton(R.string.moduled_action_cancel, null)
                .setPositiveButton(confirmLabel, (dialog, which) -> {
                    if (onConfirm != null) {
                        onConfirm.run();
                    }
                })
                .show();
    }

    /** CR-07: сброс safe mode — явное действие с указанием последствий. */
    public static void confirmSafeModeReset(Context context, Runnable onConfirm) {
        confirmWithConsequences(context,
                "Выйти из safe mode",
                "Модули снова будут загружаться при следующем запуске приложения.",
                "если сбой вызван модулем, приложение может упасть снова и safe mode включится "
                        + "заново после трёх подтверждённых сбоев. Рекомендуется сначала отключить "
                        + "подозрительные модули.",
                "Выйти из safe mode",
                onConfirm);
    }

    /** PKG-06/§14.2: установка поверх существующего ID требует проверки доверия. */
    public static void confirmReplaceModule(Context context, String moduleId, String details,
                                           Runnable onConfirm) {
        confirmWithConsequences(context,
                "Заменить модуль " + moduleId,
                details,
                "ID модуля сам по себе не доказывает того же автора. Существующий код будет заменён, "
                        + "конфиг сохранится, изменения применятся после перезапуска.",
                "Заменить",
                onConfirm);
    }

    /** CFG-08: выход с несохранёнными изменениями — три явных варианта. */
    public static void unsavedChanges(Context context, Runnable onSave, Runnable onDiscard,
                                      Runnable onStay) {
        new MaterialAlertDialogBuilder(context)
                .setTitle("Несохранённые изменения")
                .setMessage("Конфиг изменён. Сохранить изменения перед выходом?")
                .setPositiveButton(R.string.moduled_action_save, (dialog, which) -> {
                    if (onSave != null) {
                        onSave.run();
                    }
                })
                .setNegativeButton(R.string.moduled_action_discard, (dialog, which) -> {
                    if (onDiscard != null) {
                        onDiscard.run();
                    }
                })
                .setNeutralButton(R.string.moduled_action_stay, (dialog, which) -> {
                    if (onStay != null) {
                        onStay.run();
                    }
                })
                .setCancelable(false)
                .show();
    }

    /** Ошибка операции с реальной причиной — без имитации успеха. */
    public static void showError(Context context, String title, String message) {
        if (isTechnicalDetails(message)) {
            showErrorWithDetails(context, title,
                    "Операция не выполнена. Технические подробности доступны ниже.", message);
            return;
        }
        showErrorWithDetails(context, title, message, null);
    }

    /** Показывает краткое объяснение, оставляя технические подробности свёрнутыми. */
    public static void showErrorWithDetails(Context context, String title, String message,
                                            String details) {
        String summary = message == null || message.trim().isEmpty()
                ? "Произошла ошибка." : message.trim();
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context)
                .setTitle(title)
                .setView(createErrorContent(context, summary, details))
                .setPositiveButton(R.string.moduled_action_close, null);
        builder.show();
    }

    private static View createErrorContent(Context context, String message, String details) {
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        int horizontalPadding = dp(context, 24);
        content.setPadding(horizontalPadding, dp(context, 8), horizontalPadding, dp(context, 8));

        TextView messageView = new TextView(context);
        messageView.setTextAppearance(context,
                com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        messageView.setTextColor(MaterialColors.getColor(messageView,
                com.google.android.material.R.attr.colorOnSurface));
        messageView.setText(message);
        content.addView(messageView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (details == null || details.trim().isEmpty()) {
            return content;
        }

        TextView detailsView = new TextView(context);
        detailsView.setTextAppearance(context,
                com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        detailsView.setTextColor(MaterialColors.getColor(detailsView,
                com.google.android.material.R.attr.colorOnSurfaceVariant));
        detailsView.setTypeface(Typeface.MONOSPACE);
        detailsView.setTextIsSelectable(true);
        detailsView.setText(limitDetails(details));

        ScrollView detailsScroll = new ScrollView(context);
        detailsScroll.setFillViewport(false);
        detailsScroll.setVerticalScrollBarEnabled(true);
        detailsScroll.setVisibility(View.GONE);
        detailsScroll.addView(detailsView, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        MaterialButton disclosure = new MaterialButton(context, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        disclosure.setMinHeight(dp(context, 48));
        disclosure.setText("Показать технические подробности");
        disclosure.setContentDescription("Показать технические подробности. Свернуто.");
        disclosure.setOnClickListener(view -> {
            boolean expanded = detailsScroll.getVisibility() != View.VISIBLE;
            detailsScroll.setVisibility(expanded ? View.VISIBLE : View.GONE);
            disclosure.setText(expanded
                    ? "Скрыть технические подробности"
                    : "Показать технические подробности");
            disclosure.setContentDescription(expanded
                    ? "Скрыть технические подробности. Развернуто."
                    : "Показать технические подробности. Свернуто.");
        });
        LinearLayout.LayoutParams disclosureParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        disclosureParams.topMargin = dp(context, 8);
        content.addView(disclosure, disclosureParams);

        LinearLayout.LayoutParams detailsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 220));
        detailsParams.topMargin = dp(context, 8);
        content.addView(detailsScroll, detailsParams);
        return content;
    }

    private static boolean isTechnicalDetails(String message) {
        if (message == null || message.trim().isEmpty()) {
            return false;
        }
        String value = message.trim();
        if (value.length() > TECHNICAL_DETAILS_THRESHOLD
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            return true;
        }

        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.contains("exception") || lower.contains("stack trace")
                || lower.contains("caused by:") || lower.contains("traceback")
                || lower.contains("\tat ") || lower.contains("0x")) {
            return true;
        }

        int colon = value.indexOf(':');
        if (colon > 0 && colon <= 64) {
            String code = value.substring(0, colon);
            return code.matches("[A-Z0-9]+(?:_[A-Z0-9]+)*");
        }
        return false;
    }

    private static String limitDetails(String details) {
        if (details.length() <= MAX_DISPLAYED_DETAILS_CHARS) {
            return details;
        }
        return details.substring(0, MAX_DISPLAYED_DETAILS_CHARS)
                + "\n… Технические подробности сокращены.";
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    /** Предупреждение о доверенном DEX перед первым включением модуля (ТЗ §14.1). */
    public static void showTrustedDexWarning(Context context, String moduleName,
                                             Runnable onAccept) {
        confirmWithConsequences(context,
                "Включить " + moduleName + "?",
                context.getString(R.string.moduled_warning_trusted_dex),
                "модуль получит те же возможности, что и TikTok. Отключение действует только "
                        + "после перезапуска приложения.",
                "Понятно, включить",
                onAccept);
    }
}
