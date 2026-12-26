package in.f6.camera;

import android.app.Activity;
import android.app.Dialog;
import android.content.*;
import android.graphics.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.util.concurrent.atomic.AtomicBoolean;

import static android.view.ViewGroup.LayoutParams.*;
import static in.f6.camera.CameraViews.*;

/** Playback for the app's own indexed Motion JPEG clips. Decode only at screen resolution. */
final class MovViewer {
    private final Activity owner;
    private final Uri uri;
    private final Dialog dialog;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final AtomicBoolean queued=new AtomicBoolean();
    private ImageView image;
    private TextView title,clock,button;
    private volatile int run;
    private volatile boolean paused;
    private boolean finished;
    private volatile long epoch,pauseStart;
    private Thread worker;
    private static FileInputStream stream(Context context,Uri uri)throws IOException{
        ParcelFileDescriptor fd=context.getContentResolver().openFileDescriptor(uri,"r");
        if(fd==null)throw new IOException("Could not open video");
        return new ParcelFileDescriptor.AutoCloseInputStream(fd);
    }
    private static Bitmap decode(FileChannel channel,JpegMov.Index index,JpegMov.Sample s,int bound)throws IOException{
        ByteBuffer buf=ByteBuffer.allocate(s.bytes);JpegMov.read(channel,s.pos,buf);
        BitmapFactory.Options opt=new BitmapFactory.Options();
        opt.inSampleSize=1;
        while(Math.max(index.w,index.h)/opt.inSampleSize>bound)opt.inSampleSize*=2;
        Bitmap bmp=BitmapFactory.decodeByteArray(buf.array(),0,s.bytes,opt);
        if(bmp==null)throw new IOException("Invalid frame");
        if(index.rotation==0)return bmp;
        Matrix transform=new Matrix();transform.setRotate(index.rotation);
        Bitmap result=Bitmap.createBitmap(bmp,0,0,bmp.getWidth(),bmp.getHeight(),transform,true);
        if(bmp!=result)bmp.recycle();
        return result;
    }
    static Bitmap cover(Context c,Uri uri)throws IOException{
        try(FileInputStream file=stream(c,uri)){
            JpegMov.Index index=JpegMov.index(file.getChannel());
            return decode(file.getChannel(),index,index.frames.get(0),420);
        }
    }
    MovViewer(Activity owner,Uri uri,Runnable closed){
        this.owner=owner;this.uri=uri;
        dialog=new Dialog(owner,android.R.style.Theme_Material_NoActionBar);
        dialog.setOnDismissListener(d->{stop();closed.run();});
    }
    private int d(int n){return dp(owner,n);}
    private TextView action(String label,View.OnClickListener callback){
        TextView t=text(owner,label,14,GOLD);t.setBackground(press(SLATE,d(24)));
        t.setOnClickListener(callback);return t;
    }
    void open(){
        LinearLayout root=new LinearLayout(owner);root.setBackgroundColor(INK);
        root.setOrientation(LinearLayout.VERTICAL);root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setOnApplyWindowInsetsListener((v,i)->{
            Insets a=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(a.left+d(12),a.top+d(8),a.right+d(12),a.bottom+d(14));return i;
        });
        title=text(owner,"Motion JPEG",15,PAPER);root.addView(title,MATCH_PARENT,d(44));
        image=new ImageView(owner);image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setOnClickListener(v->toggle());
        root.addView(image,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        clock=text(owner,"Opening clip…",14,MUTED);root.addView(clock,MATCH_PARENT,d(44));
        LinearLayout row=new LinearLayout(owner);row.setGravity(Gravity.CENTER);
        button=action("Pause",v->toggle());
        TextView open=action("Open with",v->{
            Intent intent=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"video/quicktime")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try{owner.startActivity(Intent.createChooser(intent,"Play original clip"));}
            catch(Exception e){Toast.makeText(owner,"No video viewer available.",Toast.LENGTH_SHORT).show();}
        });
        for(TextView item:new TextView[]{button,open,action("Close",v->close())}) {
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,d(46),1);
            lp.setMargins(d(3),0,d(3),0);row.addView(item,lp);
        }
        root.addView(row,MATCH_PARENT,d(56));
        dialog.setContentView(root);dialog.getWindow().setDecorFitsSystemWindows(false);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        dialog.show();start();
    }
    private void toggle(){
        if(finished){start();return;}
        if(paused){epoch+=SystemClock.elapsedRealtime()-pauseStart;paused=false;}
        else {pauseStart=SystemClock.elapsedRealtime();paused=true;}
        button.setText(paused?"Play":"Pause");
    }
    private long elapsed(){return Math.max(0,(paused?pauseStart:SystemClock.elapsedRealtime())-epoch);}
    private void stop(){run++;if(worker!=null)worker.interrupt();worker=null;}
    void close(){stop();dialog.dismiss();}
    private void start(){
        stop();finished=false;paused=false;button.setText("Pause");int token=run;
        worker=new Thread(()->play(token),"F6 clip playback");worker.start();
    }
    private void play(int token) {
        Thread sound=null;
        String error=null;
        try(FileInputStream file=stream(owner,uri)){
            FileChannel channel=file.getChannel();JpegMov.Index index=JpegMov.index(channel);
            if(run!=token)return;
            main.post(()->{
                if(token==run)title.setText(index.w+" × "+index.h+"   ·   Motion JPEG   ·   "+
                        Optics.tidy(Math.round(index.frames.size()*10000./index.duration)/10.)+" fps");
            });
            epoch=SystemClock.elapsedRealtime();
            if(paused)pauseStart=epoch;
            if(!index.audio.isEmpty()){
                sound=new Thread(()->audio(token,index),"F6 clip sound");sound.start();
            }
            int n=0;
            while(token==run&&elapsed()<index.duration){
                long now=elapsed();
                if(paused||n>=index.frames.size()||index.frames.get(n).ms>now||queued.get()){
                    Thread.sleep(7);continue;
                }
                while(n+1<index.frames.size()&&index.frames.get(n+1).ms<=now)n++;
                Bitmap b=decode(channel,index,index.frames.get(n++),1500);
                if(run!=token){b.recycle();return;}
                queued.set(true);
                main.post(()->{
                    if(token==run){image.setImageBitmap(b);clock.setText(Optics.time(now)+"  /  "+Optics.time(index.duration));}
                    else b.recycle();
                    queued.set(false);
                });
            }
        }catch(Exception e){error="Unable to preview. Try Open with.";}
        finally{if(sound!=null)sound.interrupt();}
        String status=error==null?"End of clip":error;
        main.post(()->{if(token==run){finished=true;button.setText("Replay");clock.setText(status);}});
    }
    private void audio(int token,JpegMov.Index index){
        AudioTrack track=null;
        try(FileInputStream file=stream(owner,uri)){
            int min=AudioTrack.getMinBufferSize(JpegMov.AUDIO,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT);
            track=new AudioTrack(AudioManager.STREAM_MUSIC,JpegMov.AUDIO,AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,Math.max(12288,min*2),AudioTrack.MODE_STREAM);
            track.play();
            byte[] pcm=new byte[131072];
            for(JpegMov.Sample s:index.audio){
                JpegMov.read(file.getChannel(),s.pos,ByteBuffer.wrap(pcm,0,s.bytes));
                for(int p=0;p<s.bytes;){
                    if(token!=run||Thread.currentThread().isInterrupted())return;
                    if(paused){track.pause();while(paused&&token==run)Thread.sleep(10);if(token!=run)return;track.play();}
                    int n=track.write(pcm,p,s.bytes-p,AudioTrack.WRITE_NON_BLOCKING);
                    if(n<0)return;
                    if(n==0)Thread.sleep(4);else p+=n;
                }
            }
            while(token==run&&elapsed()<index.duration)Thread.sleep(10);
        }catch(Exception ignored){}finally{if(track!=null)track.release();}
    }
}
