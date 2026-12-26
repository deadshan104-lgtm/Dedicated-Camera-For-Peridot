package in.f6.camera;

import android.content.ContentResolver;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.*;
import android.hardware.camera2.params.MeteringRectangle;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.*;

import static in.f6.camera.Optics.*;
import static android.hardware.camera2.CaptureRequest.*;

/**
 * One public camera and one set of output streams. Camera controls and ordinary
 * photos use the camera handler. HDR and MJPEG recording use dedicated workers.
 */
final class CameraEngine {
    interface Listener {
        void ready();
        void reading(int iso,long exposure);
        void movieStarted();
        default void movieStats(String stats){}
        void shotFinished();
        void saved(Uri uri,boolean movie,boolean raw);
        void message(String text);
        void error(String text,boolean streamFailure);
    }
    private static final String TAG="F6Camera";
    private final Handler work,main;
    private final CameraManager manager;
    private final Streams streams;
    private boolean ownSurface;
    private final ContentResolver resolver;
    private final Listener ui;
    private final Lens lens;
    private final Dim output,viewSize;
    private final boolean video,raw;
    private volatile boolean active=true;
    private boolean failed,streaming;
    private CameraDevice device;
    private CameraCaptureSession session;
    private Surface view,recordSurface;
    private ImageReader jpegReader,rawReader;
    private Media.Movie movie;
    private int generation;
    private long lastReading;
    private Controls controls;
    private MeteringRectangle focusPoint;
    private Shot shot;
    private static final class Shot {
        final String stamp=Media.stamp();
        final int angle;
        Image raw,input;
        CameraCaptureSession.CaptureCallback callback;
        boolean needAe,needAf,armed,fired,processing;
        int frames,total=1,written;
        TotalCaptureResult result;
        Uri jpeg;
        Shot(int angle) { this.angle=angle; }
        void release(){ if(input!=null){input.close();input=null;} if(raw!=null){raw.close();raw=null;} }
    }

    CameraEngine(Handler h,Handler main,CameraManager manager,ContentResolver resolver,
                 Listener ui,Lens lens,Dim output,Dim preview,boolean video,boolean raw,Controls settings) {
        work=h; this.main=main; this.manager=manager; this.resolver=resolver; this.ui=ui;
        this.lens=lens; this.output=output; viewSize=preview; this.video=video;
        this.raw=raw&&lens.raw&&!video; controls=settings.copy();
        streams=new Streams(lens,output,h,controls);
    }

    private boolean valid() { return active&&!failed; }
    private void send(Runnable r) { main.post(()->{ if(valid())r.run(); }); }
    private void note(String text) { send(()->ui.message(text)); }
    private void fail(String text,boolean streams,Throwable e) {
        if(!valid())return;
        if(e!=null)Log.e(TAG,text,e);
        failed=true;
        release();
        main.post(()->{ if(active)ui.error(text,streams); });
    }
    void start(SurfaceTexture texture) {start(texture,null);}
    void start(SurfaceTexture texture,Surface provided) {
        work.post(()->{
            if(!valid())return;
            try {
                ownSurface=provided==null;
                if(ownSurface){
                    texture.setDefaultBufferSize(viewSize.w,viewSize.h);
                    view=new Surface(texture);
                } else view=provided;
                manager.openCamera(lens.id,new CameraDevice.StateCallback(){
                    @Override public void onOpened(CameraDevice camera) {
                        if(!valid()){camera.close();return;}
                        device=camera;
                        configure();
                    }
                    @Override public void onDisconnected(CameraDevice camera) {
                        camera.close();
                        fail("The camera disconnected. Tap to reconnect.",false,null);
                    }
                    @Override public void onError(CameraDevice camera,int error) {
                        camera.close();
                        String reason=(error==ERROR_CAMERA_IN_USE||error==ERROR_MAX_CAMERAS_IN_USE)
                                ?"Camera busy. Close other camera apps and retry."
                                :error==ERROR_CAMERA_DISABLED?"Camera access is disabled. Check your privacy controls."
                                :"Could not open this lens (camera error "+error+").";
                        fail(reason,false,null);
                    }
                },work);
                work.postDelayed(()->{ if(valid()&&device==null) fail("Camera did not open. Tap to retry.",false,null); },6500);
            } catch(SecurityException e) {
                fail("Allow camera access in Android Settings.",false,e);
            } catch(Exception e) { fail("Could not open this camera.",false,e); }
        });
    }

    private void dropSession() {
        generation++;
        streaming=false;
        focusPoint=null;
        if(session!=null) {
            CameraCaptureSession old=session;
            session=null;
            try { old.stopRepeating(); } catch(Exception ignored){}
            try { old.close(); } catch(RuntimeException ignored){}
        }
    }

    private void configure() {
        if(!valid()||device==null)return;
        dropSession();
        final int token=generation;
        try {
            List<Surface> outputs=new ArrayList<>();
            outputs.add(view);
            if(video) {
                if(movie!=null) {
                    recordSurface=movie.surface();
                    outputs.add(recordSurface);
                }
            } else {
                jpegReader=ImageReader.newInstance(output.w,output.h,ImageFormat.JPEG,2);
                jpegReader.setOnImageAvailableListener(r->imageReady(r,false),work);
                outputs.add(jpegReader.getSurface());
                if(raw) {
                    Dim size=lens.rawSize;
                    rawReader=ImageReader.newInstance(size.w,size.h,ImageFormat.RAW_SENSOR,2);
                    rawReader.setOnImageAvailableListener(r->imageReady(r,true),work);
                    outputs.add(rawReader.getSurface());
                }
            }
            boolean filterMovie=movie!=null&&controls.activeGrade()!=null&&!controls.motion;
            streams.open(device,outputs,movie!=null,video,filterMovie,new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession created) {
                    if(!valid()||token!=generation){created.close();return;}
                    session=created;
                    try {
                        repeat();
                        if(movie!=null) {
                            movie.start();
                            if(movie.isMotion())watchMotion(movie);
                            send(ui::movieStarted);
                        }
                    } catch(Exception e) { configError(e); }
                }
                @Override public void onConfigureFailed(CameraCaptureSession created) {
                    created.close();
                    if(valid()&&token==generation)configError(null);
                }
            },r->imageReady(r,false));
            work.postDelayed(()->{
                if(valid()&&generation==token&&!streaming)configError(new IllegalStateException("No preview frames"));
            },6500);
        } catch(Exception e) { configError(e); }
    }

    private void watchMotion(Media.Movie clip) {
        work.postDelayed(()->{
            if(!valid()||movie!=clip)return;
            if(clip.stalled()) {
                note(clip.problem());stopAndPreview();
            } else {
                String stats=clip.stats();
                send(()->ui.movieStats(stats));
                watchMotion(clip);
            }
        },1000);
    }
    private void configError(Throwable e) {
        if(!valid())return;
        if(movie!=null&&controls.activeGrade()!=null&&!controls.motion){
            dropSession();
            finishMovie();
            note("The camera rejected LUT video. Try 1080p or select Original.");
            configure();
        }
        else if(movie!=null)fail("Recording failed. Choose a smaller video size or turn sound off.",true,e);
        else fail("This camera did not start with these settings.",true,e);
    }

    private CaptureRequest.Builder previewRequest() throws CameraAccessException {
        boolean jpegMovie=movie!=null&&movie.isMotion();
        CaptureRequest.Builder b=device.createCaptureRequest(jpegMovie?CameraDevice.TEMPLATE_STILL_CAPTURE:
                movie!=null?CameraDevice.TEMPLATE_RECORD:CameraDevice.TEMPLATE_PREVIEW);
        b.addTarget(view);
        if(recordSurface!=null)b.addTarget(recordSurface);
        Requests.apply(b,lens,controls,video,jpegMovie,focusPoint);
        if(jpegMovie){
            b.set(JPEG_ORIENTATION,0);
            b.set(JPEG_QUALITY,(byte)controls.motionQuality);
        }
        streams.adjust(b,controls);
        return b;
    }
    private final CameraCaptureSession.CaptureCallback reading=new CameraCaptureSession.CaptureCallback() {
        @Override public void onCaptureCompleted(CameraCaptureSession source,CaptureRequest request,TotalCaptureResult result) {
            if(source!=session||!valid())return;
            if(!streaming) {
                streaming=true;
                if(movie==null)send(ui::ready);
            }
            streams.remember(result,controls);
            check3A(result);
            long now=SystemClock.elapsedRealtime();
            if(now-lastReading<320)return;
            lastReading=now;
            Integer iso=result.get(CaptureResult.SENSOR_SENSITIVITY);
            Long ns=result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
            if(iso!=null&&ns!=null)send(()->ui.reading(iso,ns));
        }
    };
    private void repeat() throws CameraAccessException {
        streams.repeat(session,previewRequest(),reading);
    }
    private void refresh() {
        if(!valid()||session==null||shot!=null)return;
        try { repeat(); } catch(Exception e) { fail("Could not apply camera controls. Reset to try again.",true,e); }
    }
    void color(Grade transform,boolean keep){
        work.post(()->{if(valid()&&movie==null&&shot==null){
            controls.grade=transform;controls.keepOriginal=keep;
        }});
    }
    void update(Controls c) {
        Controls next=c.copy();
        work.post(()->{
            if(!valid())return;
            if(controls.zoom!=next.zoom||controls.focus!=next.focus||controls.af!=next.af)focusPoint=null;
            controls=next;
            refresh();
        });
    }
    void focus(float x,float y) {
        work.post(()->{
            if(!valid()||session==null||shot!=null||controls.slowMotion())return;
            try {
                final MeteringRectangle target=Requests.point(lens,controls.zoom,viewSize,x,y);
                focusPoint=target;
                boolean canTrigger=lens.autoFocus&&lens.afAreas>0&&controls.focus<0;
                if(canTrigger) {
                    CaptureRequest.Builder cancel=previewRequest();
                    cancel.set(CONTROL_AF_TRIGGER,CONTROL_AF_TRIGGER_CANCEL);
                    session.capture(cancel.build(),null,work);
                }
                repeat();
                if(canTrigger) {
                    CaptureRequest.Builder trigger=previewRequest();
                    trigger.set(CONTROL_AF_TRIGGER,CONTROL_AF_TRIGGER_START);
                    session.capture(trigger.build(),null,work);
                }
                work.postDelayed(()->{
                    if(focusPoint==target) { focusPoint=null; refresh(); }
                },4000);
            } catch(Exception e) {
                focusPoint=null;
                Log.w(TAG,"Metering failed",e);
                note("Tap focus is unavailable on this lens.");
                refresh();
            }
        });
    }
    void capture(int degrees) {
        work.post(()->{
            if(!valid())return;
            if(session==null||shot!=null||video){ send(ui::shotFinished); return; }
            final Shot current=new Shot(jpegAngle(lens.angle,lens.front,degrees));
            current.total=raw||controls.process!=0?1:controls.burst;
            shot=current;
            try {
                current.needAe=controls.flashAE()&&!controls.manual();
                current.needAf=controls.focus<0&&(controls.af==Controls.AF_MACRO||controls.af==Controls.AF_SINGLE);
                if(current.needAe||current.needAf) {
                    CaptureRequest.Builder prep=previewRequest();
                    if(current.needAe)prep.set(CONTROL_AE_PRECAPTURE_TRIGGER,CONTROL_AE_PRECAPTURE_TRIGGER_START);
                    if(current.needAf)prep.set(CONTROL_AF_TRIGGER,CONTROL_AF_TRIGGER_START);
                    session.capture(prep.build(),new CameraCaptureSession.CaptureCallback(){
                        @Override public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest r,TotalCaptureResult result){
                            if(current==shot&&!current.fired)current.armed=true;
                        }
                    },work);
                    work.postDelayed(()->fire(current),2500);
                } else fire(current);
                work.postDelayed(()->{
                    if(shot==current)photoError("Photo timed out. Try a smaller size.",null);
                },(Math.max(0L,controls.exposure)/1000000L+(controls.activeGrade()!=null?5500:1900))*current.total+11000L);
            } catch(Exception e) { photoError("Photo capture failed.",e); }
        });
    }
    private void check3A(TotalCaptureResult result) {
        Shot s=shot;
        if(s==null||s.fired||!s.armed)return;
        Integer ae=result.get(CaptureResult.CONTROL_AE_STATE),af=result.get(CaptureResult.CONTROL_AF_STATE);
        boolean meter=!s.needAe||ae==null||ae==CONTROL_AE_STATE_CONVERGED||ae==CONTROL_AE_STATE_FLASH_REQUIRED||ae==CONTROL_AE_STATE_LOCKED;
        boolean focus=!s.needAf||af==null||af==CONTROL_AF_STATE_FOCUSED_LOCKED||af==CONTROL_AF_STATE_NOT_FOCUSED_LOCKED;
        if(++s.frames>=2&&meter&&focus)fire(s);
    }
    private void fire(Shot current) {
        if(!valid()||current!=shot||current.fired||session==null)return;
        current.fired=true;
        try{
            CaptureRequest.Builder b=device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            b.addTarget(controls.process!=0?streams.inputTarget():jpegReader.getSurface());
            if(rawReader!=null)b.addTarget(rawReader.getSurface());
            Requests.apply(b,lens,controls,false,true,focusPoint);
            streams.adjust(b,controls);
            b.set(JPEG_ORIENTATION,current.angle);
            b.set(JPEG_QUALITY,(byte)controls.quality);
            current.callback=new CameraCaptureSession.CaptureCallback(){
                @Override public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest request,TotalCaptureResult result) {
                    if(shot!=current||current.processing)return;
                    current.result=result; finishIfReady();
                }
                @Override public void onCaptureFailed(CameraCaptureSession s,CaptureRequest r,CaptureFailure failure) {
                    if(shot==current)photoError("Could not capture this photo.",null);
                }
            };
            if(current.total>1)session.captureBurst(Collections.nCopies(current.total,b.build()),current.callback,work);
            else session.capture(b.build(),current.callback,work);
        }catch(Exception e){photoError("Photo capture failed.",e);}
    }
    private void imageReady(ImageReader reader,boolean sensor) {
        Image img=null;
        try {
            if(reader!=jpegReader&&reader!=rawReader&&!streams.owns(reader))return;
            img=reader.acquireNextImage();
            if(img==null||shot==null)return;
            if(streams.owns(reader)){
                if(shot.input!=null||shot.processing)return;
                shot.input=img;img=null;
            } else if(sensor) {
                if(shot.raw!=null)return;
                shot.raw=img;
                img=null; // owned by Shot until DNG creation completes
            } else {
                ByteBuffer data=img.getPlanes()[0].getBuffer();
                byte[] bytes=new byte[data.remaining()];
                data.get(bytes);
                img.close(); img=null;
                String suffix=shot.total>1?"_"+(shot.written+1):"";
                Grade grade=controls.activeGrade();
                if(grade!=null){
                    byte[] painted=null;
                    try {painted=JpegGrade.photo(bytes,grade,controls.quality);}
                    catch(Exception|OutOfMemoryError error){
                        Log.w(TAG,"Photo grade",error);
                        note("Couldn't apply the look. Saving the original JPEG.");
                    }
                    if(painted!=null) {
                        if(controls.keepOriginal)try{
                            Media.jpeg(resolver,shot.stamp+suffix+"_Original",bytes);
                        } catch(Exception e){note("Couldn't save the extra original. Check free storage.");}
                        bytes=painted;
                    }
                }
                shot.jpeg=Media.jpeg(resolver,shot.stamp+suffix,bytes);
                shot.written++;
            }
            finishIfReady();
        } catch(java.io.IOException|SecurityException e) {
            fail("Could not save the photo. Check free storage and camera access.",false,e);
        } catch(Exception e) { photoError("Could not process the photo.",e); }
        finally { if(img!=null)img.close(); }
    }
    private void finishIfReady() {
        if(shot==null)return;
        if(shot.input!=null&&shot.result!=null&&!shot.processing){
            Image in=shot.input;shot.input=null;shot.processing=true;
            try{
                streams.process(device,session,in,shot.result,jpegReader.getSurface(),shot.angle,controls,shot.callback);
            } catch(Exception e){photoError("Reprocessing failed.",e);}
            return;
        }
        if(shot.jpeg==null||shot.written<shot.total)return;
        if(raw&&(shot.result==null||shot.raw==null))return;
        boolean paired=false;
        if(raw) {
            try {
                Long time=shot.result.get(CaptureResult.SENSOR_TIMESTAMP);
                if(time!=null&&time.longValue()!=shot.raw.getTimestamp())
                    throw new IllegalStateException("Mismatched RAW capture metadata");
                Media.raw(resolver,shot.stamp,shot.raw,lens.c,shot.result,shot.angle);
                paired=true;
            } catch(Exception e) {
                Log.w(TAG,"DNG save",e);
                note("JPEG saved. DNG could not be written.");
            }
        }
        completeShot(paired);
    }
    private void completeShot(boolean paired) {
        Shot done=shot; shot=null;
        done.release();
        if(done.needAf&&valid()&&session!=null)try {
            CaptureRequest.Builder cancel=previewRequest();cancel.set(CONTROL_AF_TRIGGER,CONTROL_AF_TRIGGER_CANCEL);
            session.capture(cancel.build(),null,work);
        }catch(Exception ignored){}
        if(done.total>1&&done.written>0)note(done.written+" photos saved");
        if(done.jpeg!=null)main.post(()->ui.saved(done.jpeg,false,paired));
        send(ui::shotFinished);
        refresh();
    }
    private void photoError(String message,Throwable e) {
        if(shot==null)return;
        boolean hasJpeg=shot.jpeg!=null;
        boolean failedRaw=raw;
        completeShot(false);
        // A fresh reader prevents delayed image buffers from joining a later capture.
        fail(hasJpeg&&failedRaw?"JPEG saved. RAW was unavailable.":message,true,e);
    }

    void record(int degrees,boolean sound) {
        work.post(()->{
            if(!valid())return;
            if(session==null||!video||movie!=null){note("Camera is busy.");send(ui::ready);return;}
            try {
                final Media.Movie fresh=new Media.Movie(resolver,output,sound&&!controls.slowMotion(),jpegAngle(lens.angle,lens.front,degrees),controls);
                movie=fresh;
                fresh.onFailure(()->work.post(()->{
                    if(valid()&&movie==fresh) {
                        note(fresh.problem());
                        stopAndPreview();
                    }
                }));
                if(fresh.recorder!=null)fresh.recorder.setOnInfoListener((r,what,extra)->{
                    if(what==MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED||
                            what==MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED)
                        work.post(()->{ if(valid()&&movie==fresh)stopAndPreview(); });
                });
                configure();
            } catch(MotionRecorder.LowStorage e) {
                note("Storage is low. Free up space before recording.");send(ui::ready);
            } catch(SecurityException e) {
                fail("Check camera and microphone access, or turn sound off.",false,e);
            } catch(Exception e) {
                if(controls.activeGrade()!=null&&!controls.motion){
                    Log.w(TAG,"LUT recorder",e);
                    note("Cannot start LUT video. Try 1080p or select Original.");send(ui::ready);
                }else fail("Cannot start recording. Try a lower resolution or disable sound.",true,e);
            }
        });
    }
    void stop() {
        work.post(()->{ if(valid()&&movie!=null)stopAndPreview(); });
    }
    private void stopAndPreview() {
        dropSession();
        finishMovie();
        configure();
    }
    private void finishMovie() {
        if(movie!=null) {
            Media.Movie current=movie; movie=null;
            try {
                Uri uri=current.finish();
                if(uri!=null)main.post(()->ui.saved(uri,true,false));
            } catch(Exception e) {
                Log.w(TAG,"Video stop",e);
                note(current.isMotion()?"Motion JPEG needs at least two complete frames and free storage.":"Could not save video. Try recording a longer clip.");
            }
        }
        if(recordSurface!=null) { recordSurface.release(); recordSurface=null; }
    }
    private void release() {
        dropSession();
        finishMovie();
        if(shot!=null)completeShot(false);
        if(device!=null){device.close();device=null;}
        if(jpegReader!=null){jpegReader.close();jpegReader=null;}
        if(rawReader!=null){rawReader.close();rawReader=null;}
        streams.close();
        if(view!=null){if(ownSurface)view.release();view=null;}
    }
    void close() {
        active=false;
        work.post(this::release);
    }
}
