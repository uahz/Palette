package cn.palette.studio;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Floating liquid-glass tab selector. A single glass lens slides between four destinations,
 * stretches slightly while in motion, and springs into place instead of four static boxes.
 */
@SuppressLint("ViewConstructor") // Built in code only; never inflated from XML.
final class GlassTabBar extends FrameLayout {
    interface Listener { void onSelected(int index); }

    private static final String[] NAMES = {"风格", "调整", "滤镜", "裁剪"};
    private static final int[] ICONS = {Ui.STYLES_TAB, Ui.EDIT_TAB, Ui.FILTERS_TAB, Ui.CROP_TAB};

    private final float d;
    private final View indicator;
    private final GlassDrawable indicatorGlass;
    private final TextView[] tabs = new TextView[4];
    private final Ui.Mark[] icons = new Ui.Mark[4];
    private int selected = -1;
    private float slotWidth, center, stretch, maxStretch;
    private ValueAnimator move;

    GlassTabBar(Context context, Listener listener) {
        super(context);
        d = getResources().getDisplayMetrics().density;
        setClipToPadding(false);
        indicator = new View(context);
        indicatorGlass = new GlassDrawable(indicator, Glass.R_PILL, true);
        indicatorGlass.setAccent(Ui.GOLD, .96f);
        indicator.setBackground(indicatorGlass);
        indicator.setClickable(false);
        indicator.setFocusable(false);
        addView(indicator, new LayoutParams(1, LayoutParams.MATCH_PARENT));

        LinearLayout row = Ui.box(context, false);
        row.setBaselineAligned(false);
        for (int i = 0; i < tabs.length; i++) {
            final int index = i;
            TextView tab = Ui.label(context, NAMES[i], 11.5f, Ui.MUTED);
            tab.setGravity(Gravity.CENTER);
            icons[i] = new Ui.Mark(context, ICONS[i], Ui.WHITE, 22);
            tab.setCompoundDrawables(null, icons[i], null, null);
            tab.setCompoundDrawablePadding(Ui.dp(context, 2));
            tab.setPadding(0, Ui.dp(context, 2), 0, 0);
            tab.setFocusable(true);
            tab.setOnClickListener(v -> {
                if (selected != index) {
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    listener.onSelected(index);
                }
            });
            tabs[i] = tab;
            row.addView(tab, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
        }
        addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    void select(int index, boolean animate) {
        if (index < 0 || index >= tabs.length) return;
        if (selected == index) {
            applyColors();
            return;
        }
        int previous = selected;
        selected = index;
        if (slotWidth <= 0f || !animate) {
            applyColors();
            if (slotWidth > 0f) snapTo(index);
            return;
        }
        animateTo(index, previous);
    }

    void setTabEnabled(int index, boolean enabled) {
        if (index < 0 || index >= tabs.length) return;
        tabs[index].setEnabled(enabled);
        tabs[index].setAlpha(enabled ? 1f : .38f);
    }

    void setAllEnabled(boolean enabled) {
        for (int i = 0; i < tabs.length; i++) setTabEnabled(i, enabled);
    }

    private void applyColors() {
        for (int i = 0; i < tabs.length; i++) {
            boolean active = i == selected;
            int color = active ? 0xff141414 : 0xf2f6f6f7;
            tabs[i].setSelected(active);
            tabs[i].setTextColor(color);
            icons[i].tint(color);
        }
    }

    private void blendColors(int previous, float progress) {
        float p = Math.max(0f, Math.min(1f, progress));
        for (int i = 0; i < tabs.length; i++) {
            int from = i == previous ? 0xff141414 : 0xf2f6f6f7;
            int to = i == selected ? 0xff141414 : 0xf2f6f6f7;
            int color = i == previous || i == selected ? mix(from, to, p) : 0xf2f6f6f7;
            tabs[i].setSelected(i == selected);
            tabs[i].setTextColor(color);
            icons[i].tint(color);
        }
    }

    private static int mix(int from, int to, float t) {
        int a = Math.round(((from >>> 24) & 255) + (((to >>> 24) & 255) - ((from >>> 24) & 255)) * t);
        int r = Math.round(((from >>> 16) & 255) + (((to >>> 16) & 255) - ((from >>> 16) & 255)) * t);
        int g = Math.round(((from >>> 8) & 255) + (((to >>> 8) & 255) - ((from >>> 8) & 255)) * t);
        int b = Math.round((from & 255) + ((to & 255) - (from & 255)) * t);
        return a << 24 | r << 16 | g << 8 | b;
    }

    private float targetCenter(int index) {
        int inset = Ui.dp(getContext(), 4);
        return inset + slotWidth * (Math.max(0, index) + .5f);
    }

    private void snapTo(int index) {
        if (move != null) { ValueAnimator old = move; move = null; old.cancel(); }
        center = targetCenter(index);
        stretch = maxStretch = 0f;
        applyIndicator();
    }

    private void animateTo(int index, int previous) {
        if (move != null) { ValueAnimator old = move; move = null; old.cancel(); }
        final float start = center;
        final float target = targetCenter(index);
        final float dx = target - start;
        if (Math.abs(dx) < .5f) {
            snapTo(index);
            return;
        }
        maxStretch = Math.min(1f, Math.abs(dx) / Math.max(1f, slotWidth * 2.4f));
        blendColors(previous, 0f);
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setInterpolator(Springs.of(.76f, 390f));
        anim.setDuration(Springs.duration(.76f, 390f));
        anim.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            center = start + dx * t;
            blendColors(previous, t);
            float p = Math.max(0f, Math.min(1f, t));
            stretch = maxStretch * (4f * p * (1f - p));
            applyIndicator();
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                if (move == animation) applyColors();
            }
        });
        move = anim;
        anim.start();
    }

    private void applyIndicator() {
        if (slotWidth <= 0f) return;
        int inset = Ui.dp(getContext(), 4);
        indicator.setTranslationX(center - slotWidth * .5f - inset);
        indicator.setPivotX(slotWidth * .5f);
        indicator.setPivotY(indicator.getHeight() * .5f);
        indicator.setScaleX(1f + .22f * stretch);
        indicator.setScaleY(1f - .045f * stretch);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        int inset = Ui.dp(getContext(), 4);
        float nextSlot = (w - 2f * inset) / 4f;
        boolean resized = Math.abs(nextSlot - slotWidth) > .5f;
        slotWidth = nextSlot;
        indicator.layout(inset, inset, Math.round(inset + slotWidth), h - inset);
        if (resized || move == null) snapTo(selected);
        else applyIndicator();
    }

    @Override protected void onDetachedFromWindow() {
        if (move != null) move.cancel();
        super.onDetachedFromWindow();
    }
}
