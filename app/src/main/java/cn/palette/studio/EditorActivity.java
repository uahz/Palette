package cn.palette.studio;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;

import java.util.ArrayDeque;
import static cn.palette.studio.Ui.*;

public final class EditorActivity extends Activity implements PhotoSession.Listener {
    private static final int CHOOSE=10, STORE=11;
    private final EditState neutral=new EditState();
    private final ArrayDeque<EditState> undo=new ArrayDeque<>(), redo=new ArrayDeque<>();
    private EditState lastSaved=new EditState(), before, restore;
    EditState state=new EditState();
    EditState clipboard;
    Presets presets;
    int mode=0, tool=0;
    int[] automatic;
    Bitmap original;
    private Bitmap preview;
    private Uri source;
    private boolean busy, sideBySide, compact;
    private PhotoSession session;
    private PhotoCanvas photo;
    private ControlPanel controls;
    private LinearLayout main, content, bar, header, tabs, lower;
    private FrameLayout root, blocker;
    private AmbientBackdrop backdrop;
    private TextView busyText, save, change, reset, helper;
    private ImageView back, forward;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Window w=getWindow();
        if(Build.VERSION.SDK_INT>=30) w.setDecorFitsSystemWindows(false);
        else w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        if(Build.VERSION.SDK_INT>=29) w.setNavigationBarContrastEnforced(false);
        if(Build.VERSION.SDK_INT>=33) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,this::leave);
        presets=new Presets(this);
        session=new PhotoSession(this,this);
        Uri start=null;
        if(saved!=null) {
            restore=(EditState)saved.getSerializable("state");
            EditState last=(EditState)saved.getSerializable("saved");
            if(last!=null) lastSaved=last;
            start=saved.getParcelable("photo");
            mode=saved.getInt("mode"); tool=saved.getInt("tool");
        } else if(Intent.ACTION_SEND.equals(getIntent().getAction())) {
            Object shared=getIntent().getParcelableExtra(Intent.EXTRA_STREAM);
            if(shared instanceof Uri uri && "content".equals(uri.getScheme()))start=uri;
        }
        buildUi();
        load(start);
    }

    private void buildUi() {
        root=new FrameLayout(this);
        root.setBackgroundColor(0xff08090d);
        backdrop=new AmbientBackdrop(this);
        root.addView(backdrop,MATCH,MATCH);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=30) {
                Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(i.left,i.top,i.right,i.bottom);
            } else v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
        main=box(this,true);
        root.addView(main,MATCH,MATCH);
        header=box(this,false);
        header.setPadding(dp(this,10),0,dp(this,10),0);
        change=button(this,"选照片",WHITE,this::pick);
        change.setCompoundDrawables(new Mark(this,ADD,WHITE,20),null,null,null);
        change.setCompoundDrawablePadding(dp(this,5));
        change.setPadding(dp(this,5),0,dp(this,4),0);
        header.addView(change,size(this,84,42,0));
        TextView title=label(this,"调色盘",18,WHITE);
        title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        header.addView(title,size(this,0,MATCH,1));
        LinearLayout slot=box(this,false);
        slot.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        save=button(this,"保存",Color.BLACK,this::requestSave);
        save.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        press(save,GOLD,18);
        slot.addView(save,size(this,66,34,0));
        slot.setPadding(0,0,dp(this,5),0);
        header.addView(slot,size(this,84,MATCH,0));
        header.setBackground(new GlassDrawable(header,Glass.R_CARD));
        main.addView(header,size(this,MATCH,52,0));

        content=box(this,true);
        main.addView(content,size(this,MATCH,0,1));
        photo=new PhotoCanvas(this);
        photo.setEditListener(this::begin,()->{},this::commit);
        content.addView(photo,size(this,MATCH,0,1));
        lower=box(this,true);
        lower.setBackground(new GlassDrawable(lower,Glass.R_SHEET));
        content.addView(lower);
        bar=box(this,false);
        bar.setPadding(dp(this,9),0,dp(this,9),0);
        back=icon(this,UNDO,"撤销",()->history(undo,redo));
        forward=icon(this,REDO,"重做",()->history(redo,undo));
        bar.addView(back,size(this,42,MATCH,0));
        bar.addView(forward,size(this,42,MATCH,0));
        helper=label(this,"按住照片看原图",12,MUTED);
        bar.addView(helper,size(this,0,MATCH,1));
        reset=button(this,"还原",WHITE,()->{
            mutate(()->state=new EditState());
            if(mode==3)session.preview(state,false);
            if(mode==2)session.thumbnails(state);
        });
        reset.setTextSize(14);
        reset.setCompoundDrawables(new Mark(this,RESET,WHITE,17),null,null,null);
        reset.setCompoundDrawablePadding(dp(this,3));
        reset.setPadding(dp(this,19),0,dp(this,8),0);
        bar.addView(reset,size(this,84,MATCH,0));
        lower.addView(bar,size(this,MATCH,42,0));

        controls=new ControlPanel(this);
        lower.addView(controls,size(this,MATCH,200,0));
        tabs=box(this,false);
        lower.addView(tabs,size(this,MATCH,62,0));
        String[] names={"风格","调整","滤镜","裁剪"};
        for(int i=0;i<4;i++) {
            final int index=i;
            TextView tab=button(this,names[i],WHITE,()->{
                if(mode!=index) {
                    mode=index;
                    refresh(true);
                }
            });
            tab.setTextSize(12);
            tab.setCompoundDrawablePadding(dp(this,4));
            tab.setGravity(Gravity.CENTER);
            tabs.addView(tab,size(this,0,50,1));
        }
        blocker=new FrameLayout(this);
        blocker.setClickable(true);
        blocker.setBackgroundColor(0x71000000);
        LinearLayout progress=box(this,true);
        progress.setBackground(round(this,0xee202023,18));
        progress.addView(new ProgressBar(this),size(this,32,32,0));
        busyText=label(this,"",14,WHITE);
        progress.addView(busyText,size(this,MATCH,38,0));
        blocker.addView(progress,new FrameLayout.LayoutParams(dp(this,140),dp(this,106),Gravity.CENTER));
        root.addView(blocker,MATCH,MATCH);
        setContentView(root);
        resize(getResources().getConfiguration());
    }

    private void resize(Configuration conf) {
        sideBySide=conf.screenWidthDp>conf.screenHeightDp &&
                (conf.screenWidthDp>=560 || conf.screenHeightDp<435);
        compact=sideBySide ? conf.screenHeightDp<435 : conf.screenHeightDp<735;
        int panel=compact?170:202;
        int th=compact?52:61, bh=compact?38:44;
        int hh=compact?44:52;
        header.setLayoutParams(size(this,MATCH,hh,0));
        content.setOrientation(sideBySide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        photo.setLayoutParams(size(this,sideBySide?0:MATCH,sideBySide?MATCH:0,1));
        lower.setLayoutParams(size(this,sideBySide?Math.max(245,Math.min(430,conf.screenWidthDp/2)):MATCH,
                sideBySide?MATCH:panel+th+bh,0));
        bar.setLayoutParams(size(this,MATCH,bh,0));
        controls.setLayoutParams(size(this,MATCH,sideBySide?0:panel,sideBySide?1:0));
        tabs.setLayoutParams(size(this,MATCH,th,0));
        if(original!=null)refresh(true);
    }

    @Override public void onConfigurationChanged(Configuration conf) {
        super.onConfigurationChanged(conf);
        resize(conf);
    }

    void begin() {
        before=new EditState(state);
    }
    void changing() {
        session.preview(state,true);
    }
    void commit() {
        if(before!=null&&!state.equals(before)) {
            undo.addLast(before);
            if(undo.size()>80)undo.removeFirst();
            redo.clear();
        }
        before=null;
        updateBar();
        showPhoto();
        if(mode!=3)session.preview(state,false);
        if(backdrop!=null)backdrop.show(preview!=null&&!preview.isRecycled()?preview:original);
    }
    void mutate(Runnable action) {
        begin();action.run();commit();refresh(false);
    }
    void applyParams(EditState p) {
        if(p==null)return;
        mutate(()->state.applyParams(p));
        if(mode==3)session.preview(state,false);
        if(mode==2)session.thumbnails(state);
    }
    void refresh(boolean switching) {
        updateBar();
        showPhoto();
        for(int i=0;i<4;i++) {
            TextView t=(TextView)tabs.getChildAt(i);
            int color=mode==i?GOLD:MUTED;
            t.setSelected(mode==i); t.setTextColor(color);
            t.setCompoundDrawables(null,new Mark(this,STYLES_TAB+i,color,24),null,null);
            t.setPadding(0,dp(this,3),0,0);
            Glass.accent(t,mode==i?GOLD:0,mode==i?.30f:0f);
            if(switching && mode==i) pop(t);
        }
        if(switching && controls!=null) {
            controls.setAlpha(0f);
            controls.setTranslationY(dp(this,10));
            controls.animate().alpha(1f).translationY(0f)
                    .setInterpolator(Springs.of(.8f,320f)).setDuration(Springs.duration(.8f,320f)).start();
        }
        controls.bind(compact,switching);
        if(mode==2 && switching)session.thumbnails(state);
    }
    private void pop(View v) {
        v.setScaleX(.92f); v.setScaleY(.92f);
        Springs.animate(.92f,1f,.66f,420f,s->{v.setScaleX(s);v.setScaleY(s);});
    }
    private void showPhoto() {
        photo.show(original,preview,state,mode==3,source==null);
    }
    private void updateBar() {
        enabled(back,!undo.isEmpty());
        enabled(forward,!redo.isEmpty());
        enabled(reset,!neutral.equals(state));
        enabled(save,original!=null);
        int width=getResources().getConfiguration().screenWidthDp;
        boolean narrow=sideBySide?width<590:width<290;
        if(narrow) helper.setText(mode==3?"拖动裁剪":"按住对比");
        else helper.setText(mode==3?"拖动边角裁剪":"按住照片看原图");
    }
    private void history(ArrayDeque<EditState> from,ArrayDeque<EditState> to) {
        if(from.isEmpty())return;
        to.addLast(state);
        state=from.removeLast();
        refresh(false);
        session.preview(state,false);
        if(mode==2) session.thumbnails(state);
    }

    private void pick() {
        if(busy)return;
        Intent choose=Build.VERSION.SDK_INT>=33
                ? new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")
                : new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
        try {
            startActivityForResult(choose,CHOOSE);
        } catch(ActivityNotFoundException ex) {
            try {
                startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*"),CHOOSE);
            } catch(ActivityNotFoundException ignored) { message("请先安装能选取照片的相册应用"); }
        }
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request!=CHOOSE||result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        if(!"content".equals(uri.getScheme())) {message("请从系统相册选择照片");return;}
        if(source!=null&&!lastSaved.equals(state)) {
            confirm("换一张照片？","当前修改还没保存。换照片后将丢失这些修改。","换照片",()->load(uri));
        } else load(uri);
    }
    private void load(Uri uri) {
        setBusy("正在打开照片");
        session.load(uri);
    }
    private void setBusy(String text) {
        busy=text!=null;
        blocker.setVisibility(busy?View.VISIBLE:View.GONE);
        busyText.setText(text);
    }
    @Override public void loaded(Uri uri,Bitmap bitmap,int[] auto) {
        original=preview=bitmap;
        automatic=auto;
        if(backdrop!=null)backdrop.show(bitmap);
        for(int i=0;i<4;i++)tabs.getChildAt(i).setEnabled(true);
        source=uri;
        undo.clear();redo.clear();
        state=restore==null?new EditState():restore;
        if(restore==null)lastSaved=new EditState();
        restore=null;
        controls.clearThumbnails();
        setBusy(null);
        refresh(true);
        if(!state.equals(neutral))session.preview(state,false);
    }

    @Override public void preview(Bitmap result) {
        preview=result;
        showPhoto();
    }
    @Override public void thumbnails(Bitmap[] images) {controls.thumbnails(images);}
    private void requestSave() {
        if(busy||original==null)return;
        if(Build.VERSION.SDK_INT<29&&checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                !=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},STORE);
            return;
        }
        setBusy("正在保存副本");
        session.save(state);
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(request,permissions,results);
        if(request==STORE) {
            if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED) requestSave();
            else message("需要存储权限才能将副本保存到相册");
        }
    }
    @Override public void saved(Uri location,int width,int height,boolean png) {
        setBusy(null);
        lastSaved=new EditState(state);
        message((png ? "PNG" : "JPEG")+" 已存入「调色盘」  "+width+" × "+height);
    }
    @Override public void error(String message,boolean blocking) {
        if(blocking) setBusy(null);
        message(message);
        if(original==null && restore!=null) {
            restore=null;load(null);
        } else if(original==null) {
            updateBar();
            change.setEnabled(true);
            for(int i=0;i<4;i++)tabs.getChildAt(i).setEnabled(false);
            helper.setText("请选择照片");
        } else if(blocking)session.preview(state,false);
    }
    void message(String text) { Toast.makeText(this,text,Toast.LENGTH_SHORT).show(); }
    private void confirm(String title,String text,String button,Runnable action) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(text)
            .setPositiveButton(button,(dialog,which)->action.run()).setNegativeButton("取消",null).show();
    }
    private void leave() {
        if(busy){message("请等待处理完成");return;}
        if(!state.equals(lastSaved)) {
            confirm("放弃未保存的修改？","退出后这些修改将丢失，原照片会保留。","放弃修改",this::finish);
        } else finish();
    }
    // Android 13+ uses the native callback registered in onCreate. Older devices still need this.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Override public void onBackPressed() { leave(); }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putSerializable("state",state);
        out.putSerializable("saved",lastSaved);
        out.putParcelable("photo",source);
        out.putInt("mode",mode);out.putInt("tool",tool);
    }
    @Override protected void onDestroy() {
        if(session!=null)session.close();
        super.onDestroy();
    }
}
