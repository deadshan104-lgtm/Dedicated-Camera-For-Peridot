#!/usr/bin/env python3
"""Exercise the actual engine and storage code against in-memory Android API test doubles.
No Android hardware or SDK required. None of these types go into the APK.
"""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

app = Path(__file__).resolve().parents[1]/'app/src/main/java/in/f6/camera'
sources={
'android.os.Handler':"""
import java.util.*;
public class Handler {
    public List<Runnable> queue=new ArrayList<>(), timers=new ArrayList<>();
    public void post(Runnable r){ queue.add(r); }
    public void postDelayed(Runnable r,long delay){timers.add(r);}
    public void pump(){ while(!queue.isEmpty())queue.remove(0).run(); }
    public void elapse(){List<Runnable> due=new ArrayList<>(timers);timers.clear();for(Runnable e:due){post(e);pump();}}
}""",
'android.os.SystemClock':"""public class SystemClock {public static long elapsedRealtime(){return 10000L;}}""",
'android.util.Log':"""public class Log {
    public static int w(String t,String s,Throwable e){return 0;}
    public static int e(String t,String s,Throwable e){return 0;}
}""",
'android.graphics.ImageFormat':"""public class ImageFormat {public static final int JPEG=256,RAW_SENSOR=32;}""",
'android.graphics.SurfaceTexture':"""public class SurfaceTexture {public void setDefaultBufferSize(int w,int h){assert w>0&&h>0;}}""",
'android.view.Surface':"""public class Surface {
    public Object owner;
    public Surface(Object owner){this.owner=owner;}
    public void release(){}
}""",
'android.net.Uri':"""public class Uri {public String title;public Uri(String title){this.title=title;}}""",
'android.provider.MediaStore':"""
import android.net.Uri;
public class MediaStore {
    public static class MediaColumns {
        public static final String DISPLAY_NAME="name",MIME_TYPE="mime",IS_PENDING="pending",
                RELATIVE_PATH="path",DATE_TAKEN="date";
    }
    public static String VOLUME_EXTERNAL_PRIMARY="external_primary";
    public static class Images {
        public static class Media {public static Uri getContentUri(String vol){return new Uri("Images");}}
    }
    public static class Video extends Images {}
}""",
'android.content.ContentValues':"""public class ContentValues extends java.util.HashMap<String,Object>{}""",
'android.content.ContentResolver':"""
import java.io.*; import java.util.*;
import android.net.Uri; import android.os.ParcelFileDescriptor;
public class ContentResolver {
    public List<Uri> pending=new ArrayList<>(), gallery=new ArrayList<>();
    public boolean noSpace;
    public Uri insert(Uri dir,ContentValues v){
        assert v.get("pending").equals(1)&&v.get("path").equals("DCIM/F6 Camera/");
        Uri u=new Uri((String)v.get("name"));pending.add(u);return u;
    }
    public int update(Uri u,ContentValues v,Object where,Object args) {
        assert v.get("pending").equals(0)&&pending.remove(u);gallery.add(u);return 1;
    }
    public int delete(Uri u,Object a,Object b){assert pending.remove(u);return 1;}
    public OutputStream openOutputStream(Uri u,String mode) throws IOException {
        if(noSpace)throw new IOException("disk full");return new ByteArrayOutputStream();
    }
    public ParcelFileDescriptor openFileDescriptor(Uri u,String mode) {return new ParcelFileDescriptor();}
}""",
'android.os.ParcelFileDescriptor':"""public class ParcelFileDescriptor {
    public java.io.FileDescriptor getFileDescriptor(){return new java.io.FileDescriptor();}
    public void close() throws java.io.IOException {}
}""",
'android.hardware.camera2.CameraAccessException':"""public class CameraAccessException extends Exception{}""",
'android.hardware.camera2.CameraCharacteristics':"""public class CameraCharacteristics {}""",
'android.hardware.camera2.params.MeteringRectangle':"""public class MeteringRectangle { public static final int METERING_WEIGHT_MAX=1000; public MeteringRectangle(int x,int y,int w,int h,int weight){} }""",
'android.hardware.camera2.CaptureFailure':"""public class CaptureFailure{}""",
'android.hardware.camera2.CaptureRequest':"""
import java.util.*; import android.view.Surface;
public class CaptureRequest {
    REQUEST_CONSTANTS
    public List<Surface> targets=new ArrayList<>();
    public Map<Integer,Object> values=new HashMap<>();
    public static class Builder {
        public CaptureRequest req=new CaptureRequest();
        public void set(int key,Object v){req.values.put(key,v);}
        public void addTarget(Surface s){req.targets.add(s);}
        public CaptureRequest build(){return req;}
    }
}""",
'android.hardware.camera2.CaptureResult':"""public class CaptureResult {
    public static final Integer SENSOR_SENSITIVITY=0,CONTROL_AE_STATE=3,CONTROL_AF_STATE=4;
    public static final String COLOR_CORRECTION_TRANSFORM="matrix";
    public android.hardware.camera2.params.ColorSpaceTransform get(String key){return null;}
    public static final Long SENSOR_EXPOSURE_TIME=1L,SENSOR_TIMESTAMP=2L;
    public Integer get(Integer key){return 320;}
    public Long get(Long key){return key==SENSOR_TIMESTAMP?123L:8000000L;}
}""",
'android.hardware.camera2.TotalCaptureResult':"""public class TotalCaptureResult extends CaptureResult {}""",
'android.hardware.camera2.CameraManager':"""
import android.os.Handler;
public class CameraManager {
    public CameraDevice device;
    public void openCamera(String id,CameraDevice.StateCallback cb,Handler handler){
        device=new CameraDevice(); handler.post(()->cb.onOpened(device));
    }
}""",
'android.hardware.camera2.CameraDevice':"""
import android.os.Handler;import java.util.*;import android.view.Surface;
public class CameraDevice {
    public static final int TEMPLATE_RECORD=1,TEMPLATE_PREVIEW=2,TEMPLATE_STILL_CAPTURE=3;
    public static boolean refuse;
    public boolean closed;
    public abstract static class StateCallback {
        public static final int ERROR_CAMERA_IN_USE=1,ERROR_MAX_CAMERAS_IN_USE=2,ERROR_CAMERA_DISABLED=3;
        public abstract void onOpened(CameraDevice c);
        public abstract void onDisconnected(CameraDevice c);
        public abstract void onError(CameraDevice c,int e);
    }
    public void createCaptureSession(List<Surface> surfaces,CameraCaptureSession.StateCallback cb,Handler h){
        CameraCaptureSession s=new CameraCaptureSession(surfaces);
        h.post(()->{ if(refuse)cb.onConfigureFailed(s);else cb.onConfigured(s); });
    }
    public static android.hardware.camera2.params.SessionConfiguration config;
    public void createCaptureSession(android.hardware.camera2.params.SessionConfiguration cfg){
        config=cfg;List<Surface> surfaces=new ArrayList<>();
        for(android.hardware.camera2.params.OutputConfiguration out:cfg.configs)surfaces.add(out.surface);
        cfg.executor.execute(()->cfg.cb.onConfigured(new CameraCaptureSession(surfaces)));
    }
    public void createReprocessableCaptureSession(android.hardware.camera2.params.InputConfiguration input,List<Surface> s,CameraCaptureSession.StateCallback cb,Handler h){createCaptureSession(s,cb,h);}
    public CaptureRequest.Builder createReprocessCaptureRequest(TotalCaptureResult result){return new CaptureRequest.Builder();}
    public void createConstrainedHighSpeedCaptureSession(List<Surface> s,CameraCaptureSession.StateCallback cb,Handler h){
        h.post(()->cb.onConfigured(new CameraConstrainedHighSpeedCaptureSession(s)));
    }
    public CaptureRequest.Builder createCaptureRequest(int template){return new CaptureRequest.Builder();}
    public void close(){closed=true;}
}""",
'android.hardware.camera2.CameraCaptureSession':"""
import java.util.*;import android.media.*;import android.os.*;import android.view.Surface;
public class CameraCaptureSession {
    public static boolean noFrames;
    public static int order;
    public static CaptureRequest lastPhoto,lastRepeat;
    public Surface getInputSurface(){return new Surface(this);}
    public void captureBurst(List<CaptureRequest> list,CaptureCallback cb,Handler h){
        for(CaptureRequest r:list)capture(r,cb,h);
    }
    final List<Surface> surfaces;
    public CameraCaptureSession(List<Surface> s){surfaces=s;}
    public abstract static class StateCallback {
        public abstract void onConfigured(CameraCaptureSession s);
        public abstract void onConfigureFailed(CameraCaptureSession s);
    }
    public static class CaptureCallback{
        public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest r,TotalCaptureResult t){}
        public void onCaptureFailed(CameraCaptureSession s,CaptureRequest r,CaptureFailure f){}
    }
    public void setRepeatingRequest(CaptureRequest r,CaptureCallback cb,Handler h) {
        assert surfaces.containsAll(r.targets);
        lastRepeat=r;
        if(!noFrames)h.post(()->cb.onCaptureCompleted(this,r,new TotalCaptureResult()));
    }
    public void capture(CaptureRequest r,CaptureCallback cb,Handler h){
        assert surfaces.containsAll(r.targets);
        if(cb==null)return;
        if(!(r.targets.get(0).owner instanceof ImageReader)){
            h.post(()->cb.onCaptureCompleted(this,r,new TotalCaptureResult()));
            return;
        }
        lastPhoto=r;
        Runnable report=()->cb.onCaptureCompleted(this,r,new TotalCaptureResult());
        List<Runnable> events=new ArrayList<>();
        for(Surface s:r.targets){
            ImageReader reader=(ImageReader)s.owner;
            events.add(reader::deliver);
        }
        if(order==9)return;
        if(order%2==1)Collections.reverse(events);
        events.add((order/2)%(events.size()+1),report);
        for(Runnable e:events)h.post(e);
    }
    public void close(){}public void stopRepeating(){}
}""",
'android.media.Image':"""
public class Image {
    public static int open=0;public static boolean mismatch;
    public Image(){open++;}
    public long getTimestamp(){return mismatch?124:123;}
    public static class Plane {public java.nio.ByteBuffer getBuffer(){return java.nio.ByteBuffer.wrap(new byte[]{7,2,5});}}
    public Plane[] getPlanes(){return new Plane[]{new Plane()};}
    public void close(){assert --open>=0;}
}""",
'android.media.ImageReader':"""
import android.os.Handler;import android.view.Surface;
public class ImageReader {
    public interface OnImageAvailableListener{void available(ImageReader r);}
    OnImageAvailableListener listener; Surface surface=new Surface(this);
    public static ImageReader newInstance(int w,int h,int format,int max){return new ImageReader();}
    public void setOnImageAvailableListener(OnImageAvailableListener l,Handler handler){listener=l;}
    public void deliver(){listener.available(this);}
    public Image acquireNextImage(){return new Image();}
    public Surface getSurface(){return surface;}
    public void close(){}
}""",
'android.hardware.camera2.DngCreator':"""
import android.media.Image;
public class DngCreator implements AutoCloseable {
    public static int tag;
    public DngCreator(CameraCharacteristics c,TotalCaptureResult t){assert c!=null&&t!=null;}
    public void setOrientation(int v){tag=v;}
    public void writeImage(java.io.OutputStream stream,Image i){assert i.getTimestamp()==123;}
    public void close(){}
}""",
'android.media.MediaRecorder':"""
import android.view.Surface;
public class MediaRecorder {
    public static final int MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED=1,MEDIA_RECORDER_INFO_MAX_DURATION_REACHED=2;
    public static class AudioSource{public static int CAMCORDER=1;}
    public static class VideoSource{public static int SURFACE=1;}
    public static class OutputFormat{public static int MPEG_4=1;}
    public static class VideoEncoder{public static int H264=1,HEVC=2;}
    public static class AudioEncoder{public static int AAC=1;}
    public interface Notify{void send(MediaRecorder r,int a,int b);}
    public static boolean audio,failStop;
    public static int rate;public static double slow;
    public void setCaptureRate(double value){slow=value;}
    public void setVideoFrameRate(int n){rate=n;}
    public MediaRecorder(){audio=false;}
    public void setOnErrorListener(Notify n){}public void setOnInfoListener(Notify n){}
    public Surface getSurface(){return new Surface(this);}
    public void setAudioSource(int s){audio=true;}
    public void setOutputFile(java.io.FileDescriptor f){}
    public void setVideoSize(int w,int h){assert w==1920&&h==1080;}
    public void prepare(){} public void start(){}
    public void stop(){if(failStop)throw new IllegalStateException("short video");}
    public void release(){}
    """+"".join("public void set"+name+"(int i){}" for name in
      "VideoSource OutputFormat VideoEncodingBitRate VideoEncoder AudioEncoder AudioSamplingRate AudioChannels AudioEncodingBitRate OrientationHint".split())+"}",
'android.hardware.camera2.CameraMetadata':"""
public class CameraMetadata {
    public static final long SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW=1L,SCALER_AVAILABLE_STREAM_USE_CASES_STILL_CAPTURE=2L,
        SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_RECORD=3L;
}""",
'android.graphics.Rect':"""
public class Rect {
    public int left,top,right,bottom;
    public Rect(){right=4096;bottom=3072;}
    public Rect(Rect a){left=a.left;right=a.right;top=a.top;bottom=a.bottom;}
    public int width(){return right-left;}
    public int height(){return bottom-top;}
    public void inset(int x,int y){top+=y;bottom-=y;left+=x;right-=x;}
}""",
'android.graphics.ColorSpace':"""public class ColorSpace{public enum Named {SRGB,BT2020_HLG}}""",
'android.util.Range':"""
public class Range<T>{
    public T low,high;
    public Range(T lower,T upper){low=lower;high=upper;}
}""",
'android.os.Build':"""public class Build{public static class VERSION{public static int SDK_INT=37;}}""",
'android.hardware.camera2.params.ColorSpaceTransform':"""public class ColorSpaceTransform {public ColorSpaceTransform(int[] m){assert m.length==18;}}""",
'android.hardware.camera2.params.RggbChannelVector':"""public class RggbChannelVector {public RggbChannelVector(float a,float b,float c,float d){assert a>=1&&d>=1;}}""",
'android.hardware.camera2.params.TonemapCurve':"""public class TonemapCurve {public TonemapCurve(float[] a,float[] b,float[] c){}}""",
'android.hardware.camera2.params.DynamicRangeProfiles':"""public class DynamicRangeProfiles{public static long HLG10=2L;}""",
'android.hardware.camera2.params.OutputConfiguration':"""
import android.view.Surface;
public class OutputConfiguration {
    public Surface surface;
    public static final int TIMESTAMP_BASE_MONOTONIC=2,MIRROR_MODE_NONE=0;
    public int mirror=-1,clock=-1;
    public void setTimestampBase(int v){clock=v;}
    public void setMirrorMode(int v){mirror=v;}
    public long use,profile;
    public OutputConfiguration(Surface s){surface=s;}
    public void setStreamUseCase(long v){use=v;}
    public void setDynamicRangeProfile(long v){profile=v;}
}""",
'android.hardware.camera2.params.SessionConfiguration':"""
import android.hardware.camera2.CameraCaptureSession;
import android.graphics.ColorSpace;
import java.util.*;import java.util.concurrent.Executor;
public class SessionConfiguration {
    public static int SESSION_REGULAR=0;
    public List<OutputConfiguration> configs;
    public CameraCaptureSession.StateCallback cb;
    public Executor executor;
    public ColorSpace.Named space;
    public SessionConfiguration(int t,List<OutputConfiguration> list,Executor e,CameraCaptureSession.StateCallback cb){
        configs=list;executor=e;this.cb=cb;
    }
    public void setColorSpace(ColorSpace.Named name){space=name;}
}""",
'android.hardware.camera2.params.InputConfiguration':"""
public class InputConfiguration { public InputConfiguration(int w,int h,int format){assert format==35||format==34;} }""",
'android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession':"""
import java.util.*;
import android.view.Surface;
import android.os.Handler;
public class CameraConstrainedHighSpeedCaptureSession extends CameraCaptureSession {
    public static int bursts;
    public CameraConstrainedHighSpeedCaptureSession(List<Surface> surfaces){super(surfaces);assert surfaces.size()==2;}
    public List<CaptureRequest> createHighSpeedRequestList(CaptureRequest r){return Collections.nCopies(4,r);}
    public void setRepeatingBurst(List<CaptureRequest> list,CaptureCallback cb,Handler h){
        assert list.size()==4;bursts++;setRepeatingRequest(list.get(0),cb,h);
    }
}""",
'android.media.ImageWriter':"""
import android.view.Surface;
public class ImageWriter {
    public static int writes;
    public static ImageWriter newInstance(Surface s,int n){return new ImageWriter();}
    public void queueInputImage(Image i){writes++;i.close();}
    public void close(){}
}""",
'in.f6.camera.HdrRecorder':"""
import android.view.Surface;
final class HdrRecorder {
    Surface surface=new Surface(this);
    Runnable onFailure;
    HdrRecorder(java.io.FileDescriptor fd,Optics.Dim dim,boolean sound,int angle,Controls c){}
    void start(){} void stop(){} void release(){}
}""",
'in.f6.camera.Features':"""
import java.util.*;
final class Features {
    boolean stream=true,aeLock=true,awbLock=true,autoFlash=true,alwaysFlash=true,manualWhite=true;
    List<Long> uses=Arrays.asList(1L,2L,3L);
    int[] af={0,1,2,3,4};
    static boolean has(int[] a,int m){for(int i:a)if(m==i)return true;return false;}
    Optics.Dim input(int fmt,Optics.Dim d){return d;}
}""",
'in.f6.camera.Lens':"""
import android.hardware.camera2.CameraCharacteristics;
import android.graphics.Rect;
import android.util.Range;
import java.util.*;
final class Lens {
    String id="0"; int angle=90,afAreas=1,aeAreas=1,isoMin=50,isoMax=6400,evMin=-24,evMax=24;
    float focusMax=10f,zoomMin=1f,zoomMax=10f;
    long speedMin=1000L,speedMax=30000000000L;
    boolean front,raw=true,autoFocus=true,continuous=true,continuousVideo=true,ratioZoom=true,
        torch=true,manual=true,eis=true,ois=true;
    Rect sensor=new Rect();
    Range<Integer> fps=new Range<>(30,30);
    Features features=new Features();
    List<Integer> white=Arrays.asList(1,2,3,4,5,6,7,8);
    Optics.Dim rawSize=new Optics.Dim(4096,3072);
    CameraCharacteristics c=new CameraCharacteristics();
}""",
'in.f6.camera.EngineTest':"""
import android.content.ContentResolver;
import android.net.Uri;
import android.os.Handler;
import android.media.*;
import android.hardware.camera2.*;
import android.graphics.SurfaceTexture;
public final class EngineTest implements CameraEngine.Listener {
    Handler h=new Handler();
    CameraManager manager=new CameraManager();
    ContentResolver store=new ContentResolver();
    int previews,saves,stills,recordings,errors;
    boolean paired,mp4;
    CameraEngine engine;
    public void ready(){previews++;}
    public void reading(int iso,long ns){assert iso==320&&ns==8000000;}
    public void movieStarted(){recordings++;}
    public void shotFinished(){stills++;}
    public void saved(Uri u,boolean movie,boolean raw){
        saves++;paired=raw;mp4=movie;
        assert store.gallery.contains(u);
    }
    public void message(String text){}
    public void error(String text,boolean streams){errors++;}
    EngineTest(boolean video,boolean raw){this(video,raw,new Controls());}
    EngineTest(boolean video,boolean raw,Controls controls) {
        Optics.Dim size=new Optics.Dim(1920,1080);
        engine=new CameraEngine(h,h,manager,store,this,new Lens(),size,size,video,raw,controls);
        engine.start(new SurfaceTexture());h.pump();
    }
    void done(){
        engine.close();h.pump();h.elapse();
        assert manager.device.closed&&store.pending.isEmpty()&&Image.open==0;
    }
    public static void main(String[] args){
        for(int order=0;order<6;order++){
            CameraCaptureSession.order=order;
            EngineTest t=new EngineTest(false,true);
            assert t.previews==1;
            t.engine.focus(.7f,.3f);t.h.pump();
            t.engine.capture(270);t.h.pump();
            assert t.paired&&t.saves==1&&t.stills==1&&t.errors==0;
            assert t.store.gallery.size()==2&&DngCreator.tag==1;
            assert CameraCaptureSession.lastPhoto.values.get(CaptureRequest.JPEG_ORIENTATION).equals(0);
            assert CameraCaptureSession.lastPhoto.values.get(CaptureRequest.JPEG_QUALITY).equals((byte)97);
            t.done();
        }
        EngineTest t=new EngineTest(false,false);
        t.engine.capture(0);t.h.pump();t.engine.capture(90);t.h.pump();
        assert t.stills==2&&t.store.gallery.size()==2&&!t.paired;t.done();

        Image.mismatch=true;
        t=new EngineTest(false,true);t.engine.capture(0);t.h.pump();
        assert t.saves==1&&!t.paired&&t.store.gallery.size()==1;t.done();
        Image.mismatch=false;

        t=new EngineTest(false,false);t.store.noSpace=true;
        t.engine.capture(0);t.h.pump();
        assert t.saves==0&&t.store.gallery.isEmpty()&&t.errors==1;t.done();

        CameraCaptureSession.order=9;
        t=new EngineTest(false,false);t.engine.capture(0);t.h.pump();t.h.elapse();
        assert t.errors==1&&t.saves==0;t.done();CameraCaptureSession.order=0;

        CameraDevice.refuse=true;t=new EngineTest(false,true);
        assert t.errors==1&&t.previews==0;t.done();CameraDevice.refuse=false;

        CameraCaptureSession.noFrames=true;t=new EngineTest(false,false);t.h.elapse();
        assert t.errors==1&&t.previews==0;t.done();CameraCaptureSession.noFrames=false;

        for(boolean audio:new boolean[]{false,true}){
            t=new EngineTest(true,false);
            t.engine.record(0,audio);t.h.pump();
            assert t.recordings==1&&MediaRecorder.audio==audio;
            t.engine.stop();t.h.pump();
            assert t.saves==1&&t.mp4&&t.previews==2&&t.store.gallery.size()==1;
            t.done();
        }
        t=new EngineTest(true,false);t.engine.record(0,true);t.h.pump();t.done();
        assert t.saves==1&&t.mp4;
        MediaRecorder.failStop=true;
        t=new EngineTest(true,false);t.engine.record(0,false);t.h.pump();t.engine.stop();t.h.pump();
        assert t.saves==0&&t.previews==2;t.done();
        MediaRecorder.failStop=false;
        Controls c=new Controls();
        c.quality=95;
        for(int n:new int[]{3,5,10}) {
            c.setBurst(n);t=new EngineTest(false,false,c);t.engine.capture(0);t.h.pump();
            assert t.saves==1&&t.stills==1&&t.store.gallery.size()==n&&t.errors==0;
            java.util.Set<String> names=new java.util.HashSet<>();
            for(Uri uri:t.store.gallery)names.add(uri.title);
            assert names.size()==n;
            assert CameraCaptureSession.lastPhoto.values.get(CaptureRequest.JPEG_QUALITY).equals((byte)95);
            t.done();
        }
        for(int code:new int[]{34,35}){
            c.process(code);t=new EngineTest(false,false,c);t.engine.capture(0);t.h.pump();
            assert t.saves==1&&t.store.gallery.size()==1&&t.errors==0;
            assert ImageWriter.writes==code-33;
            t.done();
        }
        c=new Controls();c.setFlash(Controls.FLASH_AUTO);c.af=Controls.AF_MACRO;
        t=new EngineTest(false,false,c);t.engine.capture(0);t.h.pump();t.h.elapse();
        assert t.saves==1&&t.errors==0;
        assert CameraCaptureSession.lastPhoto.values.get(CaptureRequest.CONTROL_AE_MODE).equals(CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH);
        assert CameraCaptureSession.lastPhoto.values.get(CaptureRequest.CONTROL_AF_MODE).equals(CaptureRequest.CONTROL_AF_MODE_MACRO);
        t.done();
        c.setFlash(Controls.FLASH_ON);
        t=new EngineTest(false,false,c);t.engine.capture(0);t.h.pump();t.h.elapse();
        assert t.saves==1&&t.errors==0;
        assert CameraCaptureSession.lastPhoto.values.get(CaptureRequest.CONTROL_AE_MODE).equals(CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH);
        t.done();
        c=new Controls();c.aeLock=true;c.awbLock=true;c.ev=24;
        c.streamUse=true;c.space="SRGB";
        t=new EngineTest(false,false,c);
        assert CameraDevice.config.space.name().equals("SRGB")&&CameraDevice.config.configs.get(1).use==2;
        CaptureRequest r=CameraCaptureSession.lastRepeat;
        assert r.values.get(CaptureRequest.CONTROL_AE_LOCK).equals(true)&&r.values.get(CaptureRequest.CONTROL_AWB_LOCK).equals(true);
        assert r.values.get(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION).equals(24);
        t.done();
        c=new Controls();c.setWB(0,4600);c.focus=3;c.tone=CaptureRequest.TONEMAP_MODE_CONTRAST_CURVE;
        c.iso=800;c.exposure=1000000000L;
        t=new EngineTest(false,false,c);
        r=CameraCaptureSession.lastRepeat;
        assert r.values.containsKey(CaptureRequest.COLOR_CORRECTION_GAINS)&&r.values.containsKey(CaptureRequest.TONEMAP_CURVE);
        assert r.values.get(CaptureRequest.SENSOR_EXPOSURE_TIME).equals(100000000L);
        assert r.values.get(CaptureRequest.LENS_FOCUS_DISTANCE).equals(3.0f);
        t.engine.capture(0);t.h.pump();
        assert CameraCaptureSession.lastPhoto.values.get(CaptureRequest.SENSOR_EXPOSURE_TIME).equals(1000000000L);
        t.done();
        c=new Controls();c.fpsLow=24;c.fpsHigh=24;
        t=new EngineTest(true,false,c);t.engine.record(0,true);t.h.pump();
        assert MediaRecorder.rate==24&&t.recordings==1;
        assert CameraCaptureSession.lastRepeat.values.get(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE).equals(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON);
        t.engine.stop();t.h.pump();t.done();
        c.setSlow(120);t=new EngineTest(true,false,c);t.engine.record(0,true);t.h.pump();
        assert t.recordings==1&&MediaRecorder.slow==120&&MediaRecorder.rate==30&&!MediaRecorder.audio;
        assert CameraConstrainedHighSpeedCaptureSession.bursts>0;
        t.engine.stop();t.h.pump();t.done();
        c=new Controls();c.setHdr(true);t=new EngineTest(true,false,c);t.engine.record(0,false);t.h.pump();
        assert t.recordings==1&&CameraDevice.config.configs.get(1).profile==2;
        t.engine.stop();t.h.pump();t.done();
        System.out.println("PASS · 28 simulated camera, storage and session scenarios");

    }
}"""
}

# Integer keys stand in for Android's typed keys in the host harness.
import re
combined=(app/'Requests.java').read_text()+(app/'CameraEngine.java').read_text()
keys=sorted(set(re.findall(r"\b(?:SENSOR|CONTROL|LENS|FLASH|SCALER|TONEMAP|COLOR|EDGE|SHADING|NOISE|HOT|JPEG)_[A-Z_0-9]+",combined)))
defaults={'CONTROL_AF_MODE_OFF':0,'CONTROL_AF_MODE_AUTO':1,'CONTROL_AF_MODE_MACRO':2,
          'CONTROL_AF_MODE_CONTINUOUS_VIDEO':3,'CONTROL_AF_MODE_CONTINUOUS_PICTURE':4}
keys=sorted((set(keys)|set(defaults))-{"FLASH_ON","FLASH_AUTO","FLASH_OFF"})
constants="public static final int "+",".join(k+"="+str(defaults.get(k,100+i)) for i,k in enumerate(keys))+";"
cr="android.hardware.camera2.CaptureRequest"
sources[cr]=sources[cr].replace("REQUEST_CONSTANTS",constants)
import profiles
profiles.add(sources,app)
import motion_fixture, check_movie
motion_fixture.add(sources)
import color_fixture
color_fixture.add(sources)
with TemporaryDirectory() as tmp:
    out=Path(tmp)
    check_movie.generate(out)
    files=[app/(n+'.java') for n in ['CameraEngine','Media','Controls','Cube','Grade','JpegGrade','PhotoTags','Optics','Streams','Requests','Lens','Features','MotionRecorder','JpegMov','RecordingModes']]
    for class_name,body in sources.items():
        pkg,name=class_name.rsplit('.',1)
        filename=out/(name+'.java')
        filename.write_text('package '+pkg+';\n'+body)
        files.append(filename)
    subprocess.run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','-encoding','UTF-8','-d',out,*files],check=True)
    subprocess.run(['java','-ea','-cp',out,'in.f6.camera.EngineTest'],check=True,cwd=out)
    check_movie.inspect(out/'original.mov',90,False,5)
    check_movie.inspect(out/'actual.mov',90,False,3)

    for name in ['test.jpg','original.mov','noir.jpg','actual.mov']:
        b=subprocess.check_output(['ffmpeg','-loglevel','error','-threads','1','-i',str(out/name),
                '-frames:v','1','-vf','scale=64:48','-pix_fmt','rgb24','-f','rawvideo','-'])
        assert len(b)==64*48*3
        chroma=max(abs(int(r)-int(g)) for r,g in zip(b[0::3],b[1::3]))
        if name in ('noir.jpg','actual.mov'):assert chroma<=3,(name,chroma)
        else:assert chroma>=150,(name,chroma)
    print('PASS · independently decoded JPEG and 4096 × 3072 MOV pixel checks, color and monochrome')
