package in.f6.camera;

import android.graphics.ImageFormat;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaRecorder;
import android.os.*;
import android.system.Os;
import android.system.StructStatVfs;
import android.util.Log;
import android.view.Surface;

import java.io.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static in.f6.camera.Optics.*;

/** Save JPEG samples directly unless a creative look is selected. */
final class MotionRecorder {
    private final HandlerThread frames=new HandlerThread("F6 JPEG writer");
    private final Object lock=new Object();
    private final AtomicBoolean failed=new AtomicBoolean();
    private ImageReader reader;
    private AudioRecord mic;
    private Thread audio;
    private FileOutputStream out;
    private JpegMov writer;
    private JpegGrade painter;
    private volatile boolean accepting;
    private volatile long openedMs,startedMs,lastMs;
    private volatile String reason;
    Runnable onFailure;
    final Surface surface;
    static final class LowStorage extends IOException {}
    MotionRecorder(FileDescriptor fd,Dim size,boolean sound,int angle,Grade grade,int quality)throws IOException{
        try {
            if(lowSpace(fd))throw new LowStorage();
            out=new ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(fd));
            writer=new JpegMov(out.getChannel(),size.w,size.h,angle);
            reader=ImageReader.newInstance(size.w,size.h,ImageFormat.JPEG,3);
            surface=reader.getSurface();
            if(sound) {
                int min=AudioRecord.getMinBufferSize(JpegMov.AUDIO,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
                mic=new AudioRecord(MediaRecorder.AudioSource.CAMCORDER,JpegMov.AUDIO,AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,Math.max(min*4,65536));
                if(mic.getState()!=AudioRecord.STATE_INITIALIZED)throw new IOException("Microphone unavailable");
            }
            if(grade!=null)painter=new JpegGrade(grade,quality);
            frames.start();
            reader.setOnImageAvailableListener(this::writeFrame,new Handler(frames.getLooper()));
        }catch(IOException|RuntimeException e){release();throw e;}
    }
    private static boolean lowSpace(FileDescriptor fd){
        try {
            StructStatVfs v=Os.fstatvfs(fd);
            return v.f_blocks>0&&v.f_frsize>0&&v.f_bavail*v.f_frsize<128L*1024*1024;
        }catch(Exception ignored){return false;}
    }
    void start(){openedMs=SystemClock.elapsedRealtime();accepting=true;}
    private void writeFrame(ImageReader source) {
        synchronized(lock){
            if(reader==null||source!=reader)return;
            try(Image image=source.acquireLatestImage()){
                if(image==null||!accepting||failed.get())return;
                long now=SystemClock.elapsedRealtime();
                long ts=image.getTimestamp();
                java.nio.ByteBuffer jpeg=image.getPlanes()[0].getBuffer();
                if(startedMs==0&&mic!=null){
                    mic.startRecording();
                    audio=new Thread(this::writeAudio,"F6 PCM");audio.start();
                }
                writer.frame(painter==null?jpeg:painter.frame(jpeg),ts>0?ts:now*1000000L);
                if(startedMs==0)startedMs=now;
                lastMs=SystemClock.elapsedRealtime();
                if(writer.count()%5==0&&lowSpace(out.getFD()))interrupt("Recording stopped. Storage is low.",null);
            }catch(OutOfMemoryError e){interrupt("Not enough memory. Choose Original for this size.",e);}
            catch(Exception e){interrupt("Camera frame or storage error.",e);}
        }
    }
    private void writeAudio(){
        byte[] pcm=new byte[4096];
        try{
            while(accepting&&!failed.get()){
                int n=mic.read(pcm,0,pcm.length);
                if(n>0)writer.sound(pcm,n);
                else if(n<0&&accepting)throw new IOException("Audio read error");
            }
        }catch(Exception e){if(accepting)interrupt("Audio interrupted. Try recording with the mic off.",e);}
    }
    private void interrupt(String why,Throwable e){
        if(e!=null)Log.w("F6Camera",why,e);
        if(!accepting||!failed.compareAndSet(false,true))return;
        reason=why;
        if(onFailure!=null)onFailure.run();
    }
    String failure(){return reason==null?"No full-resolution frames. Try another capture mode.":reason;}
    boolean stalled() {return SystemClock.elapsedRealtime()-(startedMs==0?openedMs:lastMs)>6000;}
    String stats(){return writer.stats();}
    private void halt(){
        accepting=false;
        synchronized(lock){
            if(reader!=null){
                reader.setOnImageAvailableListener(null,null);
                reader.close();reader=null;
            }
            if(mic!=null)try{mic.stop();}catch(RuntimeException ignored){}
        }
        if(audio!=null) {
            try{audio.join(2000);}catch(InterruptedException e){Thread.currentThread().interrupt();}
            audio=null;
        }
    }
    void stop()throws IOException{
        long ended=SystemClock.elapsedRealtime();
        halt();
        writer.finish(Math.max(1,ended-startedMs));
    }
    void release(){
        halt();
        if(painter!=null){painter.close();painter=null;}
        if(frames.isAlive())frames.quitSafely();
        if(mic!=null){mic.release();mic=null;}
        if(out!=null)try{out.close();}catch(IOException ignored){}
    }
}
