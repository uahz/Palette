package cn.palette.studio;

import android.annotation.SuppressLint;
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
    private float startX;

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
        p.setStrokeCap(Paint.Cap.ROUND);
        if (!ruler) {
            float span=100f-min;
            float x=10*d+(w-20*d)*(value-min)/span;
            float origin=10*d+(w-20*d)*(-min)/span;
            p.setColor(LINE); p.setStrokeWidth(3*d);
            c.drawLine(10*d,cy,w-10*d,cy,p);
            p.setColor(GOLD);
            c.drawLine(origin,cy,x,cy,p);
            p.setColor(WHITE);
            c.drawCircle(x,cy,9*d,p);
            if(min<0) { p.setColor(LINE); c.drawCircle(origin,cy,1.6f*d,p); }
            return;
        }
        for(int i=min;i<=100;i+=2) {
            float x=cx+(i-value)*d*3.55f;
            if(x<0||x>w) continue;
            boolean major=i%10==0, origin=i==0;
            float len=d*(origin?12:major?9:5);
            boolean lit=(i<0&&i>=value)||(i>0&&i<=value);
            p.setColor(lit?GOLD:origin?WHITE:major?0xffb5b5bf:0xff737379);
            p.setAlpha((int)(255*Math.min(1,Math.min(x,w-x)/(36*d))));
            p.setStrokeWidth((origin?2:1.2f)*d);
            c.drawLine(x,cy-len,x,cy+len,p);
            if(origin) c.drawCircle(x,cy+17*d,1.6f*d,p);
        }
        p.setStrokeWidth(2.4f*d);
        p.setColor(GOLD);
        c.drawLine(cx,cy-16*d,cx,cy+16*d,p);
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
            }
            case MotionEvent.ACTION_CANCEL -> { end.run();return true; }
            case MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {}
            default -> {return true;}
        }
        if(ruler) {
            float dx=startX-e.getX();
            set(initial+Math.round(dx/(3.55f*d)));
        } else set(Math.round(min+(e.getX()-10*d)*(100f-min)/Math.max(1,getWidth()-20*d)));
        if(e.getActionMasked()==MotionEvent.ACTION_UP) {end.run(); performClick();}
        return true;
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
