package cn.palette.studio;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;

import java.util.Arrays;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

import static cn.palette.studio.Ui.*;

/** Panel height stays fixed across modes to keep the photo in place. */
@SuppressLint("ViewConstructor") // Built in code only; never inflated from XML.
final class ControlPanel extends LinearLayout {
    private final EditorActivity a;
    private EditState s;
    private HorizontalScrollView scroll;
    private LinearLayout strip;
    private boolean compact, switching;
    private Bitmap[] thumbs;
    private ImageView[] thumbViews;
    private int scrollX;

    ControlPanel(EditorActivity a) {
        super(a);
        this.a=a;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
    }

    void bind(boolean compact,boolean switching) {
        this.compact=compact;
        this.switching=switching;
        s=a.state;
        scrollX=scroll==null||switching?0:scroll.getScrollX();
        removeAllViews();
        thumbViews=null;
        switch(a.mode) {
            case 0 -> styles();
            case 1 -> adjustments();
            case 2 -> filters();
            case 3 -> crop();
        }
    }

    private void startStrip(int height) {
        scroll=new HorizontalScrollView(a);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        scroll.setHorizontalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(dp(a,12));
        scroll.setClipToPadding(false);
        scroll.setPadding(dp(a,13),0,dp(a,13),0);
        strip=box(a,false);
        scroll.addView(strip,new FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT,MATCH));
        addView(scroll,size(a,MATCH,height,0));
    }

    private void reveal(View item) {
        HorizontalScrollView parent=scroll;
        int previous=scrollX;
        boolean reenter=switching;
        parent.post(()->{
            if(parent!=scroll)return;
            int target=item.getLeft()-(parent.getWidth()-item.getWidth())/2+dp(a,13);
            if(reenter)parent.scrollTo(target,0);
            else {
                parent.scrollTo(previous,0);
                if(item.getLeft()<previous || item.getRight()+dp(a,26)>previous+parent.getWidth())
                    parent.smoothScrollTo(target,0);
            }
        });
    }

    private void styles() {
        startStrip(compact?38:44);
        for(int i=0;i<EditState.STYLES.length;i++) {
            int id=i;
            boolean active=s.style==i;
            String name=EditState.STYLES[i];
            TextView t=button(a,name,active?GOLD:WHITE,()->{
                if (id!=s.style) a.mutate(()->s.style=id);
            });
            t.setTextSize(13);
            press(t,active?0xff312b1e:0,18);
            GradientDrawable dot=round(a,EditState.COLORS[i],6);
            dot.setBounds(0,0,dp(a,10),dp(a,10));
            t.setCompoundDrawables(dot,null,null,null);
            t.setCompoundDrawablePadding(dp(a,6));
            t.setPadding(dp(a,10),0,dp(a,10),0);
            t.setSelected(active);
            strip.addView(t,size(a,LayoutParams.WRAP_CONTENT,32,0));
            if(active)reveal(t);
        }
        LinearLayout padRow=box(a,false);
        padRow.setPadding(dp(a,17),dp(a,3),dp(a,8),dp(a,3));
        LinearLayout numbers=box(a,true);
        TextView tone=axis(numbers,"色调",()->s.tone,v->s.tone=v);
        TextView color=axis(numbers,"色彩",()->s.color,v->s.color=v);
        StylePad pad=new StylePad(a,s,a::begin,()->{
            tone.setText(signed(s.tone));color.setText(signed(s.color));a.changing();
        },a::commit);
        padRow.addView(pad,size(a,0,MATCH,1));
        padRow.addView(numbers,size(a,70,MATCH,0));
        addView(padRow,size(a,MATCH,0,1));
        strength("强度",()->s.strength,v->s.strength=v,true);
    }

    private TextView axis(LinearLayout parent,String title,IntSupplier get,IntConsumer set) {
        LinearLayout col=box(a,true);
        TextView t=label(a,signed(get.getAsInt()),18,WHITE);
        col.addView(label(a,title,11,MUTED),size(a,MATCH,17,0));
        col.addView(t,size(a,MATCH,23,0));
        press(col,0,14);
        col.setOnClickListener(v->exact(title,-100,get.getAsInt(),set));
        col.setOnLongClickListener(v->{a.mutate(()->set.accept(0));return true;});
        parent.addView(col,size(a,MATCH,0,1));
        return t;
    }

    private void strength(String name,IntSupplier get,IntConsumer set,boolean enabled) {
        LinearLayout row=box(a,false);
        row.setPadding(dp(a,10),0,dp(a,10),0);
        TextView num=button(a,String.valueOf(get.getAsInt()),WHITE,
                ()->exact(name,0,get.getAsInt(),set));
        num.setTextSize(14);
        ScaleBar slider=new ScaleBar(a,name,false,0,get.getAsInt(),a::begin,v->{
            set.accept(v);num.setText(String.valueOf(v));a.changing();
        },a::commit);
        row.addView(label(a,name,13,MUTED),size(a,48,MATCH,0));
        row.addView(slider,size(a,0,MATCH,1));
        row.addView(num,size(a,48,MATCH,0));
        slider.setEnabled(enabled);num.setEnabled(enabled);
        row.setAlpha(enabled?1:.35f);
        addView(row,size(a,MATCH,compact?38:44,0));
    }

    private void adjustments() {
        int index=a.tool;
        String name=EditState.TOOLS[index];
        int min=index<11?-100:0;
        TextView amount=button(a,a.getString(R.string.tool_amount,name,signed(s.values[index])),GOLD,
                ()->exact(name,min,s.values[index],v->s.values[index]=v));
        amount.setTextSize(16);
        amount.setOnLongClickListener(v->{a.mutate(()->s.values[index]=0);return true;});
        addView(amount,size(a,180,compact?38:44,0));

        startStrip(compact?77:93);
        boolean auto=Arrays.equals(s.values,a.automatic);
        for(int i=-1;i<EditState.TOOLS.length;i++) {
            int id=i;
            boolean sel=id==index, changed=i<0?auto:s.values[i]!=0;
            int tint=sel?Color.BLACK:changed?GOLD:WHITE;
            LinearLayout cell=box(a,true);
            ImageView icon=new ImageView(a);
            icon.setImageDrawable(new Mark(a,i<0?MAGIC:i,tint,24));
            icon.setScaleType(ImageView.ScaleType.CENTER);
            GradientDrawable circle=round(a,sel?GOLD:PANEL,24);
            if(changed&&!sel)circle.setStroke(dp(a,1.2f),GOLD);
            icon.setBackground(circle);
            cell.addView(icon,size(a,42,42,0));
            TextView title=label(a,id<0?"自动":EditState.TOOLS[i],11,sel||changed?GOLD:MUTED);
            title.setPadding(0,dp(a,4),0,0);
            cell.addView(title,size(a,MATCH,23,0));
            cell.setSelected(sel);
            cell.setFocusable(true);
            cell.setOnClickListener(v->{
                if(id<0)a.mutate(()->s.values=Arrays.equals(s.values,a.automatic)
                        ? new int[15] : a.automatic.clone());
                else if(id!=a.tool) {a.tool=id;a.refresh(false);}
                else a.mutate(()->s.values[id]=0);
            });
            if(id>=0)cell.setOnLongClickListener(v->{
                exact(EditState.TOOLS[id],id<11?-100:0,s.values[id],n->s.values[id]=n);return true;
            });
            strip.addView(cell,size(a,i==8?69:60,MATCH,0));
            if(sel)reveal(cell);
        }
        ScaleBar ruler=new ScaleBar(a,name,true,min,s.values[index],a::begin,v->{
            s.values[index]=v;
            amount.setText(a.getString(R.string.tool_amount,name,signed(v)));
            a.changing();
        },()->{
            a.commit();
            // Removing a slider inside its own ACTION_UP can trigger re-entrant ACTION_CANCEL.
            // Rebind only after dispatch and only if the same panel is still open.
            LinearLayout current=strip;
            post(()->{if(current==strip && a.mode==1 && !a.isDestroyed())a.refresh(false);});
        });
        addView(ruler,size(a,MATCH,0,1));
    }

    void clearThumbnails(){thumbs=null;}
    void thumbnails(Bitmap[] images) {
        thumbs=images;
        if(thumbViews!=null)
            for(int i=0;i<images.length;i++)thumbViews[i].setImageBitmap(images[i]);
    }
    private void filters() {
        TextView current=label(a,EditState.FILTERS[s.filter],15,WHITE);
        addView(current,size(a,MATCH,0,1));
        startStrip(compact?93:111);
        thumbViews=new ImageView[EditState.FILTERS.length];
        for(int i=0;i<thumbViews.length;i++) {
            int id=i;
            LinearLayout item=box(a,true);
            ImageView thumb=new ImageView(a);
            thumbViews[i]=thumb;
            thumb.setImageBitmap(thumbs==null?a.original:thumbs[i]);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackground(round(a,PANEL,8));
            thumb.setClipToOutline(true);
            int side=compact?58:68;
            FrameLayout frame=new FrameLayout(a);
            frame.addView(thumb,new FrameLayout.LayoutParams(dp(a,side),dp(a,side),Gravity.CENTER));
            boolean active=s.filter==id;
            if(active) {
                GradientDrawable ring=round(a,0,12);
                ring.setStroke(dp(a,2),GOLD);
                frame.setBackground(ring);
            }
            item.addView(frame,size(a,side+8,side+8,0));
            item.addView(label(a,EditState.FILTERS[id],12,active?GOLD:MUTED),size(a,MATCH,24,0));
            item.setSelected(active);
            item.setFocusable(true);
            item.setOnClickListener(v->{
                if(s.filter!=id)a.mutate(()->{s.filter=id;s.filterStrength=100;});
            });
            strip.addView(item,size(a,side+16,MATCH,0));
            if(active)reveal(item);
        }
        strength("强度",()->s.filterStrength,v->s.filterStrength=v,s.filter!=0);
    }

    private void crop() {
        LinearLayout row=box(a,false);
        int[] icons={ROTATE,MIRROR,RESET};
        String[] titles={"旋转","镜像","重置裁剪"};
        Runnable[] actions={s::rotate,s::flip,s::resetCrop};
        for(int i=0;i<3;i++){
            int index=i;
            TextView action=button(a,titles[i],WHITE,()->a.mutate(actions[index]));
            action.setCompoundDrawables(null,new Mark(a,icons[i],WHITE,24),null,null);
            action.setTextSize(13);
            action.setPadding(0,dp(a,7),0,0);
            action.setCompoundDrawablePadding(dp(a,6));
            row.addView(action,size(a,0,61,1));
        }
        addView(row,size(a,MATCH,0,1));
        addView(label(a,"裁剪比例",13,MUTED),size(a,MATCH,30,0));
        startStrip(compact?55:68);
        for(int i=0;i<EditState.ASPECTS.length;i++){
            int index=i;
            boolean selected=s.aspect==index;
            TextView ratio=button(a,EditState.ASPECTS[i],selected?Color.BLACK:WHITE,()->{
                if(a.original!=null)a.mutate(()->s.selectAspect(index,
                        (float)a.original.getWidth()/a.original.getHeight()));
            });
            press(ratio,selected?GOLD:PANEL,18);
            ratio.setSelected(selected);
            LayoutParams lp=size(a,55,36,0);
            lp.setMargins(dp(a,4),0,dp(a,4),0);
            strip.addView(ratio,lp);
            if(selected)reveal(ratio);
        }
    }

    private void exact(String name,int min,int value,IntConsumer setter) {
        EditText field=new EditText(a);
        field.setInputType(InputType.TYPE_CLASS_NUMBER|(min<0?InputType.TYPE_NUMBER_FLAG_SIGNED:0));
        field.setText(String.valueOf(value));
        field.selectAll();
        field.setSingleLine();
        field.setGravity(Gravity.CENTER);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        FrameLayout container=new FrameLayout(a);
        container.setPadding(dp(a,24),dp(a,12),dp(a,24),dp(a,6));
        container.addView(field);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(name+"  ("+min+" ~ 100)")
                .setView(container)
                .setPositiveButton("完成",null)
                .setNeutralButton("归零",(d,w)->a.mutate(()->setter.accept(0)))
                .setNegativeButton("取消",null).create();
        dialog.setOnShowListener(d->{
            Button apply=dialog.getButton(DialogInterface.BUTTON_POSITIVE);
            apply.setOnClickListener(v->{
                try {
                    int n=Integer.parseInt(field.getText().toString());
                    if(n>=min&&n<=100) {
                        a.mutate(()->setter.accept(n));
                        dialog.dismiss();return;
                    }
                } catch(NumberFormatException ignored) {}
                field.setError("请输入 "+min+" 到 100 之间的整数");
            });
            field.setOnEditorActionListener((view,action,event)->{
                if(action!=EditorInfo.IME_ACTION_DONE)return false;
                apply.performClick();return true;
            });
        });
        field.requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
    }
}
