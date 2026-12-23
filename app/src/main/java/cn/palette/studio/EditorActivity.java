package cn.palette.studio;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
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
    private LinearLayout main, content, bar, header, lower;
    private FrameLayout root, blocker, photoFrame;
    private AmbientBackdrop backdrop;
    private GlassTabBar tabs;
    private TextView busyText, save, change, reset, helper, title;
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
        root = new FrameLayout(this);
        root.setBackgroundColor(0xff08090d);
        backdrop = new AmbientBackdrop(this);
        root.addView(backdrop, MATCH, MATCH);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });

        main = box(this, true);
        main.setGravity(Gravity.TOP);
        root.addView(main, MATCH, MATCH);

        header = box(this, false);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(this, 10), 0, dp(this, 10), 0);
        change = button(this, "选照片", WHITE, this::pick);
        change.setTextSize(14);
        change.setCompoundDrawables(new Mark(this, ADD, WHITE, 18), null, null, null);
        change.setCompoundDrawablePadding(dp(this, 4));
        change.setPadding(dp(this, 4), 0, dp(this, 6), 0);
        glassPress(change, Color.TRANSPARENT, Glass.R_PILL);
        header.addView(change, size(this, 88, 42, 0));

        title = label(this, "调色盘", 18, WHITE);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setShadowLayer(dp(this, 9), 0, dp(this, 1), 0xa6000000);
        header.addView(title, size(this, 0, MATCH, 1));

        LinearLayout slot = box(this, false);
        slot.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        save = button(this, "保存", Color.BLACK, this::requestSave);
        save.setTextSize(14);
        save.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        glassPress(save, GOLD, Glass.R_PILL);
        slot.addView(save, size(this, 68, 38, 0));
        slot.setPadding(0, 0, dp(this, 4), 0);
        header.addView(slot, size(this, 88, MATCH, 0));
        main.addView(header, size(this, MATCH, 56, 0));

        content = box(this, true);
        main.addView(content, size(this, MATCH, 0, 1));

        photoFrame = new FrameLayout(this);
        GradientDrawable frame = round(this, 0xff06070a, 24);
        frame.setStroke(dp(this, 1), 0x24FFFFFF);
        photoFrame.setBackground(frame);
        photoFrame.setClipToOutline(true);
        photo = new PhotoCanvas(this);
        photo.setBackgroundColor(Color.TRANSPARENT);
        photo.setEditListener(this::begin, () -> { }, this::commit);
        photoFrame.addView(photo, MATCH, MATCH);
        content.addView(photoFrame);

        lower = box(this, true);
        lower.setGravity(Gravity.CENTER);
        lower.setBackground(new GlassDrawable(lower, Glass.R_SHEET));
        lower.setClipToOutline(true);
        lower.setElevation(dp(this, 8));
        content.addView(lower);

        bar = box(this, false);
        bar.setPadding(dp(this, 8), 0, dp(this, 8), 0);
        back = icon(this, UNDO, "撤销", () -> history(undo, redo));
        forward = icon(this, REDO, "重做", () -> history(redo, undo));
        bar.addView(back, size(this, 40, MATCH, 0));
        bar.addView(forward, size(this, 40, MATCH, 0));
        helper = label(this, "按住照片看原图", 11.5f, 0xffd0d0d5);
        helper.setShadowLayer(dp(this, 4), 0, dp(this, 1), 0x99000000);
        bar.addView(helper, size(this, 0, MATCH, 1));
        reset = button(this, "还原", WHITE, () -> {
            mutate(() -> state = new EditState());
            if (mode == 3) session.preview(state, false);
            if (mode == 2) session.thumbnails(state);
        });
        reset.setTextSize(13);
        reset.setCompoundDrawables(new Mark(this, RESET, WHITE, 16), null, null, null);
        reset.setCompoundDrawablePadding(dp(this, 3));
        reset.setPadding(dp(this, 10), 0, dp(this, 8), 0);
        press(reset, Color.TRANSPARENT, Glass.R_PILL);
        bar.addView(reset, size(this, 82, MATCH, 0));
        lower.addView(bar, size(this, MATCH, 46, 0));

        controls = new ControlPanel(this);
        lower.addView(controls, size(this, MATCH, 202, 0));

        tabs = new GlassTabBar(this, index -> {
            if (mode != index) {
                mode = index;
                refresh(true);
            }
        });
        LinearLayout.LayoutParams tabSpacing = size(this, MATCH, 56, 0);
        tabSpacing.setMargins(dp(this, 7), 0, dp(this, 7), dp(this, 5));
        lower.addView(tabs, tabSpacing);
        tabs.select(mode, false);

        blocker = new FrameLayout(this);
        blocker.setClickable(true);
        blocker.setBackgroundColor(0x59000000);
        LinearLayout progress = box(this, true);
        progress.setBackground(new GlassDrawable(progress, Glass.R_CARD));
        progress.setPadding(dp(this, 10), dp(this, 10), dp(this, 10), 0);
        progress.addView(new ProgressBar(this), size(this, 34, 34, 0));
        busyText = label(this, "", 13.5f, WHITE);
        progress.addView(busyText, size(this, MATCH, 36, 0));
        blocker.addView(progress, new FrameLayout.LayoutParams(dp(this, 148), dp(this, 108), Gravity.CENTER));
        root.addView(blocker, MATCH, MATCH);

        setContentView(root);
        resize(getResources().getConfiguration());
    }

    private void resize(Configuration conf) {
        sideBySide = conf.screenWidthDp > conf.screenHeightDp &&
                (conf.screenWidthDp >= 560 || conf.screenHeightDp < 435);
        compact = sideBySide ? conf.screenHeightDp < 435 : conf.screenHeightDp < 735;
        int panel = compact ? 170 : 202;
        int th = compact ? 52 : 58, bh = compact ? 40 : 46;
        int hh = compact ? 48 : 56;

        header.setLayoutParams(size(this, MATCH, hh, 0));
        content.setOrientation(sideBySide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);

        LinearLayout.LayoutParams photoLp;
        if (sideBySide) {
            photoLp = new LinearLayout.LayoutParams(0, MATCH, 1f);
            photoLp.setMargins(dp(this, 8), dp(this, 6), dp(this, 4), dp(this, 8));
        } else {
            photoLp = new LinearLayout.LayoutParams(MATCH, 0, 1f);
            photoLp.setMargins(dp(this, 8), dp(this, 6), dp(this, 8), dp(this, 6));
        }
        photoFrame.setLayoutParams(photoLp);

        LinearLayout.LayoutParams lowerLp;
        if (sideBySide) {
            int sideWidth = Math.max(250, Math.min(440, conf.screenWidthDp / 2));
            lowerLp = size(this, sideWidth, MATCH, 0);
            lowerLp.setMargins(dp(this, 4), dp(this, 6), dp(this, 8), dp(this, 8));
        } else {
            lowerLp = size(this, MATCH, panel + th + bh + 5, 0);
            lowerLp.setMargins(dp(this, 8), 0, dp(this, 8), dp(this, 6));
        }
        lower.setLayoutParams(lowerLp);

        bar.setLayoutParams(size(this, MATCH, bh, 0));
        controls.setLayoutParams(size(this, MATCH, sideBySide ? 0 : panel, sideBySide ? 1 : 0));
        LinearLayout.LayoutParams tabLp = size(this, MATCH, th, 0);
        tabLp.setMargins(dp(this, 7), 0, dp(this, 7), dp(this, 5));
        tabs.setLayoutParams(tabLp);
        if (original != null) refresh(true);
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
        tabs.select(mode, switching);
        if(switching && controls!=null) {
            controls.animate().cancel();
            controls.setAlpha(.001f);
            controls.setTranslationY(dp(this, 9));
            controls.setScaleX(.992f);
            controls.setScaleY(.992f);
            controls.setPivotX(controls.getWidth() * .5f);
            controls.setPivotY(controls.getHeight() * .5f);
            controls.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                    .setInterpolator(Springs.of(.84f, 330f))
                    .setDuration(Springs.duration(.84f, 330f)).start();
        }
        controls.bind(compact, switching);
        if(mode==2 && switching)session.thumbnails(state);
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
        tabs.setAllEnabled(true);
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

    @Override public void preview(Bitmap result, boolean finalPass) {
        preview=result;
        showPhoto();
        if(finalPass&&backdrop!=null)backdrop.show(result);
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
            tabs.setAllEnabled(false);
            helper.setText("请选择照片");
        } else if(blocking)session.preview(state,false);
    }
    void message(String text) { Toast.makeText(this,text,Toast.LENGTH_SHORT).show(); }
    private void confirm(String title,String text,String button,Runnable action) {
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title).setMessage(text)
                .setPositiveButton(button, (d, which) -> action.run())
                .setNegativeButton("取消", null).create();
        dialog.show();
        Ui.glassify(dialog);
    }
    private void leave() {
        if(busy){message("请等待处理完成");return;}
        if(controls!=null && controls.leaveSubTool()) return;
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
