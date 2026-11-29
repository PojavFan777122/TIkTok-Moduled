package ru.moduled.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import dev.moduled.ui.R;

/** Small, theme-aware building blocks shared by standalone manager screens. */
public final class Ui {
    private Ui() {}

    public static MaterialCardView card(Context context) {
        MaterialCardView card = new MaterialCardView(context);
        card.setCardBackgroundColor(ContextCompat.getColor(context, R.color.md_surface_container_low));
        card.setStrokeColor(ContextCompat.getColor(context, R.color.md_outline_variant));
        card.setStrokeWidth(dp(context, 1));
        card.setRadius(dp(context, 24));
        card.setCardElevation(0);
        card.setUseCompatPadding(false);
        card.setClickable(false);
        return card;
    }

    public static TextView text(Context context, CharSequence value, float sizeSp, boolean bold) {
        TextView text = new TextView(context);
        text.setText(value);
        text.setTextSize(sizeSp);
        text.setTextColor(ContextCompat.getColor(context, R.color.md_on_surface));
        if (bold) text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        text.setIncludeFontPadding(true);
        return text;
    }

    public static TextView secondaryText(Context context, CharSequence value, float sizeSp) {
        TextView text = text(context, value, sizeSp, false);
        text.setTextColor(ContextCompat.getColor(context, R.color.md_on_surface_variant));
        return text;
    }

    public static MaterialButton button(Context context, CharSequence label) {
        MaterialButton button = new MaterialButton(context, null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        button.setText(label);
        button.setMinHeight(dp(context, 48));
        button.setInsetTop(0);
        button.setInsetBottom(0);
        button.setCornerRadius(dp(context, 20));
        button.setAllCaps(false);
        return button;
    }

    public static MaterialButton filledButton(Context context, CharSequence label) {
        MaterialButton button = new MaterialButton(context);
        button.setText(label);
        button.setMinHeight(dp(context, 48));
        button.setInsetTop(0);
        button.setInsetBottom(0);
        button.setCornerRadius(dp(context, 20));
        button.setAllCaps(false);
        return button;
    }

    public static View spacer(Context context, int heightDp) {
        View view = new View(context);
        view.setLayoutParams(new LinearLayout.LayoutParams(1, dp(context, heightDp)));
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    public static void insetText(TextView text, int startDp, int topDp, int endDp, int bottomDp) {
        Context context = text.getContext();
        text.setPadding(dp(context, startDp), dp(context, topDp), dp(context, endDp), dp(context, bottomDp));
    }

    public static void setTextColor(TextView text, @ColorInt int color) {
        text.setTextColor(ColorStateList.valueOf(color));
    }

    public static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
