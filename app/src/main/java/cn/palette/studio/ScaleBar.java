package cn.palette.studio;

import android.annotation.SuppressLint;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.os.Bundle;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.SeekBar;

import java.util.function.IntConsumer;
import static cn.palette.studio.Ui.*;

/** Sliding scale for +/- adjustments, fixed track for percentage controls. */
@SuppressLint("ViewConstructor") // Built in code only; never inflated from XML.
final class ScaleBar extends View {
    private int value;
    private final String name;
    private final int min;
    private final boolean ruler;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private final Runnable begin,end;
    private final IntConsumer change;
    private int initial;
    private float startX, knob;
    private ValueAnimator knobAnim;
    private final RadialGradient knobShader = new RadialGradient(0, 0, 1f,
            new int[]{0xffffffff, 0xffe9e9ef, 0xffb6b7c0}, null, Shader.TileMode.CLAMP);
    private final Matrix knobMatrix = new Matrix();

    ScaleBar(Context c,String name,boolean ruler,int min,int value,
             Runnable begin,IntConsumer change,Runnable end) {
        super(c);
        this.min=min; this.value=value; this.name=name; this.ruler=ruler;
        this.begin=begin; this.change=change; this.end=end;
        d=c.getResources().getDisplayMetrics().density;
        setFocusable(true);
        setContentDescription(name);
    }

    @Override protected void onDraw(Canvas c) {
        float w=getWidth(), h=getHeight(), cx=w/2, cy=h/2;
        p.setShader(null);
        p.setAlpha(255);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.ROUND);
        if (!ruler) {
            float span=100f-min;
            float x=10*d+(w-20*d)*(value-min)/span;
            float origin=10*d+(w-20*d)*(-min)/span;
            p.setColor(0x30FFFFFF);
            c.drawRoundRect(10*d,cy-3.6f*d,w-10*d,cy+3.6f*d,3.6f*d,3.6f*d,p);
            p.setColor(0x40FFFFFF);
            c.drawRoundRect(10*d,cy-3.6f*d,w-10*d,cy-2.1f*d,1.5f*d,1.5f*d,p);
            float left=Math.min(x,origin), right=Math.max(x,origin);
            if(right-left>.25f) {
                p.setColor(0xF2FFD04A);
                c.drawRoundRect(left,cy-3.8f*d,right,cy+3.8f*d,3.8f*d,3.8f*d,p);
                p.setColor(0x55FFFFFF);
                c.drawRoundRect(left,cy-3.2f*d,right,cy-1.8f*d,1.4f*d,1.4f*d,p);
            }
            if(min<0) {
                p.setColor(0x8AFFFFFF);
                c.drawCircle(origin,cy,1.7f*d,p);
                p.setColor(0x55000000);
                c.drawCircle(origin,cy,.75f*d,p);
            }
            float r=8.4f*d*(1f+.28f*knob);
            p.setColor(0x3AFFFFFF);
            c.drawCircle(x,cy,r*1.62f,p);
            knobMatrix.setScale(r*1.8f,r*1.8f);
            knobMatrix.postTranslate(x-r*.30f,cy-r*.36f);
            knobShader.setLocalMatrix(knobMatrix);
            p.setShader(knobShader);
            c.drawCircle(x,cy,r,p);
            p.setShader(null);
            p.setColor(0x66FFFFFF);
            c.drawCircle(x-r*.27f,cy-r*.31f,r*.29f,p);
            return;
        }
        for(int i=min;i<=100;i+=2) {
            float x=cx+(i-value)*d*3.55f;
            if(x<0||x>w) continue;
            boolean major=i%10==0, origin=i==0;
            float len=d*(origin?12:major?9:5);
            boolean lit=(i<0&&i>=value)||(i>0&&i<=value);
            p.setShader(null);
            p.setAlpha((int)(255*Math.min(1,Math.min(x,w-x)/(36*d))));
            p.setColor(lit?GOLD:origin?WHITE:major?0xffb5b5bf:0xff737379);
            p.setStrokeWidth((origin?2:1.2f)*d);
            c.drawLine(x,cy-len,x,cy+len,p);
            if(origin) c.drawCircle(x,cy+17*d,1.6f*d,p);
        }
        p.setAlpha(255);
        p.setColor(0x30FFD04A);
        p.setStrokeWidth(6.5f*d);
        c.drawLine(cx,cy-16*d,cx,cy+16*d,p);
        p.setColor(GOLD);
        p.setStrokeWidth(2.2f*d);
        c.drawLine(cx,cy-16*d,cx,cy+16*d,p);
        p.setColor(WHITE);
        c.drawCircle(cx,cy-16*d,1.5f*d,p);
        c.drawCircle(cx,cy+16*d,1.5f*d,p);
    }
    private void set(int n) {
        n=Math.min(100,Math.max(min,n));
        if(value==n)return;
        value=n;
        if(n==0||n==100||n==min) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        change.accept(value);
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if(!isEnabled())return false;
        switch(e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                begin.run();
                getParent().requestDisallowInterceptTouchEvent(true);
                startX=e.getX(); initial=value;
                springKnob(.55f);
            }
            case MotionEvent.ACTION_CANCEL -> { end.run();springKnob(0f);return true; }
            case MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {}
            default -> {return true;}
        }
        if(ruler) {
            float dx=startX-e.getX();
            set(initial+Math.round(dx/(3.55f*d)));
        } else set(Math.round(min+(e.getX()-10*d)*(100f-min)/Math.max(1,getWidth()-20*d)));
        if(e.getActionMasked()==MotionEvent.ACTION_UP) {end.run();springKnob(0f); performClick();}
        return true;
    }

    private void springKnob(float target) {
        if(knobAnim!=null)knobAnim.cancel();
        knobAnim=Springs.animate(knob,target,.62f,420f,v->{knob=v;invalidate();});
    }

    @Override protected void onDetachedFromWindow() {
        if (knobAnim != null) knobAnim.cancel();
        super.onDetachedFromWindow();
    }
    @Override public boolean performClick() { super.performClick(); return true; }
    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo n) {
        super.onInitializeAccessibilityNodeInfo(n);
        n.setClassName(SeekBar.class.getName());
        n.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,min,100,value));
        n.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS);
        n.addAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
        n.addAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
        n.setScrollable(true);
    }
    @Override public boolean performAccessibilityAction(int action,Bundle args) {
        int v;
        if(action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)v=value+1;
        else if(action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)v=value-1;
        else if(action==AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId() && args!=null)
            v=Math.round(args.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE));
        else return super.performAccessibilityAction(action,args);
        begin.run();set(v);end.run();return true;
    }
    @Override public boolean onKeyDown(int key,KeyEvent e){
        if(key!=KeyEvent.KEYCODE_DPAD_LEFT&&key!=KeyEvent.KEYCODE_DPAD_RIGHT)
            return super.onKeyDown(key,e);
        begin.run(); set(value+(key==KeyEvent.KEYCODE_DPAD_LEFT?-1:1));end.run();return true;
    }
}
