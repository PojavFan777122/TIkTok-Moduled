package dev.moduled.ui;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import com.google.android.material.color.MaterialColors;

/**
 * Пустые состояния и ошибки (ТЗ §6.1: «пустые состояния объясняют следующий шаг,
 * а не имитируют успешно настроенную систему»).
 */
public final class EmptyState {

    private EmptyState() {
    }

    /** Показывает состояние: заголовок, объяснение и необязательное действие. */
    public static void show(View container, TextView title, TextView body, TextView action,
                            String titleText, String bodyText, String actionText,
                            Runnable onAction) {
        if (container != null) {
            container.setVisibility(View.VISIBLE);
        }
        if (title != null) {
            title.setText(titleText);
        }
        if (body != null) {
            body.setText(bodyText);
            body.setVisibility(bodyText == null || bodyText.isEmpty() ? View.GONE : View.VISIBLE);
        }
        boolean bodyVisible = body != null && body.getVisibility() == View.VISIBLE;
        boolean actionVisible = actionText != null && !actionText.isEmpty();
        applyTypographyAndColors(title, body, action);
        applySpacing(title, body, action, bodyVisible, actionVisible);
        if (action != null) {
            if (!actionVisible) {
                action.setVisibility(View.GONE);
            } else {
                action.setVisibility(View.VISIBLE);
                action.setText(actionText);
                action.setMinHeight(dimension(action, R.dimen.moduled_touch_target));
                action.setOnClickListener(view -> {
                    if (onAction != null) {
                        onAction.run();
                    }
                });
            }
        }
    }

    private static void applyTypographyAndColors(TextView title, TextView body, TextView action) {
        if (title != null) {
            title.setTextAppearance(com.google.android.material.R.style
                    .TextAppearance_Material3_HeadlineSmall);
            title.setTextColor(MaterialColors.getColor(title,
                    com.google.android.material.R.attr.colorOnSurface,
                    title.getCurrentTextColor()));
        }
        if (body != null) {
            body.setTextAppearance(com.google.android.material.R.style
                    .TextAppearance_Material3_BodyLarge);
            body.setTextColor(MaterialColors.getColor(body,
                    com.google.android.material.R.attr.colorOnSurfaceVariant,
                    body.getCurrentTextColor()));
        }
        if (action != null) {
            action.setTextAppearance(com.google.android.material.R.style
                    .TextAppearance_Material3_LabelLarge);
            action.setTextColor(MaterialColors.getColor(action,
                    com.google.android.material.R.attr.colorPrimary,
                    action.getCurrentTextColor()));
        }
    }

    private static void applySpacing(TextView title, TextView body, TextView action,
                                     boolean bodyVisible, boolean actionVisible) {
        int smallGap = title != null
                ? dimension(title, R.dimen.moduled_gap_small)
                : body != null ? dimension(body, R.dimen.moduled_gap_small) : 0;
        int gap = title != null
                ? dimension(title, R.dimen.moduled_gap)
                : body != null ? dimension(body, R.dimen.moduled_gap)
                : action != null ? dimension(action, R.dimen.moduled_gap) : 0;
        if (title != null) {
            setBottomMargin(title, bodyVisible ? smallGap : actionVisible ? gap : 0);
        }
        if (body != null) {
            setBottomMargin(body, actionVisible ? gap : 0);
        }
    }

    private static void setBottomMargin(View view, int margin) {
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params instanceof ViewGroup.MarginLayoutParams) {
            ((ViewGroup.MarginLayoutParams) params).bottomMargin = margin;
            view.setLayoutParams(params);
        }
    }

    private static int dimension(View view, int resource) {
        return view.getResources().getDimensionPixelSize(resource);
    }

    public static void hide(View container) {
        if (container != null) {
            container.setVisibility(View.GONE);
        }
    }
}
