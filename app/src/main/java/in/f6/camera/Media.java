package in.f6.camera;

import android.content.*;
import android.hardware.camera2.*;
import android.media.Image;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.Log;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import static android.provider.MediaStore.MediaColumns.*;
import static in.f6.camera.Optics.*;

/** Only insert files the user captured. Unfinished files stay hidden in MediaStore. */
final class Media {
    private static final String FOLDER="DCIM/F6 Camera/";
    private final ContentResolver resolver;
    final Uri uri;
    private boolean published;

    static String stamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss_SSS",Locale.US).format(new Date());
    }
    private Media(ContentResolver resolver,String filename,String mime) throws IOException {
        this.resolver=resolver;
        ContentValues values=new ContentValues();
        values.put(DISPLAY_NAME,filename);
        values.put(MIME_TYPE,mime);
        values.put(RELATIVE_PATH,FOLDER);
        values.put(IS_PENDING,1);
        values.put(DATE_TAKEN,System.currentTimeMillis());
        Uri collection=mime.startsWith("video/")
                ?MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                :MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        uri=resolver.insert(collection,values);
        if(uri==null)throw new IOException("No media destination");
    }
    private Uri publish() throws IOException {
        ContentValues values=new ContentValues();
        values.put(IS_PENDING,0);
        if(resolver.update(uri,values,null,null)<1)throw new IOException("Gallery update failed");
        published=true;
        return uri;
    }
    private void discardPending() {
        if(!published)try{ resolver.delete(uri,null,null); }
        catch(RuntimeException e){ Log.w("F6Camera","Pending file cleanup",e); }
    }
    private OutputStream stream() throws IOException {
        OutputStream stream=resolver.openOutputStream(uri,"w");
        if(stream==null)throw new IOException("No output stream");
        return new BufferedOutputStream(stream,131072);
    }
    static Uri jpeg(ContentResolver r,String stamp,byte[] bytes) throws IOException {
        Media m=new Media(r,"IMG_"+stamp+".jpg","image/jpeg");
        try {
            try(OutputStream out=m.stream()){ out.write(bytes); }
            return m.publish();
        } finally { m.discardPending(); }
    }
    static Uri raw(ContentResolver r,String stamp,Image img,CameraCharacteristics c,
                   TotalCaptureResult result,int degrees) throws IOException {
        Media m=new Media(r,"IMG_"+stamp+".dng","image/x-adobe-dng");
        try {
            try(OutputStream out=m.stream(); DngCreator writer=new DngCreator(c,result)) {
                writer.setOrientation(exif(degrees));
                writer.writeImage(out,img);
            }
            return m.publish();
        } finally { m.discardPending(); }
    }

    static final class Movie {
        final Media file;
        final MediaRecorder recorder;
        private ParcelFileDescriptor descriptor;
        private HdrRecorder hdr;
        private MotionRecorder motion;
        private LutVideo filter;
        boolean started;
        Movie(ContentResolver resolver,Dim size,boolean sound,int angle,Controls c) throws IOException {
            file=c.motion?new Media(resolver,"F6_"+stamp()+".mov","video/quicktime"):
                    new Media(resolver,"VID_"+stamp()+".mp4","video/mp4");
            try { recorder=c.hdr||c.motion?null:new MediaRecorder(); }
            catch(RuntimeException e) { file.discardPending(); throw e; }
            try {
                descriptor=resolver.openFileDescriptor(file.uri,"rw");
                if(descriptor==null)throw new IOException("Cannot open video");
                if(c.motion){
                    motion=new MotionRecorder(descriptor.getFileDescriptor(),size,sound,angle,c.activeGrade(),c.motionQuality);
                    return;
                }
                if(c.hdr){
                    hdr=new HdrRecorder(descriptor.getFileDescriptor(),size,sound,angle,c);
                    return;
                }
                if(sound)recorder.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
                recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
                recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                recorder.setOutputFile(descriptor.getFileDescriptor());
                recorder.setVideoEncodingBitRate(c.bits(size));
                recorder.setVideoFrameRate(c.slowMotion()?30:c.rate());
                if(c.slowMotion())recorder.setCaptureRate(c.slow);
                recorder.setVideoSize(size.w,size.h);
                recorder.setVideoEncoder(c.hevc?MediaRecorder.VideoEncoder.HEVC:MediaRecorder.VideoEncoder.H264);
                if(sound) {
                    recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                    recorder.setAudioSamplingRate(48000);
                    recorder.setAudioChannels(1);
                    recorder.setAudioEncodingBitRate(128000);
                }
                recorder.setOrientationHint(angle);
                recorder.prepare();
                if(c.activeGrade()!=null)filter=new LutVideo(recorder.getSurface(),size,c.activeGrade());
            } catch(IOException|RuntimeException e) { release(); file.discardPending(); throw e; }
        }
        android.view.Surface surface() {return motion!=null?motion.surface:hdr!=null?hdr.surface:filter!=null?filter.input:recorder.getSurface();}
        void onFailure(Runnable r){
            if(filter!=null)filter.onFailure=r;
            if(motion!=null)motion.onFailure=r;
            else if(hdr!=null)hdr.onFailure=r;
            else recorder.setOnErrorListener((source,what,extra)->r.run());
        }
        String stats(){return motion==null?"":motion.stats();}
        boolean isMotion(){return motion!=null;}
        boolean stalled(){return motion!=null&&motion.stalled();}
        String problem(){return filter!=null?"LUT recording interrupted. Try a smaller size or Original.":motion!=null?motion.failure():"Recording interrupted. Check storage and microphone access.";}
        void start() { if(motion!=null)motion.start();else if(hdr!=null)hdr.start();else {recorder.start();if(filter!=null)filter.start();} started=true; }
        Uri finish() throws IOException {
            try {
                try { if(started){if(motion!=null)motion.stop();else if(hdr!=null)hdr.stop();else recorder.stop();} }
                finally { release(); }
                return started?file.publish():null;
            } finally { file.discardPending(); }
        }
        private void release() {
            if(filter!=null)try{filter.release();}catch(RuntimeException ignored){}
            try{if(recorder!=null)recorder.release();if(hdr!=null)hdr.release();if(motion!=null)motion.release();} catch(RuntimeException ignored){}
            if(descriptor!=null)try{descriptor.close();} catch(IOException ignored){}
        }
    }
}
