package cn.palette.studio;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;

/** Drawable form of the liquid-glass material; used as a View background. */
final class GlassDrawable extends Drawable {
    private final View host;
    private final float radius, density;
    private final int[] location = new int[2];
    private int accent;
    private float accentAlpha, press, strength = 1f;

    GlassDrawable(View host, float radiusDp) {
        this.host = host;
        this.density = host.getResources().getDisplayMetrics().density;
        this.radius = radiusDp * density;
    }

    void setAccent(int color, float alpha) {
        if (accent == color && accentAlpha == alpha) return;
        accent = color;
        accentAlpha = alpha;
        invalidateSelf();
    }

    void setPress(float value) {
        if (press == value) return;
        press = value;
        invalidateSelf();
    }

    float pressValue() { return press; }

    void setStrength(float value) {
        strength = value;
        invalidateSelf();
    }

    @Override public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.width() <= 0 || b.height() <= 0) return;
        host.getLocationInWindow(location);
        Glass.draw(canvas, location[0], location[1], b.left, b.top, b.right, b.bottom,
                radius, density, accent, accentAlpha, press, strength);
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    @Override public void getOutline(Outline outline) { outline.setRoundRect(getBounds(), radius); }
}