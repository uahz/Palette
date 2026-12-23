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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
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
    private int scrollX, hslBand, curveChannel, lastTool;
    private static final int HSL_TOOL=EditState.TOOLS.length, CURVE_TOOL=HSL_TOOL+1;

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
        scroll.setFadingEdgeLength(dp(a,14));
        scroll.setClipToPadding(false);
        scroll.setPadding(dp(a,14),0,dp(a,14),0);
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
            int target=item.getLeft()-(parent.getWidth()-item.getWidth())/2+dp(a,14);
            if(reenter)parent.scrollTo(target,0);
            else {
                parent.scrollTo(previous,0);
                if(item.getLeft()<previous || item.getRight()+dp(a,26)>previous+parent.getWidth())
                    parent.smoothScrollTo(target,0);
            }
        });
    }

    private void styles() {
        startStrip(compact?40:46);
        for(int i=0;i<EditState.STYLES.length;i++) {
            int id=i;
            boolean active=s.style==i;
            String name=EditState.STYLES[i];
            TextView t=button(a,name,active?Color.BLACK:WHITE,()->{
                if (id!=s.style) a.mutate(()->s.style=id);
            });
            t.setTextSize(13);
            press(t,active?GOLD:Color.TRANSPARENT,Glass.R_PILL);
            GradientDrawable dot=round(a,EditState.COLORS[i],6);
            dot.setBounds(0,0,dp(a,10),dp(a,10));
            t.setCompoundDrawables(dot,null,null,null);
            t.setCompoundDrawablePadding(dp(a,6));
            t.setPadding(dp(a,10),0,dp(a,10),0);
            t.setSelected(active);
            strip.addView(t,spaced(a,LayoutParams.WRAP_CONTENT,32,0,3,0,3,0));
            if(active)reveal(t);
        }
        TextView presets=button(a,"预设…",MUTED,this::openPresets);
        presets.setTextSize(13);
        press(presets,0xff2a2a2e,18);
        presets.setPadding(dp(a,10),0,dp(a,10),0);
        strip.addView(presets,spaced(a,LayoutParams.WRAP_CONTENT,32,0,3,0,3,0));
        LinearLayout padRow=box(a,false);
        padRow.setPadding(dp(a,17),dp(a,4),dp(a,8),dp(a,4));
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
        parent.addView(col,spaced(a,MATCH,0,1,0,2,0,2));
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

    private boolean hslChanged() {
        for(int v:s.hsl) if(v!=0) return true;
        return false;
    }

    private void adjustments() {
        if(a.tool>=CURVE_TOOL) { curves(); return; }
        if(a.tool>=HSL_TOOL) { hsl(); return; }
        int index=a.tool;
        lastTool=index;
        String name=EditState.TOOLS[index];
        int min=index<11?-100:0;
        TextView amount=button(a,a.getString(R.string.tool_amount,name,signed(s.values[index])),GOLD,
                ()->exact(name,min,s.values[index],v->s.values[index]=v));
        amount.setTextSize(16);
        amount.setOnLongClickListener(v->{a.mutate(()->s.values[index]=0);return true;});
        addView(amount,spaced(a,180,compact?36:42,0,0,2,0,3));

        startStrip(compact?78:94);
        boolean auto=Arrays.equals(s.values,a.automatic);
        int cellHeight=compact?66:78, cellMargin=compact?5:7;
        for(int i=-1;i<=CURVE_TOOL;i++) {
            int id=i;
            boolean sel=id==index, changed=i<0?auto:i<HSL_TOOL?s.values[i]!=0:i==HSL_TOOL?hslChanged():!Curves.isIdentity(s.curve);
            int tint=sel?Color.BLACK:changed?GOLD:WHITE;
            LinearLayout cell=box(a,true);
            press(cell,sel?GOLD:Color.TRANSPARENT,18);
            if(changed&&!sel)Glass.accent(cell,GOLD,.14f);
            ImageView icon=new ImageView(a);
            icon.setImageDrawable(new Mark(a,i<0?MAGIC:i<HSL_TOOL?i:i==HSL_TOOL?HSL_ICON:CURVE_ICON,tint,24));
            icon.setScaleType(ImageView.ScaleType.CENTER);
            int iconSide=compact?38:42;
            cell.addView(icon,size(a,iconSide,iconSide,0));
            TextView title=label(a,id<0?"自动":i<HSL_TOOL?EditState.TOOLS[i]:i==HSL_TOOL?"分色":"曲线",
                    compact?10.5f:11f,sel?Color.BLACK:changed?GOLD:0xffd4d4d8);
            title.setPadding(0,dp(a,compact?2:4),0,0);
            cell.addView(title,size(a,MATCH,compact?19:23,0));
            cell.setSelected(sel);
            cell.setOnClickListener(v->{
                if(id<0)a.mutate(()->s.values=Arrays.equals(s.values,a.automatic)
                        ? new int[EditState.TOOLS.length] : a.automatic.clone());
                else if(id==HSL_TOOL) {
                    if(a.tool!=HSL_TOOL) {a.tool=HSL_TOOL;a.refresh(false);}
                    else a.mutate(()->Arrays.fill(s.hsl,0));
                }
                else if(id==CURVE_TOOL) {
                    if(a.tool!=CURVE_TOOL) {a.tool=CURVE_TOOL;a.refresh(false);}
                    else a.mutate(()->s.curve=Curves.identity());
                }
                else if(id!=a.tool) {a.tool=id;a.refresh(false);}
                else a.mutate(()->s.values[id]=0);
            });
            if(id>=0&&id<HSL_TOOL)cell.setOnLongClickListener(v->{
                exact(EditState.TOOLS[id],id<11?-100:0,s.values[id],n->s.values[id]=n);return true;
            });
            strip.addView(cell,spaced(a,i==8?72:62,cellHeight,0,3,cellMargin,3,cellMargin));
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

    /** Returns from 分色/曲线 to the normal adjustment list, preserving the previous tool. */
    boolean leaveSubTool() {
        if(a.mode!=1 || a.tool<HSL_TOOL) return false;
        a.tool=lastTool;
        a.refresh(false);
        return true;
    }

    private TextView subBack() {
        TextView back=button(a,"‹ 工具",WHITE,this::leaveSubTool);
        back.setTextSize(12);
        press(back,Color.TRANSPARENT,Glass.R_CHIP);
        back.setPadding(dp(a,10),0,dp(a,10),0);
        return back;
    }
    private void hsl() {
        startStrip(compact?40:46);
        strip.addView(subBack(),spaced(a,LayoutParams.WRAP_CONTENT,30,0,2,0,2,0));
        int[] colors={0xffff5a4d,0xffff9a3c,0xffffd84a,0xff5fcf6a,0xff3fd0c9,0xff4a9bff,0xff9a6bff,0xffff5cc0};
        for(int i=0;i<EditState.HSL_BANDS.length;i++) {
            int id=i;
            boolean active=hslBand==i;
            TextView t=button(a,EditState.HSL_BANDS[i],active?Color.BLACK:WHITE,()->{
                if(hslBand!=id){hslBand=id;a.refresh(false);}
            });
            t.setTextSize(12);
            press(t,active?GOLD:Color.TRANSPARENT,16);
            GradientDrawable dot=round(a,colors[i],5);
            dot.setBounds(0,0,dp(a,10),dp(a,10));
            t.setCompoundDrawables(dot,null,null,null);
            t.setCompoundDrawablePadding(dp(a,5));
            t.setPadding(dp(a,9),0,dp(a,9),0);
            t.setSelected(active);
            strip.addView(t,spaced(a,LayoutParams.WRAP_CONTENT,30,0,3,0,3,0));
            if(active)reveal(t);
        }
        TextView clear=button(a,"清零",MUTED,()->a.mutate(()->{
            int b=hslBand*3;s.hsl[b]=0;s.hsl[b+1]=0;s.hsl[b+2]=0;
        }));
        clear.setTextSize(12);
        press(clear,0xff2a2a2e,16);
        clear.setPadding(dp(a,9),0,dp(a,9),0);
        strip.addView(clear,spaced(a,LayoutParams.WRAP_CONTENT,30,0,3,0,3,0));
        int base=hslBand*3;
        String[] names={"色相","饱和度","明度"};
        for(int k=0;k<3;k++) {
            int idx=base+k;
            hslRow(names[k],()->s.hsl[idx],v->s.hsl[idx]=v);
        }
    }

    private void hslRow(String name,IntSupplier get,IntConsumer set) {
        LinearLayout row=box(a,false);
        row.setPadding(dp(a,10),0,dp(a,10),0);
        TextView num=button(a,String.valueOf(get.getAsInt()),WHITE,()->exact(name,-100,get.getAsInt(),set));
        num.setTextSize(14);
        ScaleBar slider=new ScaleBar(a,name,false,-100,get.getAsInt(),a::begin,v->{
            set.accept(v);num.setText(String.valueOf(v));a.changing();
        },a::commit);
        row.addView(label(a,name,13,MUTED),size(a,48,MATCH,0));
        row.addView(slider,size(a,0,MATCH,1));
        row.addView(num,size(a,48,MATCH,0));
        addView(row,spaced(a,MATCH,compact?38:44,0,6,1,6,1));
    }

    private void curves() {
        startStrip(compact?40:46);
        strip.addView(subBack(),spaced(a,LayoutParams.WRAP_CONTENT,30,0,2,0,2,0));
        for(int i=0;i<EditState.CURVE_CHANNELS.length;i++) {
            int id=i;
            boolean active=curveChannel==i;
            TextView t=button(a,EditState.CURVE_CHANNELS[i],active?Color.BLACK:WHITE,()->{
                if(curveChannel!=id){curveChannel=id;a.refresh(false);}
            });
            t.setTextSize(12);
            press(t,active?GOLD:Color.TRANSPARENT,16);
            t.setPadding(dp(a,12),0,dp(a,12),0);
            t.setSelected(active);
            strip.addView(t,spaced(a,LayoutParams.WRAP_CONTENT,30,0,3,0,3,0));
            if(active)reveal(t);
        }
        TextView clear=button(a,"重置",MUTED,()->a.mutate(()->{
            int base=curveChannel*Curves.POINTS;
            System.arraycopy(Curves.IDENTITY,0,s.curve,base,Curves.POINTS);
        }));
        clear.setTextSize(12);
        press(clear,0xff2a2a2e,16);
        clear.setPadding(dp(a,10),0,dp(a,10),0);
        strip.addView(clear,spaced(a,LayoutParams.WRAP_CONTENT,30,0,3,0,3,0));
        CurveView view=new CurveView(a,s,curveChannel);
        view.setEditListener(a::begin,a::changing,a::commit);
        addView(view,size(a,MATCH,0,1));
    }
    private void openPresets() {
        List<Presets.Preset> list=a.presets.list();
        List<String> labels=new ArrayList<>();
        for(Presets.Preset p:list) labels.add(p.name);
        labels.add("保存当前参数为预设…");
        labels.add("复制当前参数");
        if(a.clipboard!=null) labels.add("粘贴参数");
        if(!list.isEmpty()) labels.add("删除预设…");
        String[] items=labels.toArray(new String[0]);
        AlertDialog dialog = new AlertDialog.Builder(a).setTitle("预设与参数").setItems(items,(d,which)->{
            if(which<list.size()) {
                a.applyParams(list.get(which).state);
                a.message("已套用预设「"+items[which]+"」");
                return;
            }
            String item=items[which];
            if(item.startsWith("保存")) savePresetDialog();
            else if(item.equals("复制当前参数")) {
                a.clipboard=a.state.params();
                a.message("已复制当前参数");
            } else if(item.equals("粘贴参数")) {
                a.applyParams(a.clipboard);
                a.message("已粘贴参数");
            } else deletePresetDialog(list);
        }).setNegativeButton("取消",null).create();
        dialog.show();
        Ui.glassify(dialog);
    }

    private void savePresetDialog() {
        if(a.presets.list().size()>=Presets.LIMIT) { a.message("最多保存 "+Presets.LIMIT+" 个预设"); return; }
        EditText field=new EditText(a);
        field.setSingleLine(true);
        field.setHint("预设名称");
        field.setTextSize(15);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        FrameLayout container=new FrameLayout(a);
        container.setPadding(dp(a,24),dp(a,12),dp(a,24),dp(a,6));
        container.addView(field);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("保存当前参数为预设").setView(container)
                .setPositiveButton("保存",null).setNegativeButton("取消",null).create();
        dialog.setOnShowListener(d->{
            Button apply=dialog.getButton(DialogInterface.BUTTON_POSITIVE);
            apply.setOnClickListener(v->{
                String name=field.getText().toString().trim();
                if(name.isEmpty()) { field.setError("请输入预设名称"); return; }
                if(name.length()>20) name=name.substring(0,20);
                if(a.presets.save(name,a.state)) {
                    dialog.dismiss(); a.message("已保存预设「"+name+"」");
                } else field.setError("无法保存预设");
            });
            field.setOnEditorActionListener((view,action,event)->{
                if(action!=EditorInfo.IME_ACTION_DONE)return false;
                apply.performClick();return true;
            });
        });
        dialog.show();
        Ui.glassify(dialog);
        field.requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }

    private void deletePresetDialog(List<Presets.Preset> list) {
        String[] names=new String[list.size()];
        for(int i=0;i<names.length;i++) names[i]=list.get(i).name;
        AlertDialog dialog = new AlertDialog.Builder(a).setTitle("删除预设").setItems(names,(d,which)->{
            if(a.presets.remove(which)) a.message("已删除预设「"+names[which]+"」");
        }).setNegativeButton("取消",null).create();
        dialog.show();
        Ui.glassify(dialog);
    }
    void clearThumbnails(){thumbs=null;}
    void thumbnails(Bitmap[] images) {
        thumbs=images;
        if(thumbViews!=null)
            for(int i=0;i<images.length;i++)thumbViews[i].setImageBitmap(images[i]);
    }
    private void filters() {
        TextView current=label(a,EditState.FILTERS[s.filter],15,WHITE);
        addView(current,spaced(a,MATCH,compact?26:30,0,0,4,0,2));
        startStrip(compact?92:106);
        thumbViews=new ImageView[EditState.FILTERS.length];
        for(int i=0;i<thumbViews.length;i++) {
            int id=i;
            LinearLayout item=box(a,true);
            boolean active=s.filter==id;
            press(item,Color.TRANSPARENT,Glass.R_CHIP);
            if(active)Glass.accent(item,GOLD,.14f);
            ImageView thumb=new ImageView(a);
            thumbViews[i]=thumb;
            thumb.setImageBitmap(thumbs==null?a.original:thumbs[i]);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackground(round(a,PANEL,8));
            thumb.setClipToOutline(true);
            int side=compact?58:68;
            FrameLayout frame=new FrameLayout(a);
            frame.addView(thumb,new FrameLayout.LayoutParams(dp(a,side),dp(a,side),Gravity.CENTER));
            if(active) {
                GradientDrawable ring=round(a,0,12);
                ring.setStroke(dp(a,2.2f),GOLD);
                frame.setBackground(ring);
            }
            item.addView(frame,size(a,side+8,side+8,0));
            item.addView(label(a,EditState.FILTERS[id],compact?11.5f:12f,
                    active?GOLD:0xffd4d4d8),size(a,MATCH,compact?22:24,0));
            item.setSelected(active);
            item.setOnClickListener(v->{
                if(s.filter!=id)a.mutate(()->{s.filter=id;s.filterStrength=100;});
            });
            int margin=compact?2:3;
            strip.addView(item,spaced(a,side+18,side+8+(compact?22:24),0,3,margin,3,margin));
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
            row.addView(action,spaced(a,0,61,1,4,0,4,0));
        }
        addView(row,spaced(a,MATCH,0,1,0,2,0,2));
        addView(label(a,"裁剪比例",13,MUTED),spaced(a,MATCH,28,0,0,2,0,0));
        startStrip(compact?55:68);
        for(int i=0;i<EditState.ASPECTS.length;i++){
            int index=i;
            boolean selected=s.aspect==index;
            TextView ratio=button(a,EditState.ASPECTS[i],selected?Color.BLACK:WHITE,()->{
                if(a.original==null)return;
                if(index==EditState.ASPECTS.length-1)customRatioDialog();
                else a.mutate(()->s.selectAspect(index,
                        (float)a.original.getWidth()/a.original.getHeight()));
            });
            press(ratio,selected?GOLD:Color.TRANSPARENT,18);
            ratio.setSelected(selected);
            strip.addView(ratio,spaced(a,55,36,0,4,0,4,0));
            if(selected)reveal(ratio);
        }
    }

    private void customRatioDialog() {
        LinearLayout row=box(a,false);
        row.setPadding(dp(a,24),dp(a,12),dp(a,24),dp(a,6));
        EditText w=new EditText(a), h=new EditText(a);
        w.setInputType(InputType.TYPE_CLASS_NUMBER);
        h.setInputType(InputType.TYPE_CLASS_NUMBER);
        w.setText("4"); h.setText("5");
        w.setSelectAllOnFocus(true); h.setSelectAllOnFocus(true);
        w.setGravity(Gravity.CENTER); h.setGravity(Gravity.CENTER);
        row.addView(w,size(a,0,MATCH,1));
        row.addView(label(a,":",18,WHITE),size(a,24,MATCH,0));
        row.addView(h,size(a,0,MATCH,1));
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("自定义宽高比").setView(row)
                .setPositiveButton("确定",null).setNegativeButton("取消",null).create();
        dialog.setOnShowListener(d->{
            Button apply=dialog.getButton(DialogInterface.BUTTON_POSITIVE);
            apply.setOnClickListener(v->{
                int rw=parseRatio(w), rh=parseRatio(h);
                if(rw<1||rw>100||rh<1||rh>100) {
                    w.setError("请输入 1 到 100 之间的整数");
                    return;
                }
                float aspect=(float)a.original.getWidth()/a.original.getHeight();
                float r=rw/(float)rh;
                dialog.dismiss();
                a.mutate(()->{s.customRatio=r;s.selectAspect(EditState.ASPECTS.length-1,aspect);});
            });
        });
        dialog.show();
        Ui.glassify(dialog);
    }

    private static int parseRatio(EditText field) {
        try { return Integer.parseInt(field.getText().toString().trim()); }
        catch(RuntimeException e) { return 0; }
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
        dialog.show();
        Ui.glassify(dialog);
        field.requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }
}
