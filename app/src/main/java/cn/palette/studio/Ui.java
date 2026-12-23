package cn.palette.studio;

import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.*;

final class Ui {
    static final int GOLD = 0xffffd04a, WHITE = 0xfff6f6f7, MUTED = 0xffb8b8bf,
            PANEL = 0xff1c1c1e, LINE = 0xff454548;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static int dp(Context c, float v) { return Math.round(c.getResources().getDisplayMetrics().density * v); }
    static String signed(int i) { return i > 0 ? "+" + i : String.valueOf(i); }

    static LinearLayout box(Context c, boolean vertical) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setBaselineAligned(false);
        return row;
    }

    static LinearLayout.LayoutParams size(Context c, int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w > 0 ? dp(c, w) : w, h > 0 ? dp(c, h) : h, weight);
    }

    static LinearLayout.LayoutParams spaced(Context c, int w, int h, float weight,
                                             int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams lp = size(c, w, h, weight);
        lp.setMargins(dp(c, left), dp(c, top), dp(c, right), dp(c, bottom));
        return lp;
    }

    static TextView label(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setSingleLine();
        t.setGravity(Gravity.CENTER);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setFontFeatureSettings("tnum");
        return t;
    }

    static GradientDrawable round(Context c, int color, float radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(c, radius));
        return bg;
    }

    private static final class PressState {
        ValueAnimator scaleAnim, glowAnim;
        float touchX, touchY;
    }

    /** Smoked embedded surface plus spring press feedback for controls inside a glass sheet. */
    static void press(View v, int bg, float radius) {
        installPress(v, bg, radius, true);
    }

    /**
     * Full optical liquid-glass background for floating chrome that sits directly over the
     * ambient backdrop (top actions, the main sheet and modal progress).
     */
    static void glassPress(View v, int bg, float radius) {
        installPress(v, bg, radius, false);
    }

    // The listener returns false, so the normal click path (and performClick) still runs.
    @SuppressLint("ClickableViewAccessibility")
    private static void installPress(View v, int bg, float radius, boolean embedded) {
        GlassDrawable glass = new GlassDrawable(v, radius, embedded);
        float accent = bg == GOLD ? (embedded ? .94f : .82f) : .20f;
        if (bg == GOLD || (bg != 0 && bg != PANEL && bg != 0xff2a2a2e)) {
            glass.setAccent(bg, accent);
        }
        if (!embedded) glass.setStrength(.68f);
        v.setBackground(glass);
        v.setFocusable(true);
        PressState state = new PressState();
        v.setOnTouchListener((view, e) -> {
            if (!view.isEnabled()) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    state.touchX = e.getX();
                    state.touchY = e.getY();
                    glass.setTouch(state.touchX, state.touchY);
                    spring(view, glass, state, true);
                }
                case MotionEvent.ACTION_MOVE -> {
                    state.touchX = e.getX();
                    state.touchY = e.getY();
                    glass.setTouch(state.touchX, state.touchY);
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> spring(view, glass, state, false);
                default -> { }
            }
            return false;
        });
    }

    private static void spring(View view, GlassDrawable glass, PressState state, boolean down) {
        if (state.scaleAnim != null) state.scaleAnim.cancel();
        if (state.glowAnim != null) state.glowAnim.cancel();
        float scaleDamping = down ? .78f : .56f, scaleStiffness = down ? 620f : 360f;
        ValueAnimator scale = ValueAnimator.ofFloat(view.getScaleX(), down ? .962f : 1f);
        scale.setInterpolator(Springs.of(scaleDamping, scaleStiffness));
        scale.setDuration(Springs.duration(scaleDamping, scaleStiffness));
        scale.addUpdateListener(a -> {
            float s = (float) a.getAnimatedValue();
            view.setScaleX(s);
            view.setScaleY(s);
        });
        scale.start();
        state.scaleAnim = scale;
        float glowDamping = down ? .80f : .70f, glowStiffness = down ? 480f : 360f;
        ValueAnimator glow = ValueAnimator.ofFloat(glass.pressValue(), down ? 1f : 0f);
        glow.setInterpolator(Springs.of(glowDamping, glowStiffness));
        glow.setDuration(Springs.duration(glowDamping, glowStiffness));
        glow.addUpdateListener(a -> glass.setPress((float) a.getAnimatedValue()));
        glow.start();
        state.glowAnim = glow;
    }
    static void enabled(View v, boolean on) {
        v.setEnabled(on);
        v.setAlpha(on ? 1 : .38f);
    }

    static TextView button(Context c, String title, int color, Runnable action) {
        TextView t = label(c, title, 15, color);
        press(t, Color.TRANSPARENT, Glass.R_PILL);
        t.setOnClickListener(v -> action.run());
        return t;
    }

    static ImageView icon(Context c, int id, String description, Runnable action) {
        ImageView v = new ImageView(c);
        v.setImageDrawable(new Mark(c, id, WHITE, 23));
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setContentDescription(description);
        press(v, 0, Glass.R_PILL);
        v.setOnClickListener(view -> action.run());
        return v;
    }

    /** Applies the app-wide frosted glass treatment to a system AlertDialog after show(). */
    static void glassify(AlertDialog dialog) {
        if (dialog == null || dialog.getWindow() == null) return;
        Window window = dialog.getWindow();
        Context c = dialog.getContext();
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xe3161921);
        bg.setCornerRadius(dp(c, 28));
        bg.setStroke(Math.max(1, dp(c, .7f)), 0x42ffffff);
        window.setBackgroundDrawable(bg);
        window.setDimAmount(.40f);
        if (Build.VERSION.SDK_INT >= 31) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            window.setBackgroundBlurRadius(dp(c, 30));
        }
        styleDialogButton(dialog, DialogInterface.BUTTON_POSITIVE, 1);
        styleDialogButton(dialog, DialogInterface.BUTTON_NEGATIVE, 0);
        styleDialogButton(dialog, DialogInterface.BUTTON_NEUTRAL, 2);
    }

    private static void styleDialogButton(AlertDialog dialog, int which, int style) {
        Button button = dialog.getButton(which);
        if (button == null) return;
        button.setAllCaps(false);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(dialog.getContext(), 14), dp(dialog.getContext(), 8),
                dp(dialog.getContext(), 14), dp(dialog.getContext(), 8));
        press(button, style == 1 ? GOLD : Color.TRANSPARENT, Glass.R_CHIP);
        if (style == 1) button.setTextColor(Color.BLACK);
        else if (style == 2) button.setTextColor(GOLD);
        else button.setTextColor(WHITE);
    }
    static final int STYLES_TAB=20, EDIT_TAB=21, FILTERS_TAB=22, CROP_TAB=23,
            ADD=24, UNDO=25, REDO=26, MAGIC=27, ROTATE=28, MIRROR=29, RESET=30, HSL_ICON=31, CURVE_ICON=32;

    /** Original 24-unit line icons. The slider controls use the same visual vocabulary as the tabs. */
    static final class Mark extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final int id, side;
        private int tint;
        void tint(int color) {
            if (tint == color) return;
            tint = color;
            p.setColor(tint);
            invalidateSelf();
        }
        Mark(Context c, int id, int color, int width) {
            this.id = id;
            this.side = dp(c, width);
            tint = color;
            p.setColor(tint);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            setBounds(0, 0, side, side);
        }
        @Override public int getIntrinsicWidth() { return side; }
        @Override public int getIntrinsicHeight() { return side; }
        @Override public void setAlpha(int a) { p.setAlpha(a); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter f) { p.setColorFilter(f); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

        private void line(Canvas c, float... xy) {
            path.rewind();
            path.moveTo(xy[0], xy[1]);
            for (int i=2; i<xy.length; i+=2) path.lineTo(xy[i], xy[i+1]);
            c.drawPath(path, p);
        }
        private void dot(Canvas c, float x, float y, float r) {
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(x, y, r, p);
            p.setStyle(Paint.Style.STROKE);
        }
        private void sun(Canvas c, float x, float y, float r) {
            c.save();
            c.translate(x,y);
            c.drawCircle(0,0,r,p);
            for(int i=0;i<8;i++) {
                c.drawLine(r+2,0,r+4,0,p);
                c.rotate(45);
            }
            c.restore();
        }
        @Override public void draw(Canvas c) {
            Rect bounds = getBounds();
            c.save();
            c.translate(bounds.left, bounds.top);
            c.scale(bounds.width()/24f, bounds.height()/24f);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.65f);
            switch (id) {
                case STYLES_TAB -> {
                    for (int x=4; x<=20; x+=4) for (int y=4; y<=20; y+=4) {
                        if (Math.hypot(x-16,y-8)>4.5f) dot(c,x,y,.78f+.45f*x/20f);
                    }
                    c.drawCircle(16,8,4,p);
                }
                case EDIT_TAB -> {
                    for (int i=0; i<3; i++) {
                        float y=5+7*i, x=i==1?15:8;
                        c.drawLine(2,y,x-2.6f,y,p);
                        c.drawLine(x+2.6f,y,22,y,p);
                        c.drawCircle(x,y,2.45f,p);
                    }
                }
                case FILTERS_TAB -> {
                    c.drawCircle(12,8,6,p);
                    c.drawCircle(7.8f,15.3f,6,p);
                    c.drawCircle(16.2f,15.3f,6,p);
                }
                case CROP_TAB -> {
                    p.setStrokeWidth(2.1f);
                    line(c,6,2,6,16,8,18,22,18);
                    line(c,2,6,16,6,18,8,18,22);
                }
                case ADD -> {
                    line(c,12,4,5,4,3,6,3,19,5,21,18,21,20,19,20,12);
                    line(c,3,17,8.5f,11.5f,15,18);
                    line(c,12.5f,15.4f,16,12,20,16);
                    dot(c,8,8,1.3f);
                    c.drawLine(18,2,18,10,p);
                    c.drawLine(14,6,22,6,p);
                }
                case UNDO, REDO -> {
                    if(id==REDO) c.scale(-1,1,12,12);
                    line(c,9,4,3.5f,9,9,14);
                    path.rewind();
                    path.moveTo(4,9);
                    path.lineTo(14,9);
                    path.cubicTo(22,9,22,20,14,20);
                    path.lineTo(11,20);
                    c.drawPath(path,p);
                }
                case MAGIC -> {
                    line(c,3,19,14,8,16,10,5,21,3,19);
                    line(c,10.5f,11.5f,12.5f,13.5f);
                    for (int i=0;i<3;i++) {
                        float x=i==0?6:i==1?18:19, y=i==0?6:i==1?4:16, r=i==2?2:2.5f;
                        c.drawLine(x-r,y,x+r,y,p);
                        c.drawLine(x,y-r,x,y+r,p);
                    }
                }
                case ROTATE, RESET -> {
                    if(id==ROTATE) {
                        line(c,14,3,18,7,14,11);
                        line(c,18,7,8,7,5,10,5,18);
                        c.drawRect(10,13,20,22,p);
                    } else {
                        c.drawArc(4,4,20,20,-140,305,false,p);
                        line(c,5,2,5,8,11,8);
                    }
                }
                case MIRROR -> {
                    c.drawLine(12,2,12,22,p);
                    line(c,9,5,2,19,9,19,9,5);
                    line(c,15,5,22,19,15,19,15,5);
                }
                case 0 -> {
                    c.drawCircle(12,12,9.5f,p);
                    c.drawLine(5.5f,18.5f,18.5f,5.5f,p);
                    c.drawLine(6,9,11,9,p); c.drawLine(8.5f,6.5f,8.5f,11.5f,p);
                    c.drawLine(13,15.5f,18,15.5f,p);
                }
                case 1 -> {
                    c.drawCircle(12,12,9,p);
                    c.drawCircle(12,12,5,p);
                    dot(c,12,12,2);
                }
                case 2,3,4,6 -> {
                    if(id==3) c.rotate(180,12,12);
                    if(id==2||id==3) c.rotate(-45,12,12);
                    c.drawCircle(12,12,9,p);
                    if(id==6) dot(c,12,12,5.5f);
                    else {
                        p.setStyle(Paint.Style.FILL);
                        c.drawArc(3,3,21,21,90,180,true,p);
                        if (id!=4) {
                            p.setStrokeWidth(1.3f);
                            for(int i=1;i<=3;i++) {
                                float x=12+2.5f*i,y=(float)Math.sqrt(81-(x-12)*(x-12));
                                c.drawLine(x,12-y,x,12+y,p);
                            }
                        }
                    }
                }
                case 5 -> sun(c,12,12,5.5f);
                case 7 -> {
                    path.rewind(); path.moveTo(12,2);
                    path.cubicTo(9,7,5,11,5,15);
                    path.cubicTo(5,24,19,24,19,15);
                    path.cubicTo(19,11,15,7,12,2);
                    c.drawPath(path,p);
                    c.drawArc(8,11,16,19,100,75,false,p);
                }
                case 8 -> {
                    line(c,12,2,2,20,22,20,12,2);
                    line(c,7,20,12,11,17,20);
                }
                case 9 -> {
                    c.drawRoundRect(9,2,15,16,3,3,p);
                    c.drawCircle(12,17,5,p);
                    dot(c,12,17,2);
                    c.drawLine(12,8,12,17,p);
                }
                case 10 -> {
                    c.rotate(-40,12,12);
                    c.drawRoundRect(7,2,17,22,5,5,p);
                    c.drawCircle(12,7,2,p); dot(c,12,16,2.5f);
                }
                case 11 -> {
                    line(c,12,2,2,21,22,21,12,2);
                    line(c,12,3,12,21);
                }
                case 12 -> {
                    c.drawRect(4,4,20,20,p);
                    line(c,8,16,12,8,16,16);
                    c.drawLine(4,20,20,4,p);
                }
                case 13 -> {
                    for(int i=0;i<5;i++) for(int j=0;j<5;j++)
                        if(Math.hypot(i-2,j-2)<2.5f) dot(c,4+4*i,4+4*j,1.6f-i*.24f);
                }
                case 14 -> {
                    c.drawRoundRect(2,4,22,20,3,3,p);
                    c.drawOval(5,6.5f,19,17.5f,p);
                }
                case 15 -> {
                    dot(c,5,6,1.3f); dot(c,10,4,1.0f); dot(c,16,7,1.5f);
                    dot(c,7,11,1.0f); dot(c,12,13,1.4f); dot(c,18,12,1.0f);
                    dot(c,5,17,1.4f); dot(c,10,19,1.1f); dot(c,15,18,1.3f); dot(c,20,20,1.0f);
                }
                case 16 -> {
                    c.drawCircle(12,9,4.2f,p);
                    for (int i=0;i<4;i++) {
                        float y=14+i*2.4f, x=4+(i%2)*2.5f;
                        c.drawLine(x,y,24-x,y,p);
                    }
                }
                case HSL_ICON -> {
                    c.drawCircle(12,12,8.2f,p);
                    dot(c,12,3.8f,2.2f); dot(c,19.1f,16.1f,2.2f); dot(c,4.9f,16.1f,2.2f);
                }
                case CURVE_ICON -> {
                    path.rewind(); path.moveTo(3,19);
                    path.cubicTo(9,19,8,5,21,5);
                    c.drawPath(path,p);
                    dot(c,3,19,1.9f); dot(c,21,5,1.9f);
                }
            }
            c.restore();
        }
    }
}
