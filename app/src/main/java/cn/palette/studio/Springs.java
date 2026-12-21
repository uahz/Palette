package cn.palette.studio;

import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;

/** Damped-spring motion shared by every liquid-glass interaction. */
final class Springs {
    interface Sink { void set(float value); }

    private Springs() {}

    /** Response curve of an under-damped spring from 0 to 1; overshoots when damping < 1. */
    static TimeInterpolator of(final float damping, final float stiffness) {
        final float w = (float) Math.sqrt(stiffness);
        final float wd = w * (float) Math.sqrt(Math.max(0.0001f, 1f - damping * damping));
        final float settle = 5f / (damping * w);
        return t -> {
            float time = t * settle;
            float e = (float) Math.exp(-damping * w * time);
            return 1f - e * (float) (Math.cos(wd * time) + (damping * w / wd) * Math.sin(wd * time));
        };
    }

    static int duration(float damping, float stiffness) {
        float w = (float) Math.sqrt(stiffness);
        return Math.max(120, Math.min(900, Math.round(5000f / (damping * w))));
    }

    static ValueAnimator animate(float from, float to, float damping, float stiffness, Sink sink) {
        ValueAnimator animator = ValueAnimator.ofFloat(from, to);
        animator.setInterpolator(of(damping, stiffness));
        animator.setDuration(duration(damping, stiffness));
        animator.addUpdateListener(a -> sink.set((float) a.getAnimatedValue()));
        animator.start();
        return animator;
    }
}