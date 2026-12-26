package in.f6.camera;

import android.Manifest;
import android.hardware.camera2.CaptureRequest;
import android.util.Range;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntConsumer;
import static in.f6.camera.Controls.*;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Log;
import android.util.Size;
import android.view.*;
import android.widget.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static android.view.View.*;
import static android.view.ViewGroup.LayoutParams.*;
import static android.view.Gravity.*;
import static in.f6.camera.Optics.*;
import static in.f6.camera.CameraViews.*;

public final class MainActivity extends Activity implements CameraEngine.Listener,TextureView.SurfaceTextureListener {
    private static final int CAM=4,MIC=5;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final HandlerThread cameraThread=new HandlerThread("F6 camera");
    private final ExecutorService thumbnails=Executors.newSingleThreadExecutor();
    private Handler work;
    private CameraManager manager;
    private CameraEngine engine;
    private SharedPreferences prefs;
    private List<Lens> lenses=new ArrayList<>();
    private Lens lens;
    private Dim photo,movie,livePreview;
    private Controls controls=new Controls();
    private int mode=PHOTO,orientation,timer,secondsLeft;
    private boolean resumed,asked,discovering,ready,recording,busy,raw,sound,grid;
    private long startTime;
    private String clipStats="";
    private OrientationEventListener rotation;
    private Uri last;
    private boolean lastMovie;
    private MovViewer viewer;
    private Toast toast;
    private Dialog sheet;

    private TextureView texture;
    private ColorStudio studio;
    private TextView colorChip;
    private SurfaceView hdrView;
    private boolean usingHdrSurface;
    private int hdrWidth,hdrHeight;
    private final Map<String,Controls> profiles=new HashMap<>();
    private Finder finder;
    private Marks marks;
    private Icon torch,timerIcon,gridIcon,settings,flip;
    private Shutter shutter;
    private ImageView thumbnail;
    private ProPanel panel;
    private LinearLayout zoomBar;
    private TextView sizeText,telemetry,format,status,count,time;
    private final TextView[] modes=new TextView[3];
    private int d(float n) {return dp(this,n);}
    private LinearLayout row(){ LinearLayout r=new LinearLayout(this);r.setGravity(CENTER);return r; }
    private LinearLayout.LayoutParams weight(int h) {return new LinearLayout.LayoutParams(0,d(h),1);}
    private FrameLayout.LayoutParams frame(int w,int h,int gravity,int side,int top,int bottom) {
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(w>0?d(w):w,h>0?d(h):h,gravity);
        p.setMargins(d(side),d(top),d(side),d(bottom));return p;
    }
    private Icon icon(int kind,String label,OnClickListener action) {
        Icon icon=new Icon(this,kind,label);icon.setOnClickListener(action);return icon;
    }
    private TextView badge(String initial,int size) {
        TextView b=text(this,initial,size,PAPER);b.setBackground(pill(GLASS,d(16)));
        b.setPadding(d(11),0,d(11),0);b.setVisibility(GONE);return b;
    }
    private boolean permitted(String permission) {return checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED;}
    private boolean hasCamera(){return permitted(Manifest.permission.CAMERA);}
    private boolean hasMic(){return permitted(Manifest.permission.RECORD_AUDIO);}
    private boolean wantRaw(){return mode!=VIDEO&&raw&&lens!=null&&lens.raw;}
    private boolean showMeter(){return mode==PRO||controls.videoPro||controls.info;}
    private boolean soundOn(){return sound&&!controls.slowMotion();}
    private boolean locked(){return busy||recording||secondsLeft>0;}
    private Dim output(){return mode==VIDEO?movie:photo;}

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setDecorFitsSystemWindows(false);
        prefs=getSharedPreferences("camera",MODE_PRIVATE);
        manager=getSystemService(CameraManager.class);
        cameraThread.start(); work=new Handler(cameraThread.getLooper());
        grid=prefs.getBoolean("grid",false);
        sound=prefs.getBoolean("sound",true)&&hasMic();
        if(MediaStore.INTENT_ACTION_VIDEO_CAMERA.equals(getIntent().getAction()))mode=VIDEO;
        buildUi();
        studio.bind(controls);
        rotation=new OrientationEventListener(this) {
            @Override public void onOrientationChanged(int angle) {
                if(angle==ORIENTATION_UNKNOWN)return;
                int change=Math.abs(angle-orientation);
                if(Math.min(change,360-change)>55)orientation=((angle+45)/90*90)%360;
            }
        };
        String previous=prefs.getString("last",null);
        if(previous!=null) showThumbnail(Uri.parse(previous),prefs.getBoolean("lastMovie",false));
        render();
    }

    private void buildUi() {
        LinearLayout root=row();
        root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(INK);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            Insets area=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(area.left,area.top,area.right,area.bottom);
            return insets;
        });
        LinearLayout top=row();
        top.setPadding(d(8),0,d(8),0);
        torch=icon(Icon.LIGHT,"Continuous light",v->{
            if(lens==null||!lens.torch)return;
            if(mode==VIDEO) {controls.setFlash(controls.light?FLASH_OFF:TORCH);apply();}
            else flashMenu();
        });
        timerIcon=icon(Icon.TIMER,"Self-timer",v->{
            if(mode==VIDEO)toggleMic();
            else {
                timer=timer==0?3:timer==3?10:0;
                message(timer==0?"Self-timer off":"Self-timer · "+timer+" seconds");render();
            }
        });
        sizeText=text(this,"F6",13,PAPER);
        sizeText.setSingleLine();sizeText.setAutoSizeTextTypeUniformWithConfiguration(10,13,1,2);
        sizeText.setBackground(press(SLATE,d(22)));
        sizeText.setOnClickListener(v->sizes());
        gridIcon=icon(Icon.GRID,"Grid",v->{
            grid=!grid;prefs.edit().putBoolean("grid",grid).apply();render();
        });
        settings=icon(Icon.SETTINGS,"Camera options",v->options());
        top.addView(torch,weight(48));top.addView(timerIcon,weight(48));
        top.addView(sizeText,d(100),d(34));
        top.addView(gridIcon,weight(48));top.addView(settings,weight(48));
        root.addView(top,MATCH_PARENT,d(56));

        FrameLayout well=new FrameLayout(this);
        finder=new Finder(this);
        texture=new TextureView(this);
        texture.setSurfaceTextureListener(this);
        attachGestures(texture);
        finder.addView(texture,MATCH_PARENT,MATCH_PARENT);
        hdrView=new SurfaceView(this);hdrView.setVisibility(GONE);
        hdrView.getHolder().addCallback(new SurfaceHolder.Callback(){
            @Override public void surfaceCreated(SurfaceHolder holder){}
            @Override public void surfaceChanged(SurfaceHolder holder,int pixelFormat,int w,int h) {
                hdrWidth=w;hdrHeight=h;
                if(controls.hdr&&mode==VIDEO)connect();
            }
            @Override public void surfaceDestroyed(SurfaceHolder holder) {
                hdrWidth=hdrHeight=0;
                if(usingHdrSurface)disconnect();
            }
        });
        attachGestures(hdrView);
        finder.addView(hdrView,MATCH_PARENT,MATCH_PARENT);
        marks=new Marks(this);
        finder.addView(marks,MATCH_PARENT,MATCH_PARENT);
        Histogram histogram=new Histogram(this);
        finder.addView(histogram,frame(108,52,START|TOP,12,51,0));
        studio=new ColorStudio(this,texture,histogram);
        colorChip=badge("LUT   ▾",12);
        colorChip.setBackground(press(GLASS,d(22)));
        colorChip.setSingleLine();
        colorChip.setMaxWidth(d(185));colorChip.setEllipsize(android.text.TextUtils.TruncateAt.END);
        colorChip.setOnClickListener(v->openColors());
        finder.addView(colorChip,frame(WRAP_CONTENT,39,START|BOTTOM,12,0,73));
        telemetry=badge("",12);
        telemetry.setTypeface(Typeface.MONOSPACE);
        telemetry.setSingleLine();
        telemetry.setAutoSizeTextTypeUniformWithConfiguration(9,12,1,2);
        finder.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int available=Math.max(d(86),r-l-d(139));
            if(telemetry.getMaxWidth()!=available)telemetry.setMaxWidth(available);
        });
        finder.addView(telemetry,frame(WRAP_CONTENT,30,START|TOP,12,12,0));
        format=badge("RAW",12);format.setOnClickListener(v->{if(mode==VIDEO)frameRates();else toggleRaw();});
        finder.addView(format,frame(WRAP_CONTENT,36,END|TOP,12,9,0));
        time=badge("",13);time.setTypeface(Typeface.MONOSPACE);
        time.setSingleLine();time.setAutoSizeTextTypeUniformWithConfiguration(9,13,1,2);
        time.setBackground(pill(0xffcc302d,d(16)));
        finder.addView(time,frame(WRAP_CONTENT,32,CENTER_HORIZONTAL|TOP,10,14,0));
        count=text(this,"",66,PAPER);count.setShadowLayer(d(12),0,0,INK);
        count.setVisibility(GONE);finder.addView(count,frame(WRAP_CONTENT,WRAP_CONTENT,CENTER,0,0,0));

        zoomBar=row();zoomBar.setPadding(d(4),0,d(4),0);
        zoomBar.setBackground(pill(GLASS,d(26)));
        finder.addView(zoomBar,frame(WRAP_CONTENT,48,CENTER_HORIZONTAL|BOTTOM,4,0,14));
        panel=new ProPanel(this,zoomBar,this::apply);
        finder.addView(panel.slider,frame(MATCH_PARENT,50,CENTER_HORIZONTAL|BOTTOM,10,0,13));
        well.addView(finder,frame(MATCH_PARENT,MATCH_PARENT,CENTER,0,0,0));
        status=text(this,"Opening camera…",15,PAPER);
        status.setBackground(press(0xf0242529,d(22)));
        status.setPadding(d(20),d(15),d(20),d(15));
        status.setLineSpacing(d(3),1f);
        well.addView(status,frame(WRAP_CONTENT,WRAP_CONTENT,CENTER,24,0,0));
        root.addView(well,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        root.addView(panel.row,MATCH_PARENT,d(58));

        LinearLayout modeBar=row();
        String[] captions={"VIDEO","PHOTO","PRO"};
        for(int i=0;i<3;i++) {
            final int which=i;
            modes[i]=text(this,captions[i],13,PAPER);
            modes[i].setLetterSpacing(.08f);
            modes[i].setOnClickListener(v->setMode(which));
            modeBar.addView(modes[i],d(87),d(39));
        }
        root.addView(modeBar,MATCH_PARENT,d(52));

        LinearLayout bottom=row();
        bottom.setPadding(d(14),0,d(14),d(10));
        FrameLayout gallery=new FrameLayout(this);
        Icon album=icon(Icon.ALBUM,"View last capture",v->viewLast());
        gallery.addView(album,frame(53,53,CENTER,0,0,0));
        thumbnail=new ImageView(this);thumbnail.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumbnail.setBackground(pill(SLATE,d(30)));
        thumbnail.setClipToOutline(true);thumbnail.setVisibility(GONE);
        thumbnail.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        gallery.addView(thumbnail,frame(51,51,CENTER,0,0,0));
        gallery.setOnClickListener(v->viewLast());
        bottom.addView(gallery,weight(76));
        shutter=new Shutter(this);shutter.setOnClickListener(v->shoot());
        bottom.addView(shutter,d(88),d(88));
        FrameLayout flipHolder=new FrameLayout(this);
        flip=icon(Icon.FLIP,"Switch cameras",v->flip());
        flipHolder.addView(flip,frame(54,54,CENTER,0,0,0));
        bottom.addView(flipHolder,weight(76));
        root.addView(bottom,MATCH_PARENT,d(108));
        setContentView(root);
    }

    private void attachGestures(View target) {
        ScaleGestureDetector pinch=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector detector) {
                if(ready&&!busy&&lens!=null&&secondsLeft==0) {
                    if(panel.visible())panel.hide();
                    zoom(controls.zoom*detector.getScaleFactor());
                }
                return true;
            }
        });
        GestureDetector tap=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onSingleTapUp(MotionEvent e){
                if(!ready||engine==null||busy||secondsLeft>0)return true;
                if(panel.visible()){ panel.hide();return true; }
                float x=e.getX(),y=e.getY();
                if((controls.focus<0&&lens.afAreas>0)||(!controls.manual()&&lens.aeAreas>0)) {
                    marks.focus(x,y);
                    engine.focus(x/target.getWidth(),y/target.getHeight());
                }
                if(mode!=PRO&&!recording&&!controls.slowMotion())panel.show(ProPanel.EV);
                return true;
            }
            @Override public boolean onFling(MotionEvent a,MotionEvent b,float sx,float sy) {
                if(a==null||locked()||Math.abs(sx)<d(280)||Math.abs(sx)<1.5*Math.abs(sy)||
                        Math.abs(a.getX()-b.getX())<d(65))return false;
                setMode(clamp(mode+(sx<0?1:-1),VIDEO,PRO));return true;
            }
        });
        target.setOnTouchListener((v,event)->{
            pinch.onTouchEvent(event);
            if(!pinch.isInProgress())tap.onTouchEvent(event);
            return true;
        });
    }

    private void makeZoomBar() {
        zoomBar.removeAllViews();
        if(lens==null||lens.zoomMax-lens.zoomMin<.05f)return;
        if(lens.zoomMin<.95f)addZoom(lens.zoomMin);
        addZoom(1);
        if(lens.zoomMax>=2)addZoom(2);
        if(lens.zoomMax>=5)addZoom(5);
        else if(lens.zoomMax>=2.4f||lens.zoomMax<2)addZoom(lens.zoomMax);
        paintZoom();
    }
    private void addZoom(float z) {
        TextView item=text(this,"",13,PAPER);
        item.setTag(z);item.setSingleLine();item.setAutoSizeTextTypeUniformWithConfiguration(10,13,1,2);
        item.setOnClickListener(v->zoom(z));zoomBar.addView(item,d(49),d(39));
    }
    private void paintZoom() {
        int closest=-1;double min=Double.MAX_VALUE;
        for(int i=0;i<zoomBar.getChildCount();i++) {
            float stop=(Float)zoomBar.getChildAt(i).getTag();
            double diff=Math.abs(Math.log(controls.zoom/stop));
            if(diff<min) { closest=i;min=diff; }
        }
        for(int i=0;i<zoomBar.getChildCount();i++) {
            TextView v=(TextView)zoomBar.getChildAt(i);
            float val=(Float)v.getTag();
            boolean selected=i==closest;
            String target=tidy(Math.round(val*10)/10f);
            v.setText(selected?tidy(Math.round(controls.zoom*10)/10f)+"×":target);
            v.setTextColor(selected?GOLD:PAPER);
            v.setBackground(press(selected?0x44ffffff:0,d(24)));
            v.setContentDescription("Zoom to "+target+" times");
        }
    }
    private void zoom(float z) {
        if(!ready||lens==null||busy||secondsLeft>0)return;
        controls.zoom=clamp(z,lens.zoomMin,lens.zoomMax);paintZoom();apply();
    }
    private void openColors(){
        if(locked()||lens==null)return;
        panel.hide();studio.show();
    }
    void colorChanged(){
        studio.bind(controls);
        if(engine!=null)engine.color(controls.grade,controls.keepOriginal);
        render();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==ColorStudio.IMPORT||request==ColorStudio.EXPORT)
            studio.result(request,result==RESULT_OK&&data!=null?data.getData():null);
    }
    private void apply(){if(engine!=null)engine.update(controls);panel.refresh();render();}
    private void enable(View v,boolean enabled){v.setEnabled(enabled);v.setAlpha(enabled?1f:.35f);}
    private void render() {
        boolean loaded=lens!=null;
        boolean idle=!locked();
        boolean active=loaded&&idle;
        enable(torch,loaded&&lens.torch&&!busy&&secondsLeft==0);
        torch.set(controls.flash!=0,controls.flash);torch.setContentDescription("Flash · "+flashLabel());
        enable(timerIcon,active&&!controls.slowMotion());
        timerIcon.kind=mode==VIDEO?Icon.MIC:Icon.TIMER;
        timerIcon.set(mode==VIDEO?soundOn():timer>0,mode==VIDEO?0:timer);
        timerIcon.setContentDescription(mode==VIDEO?(sound?"Mute microphone":"Enable microphone"):
                timer>0?"Self-timer "+timer+" seconds":"Self-timer off");
        sizeText.setText(output()==null?"F6":(mode==VIDEO?output().video():output().mp())+"  ▾");
        sizeText.setContentDescription("Resolution, "+sizeText.getText());enable(sizeText,active);
        gridIcon.set(grid,0);gridIcon.setContentDescription(grid?"Hide grid":"Show grid");
        enable(settings,active);
        colorChip.setText(studio.badge());
        colorChip.setContentDescription("Color looks and LUTs · "+studio.status());
        colorChip.setTextColor(controls.activeGrade()!=null?GOLD:controls.colorAllowed()?PAPER:MUTED);
        colorChip.setVisibility(loaded&&secondsLeft==0&&(!recording||controls.activeGrade()!=null)?VISIBLE:GONE);
        colorChip.setEnabled(active);
        enable(flip,active&&lenses.size()>1);
        marks.grid=grid;marks.invalidate();
        for(int i=0;i<3;i++) {
            modes[i].setTextColor(i==mode?GOLD:MUTED);
            modes[i].setBackground(press(i==mode?0x22ffda44:0,d(24)));
            modes[i].setSelected(i==mode);
            enable(modes[i],active&&(i!=VIDEO||!lens.videos.isEmpty()));
        }
        format.setVisibility(loaded&&!recording&&(mode==VIDEO||lens.raw)?VISIBLE:GONE);
        format.setText(mode==VIDEO?(controls.motion?"MJPEG  ▾":(controls.hdr?"HLG  ":"")+controls.rate()+" fps ▾"):
                wantRaw()?"RAW + JPG":controls.burst>1?controls.burst+"× JPG":controls.process!=0?"ISP JPG":"JPG  ▾");
        format.setContentDescription(mode==VIDEO?"Change frame rate":wantRaw()?"Switch to JPEG only":"Enable RAW and JPEG");
        format.setTextColor(wantRaw()||controls.motion||controls.burst>1||controls.hdr||controls.slowMotion()?GOLD:PAPER);format.setEnabled(active);
        telemetry.setVisibility(ready&&showMeter()&&!recording?VISIBLE:GONE);
        time.setVisibility(recording?VISIBLE:GONE);
        count.setVisibility(secondsLeft>0?VISIBLE:GONE);
        shutter.render(mode==VIDEO,recording,(ready||recording)&&!busy,secondsLeft>0);
        panel.row.setAlpha(idle?1f:.6f);
        for(int i=0;i<panel.row.getChildCount();i++)panel.row.getChildAt(i).setClickable(idle);
        zoomBar.setAlpha(ready?1:0);
        if(zoomBar.getChildCount()==0)zoomBar.setAlpha(0);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if(locked())return;
        if(MediaStore.INTENT_ACTION_VIDEO_CAMERA.equals(intent.getAction()))setMode(VIDEO);
        else if(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA.equals(intent.getAction()))setMode(PHOTO);
    }
    @Override protected void onResume() {
        super.onResume();
        resumed=true;
        if(rotation.canDetectOrientation())rotation.enable();
        sound=prefs.getBoolean("sound",true)&&hasMic();
        connect();
    }
    @Override protected void onPause() {
        resumed=false;rotation.disable();
        if(viewer!=null){viewer.close();viewer=null;}
        studio.dismiss();dismissSheet();
        if(controls.light)controls.setFlash(FLASH_OFF);
        disconnect();
        super.onPause();
    }
    @Override protected void onDestroy() {
        super.onDestroy();
        studio.close();cameraThread.quitSafely();thumbnails.shutdownNow();
    }
    @Override public void onSurfaceTextureAvailable(SurfaceTexture s,int w,int h){connect();}
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s,int w,int h){
        // TextureView can reset its default buffer size during a mode change.
        if(livePreview!=null&&!s.isReleased())s.setDefaultBufferSize(livePreview.w,livePreview.h);
    }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture s){if(studio!=null&&resumed)studio.frame();}
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) {
        disconnect();
        // The last queued close releases Surface before we release its underlying texture.
        return !work.post(s::release);
    }
    private void showStatus(String text,Runnable retry) {
        status.setText(text);
        status.setVisibility(VISIBLE);
        status.setOnClickListener(retry==null?null:v->retry.run());
        status.setClickable(retry!=null);
    }
    private void connect() {
        if(!resumed||engine!=null||discovering)return;
        if(!hasCamera()) {
            showStatus("Camera access is needed to take photos.\nTap to allow access.",this::askCamera);
            if(!asked&&!prefs.getBoolean("asked",false))askCamera();
            else if(!shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)&&!asked) {
                showStatus("Camera permission is off.\nTap to open app settings.",this::openPermissions);
            }
            return;
        }
        if(!texture.isAvailable())return;
        if(lens==null) {
            discovering=true;showStatus("Finding cameras…",null);
            work.post(()->{
                try {
                    List<Lens> found=Lens.discover(manager);
                    main.post(()->{
                        discovering=false;
                        if(isDestroyed())return;
                        if(found.isEmpty()) {
                            showStatus("No camera available. Tap to retry.",this::connect);return;
                        }
                        lenses=found;choose(found.get(0));
                    });
                } catch(Exception e) {
                    Log.e("F6Camera","Lens discovery failed",e);
                    main.post(()->{
                        discovering=false;
                        if(!isDestroyed())showStatus("Check camera access and tap to retry.",this::connect);
                    });
                }
            });
            return;
        }
        if(mode==VIDEO&&movie==null)mode=PHOTO;
        Dim size=output();
        Dim preview=lens.previewSize(controls,size);
        livePreview=preview;
        float ratio=(float)preview.ratio();
        finder.aspect(lens.angle%180!=0?1/ratio:ratio);
        boolean hdr=mode==VIDEO&&controls.hdr;
        texture.setAlpha(hdr?0f:1f);
        hdrView.setVisibility(hdr?VISIBLE:GONE);
        if(hdr){
            if(hdrWidth!=preview.w||hdrHeight!=preview.h||!hdrView.getHolder().getSurface().isValid()) {
                hdrView.getHolder().setFixedSize(preview.w,preview.h);
                showStatus("Opening HDR preview…",null);
                main.postDelayed(()->{
                    if(resumed&&engine==null&&livePreview==preview&&mode==VIDEO&&controls.hdr){
                        controls.setHdr(false);message("HDR preview unavailable. Restored SDR.");restart();
                    }
                },4500);
                return;
            }
        }
        studio.bind(controls);
        panel.attach(lens,controls,mode==PRO||controls.videoPro,mode==VIDEO);
        makeZoomBar();
        showStatus("Opening camera…",null);
        ready=false;render();
        engine=new CameraEngine(work,main,manager,getContentResolver(),this,lens,size,preview,mode==VIDEO,wantRaw(),controls);
        usingHdrSurface=hdr;
        if(hdr)engine.start(null,hdrView.getHolder().getSurface());
        else engine.start(texture.getSurfaceTexture());
    }
    private void askCamera() {
        if(asked&&!shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            openPermissions();return;
        }
        asked=true;
        prefs.edit().putBoolean("asked",true).apply();
        requestPermissions(new String[]{Manifest.permission.CAMERA},CAM);
    }
    private void openPermissions() {
        try { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()))); }
        catch(ActivityNotFoundException ex){message("Open Settings → Apps → F6 Camera → Permissions.");}
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] grants) {
        super.onRequestPermissionsResult(code,names,grants);
        if(code==CAM) {
            if(hasCamera())connect();
            else showStatus("Camera permission is off.\nTap to allow access.",this::askCamera);
        } else if(code==MIC) {
            sound=hasMic();
            prefs.edit().putBoolean("sound",sound).apply();
            message(sound?"Video sound on":"Microphone off. Video will be silent.");
            render();
        }
    }
    private void toggleMic() {
        if(!hasMic()) {
            if(prefs.getBoolean("askedMic",false)&&!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                prefs.edit().putBoolean("sound",true).apply();openPermissions();return;
            }
            prefs.edit().putBoolean("askedMic",true).apply();
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},MIC);
        } else {
            sound=!sound; prefs.edit().putBoolean("sound",sound).apply();
            message(sound?"Video sound on":"Recording without sound");render();
        }
    }
    private void disconnect() {
        if(engine!=null){engine.close();engine=null;}
        usingHdrSurface=false;livePreview=null;
        main.removeCallbacks(tick);main.removeCallbacks(timerTick);
        ready=recording=busy=false;secondsLeft=0;panel.hide();
        render();
    }
    private void restart(){disconnect();connect();}
    private Dim savedSize(List<Dim> sizes,String key,Dim fallback) {
        String value=prefs.getString(key+lens.id,"");
        for(Dim dim:sizes)if(dim.toString().equals(value))return dim;
        return fallback;
    }
    private String rawKey(){return (mode==PRO?"raw":"photoRaw")+lens.id;}
    private void setRaw(boolean v) {
        raw=v;if(mode!=VIDEO)prefs.edit().putBoolean(rawKey(),v).apply();
        if(v){controls.burst=1;controls.process=0;controls.streamUse=false;controls.space=null;}
    }
    private void storeProfile(){
        if(lens==null)return;
        Controls copy=controls.copy();
        copy.grade=null;
        if(copy.light)copy.setFlash(FLASH_OFF);
        profiles.put(lens.id+"/"+mode,copy);
    }
    private void loadProfile(){
        Controls prev=profiles.get(lens.id+"/"+mode);
        controls=prev==null?new Controls():prev.copy();
        if(mode==VIDEO&&movie!=null&&prev==null) {
            List<RecordingModes.Choice> choices=RecordingModes.list(lens,movie);
            RecordingModes.Choice saved=RecordingModes.persisted(choices,prefs.getString(formatKey(),""));
            if(saved!=null)saved.apply(controls);
            else if(movie.h>=3072&&!choices.isEmpty())choices.get(0).apply(controls);
        }
        if(mode==VIDEO&&controls.fpsHigh==0&&!controls.slowMotion()&&!controls.motion)lens.defaultRate(controls);
        raw=mode!=VIDEO&&prefs.getBoolean(rawKey(),false)&&lens.raw;
        if(controls.process!=0&&lens.features.input(controls.process,photo)==null)controls.process=0;
        if(controls.slowMotion()){
            List<Integer> speeds=lens.features.high.get(controls.slowSize);
            if(speeds!=null&&speeds.contains(controls.slow))movie=controls.slowSize;
            else {controls.setSlow(0);lens.defaultRate(controls);}
        }
        if(raw){controls.burst=1;controls.process=0;}
    }
    private void choose(Lens selected) {
        storeProfile();lens=selected;
        photo=savedSize(lens.photos,"photo",lens.standard);
        movie=savedSize(lens.videos,"video",lens.defaultVideo());
        if(mode==VIDEO&&movie==null)mode=PHOTO;
        loadProfile();
        restart();
    }
    private void flip() {
        if(locked()||lenses.size()<=1)return;
        int index=lenses.indexOf(lens);
        Lens target=lenses.get((index+1)%lenses.size());
        for(Lens other:lenses)if(other.front!=lens.front){target=other;break;}
        flip.animate().rotationBy(180).setDuration(230).start();
        choose(target);
    }
    private void setMode(int next) {
        if(lens==null||locked()||mode==next||next==VIDEO&&movie==null)return;
        storeProfile();
        mode=next;loadProfile();
        restart();
        if(mode==VIDEO&&!soundOn())message(controls.slowMotion()?"Slow motion · No sound":"Silent video · Tap the mic for sound");
    }
    private void toggleRaw() {
        if(locked()||lens==null||!lens.raw||mode==VIDEO)return;
        setRaw(!raw);
        message(raw?"RAW + JPEG · DNG uses the full sensor frame":"JPEG only");
        restart();
    }

    @Override public void ready() {
        ready=true;busy=false;recording=false;
        main.removeCallbacks(tick);status.setVisibility(GONE);render();
    }
    @Override public void reading(int iso,long exposure) {
        panel.reading(iso,exposure);
        if(showMeter())telemetry.setText("ISO "+iso+" · "+seconds(exposure)+(controls.aeLock?" AE":"")+(controls.awbLock?" WB":""));
    }
    @Override public void movieStats(String stats) {
        if(recording&&controls.motion)clipStats="  ·  "+stats;
    }
    @Override public void movieStarted() {
        clipStats="";
        ready=true;recording=true;busy=false;startTime=SystemClock.elapsedRealtime();
        status.setVisibility(GONE);render();tick.run();
    }
    @Override public void shotFinished() {
        busy=false;status.setVisibility(GONE);render();
    }
    @Override public void error(String why,boolean streams) {
        boolean duringVideo=mode==VIDEO&&(busy||recording)&&lens!=null&&movie!=null;
        disconnect();
        if(duringVideo&&streams&&(controls.motion||movie.h>=3072)){
            // A failed video stream can still leave the same size usable with another codec.
            controls.preview=null;controls.streamUse=false;controls.space=null;
            connect();
            if(resumed)recordingFormats(movie,true);
            return;
        }
        if(streams&&lens!=null) {
            String reason=null;
            if(mode==VIDEO&&controls.motion&&controls.preview!=null){
                controls.preview=null;message("Restoring the automatic preview size.");connect();return;
            }
            if(controls.slowMotion()||controls.hdr||controls.space!=null||controls.streamUse||
                    controls.process!=0||controls.preview!=null||controls.burst>1) {
                boolean slow=controls.slowMotion();
                controls=new Controls();
                if(mode==VIDEO) {
                    if(slow)movie=savedSize(lens.videos,"video",lens.defaultVideo());
                    lens.defaultRate(controls);
                }
                reason="Camera rejected this combination. Restored standard capture.";
            } else if(wantRaw()) {
                setRaw(false);
                reason="RAW unavailable with these settings. Switched to JPEG.";
            } else if(mode!=VIDEO&&!photo.equals(lens.safePhoto())) {
                photo=lens.safePhoto();prefs.edit().putString("photo"+lens.id,photo.toString()).apply();
                reason="Trying "+photo.mp()+" for compatibility.";
            } else if(mode==VIDEO) {
                Dim alternate=lens.defaultVideo();
                if(!alternate.equals(movie)||controls.hevc||controls.rate()!=30||controls.bitrate!=0){
                    movie=alternate;controls=new Controls();lens.defaultRate(controls);
                    prefs.edit().putString("video"+lens.id,movie.toString()).apply();
                    reason="Recording settings unavailable. Try again at "+movie.video()+".";
                }
            }
            if(reason!=null) {message(reason);connect();return;}
        }
        showStatus(why+"\nTap to retry with auto settings.",()->{controls=new Controls();restart();});
    }
    @Override public void message(String text) {
        if(isDestroyed()||!resumed)return;
        if(toast!=null)toast.cancel();
        toast=Toast.makeText(this,text,Toast.LENGTH_SHORT);toast.show();
    }

    private final Runnable timerTick=new Runnable() {
        @Override public void run() {
            if(!ready||secondsLeft<=0)return;
            if(--secondsLeft==0){render();takePhoto();}
            else {count.setText(Integer.toString(secondsLeft));main.postDelayed(this,1000);}
        }
    };
    private final Runnable tick=new Runnable() {
        @Override public void run() {
            if(!recording)return;
            time.setText((soundOn()?"●  ":controls.slowMotion()?"SLOW  ":"MUTE   ")+time(SystemClock.elapsedRealtime()-startTime)+clipStats);
            main.postDelayed(this,300);
        }
    };
    private void shoot() {
        if(engine==null||busy||!ready)return;
        if(!recording&&studio.busy()){message("Applying the color look…");return;}
        if(secondsLeft>0) {secondsLeft=0;main.removeCallbacks(timerTick);render();return;}
        panel.hide();
        if(mode==VIDEO) {
            if(recording) {
                if(SystemClock.elapsedRealtime()-startTime<850) {
                    message("Hold for one second before stopping.");return;
                }
                busy=true;engine.stop();
                showStatus("Saving video…",null);
            } else {
                busy=true;showStatus("Starting video…",null);
                sound=sound&&hasMic();
                engine.record(orientation,soundOn());
            }
            render();
        } else if(timer>0) {
            secondsLeft=timer;count.setText(Integer.toString(timer));
            main.postDelayed(timerTick,1000);render();
        } else takePhoto();
    }
    private void takePhoto() {
        if(engine==null||busy||!ready)return;
        busy=true;render();marks.capture();
        if(controls.exposure>=250000000||wantRaw())showStatus(
                controls.exposure>=250000000?"Hold steady · "+seconds(controls.exposure):"Saving RAW + JPEG…",null);
        if(controls.burst>1)showStatus("Capturing "+controls.burst+" photos…",null);
        engine.capture(orientation);
    }
    @Override public boolean onKeyDown(int key,KeyEvent event) {
        if((key==KeyEvent.KEYCODE_VOLUME_DOWN||key==KeyEvent.KEYCODE_VOLUME_UP||
                key==KeyEvent.KEYCODE_CAMERA)&&ready) {
            if(event.getRepeatCount()==0)shoot();
            return true;
        }
        return super.onKeyDown(key,event);
    }
    @Override public boolean onKeyUp(int key,KeyEvent event) {
        if(ready&&(key==KeyEvent.KEYCODE_VOLUME_UP||key==KeyEvent.KEYCODE_VOLUME_DOWN||
                   key==KeyEvent.KEYCODE_CAMERA))return true;
        return super.onKeyUp(key,event);
    }
    @Override public void onBackPressed() {
        if(recording||secondsLeft>0){shoot();return;}
        if(panel.visible()){panel.hide();return;}
        super.onBackPressed();
    }

    @Override public void saved(Uri uri,boolean video,boolean paired) {
        prefs.edit().putString("last",uri.toString()).putBoolean("lastMovie",video).apply();
        if(isDestroyed())return;
        if(paired)message("JPEG and DNG saved");
        if(video&&controls.motion){
            prefs.edit().putString("lastMotion",uri.toString()).apply();
            message("Motion JPEG saved · Tap the thumbnail to play");
        }
        showThumbnail(uri,video);
    }
    private void showThumbnail(Uri uri,boolean video) {
        last=uri;lastMovie=video;
        thumbnails.execute(()->{
            try {
                Bitmap bitmap=video&&isMotion(uri)?MovViewer.cover(this,uri):
                        getContentResolver().loadThumbnail(uri,new Size(216,216),null);
                main.post(()->{
                    if(isDestroyed()||!uri.equals(last))return;
                    thumbnail.setImageBitmap(bitmap);thumbnail.setVisibility(VISIBLE);
                });
            } catch(Exception e) {
                main.post(()->{if(uri.equals(last))thumbnail.setVisibility(GONE);});
            }
        });
    }
    private boolean isMotion(Uri uri){
        try{
            String type=getContentResolver().getType(uri);
            if("video/quicktime".equalsIgnoreCase(type)||"video/mov".equalsIgnoreCase(type))return true;
        }catch(RuntimeException ignored){}
        return uri.toString().equals(prefs.getString("lastMotion",""));
    }
    private void viewLast() {
        if(locked())return;
        if(last==null){message("Your latest photo or video will appear here.");return;}
        if(lastMovie&&isMotion(last)){
            if(viewer!=null)viewer.close();
            disconnect();
            viewer=new MovViewer(this,last,()->{viewer=null;connect();});
            viewer.open();
            return;
        }
        Intent view=new Intent(Intent.ACTION_VIEW).setDataAndType(last,lastMovie?"video/mp4":"image/jpeg")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {startActivity(view);}
        catch(Exception e) {message("Open DCIM/F6 Camera in your gallery.");}
    }

    private void dismissSheet() {if(sheet!=null){sheet.dismiss();sheet=null;}}
    private LinearLayout bottomSheet(String title,String sub) {
        dismissSheet();
        sheet=new Dialog(this,android.R.style.Theme_Material_Dialog_NoActionBar);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll=new ScrollView(this);
        scroll.setBackground(pill(0xff17181c,d(27)));
        LinearLayout content=new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(d(20),d(17),d(20),d(21));
        TextView handle=text(this,"",1,MUTED);
        handle.setBackground(pill(0xff565960,d(2)));
        LinearLayout.LayoutParams hd=new LinearLayout.LayoutParams(d(36),d(4));hd.gravity=CENTER_HORIZONTAL;
        content.addView(handle,hd);
        TextView head=text(this,title,22,PAPER);head.setGravity(START|CENTER_VERTICAL);
        content.addView(head,MATCH_PARENT,d(54));
        TextView subtitle=text(this,sub,14,MUTED);
        subtitle.setGravity(START);subtitle.setPadding(0,0,0,d(12));subtitle.setLineSpacing(d(3),1);
        content.addView(subtitle,MATCH_PARENT,WRAP_CONTENT);
        scroll.addView(content,MATCH_PARENT,WRAP_CONTENT);
        sheet.setContentView(scroll);
        Window window=sheet.getWindow();
        window.setGravity(BOTTOM);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setDimAmount(.54f);
        sheet.setCanceledOnTouchOutside(true);
        sheet.show();
        int width=Math.min(d(500),getResources().getDisplayMetrics().widthPixels);
        window.setLayout(width,WRAP_CONTENT);
        return content;
    }
    private void option(LinearLayout root,String name,String detail,boolean selected,Runnable action) {
        LinearLayout item=row();
        item.setPadding(d(14),0,d(14),0);
        item.setBackground(press(selected?0x23ffda44:SLATE,d(16)));
        TextView left=text(this,name,15,selected?GOLD:PAPER);
        TextView right=text(this,detail,13,selected?GOLD:MUTED);
        left.setGravity(START|CENTER_VERTICAL);right.setGravity(END|CENTER_VERTICAL);
        left.setSingleLine();right.setSingleLine();left.setAutoSizeTextTypeUniformWithConfiguration(10,15,1,2);
        right.setAutoSizeTextTypeUniformWithConfiguration(10,13,1,2);
        item.addView(left,new LinearLayout.LayoutParams(0,d(52),1));
        item.addView(right,new LinearLayout.LayoutParams(0,d(52),1.12f));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(MATCH_PARENT,d(52));
        lp.bottomMargin=d(6);root.addView(item,lp);
        item.setOnClickListener(v->{dismissSheet();action.run();});
        item.setFocusable(true);
    }
    private void closeButton(LinearLayout menu) {
        TextView done=text(this,"Done",15,GOLD);done.setBackground(press(0,d(22)));
        done.setOnClickListener(v->dismissSheet());
        menu.addView(done,MATCH_PARENT,d(48));
    }
    private void selectLens() {
        LinearLayout list=bottomSheet("Choose a lens","Cameras available to apps on this phone");
        for(Lens candidate:lenses)option(list,candidate.label,"ID "+candidate.id+"   ·   "+candidate.photos.get(0).mp(),
                lens==candidate,()->choose(candidate));
        closeButton(list);
    }

    private void section(LinearLayout menu,String name){
        TextView label=text(this,name,11,GOLD);
        label.setGravity(START|CENTER_VERTICAL);label.setLetterSpacing(.11f);
        label.setPadding(d(4),d(4),0,0);menu.addView(label,MATCH_PARENT,d(36));
    }
    private void note(LinearLayout menu,String detail) {
        TextView t=text(this,detail,14,MUTED);
        t.setTypeface(Typeface.DEFAULT);t.setGravity(START);t.setLineSpacing(d(4),1);
        t.setPadding(d(4),d(6),d(4),d(12));
        menu.addView(t,MATCH_PARENT,WRAP_CONTENT);
    }
    private void back(LinearLayout list){
        option(list,"‹   Options","F6 Camera",false,this::options);
    }
    private void pick(LinearLayout list,String title,String detail,boolean selected,Runnable fn){
        option(list,title,(selected?"✓   ":"")+detail,selected,fn);
    }
    private void change(LinearLayout list,String title,boolean on,Runnable fn){
        option(list,title,on?"On":"Off",on,fn);
    }
    private String flashLabel(){
        switch(controls.flash){
            case FLASH_AUTO:return "Auto";
            case FLASH_ON:return "Always";
            case TORCH:return "Torch";
            default:return "Off";
        }
    }
    private void flashMenu(){
        if(lens==null||!lens.torch||locked())return;
        LinearLayout list=bottomSheet("Flash","Automatic flash uses auto exposure. Torch stays on while the camera is open.");
        String[] names={"Off","Auto","Always","Torch"};
        String[] descriptions={"Ambient light","When needed","Every photo","Continuous light"};
        for(int i=0;i<4;i++){
            if(i==FLASH_AUTO&&!lens.features.autoFlash||i==FLASH_ON&&!lens.features.alwaysFlash)continue;
            final int v=i;
            pick(list,names[i],descriptions[i],controls.flash==v,()->{controls.setFlash(v);apply();});
        }
        closeButton(list);
    }
    private String rateLabel(){
        if(controls.motion)return "Variable fps";
        if(controls.slowMotion())return controls.slow+" fps · Slow";
        if(controls.fpsHigh==0)return "Auto";
        return range(controls.fpsLow,controls.fpsHigh);
    }
    private String codecLabel() {return controls.motion?"Motion JPEG":controls.hdr?"HLG10 · HEVC":controls.hevc?"HEVC":"H.264";}
    private String processLabel() {
        if(controls.process==ImageFormat.PRIVATE)return "Private";
        if(controls.process==ImageFormat.YUV_420_888)return "YUV";
        return "Direct";
    }
    private String stabilizer(){
        switch(controls.stabilization) {
            case ST_AUTO:return "Auto";
            case ST_OPTICAL:return "Optical";
            case ST_VIDEO:return "Video";
            default:return "Off";
        }
    }
    private String focusLabel(){
        if(controls.focus>=0)return controls.focus==0?"Infinity":"Manual";
        if(controls.af==AF_MACRO)return "Macro";
        if(controls.af==AF_SINGLE)return "Single";
        if(controls.af==AF_VIDEO)return "Continuous video";
        if(controls.af==AF_PHOTO)return "Continuous photo";
        return lens.autoFocus||lens.continuous?"Auto":lens.focusMax>0?"Default":"Fixed";
    }
    private String wbName(int v){
        switch(v) {
            case CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT:return "Incandescent";
            case CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT:return "Fluorescent";
            case CaptureRequest.CONTROL_AWB_MODE_WARM_FLUORESCENT:return "Warm fluorescent";
            case CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT:return "Daylight";
            case CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT:return "Cloudy";
            case CaptureRequest.CONTROL_AWB_MODE_TWILIGHT:return "Twilight";
            case CaptureRequest.CONTROL_AWB_MODE_SHADE:return "Shade";
            default:return "Auto";
        }
    }
    private String balance(){
        return controls.kelvin>0?controls.kelvin+" K":wbName(lens.white.get(controls.wb));
    }
    private void options(){
        if(lens==null||locked())return;
        boolean video=mode==VIDEO;
        Features f=lens.features;
        LinearLayout list=bottomSheet("F6 Camera",lens.label+"  ·  Camera2 "+lens.level+"  ·  "+(video?"Video":mode==PRO?"Pro":"Photo"));
        if(lenses.size()>1)option(list,"Lens",lens.label+"   ›",false,this::selectLens);
        option(list,"Color & LUTs",studio.status()+"   ›",controls.activeGrade()!=null,this::openColors);
        option(list,video?"Video size":"Photo size",output()+"   ›",false,this::sizes);
        if(video){
            option(list,"Frame rate",rateLabel()+"   ›",false,this::frameRates);
            option(list,"Recording",codecLabel()+"   ›",controls.hdr,this::videoOptions);
            if(!f.high.isEmpty())option(list,"Slow motion",controls.slowMotion()?rateLabel():"Off   ›",controls.slowMotion(),this::slowMotion);
        } else {
            option(list,"Capture",wantRaw()?"RAW + JPEG":controls.burst>1?controls.burst+" photos":"JPEG · "+controls.quality+"%   ›",false,this::photoOptions);
            if(lens.torch)option(list,"Flash",flashLabel()+"   ›",controls.flash!=0,this::flashMenu);
        }
        if(!controls.slowMotion()){
            section(list,"CONTROLS");
            option(list,"Exposure & focus",focusLabel()+"   ›",false,this::exposureMenu);
            option(list,"White balance",balance()+"   ›",false,this::whiteMenu);
            if(lens.ois||video&&lens.eis&&!controls.motion)option(list,"Stabilization",stabilizer()+"   ›",false,this::stabilization);
            option(list,"Image processing","Detail & tone   ›",false,this::processing);
            option(list,"Advanced","Camera2   ›",false,this::advanced);
        }
        section(list,"CAMERA");
        option(list,"Camera details","Lens "+lens.id+"   ›",false,this::details);
        option(list,"Reset this mode","Defaults",false,()->{
            controls=new Controls();timer=0;
            if(video) {movie=lens.defaultVideo();lens.defaultRate(controls);}
            else {photo=lens.standard;setRaw(false);}
            prefs.edit().remove((video?"video":"photo")+lens.id).apply();
            if(video)prefs.edit().remove(formatKey()).apply();
            restart();
        });
        closeButton(list);
    }
    private String formatKey(){return "videoMode/"+lens.id;}
    private void saveVideoChoice(){
        if(mode!=VIDEO||controls.slowMotion()||movie==null)return;
        String key="";
        for(RecordingModes.Choice choice:RecordingModes.list(lens,movie))if(choice.matches(controls)){
            key=choice.key();break;
        }
        prefs.edit().putString("video"+lens.id,movie.toString()).putString(formatKey(),key).apply();
    }
    private void chooseRecording(RecordingModes.Choice choice){
        movie=choice.size;
        choice.apply(controls);
        saveVideoChoice();restart();
        message(choice.codec==RecordingModes.JPEG?movie+" · Motion JPEG · Variable fps":
                movie+" · "+choice.name()+" · "+rateLabel());
    }
    private void recordingFormats(Dim size,boolean retry){
        if(lens==null||locked())return;
        List<RecordingModes.Choice> choices=RecordingModes.list(lens,size);
        boolean hasMp4=false,hasMov=false;
        for(RecordingModes.Choice c:choices){
            if(c.codec==RecordingModes.JPEG)hasMov=true;else hasMp4=true;
        }
        String intro=size+"  ·  "+aspect(size)+"  ·  "+lens.label;
        if(retry)intro+="\nThe last recording setup failed. Choose another format or size.";
        else if(!hasMp4)intro+="\nThe phone reports no compatible MP4 encoder at this size.";
        LinearLayout list=bottomSheet(size.video()+" recording",intro);
        if(hasMp4){
            section(list,"MP4");
            for(RecordingModes.Choice choice:choices){
                if(choice.codec==RecordingModes.JPEG)continue;
                pick(list,choice.name(),range(choice.low,choice.high),size.equals(movie)&&choice.matches(controls),
                        ()->chooseRecording(choice));
            }
        }
        if(hasMov){
            section(list,"FULL RESOLUTION  ·  MOV");
            for(RecordingModes.Choice choice:choices)if(choice.codec==RecordingModes.JPEG)
                pick(list,"Motion JPEG","Variable fps",size.equals(movie)&&controls.motion,()->chooseRecording(choice));
            note(list,"Uses full-size camera frames. Motion can look less smooth and files can be large. Tap the thumbnail to play your last clip here.");
        }
        if(choices.isEmpty())note(list,"No recording format is available at this size.");
        option(list,"‹   Other sizes","Video",false,this::sizes);
        closeButton(list);
    }
    private void chooseVideoSize(Dim size){
        List<RecordingModes.Choice> formats=RecordingModes.list(lens,size);
        RecordingModes.Choice direct=RecordingModes.direct(formats,controls);
        if(size.h>=3072||direct==null)recordingFormats(size,false);
        else chooseRecording(direct);
    }

    private void sizes() {
        if(lens==null||locked())return;
        boolean video=mode==VIDEO;
        String description=video?codecLabel()+"  ·  "+rateLabel()+"\nSelect 3072p 4:3 for 4096 × 3072. Formats depend on the camera and encoder.":
                "JPEG  ·  "+lens.label+" camera"+(wantRaw()?"\nDNG stays at "+lens.rawSize+".":"");
        if(video&&!lens.videos.contains(new Dim(4096,3072)))description=codecLabel()+"  ·  "+rateLabel();
        LinearLayout list=bottomSheet(video?"Video size":"Photo size",description);
        List<Dim> choices=video?lens.videos:lens.photos;
        for(Dim size:choices) {
            boolean checked=output().equals(size);
            String name=(video?size.video():size.area()<1000000?size.area()/1000+" kpx":size.mp())+"   "+aspect(size);
            pick(list,name,size.toString(),checked,()->{
                if(video) {chooseVideoSize(size);return;}
                else {
                    photo=size;
                    if(controls.process!=0&&lens.features.input(controls.process,size)==null){
                        controls.process(0);message("Using direct capture at this size.");
                    }
                }
                prefs.edit().putString((video?"video":"photo")+lens.id,size.toString()).apply();
                restart();
            });
        }
        back(list);
    }
    private void previewSizes(){
        LinearLayout list=bottomSheet("Preview size","Match the output aspect ratio for accurate framing. Larger previews require more processing.");
        Dim best=preview(lens.previews,output());
        pick(list,"Auto",best.toString(),controls.preview==null,()->{controls.preview=null;restart();});
        for(Dim size:lens.previews)pick(list,size.toString(),aspect(size),size.equals(controls.preview),()->{
            controls.preview=size;restart();
        });
        back(list);
    }
    private void frameRates(){
        if(lens==null||locked())return;
        if(mode==VIDEO&&(controls.motion||movie.h>=3072)){recordingFormats(movie,false);return;}
        LinearLayout list=bottomSheet("Frame rate",mode==VIDEO?"The recorder targets the upper value. Variable rates let the camera use longer exposures in dim light.":"This sets the auto exposure range for the viewfinder. Manual exposure overrides it.");
        if(mode!=VIDEO)pick(list,"Auto","Camera default",controls.fpsHigh==0,()->{controls.fpsLow=controls.fpsHigh=0;apply();});
        for(Range<Integer> r:lens.features.rates){
            int low=r.getLower(), high=r.getUpper();
            boolean active=!controls.slowMotion()&&low==controls.fpsLow&&high==controls.fpsHigh;
            pick(list,range(low,high),low==high?"Fixed":"Variable",active,()->{
                if(mode==VIDEO&&!lens.features.encoder(movie,high,controls.hevc,controls.hdr)){
                    recordingFormats(movie,false);return;
                }
                boolean wasSlow=controls.slowMotion();
                controls.setSlow(0);controls.fpsLow=low;controls.fpsHigh=high;
                if(mode==VIDEO&&controls.manual())controls.exposure=Math.min(controls.exposure,1000000000L/high);
                saveVideoChoice();if(wasSlow)restart();else apply();
            });
        }
        if(mode==VIDEO&&!lens.features.high.isEmpty())option(list,"Slow motion","High speed   ›",controls.slowMotion(),this::slowMotion);
        back(list);
    }
    private void slowMotion(){
        LinearLayout list=bottomSheet("Slow motion","Silent capture with 30 fps playback. Each size and speed is reported by this camera. Slow motion uses automatic focus and exposure.");
        pick(list,"Off","Normal video",!controls.slowMotion(),()->{
            if(controls.slowMotion()){
                    movie=savedSize(lens.videos,"video",lens.defaultVideo());
                    profiles.remove(lens.id+"/"+mode);loadProfile();restart();
                }
        });
        for(Map.Entry<Dim,List<Integer>> pair:lens.features.high.entrySet()){
            Dim size=pair.getKey();
            for(int rate:pair.getValue()){
                pick(list,size.toString(),rate+" fps  ·  "+tidy(rate/30.)+"×",size.equals(movie)&&controls.slow==rate,()->{
                    boolean avc=lens.features.encoder(size,rate,false,false);
                    boolean hevc=lens.features.encoder(size,rate,true,false);
                    if(!avc&&!hevc){message("No encoder for "+size+" at "+rate+" fps.");return;}
                    controls.setSlow(rate);controls.slowSize=size;controls.hevc=!avc;
                    movie=size;restart();message(rate+" fps slow motion · Silent");
                });
            }
        }
        back(list);
    }
    private void videoOptions(){
        LinearLayout list=bottomSheet("Recording",movie+"  ·  "+rateLabel()+(controls.motion?"  ·  MOV":"  ·  MP4"));
        if(controls.motion){
            change(list,"Microphone",sound,this::toggleMic);
            option(list,"Format","Motion JPEG   ›",false,()->recordingFormats(movie,false));
            section(list,"JPEG FRAME QUALITY");
            for(int q:new int[]{70,80,85,90,95})pick(list,q+"%",q==85?"Default":q<85?"Smaller file":"Higher quality",
                    controls.motionQuality==q,()->{controls.motionQuality=q;apply();});
            note(list,"Motion JPEG writes frames at the speed supplied by Camera2. Make sure you have plenty of free space.");
            back(list);return;
        }
        if(!controls.slowMotion())change(list,"Microphone",sound,this::toggleMic);
        else note(list,"Slow motion records without sound.");
        section(list,"FORMAT");
        if(movie.h>=3072&&!controls.slowMotion())option(list,"All formats","MP4 / MOV   ›",false,()->recordingFormats(movie,false));
        for(int i=0;i<3;i++){
            boolean hdr=i==2,hevc=i>0;
            if(hdr&&(!lens.features.hlg||controls.slowMotion()))continue;
            String label=hdr?"HEVC · HLG10":hevc?"HEVC":"H.264";
            pick(list,label,hdr?"10-bit HDR":"8-bit SDR",hevc==controls.hevc&&hdr==controls.hdr,()->{
                if(!lens.features.encoder(movie,controls.rate(),hevc,hdr)){
                    message("Encoder unavailable. Try 1080p at 30 fps.");return;
                }
                controls.setHdr(hdr);controls.hevc=hevc;saveVideoChoice();restart();
            });
        }
        section(list,"BITRATE");
        pick(list,"Automatic","Adapt to size",controls.bitrate==0,()->{controls.bitrate=0;apply();});
        for(int n:new int[]{4,8,12,18,24,35,50,75,100})pick(list,n+" Mbps","Manual",controls.bitrate==n,()->{controls.bitrate=n;apply();});
        note(list,"High bitrates and 10-bit video depend on the hardware encoder. Use Automatic if recording fails.");
        back(list);
    }
    private void photoOptions(){
        LinearLayout list=bottomSheet("Photo capture",photo+"  ·  "+aspect(photo)+"\nBurst and reprocessing use JPEG. RAW saves a DNG and JPEG together.");
        if(lens.raw)change(list,"RAW + JPEG",wantRaw(),this::toggleRaw);
        option(list,"Self-timer",timer==0?"Off":timer+" seconds",timer>0,()->{
            LinearLayout picker=bottomSheet("Self-timer","Press the shutter again to cancel the countdown.");
            for(int n:new int[]{0,3,5,10})pick(picker,n==0?"Off":n+" seconds","",timer==n,()->{timer=n;render();});
            back(picker);
        });
        if(lens.features.burst){
            section(list,"BURST");
            for(int n:new int[]{1,3,5,10})pick(list,n==1?"Single shot":n+" photos",n==1?"Normal":"JPEG burst",controls.burst==n,()->{
                boolean recreate=n>1&&(wantRaw()||controls.process!=0);
                if(n>1)setRaw(false);
                controls.setBurst(n);
                if(recreate)restart();else apply();
            });
        }
        section(list,"JPEG QUALITY");
        for(int n:new int[]{85,90,95,97,100})pick(list,n+"%",n==97?"Default":n==100?"Largest files":"JPEG",controls.quality==n,()->{
            controls.quality=n;apply();
        });
        back(list);
    }

    private void reveal(int key){
        if(mode!=PRO)controls.videoPro=true;
        panel.attach(lens,controls,true,mode==VIDEO);panel.show(key);apply();
    }
    private void exposureMenu(){
        Features f=lens.features;
        LinearLayout list=bottomSheet("Exposure & focus",lens.label+"  ·  "+(lens.manual?
                "ISO "+lens.isoMin+"–"+lens.isoMax+"  ·  "+seconds(lens.speedMin)+" to "+seconds(lens.speedMax):"Auto exposure"));
        if(mode!=PRO)change(list,"Pro sliders",controls.videoPro,()->{
            controls.videoPro=!controls.videoPro;
            if(!controls.videoPro){controls.autoExposure();controls.focus=-1;controls.af=AF_DEFAULT;}
            panel.attach(lens,controls,controls.videoPro,mode==VIDEO);apply();
        });
        option(list,"Auto exposure",controls.manual()?"Restore auto":"Active",!controls.manual(),()->{
            controls.autoExposure();apply();
        });
        if(lens.manual){
            option(list,"ISO",controls.manual()?controls.iso+"   ›":"Auto   ›",false,()->reveal(ProPanel.ISO));
            option(list,"Shutter speed",seconds(controls.exposure)+"   ›",false,()->reveal(ProPanel.SHUTTER));
        }
        if(f.aeLock)change(list,"AE lock",controls.aeLock,()->{
            boolean next=!controls.aeLock;
            if(next&&controls.manual())controls.autoExposure();
            if(next&&controls.flashAE())controls.setFlash(FLASH_OFF);
            controls.aeLock=next;apply();message(next?"Exposure locked":"Auto exposure unlocked");
        });
        if(lens.evMax>lens.evMin){
            option(list,"Compensation",ev(controls.ev*lens.evStep)+" EV   ›",controls.ev!=0,()->{
                if(controls.manual())controls.autoExposure();
                controls.aeLock=false;apply();panel.show(ProPanel.EV);
            });
            note(list,ev(lens.evMin*lens.evStep)+" to "+ev(lens.evMax*lens.evStep)+" EV  ·  "+f.evFraction+" EV steps");
        }
        if(mode!=VIDEO)option(list,"Preview rate",rateLabel()+"   ›",false,this::frameRates);
        section(list,"FOCUS");
        if(lens.autoFocus||lens.continuous||lens.continuousVideo||lens.focusMax>0) {
            pick(list,"Default","Automatic",controls.af==AF_DEFAULT&&controls.focus<0,()->setFocus(AF_DEFAULT));
            if(lens.autoFocus)pick(list,"Single autofocus","Tap or capture",controls.af==AF_SINGLE,()->setFocus(AF_SINGLE));
            if(f.macro)pick(list,"Macro","Close subjects",controls.af==AF_MACRO,()->setFocus(AF_MACRO));
            if(lens.continuous)pick(list,"Continuous","Photo",controls.af==AF_PHOTO,()->setFocus(AF_PHOTO));
            if(lens.continuousVideo)pick(list,"Continuous","Video",controls.af==AF_VIDEO,()->setFocus(AF_VIDEO));
            if(lens.focusMax>0) {
                option(list,"Manual focus","Far to near   ›",controls.focus>=0,()->reveal(ProPanel.FOCUS));
                option(list,"Infinity","Far limit",controls.focus==0,()->{controls.af=AF_OFF;controls.focus=0;apply();});
            }
        }else note(list,"Autofocus is off. This lens exposes no adjustable focus distance. You can still tap the preview to meter.");
        if(!lens.autoFocus&&!lens.continuous&&lens.focusMax>0)note(list,"This camera reports no autofocus. Manual adjustment uses its advertised focus-distance range.");
        if(mode==VIDEO)note(list,"Shutter time is limited to one video frame. Selecting manual ISO or shutter sets both.");
        back(list);
    }
    private void setFocus(int af) {
        controls.af=af;controls.focus=-1;
        apply();
        if((af==AF_SINGLE||af==AF_MACRO)&&engine!=null)engine.focus(.5f,.5f);
    }
    private void whiteMenu(){
        LinearLayout list=bottomSheet("White balance",lens.label+"  ·  "+balance());
        if(lens.features.awbLock)change(list,"AWB lock",controls.awbLock,()->{
            boolean next=!controls.awbLock;
            controls.setWB(0,0);controls.awbLock=next;
            apply();message(next?"Auto white balance locked":"White balance unlocked");
        });
        section(list,"PRESETS");
        for(int i=0;i<lens.white.size();i++) {
            final int index=i;
            pick(list,wbName(lens.white.get(i)),i==0?"Automatic":"Preset",controls.wb==i&&controls.kelvin==0,()->{
                controls.setWB(index,0);apply();
            });
        }
        if(lens.features.manualWhite) {
            section(list,"MANUAL");
            option(list,"Temperature","2000–10000 K   ›",controls.kelvin>0,()->{
                if(controls.kelvin==0)controls.setWB(0,5500);
                reveal(ProPanel.WHITE);
            });
            note(list,"Manual white balance turns AWB off. The slider uses approximate color temperatures in 100 K steps after the presets.");
        }
        back(list);
    }
    private void stabilization(){
        LinearLayout list=bottomSheet("Stabilization","Auto prefers video stabilization while recording and optical stabilization for photos when available.");
        String[] titles={"Auto","Off","Optical","Video"};
        String[] hints={"Camera default","No stabilization","OIS","Electronic"};
        for(int i=0;i<4;i++){
            if(i==ST_OPTICAL&&!lens.ois||i==ST_VIDEO&&(!lens.eis||mode!=VIDEO||controls.motion))continue;
            final int st=i;
            pick(list,titles[i],hints[i],controls.stabilization==i,()->{controls.stabilization=st;apply();});
        }
        back(list);
    }
    private static String tuning(int type,int value){
        if(value==-1)return "Camera default";
        if(type==5){
            switch(value) {
                case 0:return "Contrast curve";
                case 1:return "Fast";
                case 2:return "High quality";
                case 3:return "Gamma 2.2";
                case 4:return "sRGB";
            }
        }
        switch(value){
            case 0:return "Off";
            case 1:return "Fast";
            case 2:return "High quality";
            case 3:return type==0?"Minimal":"Zero shutter lag";
            case 4:return "Zero shutter lag";
            default:return "Mode "+value;
        }
    }
    private void tune(LinearLayout list,String title,int type,int[] values,int selected,IntConsumer setter){
        if(values.length==0)return;
        option(list,title,tuning(type,selected)+"   ›",selected!=-1,()->{
            LinearLayout menu=bottomSheet(title,"Available on the "+lens.label.toLowerCase(java.util.Locale.ROOT)+" camera");
            pick(menu,"Camera default","Auto",selected==-1,()->{setter.accept(-1);apply();});
            for(int value:values) {
                if(type==5&&value==0&&lens.features.maxTone<6)continue;
                pick(menu,tuning(type,value),"",selected==value,()->{setter.accept(value);apply();});
            }
            option(menu,"‹   Processing","",false,this::processing);
        });
    }
    private void processing(){
        LinearLayout list=bottomSheet("Image processing","These settings affect the preview and processed output. Raw sensor data stays unchanged.");
        Features f=lens.features;
        tune(list,"Noise reduction",0,f.noise,controls.noise,v->controls.noise=v);
        tune(list,"Sharpening",1,f.edge,controls.edge,v->controls.edge=v);
        tune(list,"Hot pixels",2,f.hot,controls.hot,v->controls.hot=v);
        tune(list,"Lens shading",3,f.shade,controls.shade,v->controls.shade=v);
        tune(list,"Color fringing",4,f.aberration,controls.aberration,v->controls.aberration=v);
        if(!controls.hdr)tune(list,"Tone mapping",5,f.tone,controls.tone,v->controls.tone=v);
        option(list,"Reset processing","Camera defaults",false,()->{
            controls.noise=controls.edge=controls.hot=controls.shade=controls.aberration=controls.tone=-1;
            apply();
        });
        back(list);
    }
    private void advanced(){
        Features f=lens.features;
        LinearLayout list=bottomSheet("Camera2 settings","These options depend on the combination of lens, size and output format.");
        option(list,"Preview size",(controls.preview==null?"Auto":controls.preview.toString())+"   ›",controls.preview!=null,this::previewSizes);
        change(list,"Live ISO & shutter",showMeter(),()->{
            if(controls.videoPro||mode==PRO){message("Live values stay on with Pro controls.");return;}
            controls.info=!controls.info;render();
        });
        if(mode!=VIDEO&&!f.inputs.isEmpty())option(list,"Reprocessing",processLabel()+"   ›",controls.process!=0,this::reprocessMenu);
        if(!wantRaw()&&controls.process==0&&!controls.motion){
            if(f.stream&&!f.uses.isEmpty()&&!controls.hdr)change(list,"Stream use cases",controls.streamUse,()->{
                controls.streamUse=!controls.streamUse;restart();
            });
            if(f.color&&!f.spaces(mode==VIDEO,controls.hdr).isEmpty())option(list,"Color space",
                    (controls.space==null?"Default":controls.space)+"   ›",controls.space!=null,()->{
                LinearLayout spaces=bottomSheet("Color space","Profiles shared by the active preview and output formats.");
                pick(spaces,"Default","Automatic",controls.space==null,()->{controls.space=null;restart();});
                for(String space:f.spaces(mode==VIDEO,controls.hdr))
                    pick(spaces,space.replace('_',' '),"Camera2",space.equals(controls.space),()->{controls.space=space;restart();});
                back(spaces);
            });
            note(list,"Stream use cases tell the camera which output is the preview, still image or video. Set color space to Default if a combination fails.");
        }else if(controls.motion)note(list,"Motion JPEG uses the standard camera color profile.");
        else note(list,"Direct JPEG capture enables additional stream and color options.");
        option(list,"Camera details","Capabilities   ›",false,this::details);
        back(list);
    }
    private void reprocessMenu(){
        LinearLayout list=bottomSheet("Reprocessing","The camera captures one intermediate frame, then processes it into a JPEG. Enabling this turns off RAW, burst and custom stream settings.");
        pick(list,"Direct","Standard JPEG",controls.process==0,()->{controls.process(0);restart();});
        for(int format:new int[]{ImageFormat.YUV_420_888,ImageFormat.PRIVATE}) {
            if(!lens.features.inputs.containsKey(format))continue;
            Dim d=lens.features.input(format,photo);
            String name=format==ImageFormat.PRIVATE?"Private buffer":"YUV 4:2:0";
            if(d==null){note(list,name+" needs a compatible photo size.");continue;}
            pick(list,name,d.toString(),controls.process==format,()->{
                setRaw(false);controls.process(format);restart();
            });
        }
        back(list);
    }
    private void details(){
        Features f=lens.features;
        LinearLayout list=bottomSheet("Camera details",Build.MODEL+"  ·  Android "+Build.VERSION.RELEASE+"  ·  API "+Build.VERSION.SDK_INT+"\n"+lens.label+"  ·  ID "+lens.id+"  ·  Camera2 "+lens.level);
        section(list,"CAPTURE");
        note(list,"JPEG up to "+lens.photos.get(0)+"  ·  "+lens.photos.get(0).mp()+
                "\nRAW   "+(lens.raw?lens.rawSize+" DNG":"Unavailable")+
                "\nZoom   "+tidy(lens.zoomMin)+"× to "+tidy(lens.zoomMax)+"×"+
                "\nFocus   "+focusLabel()+(f.macro?"  ·  Macro":"")+
                "\nStabilization   "+(lens.ois?"Optical  ":"")+(lens.eis?"Video":"")+
                "\nWhite balance   "+lens.white.size()+" presets"+(f.manualWhite?" + Manual":"")+
                (lens.manual?"\nISO   "+lens.isoMin+" to "+lens.isoMax+"\nShutter   "+seconds(lens.speedMin)+" to "+seconds(lens.speedMax):"")+
                "\nExposure   "+ev(lens.evMin*lens.evStep)+" to "+ev(lens.evMax*lens.evStep)+" EV  ·  "+f.evFraction+" steps");
        section(list,"STREAMS");
        StringBuilder text=new StringBuilder(lens.photos.size()+" photo sizes  ·  "+lens.previews.size()+" previews\n"+
                lens.videos.size()+" video sizes  ·  "+(f.hlg?"HLG10 available":"SDR"));
        for(Range<Integer> rate:f.rates)text.append("\n").append(range(rate.getLower(),rate.getUpper()));
        for(Map.Entry<Dim,List<Integer>> pair:f.high.entrySet())text.append("\n").append(pair.getKey()).append("   ").append(pair.getValue()).append(" fps");
        if(f.inputs.containsKey(ImageFormat.YUV_420_888))text.append("\nYUV reprocessing");
        if(f.inputs.containsKey(ImageFormat.PRIVATE))text.append("\nPrivate reprocessing");
        if(f.color)text.append("\nColor space profiles");
        if(f.stream)text.append("\nStream use cases");
        note(list,text.toString());
        section(list,"QUICK GUIDE");
        note(list,"Tap to meter or focus, pinch to zoom and swipe to change modes. Volume keys also operate the shutter.\n\nIn Pro, setting ISO or shutter locks both. Tap Auto on either slider to restore automatic exposure. Long exposures use a faster preview.\n\nCaptures save to DCIM/F6 Camera. Microphone access is optional.");
        back(list);
    }
}
