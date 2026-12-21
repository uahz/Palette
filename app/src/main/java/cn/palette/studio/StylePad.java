package cn.palette.studio;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.*;
import android.view.*;

import static cn.palette.studio.Ui.dp;

/** One finger changes tone vertically and color horizontally, in one undoable gesture. */
@SuppressLint("ViewConstructor") // Built in code only; never inflated from XML.
final class StylePad extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private final Runnable begin, update, end;
    private final EditState edit;
    private Shader spectrum;
    private final RectF area = new RectF();
    private final Path mask = new Path();

    StylePad(Context context, EditState state, Runnable begin, Runnable update, Runnable end) {
        super(context);
        this.edit = state;
        this.begin = begin;
        this.update = update;
        this.end = end;
        d = getResources().getDisplayMetrics().density;
        setContentDescription("摄影风格面板，左右调色彩，上下调色调，点右侧数值可精确输入");
        setFocusable(true);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        area.set(0,0,w,h);
        mask.rewind();
        mask.addRoundRect(area,16*d,16*d,Path.Direction.CW);
        int warm = edit.style == 0 ? 0xffffad88 : EditState.COLORS[edit.style];
        Shader horizontal = new LinearGradient(0,0,w,0,
                new int[]{0xff45474c,0xff535965,0xff757c9e,0xffc397ae,warm},
                new float[]{0,.33f,.58f,.83f,1}, Shader.TileMode.CLAMP);
        Shader vertical = new LinearGradient(0,0,0,h,
                new int[]{0x57ffefdc,0x00504857,0x55445b98,0xc6121126},
                new float[]{0,.41f,.68f,1},Shader.TileMode.CLAMP);
        spectrum = new ComposeShader(horizontal,vertical,PorterDuff.Mode.SRC_OVER);
    }

    private float pos(int value, int side) {
        return 13*d + (.5f + value / 200f) * (side - 26*d);
    }
    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        paint.setShader(spectrum);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        c.drawPath(mask,paint);
        paint.setShader(null);
        float x=pos(edit.color,getWidth()), y=pos(-edit.tone,getHeight());
        int nx=2*Math.max(1,Math.round((w-26*d)/(17*d)));
        int ny=2*Math.max(1,Math.round((h-26*d)/(17*d)));
        for(int j=0;j<=ny;j++) {
            float py = 13*d+j*(h-26*d)/ny;
            for(int i=0;i<=nx;i++) {
                float px = 13*d+i*(w-26*d)/nx;
                boolean axis = i*2==nx || j*2==ny;
                paint.setColor(axis?0xdfffffff:0x84ffffff);
                c.drawCircle(px,py,(axis?1.16f:.8f)*d,paint);
            }
        }
        paint.setColor(0x77ffffff);
        paint.setStrokeWidth(.7f*d);
        c.drawLine(x,0,x,h,paint);
        c.drawLine(0,y,w,y,paint);
        paint.setColor(0x88404048);
        c.drawCircle(x,y,11*d,paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.5f*d);
        paint.setColor(Color.WHITE);
        c.drawCircle(x,y,9.5f*d,paint);
        paint.setStyle(Paint.Style.FILL);
        c.drawCircle(x,y,2*d,paint);
    }

    private int point(float xy, int side) {
        int n=Math.round(200f*(xy-13*d)/Math.max(side-26*d,1)-100);
        return Math.abs(n)<3 ? 0 : Math.max(-100,Math.min(100,n));
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        switch(e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                getParent().requestDisallowInterceptTouchEvent(true);
                begin.run();
            }
            case MotionEvent.ACTION_CANCEL -> { end.run(); return true; }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_MOVE -> {}
            default -> { return true; }
        }
        int color=point(e.getX(),getWidth()), tone=-point(e.getY(),getHeight());
        if(edit.color!=color || edit.tone!=tone) {
            if((color==0&&edit.color!=0)||(tone==0&&edit.tone!=0))
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            edit.color=color; edit.tone=tone;
            invalidate(); update.run();
        }
        if(e.getActionMasked()==MotionEvent.ACTION_UP) {
            end.run(); performClick();
        }
        return true;
    }

    @Override public boolean performClick() { super.performClick(); return true; }
}
