package dev.moduled.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import com.google.android.material.color.MaterialColors;

/**
 * Небольшой слой над MD3-токенами: плотность, семантические цвета, формы и
 * скругления. Все экраны используют одни и те же значения, поэтому интерфейс
 * выглядит цельно (ТЗ §21.1).
 */
public final class Md3 {

    /** Значения скруглений M3: extra-small … extra-large. */
    public static final float CORNER_XS = 4f;
    public static final float CORNER_S = 8f;
    public static final float CORNER_M = 12f;
    public static final float CORNER_L = 16f;
    public static final float CORNER_XL = 28f;
    /** Полное скругление для «pill»-компонентов. */
    public static final float CORNER_FULL = 999f;

    private Md3() {
    }

    public static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    public static int dp(View view, float value) {
        return dp(view.getContext(), value);
    }

    /** Семантический цвет темы; при отсутствии атрибута — прозрачный. */
    public static int color(Context context, int attr) {
        return MaterialColors.getColor(context, attr, Color.TRANSPARENT);
    }

    public static int color(Context context, int attr, int fallback) {
        return MaterialColors.getColor(context, attr, fallback);
    }

    public static int color(View view, int attr) {
        return MaterialColors.getColor(view, attr, Color.TRANSPARENT);
    }

    public static ColorStateList states(int color) {
        return ColorStateList.valueOf(color);
    }

    /** Полупрозрачный вариант цвета — для «мягких» подложек и линий. */
    public static int alpha(int color, float fraction) {
        int a = Math.max(0, Math.min(255, Math.round(255f * fraction)));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    /** Сплошной фон со скруглением (без ripple). */
    public static GradientDrawable rounded(Context context, int color, float radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(color);
        drawable.setCornerRadius(dp(context, radiusDp));
        return drawable;
    }

    /** Фон с обводкой — используется для «контурных» поверхностей. */
    public static GradientDrawable outlined(Context context, int fill, int stroke,
                                            float strokeDp, float radiusDp) {
        GradientDrawable drawable = rounded(context, fill, radiusDp);
        drawable.setStroke(Math.max(1, dp(context, strokeDp)), stroke);
        return drawable;
    }

    /** Мягкий градиент для hero-карточек и акцентных подложек. */
    public static GradientDrawable gradient(Context context, int start, int end,
                                            float radiusDp) {
        GradientDrawable drawable = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{start, end});
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setCornerRadius(dp(context, radiusDp));
        return drawable;
    }

    /** Ripple поверх готового фона (для кликабельных строк и карточек). */
    public static Drawable ripple(Context context, Drawable content, int rippleColor) {
        return new RippleDrawable(states(alpha(rippleColor, 0.18f)), content, null);
    }

    public static void tint(ImageView view, int color) {
        view.setImageTintList(states(color));
    }

    public static void appearance(TextView view, int textAppearanceRes) {
        view.setTextAppearance(textAppearanceRes);
    }

    /** Преобразует значение в sp-пиксели: масштаб шрифта пользователя учтён. */
    public static float sp(Context context, float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value,
                context.getResources().getDisplayMetrics());
    }
}
