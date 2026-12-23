package cn.palette.studio;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.LinearGradient;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

/** Five draggable control points per channel; x positions are fixed, y is editable. */
@SuppressLint("ViewConstructor") // Built in code only; never inflated from XML.
final class CurveView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path(), fillPath = new Path();
    private Shader fillShader, lineShader;
    private final EditState state;
    private final int channel;
    private final float d;
    private int active = -1;
    private float grabOffset;
    private Runnable begin, change, end;
    private float activeGlow;
    private int glowIndex = -1;
    private ValueAnimator glowAnim;

    CurveView(Context c, EditState state, int channel) {
        super(c);
        this.state = state;
        this.channel = channel;
        d = c.getResources().getDisplayMetrics().density;
        setContentDescription("曲线编辑，上下拖动控制点调整明暗");
        setFocusable(true);
    }

    void setEditListener(Runnable begin, Runnable change, Runnable end) {
        this.begin = begin;
        this.change = change;
        this.end = end;
    }

    private float size() {
        return Math.max(0, Math.min(getHeight() - 20 * d, getWidth() - 36 * d));
    }
    private float left() { return (getWidth() - size()) / 2f; }
    private float top() { return 10 * d; }
    private float px(int i) { return left() + size() * Curves.X[i] / 255f; }
    private float py(int value) { return top() + size() * (1f - value / 255f); }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float s = size(), l = left(), t = top();
        if (s <= 0) return;
        fillShader = new LinearGradient(0, t, 0, t + s, 0x38FFD04A, 0x02FFD04A, Shader.TileMode.CLAMP);
        lineShader = new LinearGradient(l, t, l + s, t + s, 0xffffe17a, Ui.GOLD, Shader.TileMode.CLAMP);
    }

    @Override protected void onDraw(Canvas c) {
        float s = size(), l = left(), t = top();
        if (s <= 0) return;
        Glass.drawEmbedded(c, l - 8 * d, t - 6 * d, l + s + 8 * d, t + s + 6 * d,
                16 * d, d, 0, 0f, 0f, 1f);

        paint.setShader(null);
        paint.setAlpha(255);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(.7f * d);
        paint.setColor(0x16FFFFFF);
        c.drawRoundRect(l, t, l + s, t + s, 7 * d, 7 * d, paint);
        paint.setStrokeWidth(.6f * d);
        paint.setColor(0xff343438);
        for (int i = 0; i <= 4; i++) {
            float x = l + s * i / 4f, y = t + s * i / 4f;
            c.drawLine(x, t, x, t + s, paint);
            c.drawLine(l, y, l + s, y, paint);
        }
        paint.setColor(0xff4a4a50);
        c.drawLine(l, t + s, l + s, t, paint);

        byte[] lut = Curves.channelLut(state.curve, channel);
        path.rewind();
        fillPath.rewind();
        fillPath.moveTo(l, t + s);
        for (int v = 0; v <= 255; v++) {
            float x = l + s * v / 255f;
            float y = t + s * (1f - (lut[v] & 255) / 255f);
            if (v == 0) path.moveTo(x, y); else path.lineTo(x, y);
            fillPath.lineTo(x, y);
        }
        fillPath.lineTo(l + s, t + s);
        fillPath.close();

        paint.setStyle(Paint.Style.FILL);
        paint.setShader(fillShader);
        c.drawPath(fillPath, paint);
        paint.setShader(null);

        paint.setShader(lineShader);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * d);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        c.drawPath(path, paint);
        paint.setShader(null);

        int base = channel * Curves.POINTS;
        for (int i = 0; i < Curves.POINTS; i++) {
            float x = px(i), y = py(state.curve[base + i]);
            boolean hot = i == active || (i == glowIndex && activeGlow > .01f);
            float r = (hot ? 5.8f : 4.7f) * d;
            if (i == glowIndex && activeGlow > .01f) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor((int) (0x55 * Math.min(1f, activeGlow)) << 24 | 0xFFD04A);
                c.drawCircle(x, y, r * 3.1f, paint);
                paint.setColor((int) (0x88 * Math.min(1f, activeGlow)) << 24 | 0xFFD04A);
                c.drawCircle(x, y, r * 2.1f, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(hot ? Ui.GOLD : 0xfff6f6f7);
            c.drawCircle(x, y, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0xd9151518);
            paint.setStrokeWidth(1.35f * d);
            c.drawCircle(x, y, r, paint);
        }
    }
    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            active = nearest(e.getX(), e.getY());
            if (active < 0) return false;
            getParent().requestDisallowInterceptTouchEvent(true);
            if (begin != null) begin.run();
            glowIndex = active;
            animateGlow(1f);
            grabOffset = e.getY() - py(state.curve[channel * Curves.POINTS + active]);
        } else if (action == MotionEvent.ACTION_MOVE && active >= 0) {
            update(e.getY() - grabOffset);
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (active >= 0) {
                active = -1;
                animateGlow(0f);
                invalidate();
                if (end != null) end.run();
            }
            if (action == MotionEvent.ACTION_UP) performClick();
        } else {
            return super.onTouchEvent(e);
        }
        return true;
    }

    private void update(float touchY) {
        float s = size();
        if (s <= 0 || active < 0) return;
        int value = Math.round(255f * (1f - (touchY - top()) / s));
        value = Math.max(0, Math.min(255, value));
        int index = channel * Curves.POINTS + active;
        if (state.curve[index] == value) return;
        state.curve[index] = value;
        invalidate();
        if (change != null) change.run();
    }

    private int nearest(float x, float y) {
        int best = -1;
        float bestDistance = 26 * d;
        int base = channel * Curves.POINTS;
        for (int i = 0; i < Curves.POINTS; i++) {
            float distance = (float) Math.hypot(x - px(i), y - py(state.curve[base + i]));
            if (distance < bestDistance) {
                bestDistance = distance;
                best = i;
            }
        }
        return best;
    }

    @Override protected void onDetachedFromWindow() {
        if (glowAnim != null) glowAnim.cancel();
        super.onDetachedFromWindow();
    }
    private void animateGlow(float target) {
        if(glowAnim!=null)glowAnim.cancel();
        glowAnim=Springs.animate(activeGlow,target,.72f,420f,v->{activeGlow=v;invalidate();});
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }
}
