package in.f6.camera;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.util.Log;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntConsumer;

import static android.view.Gravity.*;
import static android.view.View.*;
import static android.view.ViewGroup.LayoutParams.*;
import static in.f6.camera.CameraViews.*;

/** Color controls stay global when the camera or capture mode changes. */
final class ColorStudio {
    static final int IMPORT=172,EXPORT=173;
    private final MainActivity host;
    private final SharedPreferences prefs;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final TextureView texture;
    private final Histogram histogram;
    private final File folder;
    private final TreeMap<String,String> library=new TreeMap<>(Collections.reverseOrder());
    private final boolean supportsLive=Build.VERSION.SDK_INT>=33;
    private LiveLook live;
    private Controls controls;
    private Cube custom;
    private String id="";
    private Grade grade,exportGrade;
    private String exportName;
    private int look,amount,contrast,saturation,warmth,zebra,tab;
    private boolean peak,hist,keep,comparing,failed,loading,processing;
    private volatile int generation;
    private Dialog dialog;
    private LinearLayout content;
    private TextView current;
    private final TextView[] tabs=new TextView[4];
    private int[] thumbnail;
    private final ArrayList<TextView> tiles=new ArrayList<>();
    private final ArrayList<ImageView> frames=new ArrayList<>();
    private static final String[] TITLES={"Looks","Adjust","My LUTs","Tools"};
    private int d(float v){return dp(host,v);}
    private LinearLayout strip(){LinearLayout l=new LinearLayout(host);l.setGravity(CENTER);return l;}
    private LinearLayout column(){LinearLayout l=new LinearLayout(host);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout.LayoutParams weight(int height){return new LinearLayout.LayoutParams(0,d(height),1);}
    private TextView label(String text,int size,int color){
        TextView t=text(host,text,size,color);t.setSingleLine();t.setEllipsize(TextUtils.TruncateAt.END);return t;
    }
    private TextView button(String title,int color,Runnable action){
        TextView t=label(title,13,color);t.setBackground(press(SLATE,d(15)));
        t.setPadding(d(5),0,d(5),0);t.setOnClickListener(v->action.run());
        t.setAutoSizeTextTypeUniformWithConfiguration(10,13,1,2);return t;
    }
    private void note(LinearLayout row,String message){
        TextView t=text(host,message,12,MUTED);t.setGravity(START);
        t.setPadding(d(4),d(7),d(4),d(7));t.setLineSpacing(d(2),1);
        row.addView(t,MATCH_PARENT,WRAP_CONTENT);
    }
    private static void gap(LinearLayout l,int px){l.addView(new Space(l.getContext()),px,px);}

    ColorStudio(MainActivity activity,TextureView texture,Histogram histogram){
        host=activity;this.texture=texture;this.histogram=histogram;
        prefs=host.getSharedPreferences("colors",Context.MODE_PRIVATE);
        folder=new File(host.getFilesDir(),"luts");
        for(Map.Entry<String,?> item:prefs.getAll().entrySet()){
            String key=item.getKey();
            if(key.matches("lut/[0-9a-f-]{36}")&&item.getValue() instanceof String)
                library.put(key.substring(4),(String)item.getValue());
        }
        look=prefs.getInt("look",0);
        if(look<0||look>=Grade.NAMES.length)look=0;
        amount=prefs.getInt("amount",100);contrast=prefs.getInt("contrast",0);
        saturation=prefs.getInt("sat",0);warmth=prefs.getInt("warmth",0);
        keep=prefs.getBoolean("keep",false);hist=prefs.getBoolean("hist",false);
        zebra=prefs.getInt("zebra",0);peak=prefs.getBoolean("peak",false);
        String selected=prefs.getString("id","");
        if(library.containsKey(selected))load(selected,true);
        else bake();
    }
    boolean busy(){return loading||processing;}
    void bind(Controls c){
        controls=c;c.grade=grade;c.keepOriginal=keep;
        updateView();
    }
    String title(){
        if(!id.isEmpty())return library.getOrDefault(id,"Custom LUT");
        return look==0&&(contrast!=0||saturation!=0||warmth!=0)?"Custom":Grade.NAMES[look];
    }
    String status(){
        if(loading)return "Loading…";
        if(controls!=null&&!controls.colorAllowed())return "Paused";
        return grade==null?"Original":title()+" · "+amount+"%";
    }
    String badge(){
        if(loading)return "LUT  …";
        if(controls==null||!controls.colorAllowed())return "LUT  paused";
        if(grade==null)return "LUT   ▾";
        return "LUT   "+title()+"  "+amount+"%";
    }
    void frame(){
        if(controls!=null&&hist)histogram.update(texture,comparing?null:controls.activeGrade());
    }
    private void updateView(){
        if(controls==null)return;
        boolean allowed=controls.colorAllowed();
        histogram.setVisibility(hist&&allowed&&!comparing?VISIBLE:GONE);
        if(!supportsLive||failed)return;
        try{
            if(live==null)live=new LiveLook();
            boolean on=allowed&&!comparing;
            live.set(texture,on?grade:null,on?zebra:0,on&&peak);
        }catch(RuntimeException|LinkageError error){
            failed=true;texture.setRenderEffect(null);
            Log.w("F6Camera","Live preview",error);
            host.message("Live color unavailable. The look still applies when saving.");
        }
    }
    private void save(){
        prefs.edit().putInt("look",look).putString("id",id).putInt("amount",amount)
                .putInt("contrast",contrast).putInt("sat",saturation).putInt("warmth",warmth)
                .putBoolean("keep",keep).putBoolean("hist",hist).putInt("zebra",zebra).putBoolean("peak",peak).apply();
    }
    private void bake(){
        final int ticket=++generation;
        final int recipe=look,a=amount,c=contrast,s=saturation,w=warmth;
        final Cube src=custom;
        processing=true;
        refreshLabel();
        io.execute(()->{
            if(generation!=ticket)return;
            Grade baked=Grade.bake(recipe,src,a,c,s,w);
            ui.post(()->{
                if(host.isDestroyed()||ticket!=generation)return;
                grade=baked;processing=false;save();
                host.colorChanged();
                refreshLabel();
            });
        });
    }
    private void choose(int which){
        if(loading)return;
        look=which;id="";custom=null;
        if(which==0||amount==0)amount=100;
        if(which==0)contrast=saturation=warmth=0;
        bake();
    }
    private void selected(String key,Cube cube,boolean restoring){
        if(host.isDestroyed())return;
        custom=cube;id=key;look=0;loading=false;
        if(!restoring&&amount==0)amount=100;
        bake();
        if(dialog!=null)page(2);
    }
    private File file(String key){return new File(folder,key+".bin");}
    private void load(String key,boolean restoring){
        if(loading)return;
        loading=true;refreshLabel();
        io.execute(()->{
            try{
                Cube src=Cube.load(file(key));
                ui.post(()->selected(key,src,restoring));
            } catch(IOException|RuntimeException e){
                ui.post(()->{
                    if(host.isDestroyed())return;
                    loading=false;host.message("Couldn't open that LUT. Try importing it again.");
                    if(grade==null)choose(0);
                    refreshLabel();
                });
            }
        });
    }
    private String displayName(Uri uri){
        try(Cursor cursor=host.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(cursor!=null&&cursor.moveToFirst()){
                String name=cursor.getString(0);
                if(name!=null)return Cube.safe(name.replaceFirst("(?i)\\.cube$",""));
            }
        }catch(RuntimeException ignored){}
        return "";
    }
    private void pick(){
        if(loading)return;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try {host.startActivityForResult(i,IMPORT);dismiss();}
        catch(ActivityNotFoundException e){host.message("No file picker available.");}
    }
    private void export(){
        if(busy()||grade==null){host.message("Select a look or adjust the color first.");return;}
        exportGrade=grade;exportName=title();
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,"F6 "+Cube.safe(exportName)+".cube");
        try {host.startActivityForResult(intent,EXPORT);dismiss();}
        catch(ActivityNotFoundException e){host.message("No file picker available.");}
    }
    void result(int code,Uri uri){
        if(code==EXPORT){
            final Grade source=exportGrade;
            final String name=exportName;
            exportGrade=null;
            if(uri==null)return;
            if(source==null){host.message("Choose Export again to save this look.");return;}
            io.execute(()->{
                try(OutputStream out=host.getContentResolver().openOutputStream(uri,"wt")){
                    source.export(out,name);
                }catch(Exception error){ui.post(()->host.message("Could not write the .cube file."));return;}
                ui.post(()->host.message("Saved "+name+" as a .cube LUT."));
            });
        }else if(code==IMPORT&&uri!=null){
            loading=true;host.colorChanged();
            io.execute(()->{
                String key=UUID.randomUUID().toString();
                File target=file(key);
                try{
                    Cube cube;
                    try(InputStream in=host.getContentResolver().openInputStream(uri)){cube=Cube.read(in);}
                    String name=cube.title.isEmpty()?displayName(uri):cube.title;
                    final String label=name.isEmpty()?"Imported LUT":name;
                    if(!folder.exists()&&!folder.mkdirs())throw new IOException("Could not create LUT storage");
                    cube.store(target);
                    prefs.edit().putString("lut/"+key,label).apply();
                    ui.post(()->{
                        if(host.isDestroyed())return;
                        library.put(key,label);selected(key,cube,false);
                        host.message("Imported "+label+" · "+(cube.curve?"1D":"3D")+" LUT");
                    });
                }catch(IOException|RuntimeException failure){
                    target.delete();
                    String reason=failure.getMessage();
                    ui.post(()->{
                        if(host.isDestroyed())return;
                        loading=false;host.colorChanged();
                        host.message(reason!=null&&reason.length()<88?reason:"Choose a valid 1D or 3D .cube file.");
                    });
                }
            });
        }
    }
    private void remove(String key){
        if(loading)return;
        new AlertDialog.Builder(host,android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Remove "+library.get(key)+"?").setMessage("Only the copy in F6 Camera will be removed.")
            .setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,w)->{
                if(loading)return;
                if(key.equals(id))choose(0);
                prefs.edit().remove("lut/"+key).apply();
                library.remove(key);
                io.execute(()->file(key).delete());
                if(dialog!=null)page(2);
            }).show();
    }
    void dismiss(){
        if(dialog!=null)dialog.dismiss();
        if(comparing){comparing=false;updateView();}
    }
    void close(){dismiss();++generation;io.shutdown();}
    private void refreshLabel(){
        if(dialog==null||current==null)return;
        current.setText(loading?"Loading LUT…":title()+(amount!=100?"   "+amount+"%":""));
        for(int i=0;i<tiles.size();i++){
            boolean active=id.isEmpty()&&look==i;
            tiles.get(i).setTextColor(active?GOLD:MUTED);
            frames.get(i).setBackground(pill(active?GOLD:SLATE,d(13)));
            frames.get(i).setSelected(active);
        }
    }
    private void photograph(){
        thumbnail=new int[96*96];
        try{
            int w=texture.getWidth(),h=texture.getHeight();
            if(w<=0||h<=0||controls.hdr)throw new IllegalStateException();
            int sw=Math.max(96,Math.min(256,Math.round(96f*w/Math.min(w,h))));
            int sh=Math.max(96,Math.min(256,Math.round(96f*h/Math.min(w,h))));
            Bitmap scene=texture.getBitmap(sw,sh);
            if(scene==null)throw new IllegalStateException();
            scene.getPixels(thumbnail,0,96,(sw-96)/2,(sh-96)/2,96,96);
            scene.recycle();
        }catch(RuntimeException ignored){
            int[] ramp={0xff6f9cca,0xffd4c3a2,0xffcf8656,0xff498577,0xff201d2a};
            for(int i=0;i<thumbnail.length;i++)thumbnail[i]=ramp[(i%96+i/96)*5/192];
        }
    }
    void show(){
        if(controls==null)return;
        if(loading){host.message("Loading LUT…");return;}
        dismiss();
        photograph();
        Dialog dialog=new Dialog(host,android.R.style.Theme_Material_Dialog_NoActionBar);
        this.dialog=dialog;
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root=column();root.setPadding(d(16),d(8),d(16),d(10));
        root.setBackground(pill(0xff17181c,d(25)));
        LinearLayout top=strip();
        TextView name=label("COLOR",11,GOLD);name.setLetterSpacing(.12f);
        top.addView(name,d(57),d(44));
        current=label("",16,PAPER);current.setGravity(START|CENTER_VERTICAL);top.addView(current,weight(44));
        TextView done=button("Done",GOLD,this::dismiss);
        done.setBackground(press(0x20ffdb43,d(20)));top.addView(done,d(64),d(36));
        root.addView(top,MATCH_PARENT,d(50));
        LinearLayout bar=strip();bar.setBackground(pill(0xff0d0e11,d(21)));
        for(int i=0;i<tabs.length;i++){
            final int j=i;
            tabs[i]=button(TITLES[i],MUTED,()->page(j));
            bar.addView(tabs[i],weight(38));
        }
        root.addView(bar,MATCH_PARENT,d(40));
        if(!controls.colorAllowed())note(root,"Color tools paused. Select standard SDR, normal speed and the default or sRGB color space.");
        else if(!supportsLive||failed)note(root,"Save only · Live LUT preview requires Android 13 or later with shader support.");
        else if(controls.motion)note(root,"Full-size Motion JPEG will run slower with a look enabled.");
        ScrollView scroll=new ScrollView(host);
        content=column();scroll.addView(content,MATCH_PARENT,WRAP_CONTENT);
        int height=Math.min(d(198),Math.round(host.getResources().getDisplayMetrics().heightPixels*.28f));
        root.addView(scroll,MATCH_PARENT,height);
        LinearLayout foot=strip();
        TextView plus=button("＋ Import .cube",GOLD,this::pick);
        foot.addView(plus,weight(43));gap(foot,d(7));
        TextView compare=button("Hold original",PAPER,()->{});
        compare.setOnTouchListener((v,event)->{
            int a=event.getActionMasked();
            if(a==MotionEvent.ACTION_DOWN||a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL){
                comparing=a==MotionEvent.ACTION_DOWN;
                compare.setText(comparing?"Original":"Hold original");
                compare.setTextColor(comparing?GOLD:PAPER);updateView();
            }
            return true;
        });
        compare.setEnabled(supportsLive&&!failed&&controls.colorAllowed());compare.setAlpha(compare.isEnabled()?1:.4f);
        foot.addView(compare,weight(43));gap(foot,d(7));
        foot.addView(button("Export",PAPER,this::export),new LinearLayout.LayoutParams(0,d(43),.66f));
        root.addView(foot,MATCH_PARENT,d(53));
        dialog.setContentView(root);
        dialog.setOnDismissListener(ignored->{
            if(this.dialog==dialog){
                this.dialog=null;thumbnail=null;current=null;content=null;tiles.clear();frames.clear();
                if(comparing){comparing=false;updateView();}
            }
        });
        Window w=dialog.getWindow();
        w.setGravity(BOTTOM);w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));w.setDimAmount(0);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();w.setLayout(Math.min(d(515),host.getResources().getDisplayMetrics().widthPixels),WRAP_CONTENT);
        page(id.isEmpty()?0:2);
    }
    private void page(int index){
        tab=index;tiles.clear();frames.clear();content.removeAllViews();
        ((ScrollView)content.getParent()).scrollTo(0,0);
        for(int i=0;i<tabs.length;i++){
            tabs[i].setSelected(i==tab);
            tabs[i].setTextColor(i==tab?INK:MUTED);
            tabs[i].setBackground(press(i==tab?GOLD:0,d(20)));
        }
        if(tab==0)looks();
        else if(tab==1)adjustments();
        else if(tab==2)files();
        else tools();
        refreshLabel();
    }
    private void looks(){
        gap(content,d(10));
        HorizontalScrollView rail=new HorizontalScrollView(host);
        rail.setHorizontalScrollBarEnabled(false);
        LinearLayout line=strip();
        rail.addView(line,WRAP_CONTENT,MATCH_PARENT);
        for(int i=0;i<Grade.NAMES.length;i++){
            final int recipe=i;
            LinearLayout card=column();card.setGravity(CENTER);
            ImageView image=new ImageView(host);
            image.setClipToOutline(true);image.setPadding(d(2),d(2),d(2),d(2));
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            int[] sample=thumbnail.clone();
            Grade.thumbnail(i,sample);
            image.setImageBitmap(Bitmap.createBitmap(sample,96,96,Bitmap.Config.ARGB_8888));
            image.setContentDescription(Grade.NAMES[i]);
            card.addView(image,d(74),d(74));
            TextView caption=label(Grade.NAMES[i],12,MUTED);
            caption.setAutoSizeTextTypeUniformWithConfiguration(9,12,1,2);
            card.addView(caption,d(81),d(29));
            card.setOnClickListener(v->{
                choose(recipe);
                if(recipe==0||amount!=level.getProgress())page(0);
            });
            card.setFocusable(true);line.addView(card,d(84),d(107));
            tiles.add(caption);frames.add(image);
        }
        content.addView(rail,MATCH_PARENT,d(110));
        if(look>2)rail.post(()->rail.scrollTo(d(84*(look-1)),0));
        strength();
    }
    private SeekBar level;
    private void strength(){
        level=slider("Strength",amount,0,100,v->amount=v);
    }
    private SeekBar slider(String name,int value,int min,int max,IntConsumer edit){
        LinearLayout row=strip();
        TextView t=label(name,13,PAPER);t.setGravity(CENTER_VERTICAL|START);
        row.addView(t,d(79),d(44));
        SeekBar bar=new SeekBar(host);bar.setMax(max-min);bar.setProgress(value-min);
        bar.setContentDescription(name);
        bar.setThumbTintList(ColorStateList.valueOf(GOLD));bar.setProgressTintList(ColorStateList.valueOf(GOLD));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0xff474951));
        row.addView(bar,weight(44));
        TextView valueLabel=label(value+(min==0?"%":""),13,GOLD);
        valueLabel.setGravity(END|CENTER_VERTICAL);row.addView(valueLabel,d(45),d(44));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int p,boolean user){
                if(!user)return;
                valueLabel.setText((p+min)+(min==0?"%":""));
                edit.accept(p+min);bake();
            }
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
        });
        content.addView(row,MATCH_PARENT,d(46));
        return bar;
    }
    private void adjustments(){
        slider("Contrast",contrast,-100,100,v->contrast=v);
        slider("Saturation",saturation,-100,100,v->saturation=v);
        slider("Warmth",warmth,-100,100,v->warmth=v);
        content.addView(button("Reset adjustments",MUTED,()->{
            contrast=warmth=saturation=0;bake();page(1);
        }),MATCH_PARENT,d(41));
    }
    private void files(){
        if(library.isEmpty()){
            note(content,"Import an SDR .cube LUT to see it here. Use a single 1D curve or 3D table up to 65 × 65 × 65. The app keeps a private copy.");
            note(content,"Export saves the current look, including strength and adjustments, as a new 3D LUT.");
            return;
        }
        strength();
        for(Map.Entry<String,String> entry:library.entrySet()){
            String key=entry.getKey();
            boolean selected=key.equals(id);
            LinearLayout row=strip();
            TextView t=label((selected?"✓   ":"")+entry.getValue(),14,selected?GOLD:PAPER);
            t.setGravity(START|CENTER_VERTICAL);t.setPadding(d(12),0,d(12),0);
            t.setBackground(press(selected?0x22ffda44:SLATE,d(14)));
            t.setOnClickListener(v->load(key,false));
            row.addView(t,weight(43));gap(row,d(6));
            row.addView(button("Remove",MUTED,()->remove(key)),d(75),d(43));
            content.addView(row,MATCH_PARENT,d(50));
        }
    }
    private void toggle(String name,String value,boolean active,Runnable action){
        LinearLayout row=strip();
        TextView label=label(name,14,PAPER);label.setGravity(START|CENTER_VERTICAL);
        row.addView(label,weight(42));
        TextView button=label(value,13,active?GOLD:MUTED);
        button.setBackground(pill(active?0x22ffda44:SLATE,d(19)));
        row.addView(button,d(65),d(33));row.setFocusable(true);
        row.setOnClickListener(v->{action.run();save();host.colorChanged();page(3);});
        content.addView(row,MATCH_PARENT,d(45));
    }
    private void tools(){
        toggle("Luminance histogram",hist?"On":"Off",hist,()->hist=!hist);
        if(supportsLive&&!failed){
            toggle("Zebra highlights",zebra>0?zebra+"%":"Off",zebra>0,()->zebra=zebra==0?95:zebra==95?100:zebra==100?90:0);
            toggle("Focus peaking",peak?"On":"Off",peak,()->peak=!peak);
        }
        toggle("Keep original JPEG",keep?"On":"Off",keep,()->keep=!keep);
        note(content,"Stripes mark bright areas. Cyan marks strong edges. These guides stay in the viewfinder. DNG files always keep the original sensor data.");
    }
}
