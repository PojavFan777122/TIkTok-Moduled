package dev.moduled.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.progressindicator.LinearProgressIndicator;

/**
 * Строительные блоки MD3 для экранов платформы. Все элементы создаются с
 * семантическими цветами темы, поэтому светлая, тёмная тема и динамические
 * цвета выглядят корректно без отдельных XML-макетов.
 */
public final class Widgets {

    private Widgets() {
    }

    // --- Контейнеры ---------------------------------------------------------

    public static LinearLayout column(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    public static LinearLayout row(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    /** Контурная карточка: основной контейнер контента (M3 outlined card). */
    public static MaterialCardView card(Context context) {
        MaterialCardView card = new MaterialCardView(context);
        card.setCardBackgroundColor(Md3.color(context,
                com.google.android.material.R.attr.colorSurfaceContainerLow));
        card.setStrokeColor(Md3.color(context,
                com.google.android.material.R.attr.colorOutlineVariant));
        card.setStrokeWidth(Md3.dp(context, 1));
        card.setRadius(Md3.dp(context, Md3.CORNER_XL));
        card.setCardElevation(0f);
        card.setUseCompatPadding(false);
        card.setPreventCornerOverlap(false);
        return card;
    }

    /** Заполненная карточка: акцентная группа внутри экрана (M3 filled card). */
    public static MaterialCardView filledCard(Context context) {
        MaterialCardView card = new MaterialCardView(context);
        card.setCardBackgroundColor(Md3.color(context,
                com.google.android.material.R.attr.colorSurfaceContainerHigh));
        card.setStrokeWidth(0);
        card.setRadius(Md3.dp(context, Md3.CORNER_XL));
        card.setCardElevation(0f);
        card.setUseCompatPadding(false);
        card.setPreventCornerOverlap(false);
        return card;
    }

    /** Мягкая карточка-подложка для вложенных блоков. */
    public static MaterialCardView softCard(Context context, int colorRole) {
        MaterialCardView card = new MaterialCardView(context);
        card.setCardBackgroundColor(Md3.color(context, colorRole));
        card.setStrokeWidth(0);
        card.setRadius(Md3.dp(context, Md3.CORNER_L));
        card.setCardElevation(0f);
        card.setUseCompatPadding(false);
        card.setPreventCornerOverlap(false);
        return card;
    }

    /** Hero-карточка с мягким градиентом контейнерных тонов. */
    public static MaterialCardView heroCard(Context context) {
        MaterialCardView card = new MaterialCardView(context);
        card.setCardElevation(0f);
        card.setStrokeWidth(0);
        card.setRadius(Md3.dp(context, Md3.CORNER_XL));
        card.setUseCompatPadding(false);
        card.setPreventCornerOverlap(false);
        card.setCardBackgroundColor(Md3.color(context,
                com.google.android.material.R.attr.colorPrimaryContainer));
        return card;
    }

    /**
     * Внутренний контейнер карточки: сразу добавляется в {@code card}, чтобы
     * содержимое нельзя было «забыть» подключить (иначе карточка отрисуется
     * пустой — именно так пропадали блоки настроек).
     */
    public static LinearLayout content(MaterialCardView card) {
        Context context = card.getContext();
        LinearLayout layout = column(context);
        int horizontal = Md3.dp(context, 18);
        int vertical = Md3.dp(context, 16);
        layout.setPadding(horizontal, vertical, horizontal, vertical);
        card.addView(layout);
        return layout;
    }

    // --- Типографика --------------------------------------------------------

    public static TextView text(Context context, CharSequence value, int textAppearance,
                                int colorAttr) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextAppearance(textAppearance);
        if (colorAttr != 0) {
            view.setTextColor(Md3.color(context, colorAttr));
        }
        return view;
    }

    public static TextView headline(Context context, CharSequence value) {
        return text(context, value,
                com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall,
                com.google.android.material.R.attr.colorOnSurface);
    }

    public static TextView title(Context context, CharSequence value) {
        return text(context, value,
                com.google.android.material.R.style.TextAppearance_Material3_TitleMedium,
                com.google.android.material.R.attr.colorOnSurface);
    }

    public static TextView subtitle(Context context, CharSequence value) {
        return text(context, value,
                com.google.android.material.R.style.TextAppearance_Material3_TitleSmall,
                com.google.android.material.R.attr.colorOnSurface);
    }

    public static TextView body(Context context, CharSequence value) {
        return text(context, value,
                com.google.android.material.R.style.TextAppearance_Material3_BodyMedium,
                com.google.android.material.R.attr.colorOnSurfaceVariant);
    }

    public static TextView label(Context context, CharSequence value) {
        return text(context, value,
                com.google.android.material.R.style.TextAppearance_Material3_LabelMedium,
                com.google.android.material.R.attr.colorOnSurfaceVariant);
    }

    /** Моноширинный текст: конфиги, хеши и технические отчёты. */
    public static TextView mono(Context context, CharSequence value) {
        TextView view = text(context, value,
                com.google.android.material.R.style.TextAppearance_Material3_BodySmall,
                com.google.android.material.R.attr.colorOnSurface);
        view.setTypeface(Typeface.MONOSPACE);
        view.setTextIsSelectable(true);
        return view;
    }

    /** Заголовок секции с приглушённым цветом и отступом сверху. */
    public static TextView sectionHeader(Context context, CharSequence value) {
        TextView view = text(context, value,
                com.google.android.material.R.style.TextAppearance_Material3_TitleSmall,
                com.google.android.material.R.attr.colorPrimary);
        ViewCompat.setAccessibilityHeading(view, true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = Md3.dp(context, 20);
        params.bottomMargin = Md3.dp(context, 10);
        view.setLayoutParams(params);
        return view;
    }

    /** Верхний «eyebrow»-текст hero-карточки. */
    public static TextView eyebrow(Context context, CharSequence value) {
        TextView view = text(context, value,
                com.google.android.material.R.style.TextAppearance_Material3_LabelMedium,
                com.google.android.material.R.attr.colorPrimary);
        view.setTextSize(11f);
        view.setLetterSpacing(0.14f);
        view.setAllCaps(true);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        return view;
    }

    // --- Кнопки -------------------------------------------------------------

    public static MaterialButton filledButton(Context context, CharSequence text,
                                              View.OnClickListener onClick) {
        MaterialButton button = new MaterialButton(context);
        return styleButton(button, text, onClick);
    }

    public static MaterialButton tonalButton(Context context, CharSequence text,
                                             View.OnClickListener onClick) {
        MaterialButton button = new MaterialButton(context);
        button.setBackgroundTintList(ColorStateList.valueOf(Md3.color(context,
                com.google.android.material.R.attr.colorSecondaryContainer)));
        button.setTextColor(Md3.color(context,
                com.google.android.material.R.attr.colorOnSecondaryContainer));
        return styleButton(button, text, onClick);
    }

    public static MaterialButton outlinedButton(Context context, CharSequence text,
                                                View.OnClickListener onClick) {
        MaterialButton button = new MaterialButton(context, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        button.setStrokeColor(ColorStateList.valueOf(Md3.color(context,
                com.google.android.material.R.attr.colorOutline)));
        return styleButton(button, text, onClick);
    }

    public static MaterialButton textButton(Context context, CharSequence text,
                                            View.OnClickListener onClick) {
        MaterialButton button = new MaterialButton(context);
        button.setBackgroundColor(0x00000000);
        button.setBackgroundTintList(ColorStateList.valueOf(0x00000000));
        button.setTextColor(Md3.color(context,
                com.google.android.material.R.attr.colorPrimary));
        button.setStrokeWidth(0);
        button.setInsetTop(0);
        button.setInsetBottom(0);
        return styleButton(button, text, onClick);
    }

    public static MaterialButton textButton(Context context, CharSequence text, int textColorAttr,
                                            View.OnClickListener onClick) {
        MaterialButton button = textButton(context, text, onClick);
        button.setTextColor(Md3.color(context, textColorAttr));
        return button;
    }

    /** Кнопка-строка: текст слева, 48 dp по высоте (ТЗ §21.3). */
    public static MaterialButton listAction(Context context, CharSequence text,
                                            View.OnClickListener onClick) {
        MaterialButton button = textButton(context, text, onClick);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        button.setMinHeight(Md3.dp(context, 48));
        button.setPadding(Md3.dp(context, 12), 0, Md3.dp(context, 12), 0);
        return button;
    }

    private static MaterialButton styleButton(MaterialButton button, CharSequence text,
                                              View.OnClickListener onClick) {
        Context context = button.getContext();
        button.setText(text);
        button.setAllCaps(false);
        button.setMinHeight(Md3.dp(context, 48));
        button.setMinWidth(0);
        button.setOnClickListener(onClick);
        Motion.pressScale(button, 0.96f);
        return button;
    }

    // --- Иконки и метки -----------------------------------------------------

    /** Круглая иконка-контейнер (M3 «leading icon» в карточке). */
    public static MaterialCardView iconBadge(Context context, int iconRes, int backgroundAttr,
                                             int foregroundAttr, int sizeDp) {
        int size = Md3.dp(context, sizeDp);
        MaterialCardView badge = new MaterialCardView(context);
        badge.setCardBackgroundColor(Md3.color(context, backgroundAttr));
        badge.setStrokeWidth(0);
        badge.setCardElevation(0f);
        badge.setRadius(size / 2f);
        badge.setUseCompatPadding(false);
        badge.setPreventCornerOverlap(false);
        ImageView icon = new ImageView(context);
        icon.setImageResource(iconRes);
        Md3.tint(icon, Md3.color(context, foregroundAttr));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int inner = Md3.dp(context, 22);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(inner, inner);
        iconParams.gravity = Gravity.CENTER;
        badge.addView(icon, iconParams);
        badge.setContentPadding(Md3.dp(context, 12), Md3.dp(context, 12),
                Md3.dp(context, 12), Md3.dp(context, 12));
        return badge;
    }

    /** Компактная метка состояния: фон + текст, читаемая без цвета. */
    public static Chip statusChip(Context context, CharSequence text, int backgroundAttr,
                                  int foregroundAttr) {
        Chip chip = new Chip(context);
        chip.setText(text);
        chip.setTextAppearance(
                com.google.android.material.R.style.TextAppearance_Material3_LabelMedium);
        chip.setTextColor(Md3.color(context, foregroundAttr));
        chip.setChipBackgroundColor(ColorStateList.valueOf(Md3.color(context, backgroundAttr)));
        chip.setChipStrokeWidth(0f);
        chip.setChipIconVisible(false);
        chip.setCheckable(false);
        chip.setClickable(false);
        chip.setFocusable(false);
        chip.setMinHeight(Md3.dp(context, 30));
        chip.setEnsureMinTouchTargetSize(false);
        return chip;
    }

    public static View divider(Context context) {
        View view = new View(context);
        view.setBackgroundColor(Md3.color(context,
                com.google.android.material.R.attr.colorOutlineVariant));
        view.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Md3.dp(context, 0.8f))));
        return view;
    }

    public static View spacer(Context context, int heightDp) {
        View view = new View(context);
        view.setLayoutParams(new LinearLayout.LayoutParams(1, Md3.dp(context, heightDp)));
        return view;
    }

    public static LinearProgressIndicator progress(Context context) {
        LinearProgressIndicator indicator = new LinearProgressIndicator(context);
        indicator.setIndeterminate(true);
        indicator.setTrackCornerRadius(Md3.dp(context, 2));
        indicator.setIndicatorColor(Md3.color(context,
                com.google.android.material.R.attr.colorPrimary));
        indicator.setTrackColor(Md3.color(context,
                com.google.android.material.R.attr.colorSurfaceContainerHighest));
        indicator.setVisibility(View.GONE);
        return indicator;
    }

    // --- Составные блоки ----------------------------------------------------

    /**
     * Пустое состояние: объясняет следующий шаг, а не имитирует успех
     * (ТЗ §6.1).
     */
    public static LinearLayout emptyState(Context context, int iconRes, CharSequence title,
                                          CharSequence body, CharSequence actionText,
                                          View.OnClickListener onAction) {
        LinearLayout layout = column(context);
        layout.setGravity(Gravity.CENTER_HORIZONTAL);
        int padding = Md3.dp(context, 20);
        layout.setPadding(padding, Md3.dp(context, 28), padding, Md3.dp(context, 24));

        MaterialCardView icon = iconBadge(context, iconRes,
                com.google.android.material.R.attr.colorSecondaryContainer,
                com.google.android.material.R.attr.colorOnSecondaryContainer, 56);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        iconParams.gravity = Gravity.CENTER_HORIZONTAL;
        layout.addView(icon, iconParams);

        TextView heading = text(context, title,
                com.google.android.material.R.style.TextAppearance_Material3_TitleMedium,
                com.google.android.material.R.attr.colorOnSurface);
        heading.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        headingParams.topMargin = Md3.dp(context, 14);
        layout.addView(heading, headingParams);

        if (body != null && body.length() > 0) {
            TextView description = body(context, body);
            description.setGravity(Gravity.CENTER_HORIZONTAL);
            description.setLineSpacing(0f, 1.15f);
            LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bodyParams.topMargin = Md3.dp(context, 6);
            layout.addView(description, bodyParams);
        }
        if (actionText != null && actionText.length() > 0 && onAction != null) {
            MaterialButton action = tonalButton(context, actionText, onAction);
            LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            actionParams.topMargin = Md3.dp(context, 16);
            actionParams.gravity = Gravity.CENTER_HORIZONTAL;
            layout.addView(action, actionParams);
        }
        return layout;
    }

    /** Строка «ключ — значение» для карточек состояния. */
    public static LinearLayout keyValue(Context context, CharSequence key, CharSequence value) {
        LinearLayout layout = column(context);
        TextView label = label(context, key);
        label.setAlpha(0.9f);
        layout.addView(label);
        TextView valueView = text(context, value,
                com.google.android.material.R.style.TextAppearance_Material3_BodyMedium,
                com.google.android.material.R.attr.colorOnSurface);
        layout.addView(valueView);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = Md3.dp(context, 12);
        layout.setLayoutParams(params);
        return layout;
    }

    /** Карточка-пункт меню: иконка, заголовок, подпись и переход. */
    public static MaterialCardView navigationCard(Context context, int iconRes,
                                                  CharSequence title, CharSequence summary,
                                                  final View.OnClickListener onClick) {
        MaterialCardView card = card(context);
        LinearLayout row = row(context);
        int padding = Md3.dp(context, 14);
        row.setPadding(padding, padding, Md3.dp(context, 12), padding);

        MaterialCardView icon = iconBadge(context, iconRes,
                com.google.android.material.R.attr.colorSecondaryContainer,
                com.google.android.material.R.attr.colorOnSecondaryContainer, 48);
        row.addView(icon, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout labels = column(context);
        TextView heading = title(context, title);
        labels.addView(heading);
        if (summary != null) {
            TextView sub = body(context, summary);
            LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subParams.topMargin = Md3.dp(context, 2);
            labels.addView(sub, subParams);
        }
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        labelParams.leftMargin = Md3.dp(context, 14);
        labelParams.rightMargin = Md3.dp(context, 8);
        row.addView(labels, labelParams);

        ImageView arrow = new ImageView(context);
        arrow.setImageResource(R.drawable.moduled_ic_chevron);
        Md3.tint(arrow, Md3.color(context,
                com.google.android.material.R.attr.colorOnSurfaceVariant));
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(arrow, new LinearLayout.LayoutParams(Md3.dp(context, 20), Md3.dp(context, 20)));

        card.addView(row);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = Md3.dp(context, 10);
        card.setLayoutParams(params);
        card.setClickable(true);
        card.setFocusable(true);
        card.setRippleColor(ColorStateList.valueOf(Md3.alpha(Md3.color(context,
                com.google.android.material.R.attr.colorPrimary), 0.10f)));
        if (onClick != null) {
            card.setOnClickListener(onClick);
            Motion.pressScale(card, 0.985f);
        }
        return card;
    }

    public static LinearLayout.LayoutParams matchWidth(Context context, int bottomMarginDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = Md3.dp(context, bottomMarginDp);
        return params;
    }

    public static LinearLayout.LayoutParams wrapWidth(Context context, int topMarginDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = Md3.dp(context, topMarginDp);
        return params;
    }
}
