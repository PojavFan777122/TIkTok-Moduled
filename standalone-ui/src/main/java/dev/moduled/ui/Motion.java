package dev.moduled.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ArgbEvaluator;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.animation.LayoutTransition;
import android.view.animation.PathInterpolator;
import android.widget.TextView;

/**
 * Единая система движения интерфейса (M3 motion): длительности, кривые и
 * типовые переходы. Никаких «прыгающих» состояний: появление, исчезновение и
 * изменение размеров всегда анимируются.
 *
 * <p>Все помощники безопасны для повторного вызова: предыдущая анимация того же
 * view отменяется, поэтому быстрые нажатия не оставляют «залипших» состояний.</p>
 */
public final class Motion {

    /** Длительности M3 (ms). */
    public static final long SHORT_1 = 100L;
    public static final long SHORT_2 = 150L;
    public static final long MEDIUM_1 = 220L;
    public static final long MEDIUM_2 = 300L;
    public static final long LONG_1 = 420L;
    public static final long LONG_2 = 520L;

    /** Задержка между соседними элементами при каскадном появлении. */
    public static final long STAGGER = 45L;
    /** Ограничение каскада: после пятого элемента все появляются одновременно. */
    private static final int MAX_STAGGERED = 6;

    /** Emphasized decelerate — вход элементов и раскрытие. */
    private static final TimeInterpolator EMPHASIZED_DECELERATE =
            new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);
    /** Emphasized accelerate — уход элементов. */
    private static final TimeInterpolator EMPHASIZED_ACCELERATE =
            new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);
    /** Standard easing — смена состояний на месте. */
    private static final TimeInterpolator STANDARD =
            new PathInterpolator(0.2f, 0f, 0f, 1f);

    private Motion() {
    }

    public static TimeInterpolator decelerate() {
        return EMPHASIZED_DECELERATE;
    }

    public static TimeInterpolator accelerate() {
        return EMPHASIZED_ACCELERATE;
    }

    public static TimeInterpolator standard() {
        return STANDARD;
    }

    /**
     * Каскадное появление содержимого экрана: элементы «всплывают» снизу с
     * лёгким увеличением. Используется один раз после создания экрана.
     */
    public static void enterScreen(final ViewGroup container) {
        if (container == null) {
            return;
        }
        container.post(() -> enterChildren(container, 30L, STAGGER));
    }

    public static void enterChildren(final ViewGroup container, long startDelay, long step) {
        if (container == null) {
            return;
        }
        int index = 0;
        for (int i = 0; i < container.getChildCount(); i++) {
            final View child = container.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) {
                continue;
            }
            long delay = startDelay + step * Math.min(index, MAX_STAGGERED);
            riseIn(child, delay);
            index++;
        }
    }

    /** Появление снизу: alpha 0→1, translationY 16dp→0. */
    public static void riseIn(final View view, long delayMs) {
        if (view == null) {
            return;
        }
        final float offset = Md3.dp(view, 16);
        view.animate().cancel();
        view.setAlpha(0f);
        view.setTranslationY(offset);
        view.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(delayMs)
                .setDuration(MEDIUM_2)
                .setInterpolator(EMPHASIZED_DECELERATE)
                .start();
    }

    /** Появление «поп»: alpha 0→1 и scale 0.92→1. */
    public static void popIn(final View view, long delayMs) {
        if (view == null) {
            return;
        }
        view.animate().cancel();
        view.setAlpha(0f);
        view.setScaleX(0.92f);
        view.setScaleY(0.92f);
        view.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setStartDelay(delayMs)
                .setDuration(MEDIUM_1)
                .setInterpolator(EMPHASIZED_DECELERATE)
                .start();
    }

    /** Плавное появление без сдвига. */
    public static void fadeIn(final View view, long durationMs, long delayMs) {
        if (view == null) {
            return;
        }
        view.setVisibility(View.VISIBLE);
        animateAlpha(view, 0f, 1f, durationMs, delayMs, null);
    }

    /** Плавный уход; по завершении view скрывается. */
    public static void fadeOut(final View view, long durationMs, Runnable onEnd) {
        animateAlpha(view, 1f, 0f, durationMs, 0L, () -> {
            if (view != null) {
                view.setVisibility(View.GONE);
            }
            if (onEnd != null) {
                onEnd.run();
            }
        });
    }

    /**
     * Смена двух состояний: старый view уходит, новый появляется. Если новый
     * ещё не виден, он сначала становится видимым на нулевой прозрачности.
     */
    public static void crossFade(final View show, final View hide) {
        if (hide != null && hide != show && hide.getVisibility() == View.VISIBLE) {
            animateAlpha(hide, hide.getAlpha(), 0f, SHORT_2, 0L, () -> {
                hide.setVisibility(View.GONE);
                hide.setAlpha(1f);
            });
        }
        if (show != null) {
            show.setAlpha(0f);
            show.setVisibility(View.VISIBLE);
            animateAlpha(show, 0f, 1f, MEDIUM_2, SHORT_1, null);
        }
    }

    /** Показывает или скрывает view с анимацией, не теряя место в разметке. */
    public static void setVisibleAnimated(final View view, boolean visible) {
        if (view == null) {
            return;
        }
        if (visible) {
            if (view.getVisibility() == View.VISIBLE) {
                return;
            }
            view.setAlpha(0f);
            view.setVisibility(View.VISIBLE);
            animateAlpha(view, 0f, 1f, MEDIUM_1, 0L, null);
        } else {
            if (view.getVisibility() != View.VISIBLE) {
                return;
            }
            animateAlpha(view, view.getAlpha(), 0f, SHORT_2, 0L, () -> {
                view.setVisibility(View.GONE);
                view.setAlpha(1f);
            });
        }
    }

    /** Раскрытие по высоте: измеряет содержимое и анимирует от 0 до найденной. */
    public static void expand(final View view) {
        if (view == null) {
            return;
        }
        ViewGroup parent = view.getParent() instanceof ViewGroup
                ? (ViewGroup) view.getParent() : null;
        int width = parent != null ? Math.max(0, parent.getWidth() - parent.getPaddingLeft()
                - parent.getPaddingRight()) : 0;
        int widthSpec = width > 0
                ? View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.AT_MOST)
                : View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        view.measure(widthSpec,
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        final int target = view.getMeasuredHeight();
        if (target <= 0) {
            view.setVisibility(View.VISIBLE);
            return;
        }
        final ViewGroup.LayoutParams params = view.getLayoutParams();
        view.setVisibility(View.VISIBLE);
        params.height = 0;
        view.setLayoutParams(params);
        view.setAlpha(0f);
        ValueAnimator animator = ValueAnimator.ofInt(0, target);
        animator.setDuration(MEDIUM_2);
        animator.setInterpolator(EMPHASIZED_DECELERATE);
        animator.addUpdateListener(animation -> {
            ViewGroup.LayoutParams current = view.getLayoutParams();
            current.height = (Integer) animation.getAnimatedValue();
            view.setLayoutParams(current);
            view.setAlpha(animation.getAnimatedFraction());
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                ViewGroup.LayoutParams current = view.getLayoutParams();
                current.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                view.setLayoutParams(current);
                view.setAlpha(1f);
            }
        });
        animator.start();
    }

    /** Сворачивание по высоте с последующим GONE. */
    public static void collapse(final View view) {
        if (view == null || view.getVisibility() != View.VISIBLE) {
            return;
        }
        final int start = view.getHeight();
        if (start <= 0) {
            view.setVisibility(View.GONE);
            return;
        }
        final ViewGroup.LayoutParams params = view.getLayoutParams();
        ValueAnimator animator = ValueAnimator.ofInt(start, 0);
        animator.setDuration(MEDIUM_1);
        animator.setInterpolator(EMPHASIZED_ACCELERATE);
        animator.addUpdateListener(animation -> {
            ViewGroup.LayoutParams current = view.getLayoutParams();
            current.height = (Integer) animation.getAnimatedValue();
            view.setLayoutParams(current);
            view.setAlpha(1f - animation.getAnimatedFraction());
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                ViewGroup.LayoutParams current = view.getLayoutParams();
                current.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                view.setLayoutParams(current);
                view.setAlpha(1f);
                view.setVisibility(View.GONE);
            }
        });
        animator.start();
    }

    /** Переключение раскрытого состояния с анимацией высоты. */
    public static void toggleExpanded(final View view, boolean expanded) {
        if (expanded) {
            expand(view);
        } else {
            collapse(view);
        }
    }

    /**
     * Каскадная анимация появления/исчезновения дочерних view контейнера:
     * установка и удаление элементов списка выглядят плавно.
     */
    public static void animateLayoutChanges(final ViewGroup group) {
        if (group == null) {
            return;
        }
        LayoutTransition transition = new LayoutTransition();
        transition.setDuration(MEDIUM_1);
        // LayoutTransition задаёт интерполятор отдельно для каждого типа
        // перехода: APPEARING/DISAPPEARING и CHANGE_*.
        TimeInterpolator easing = STANDARD;
        transition.setInterpolator(LayoutTransition.APPEARING, easing);
        transition.setInterpolator(LayoutTransition.DISAPPEARING, easing);
        transition.setInterpolator(LayoutTransition.CHANGE_APPEARING, easing);
        transition.setInterpolator(LayoutTransition.CHANGE_DISAPPEARING, easing);
        transition.setStartDelay(LayoutTransition.CHANGE_APPEARING, 0L);
        transition.setStartDelay(LayoutTransition.CHANGE_DISAPPEARING, 0L);
        transition.enableTransitionType(LayoutTransition.CHANGING);
        transition.disableTransitionType(LayoutTransition.CHANGE_DISAPPEARING);
        group.setLayoutTransition(transition);
    }

    /** Нажатие «сжимает» элемент — тактильная обратная связь без лишних цветов. */
    public static void pressScale(final View view) {
        pressScale(view, 0.97f);
    }

    public static void pressScale(final View view, final float pressedScale) {
        if (view == null) {
            return;
        }
        view.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.animate().cancel();
                    v.animate().scaleX(pressedScale).scaleY(pressedScale)
                            .setDuration(SHORT_1).setInterpolator(STANDARD).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.animate().cancel();
                    v.animate().scaleX(1f).scaleY(1f)
                            .setDuration(SHORT_2).setInterpolator(EMPHASIZED_DECELERATE).start();
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    /** Анимированный счётчик: число «докручивается» до нового значения. */
    public static void countTo(final TextView view, final int from, final int to) {
        if (view == null) {
            return;
        }
        ValueAnimator animator = ValueAnimator.ofInt(from, to);
        animator.setDuration(LONG_1);
        animator.setInterpolator(EMPHASIZED_DECELERATE);
        animator.addUpdateListener(animation ->
                view.setText(Integer.toString((Integer) animation.getAnimatedValue())));
        animator.start();
    }

    /** Мягкий импульс масштаба — привлекает внимание к изменившемуся значению. */
    public static void pulse(final View view) {
        if (view == null) {
            return;
        }
        view.animate().cancel();
        view.animate().scaleX(1.06f).scaleY(1.06f).setDuration(SHORT_2)
                .setInterpolator(STANDARD)
                .withEndAction(() -> view.animate().scaleX(1f).scaleY(1f)
                        .setDuration(MEDIUM_1).setInterpolator(EMPHASIZED_DECELERATE).start())
                .start();
    }

    /** Короткое дрожание — ошибка ввода без модального диалога. */
    public static void shake(final View view) {
        if (view == null) {
            return;
        }
        view.animate().cancel();
        final float step = Md3.dp(view, 8);
        view.setTranslationX(0f);
        view.animate().translationX(-step).setDuration(SHORT_1)
                .setInterpolator(STANDARD)
                .withEndAction(() -> view.animate().translationX(step).setDuration(SHORT_1)
                        .setInterpolator(STANDARD)
                        .withEndAction(() -> view.animate().translationX(0f)
                                .setDuration(SHORT_1).start())
                        .start())
                .start();
    }

    /** Плавная смена цвета фона (например, при включении модуля). */
    public static void animateBackground(final View view, int from, int to) {
        if (view == null) {
            return;
        }
        ValueAnimator animator = ValueAnimator.ofObject(new ArgbEvaluator(), from, to);
        animator.setDuration(MEDIUM_1);
        animator.addUpdateListener(animation ->
                view.setBackgroundColor((Integer) animation.getAnimatedValue()));
        animator.start();
    }

    private static void animateAlpha(final View view, final float from, final float to,
                                     long duration, long delay, final Runnable onEnd) {
        if (view == null) {
            return;
        }
        view.animate().cancel();
        view.setAlpha(from);
        ValueAnimator animator = ValueAnimator.ofFloat(from, to);
        animator.setDuration(duration);
        animator.setStartDelay(delay);
        animator.setInterpolator(to > from ? EMPHASIZED_DECELERATE : EMPHASIZED_ACCELERATE);
        animator.addUpdateListener(animation ->
                view.setAlpha((Float) animation.getAnimatedValue()));
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                view.setAlpha(to);
                if (onEnd != null) {
                    onEnd.run();
                }
            }
        });
        animator.start();
    }
}
