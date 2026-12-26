"""Android stream doubles for the encoder rejection and native JPEG recording regression test."""
def add(s):
    s['android.os.Handler']=s['android.os.Handler'].replace('public class Handler {','public class Handler {public Handler(){} public Handler(Object l){}')
    s['android.os.HandlerThread']="""public class HandlerThread extends Thread {
        public HandlerThread(String n){super(n);}
        public boolean quitSafely(){return true;}
        public Object getLooper(){return this;}
    }"""
    s['android.system.StructStatVfs']='public class StructStatVfs {public long f_blocks=0,f_frsize=4096,f_bavail=1000000;}'
    s['android.system.Os']='public class Os {public static StructStatVfs fstatvfs(java.io.FileDescriptor fd){return new StructStatVfs();}}'
    s['android.os.ParcelFileDescriptor']=s['android.os.ParcelFileDescriptor'].replace('    public java.io.FileDescriptor',"""
        public static ParcelFileDescriptor dup(java.io.FileDescriptor fd){return new ParcelFileDescriptor();}
        public static class AutoCloseOutputStream extends java.io.FileOutputStream {
            public AutoCloseOutputStream(ParcelFileDescriptor ignored)throws java.io.IOException{super("actual.mov");}
        }
        public java.io.FileDescriptor""")
    s['android.media.AudioFormat']='public class AudioFormat {public static final int CHANNEL_IN_MONO=1,ENCODING_PCM_16BIT=2;}'
    s['android.media.AudioRecord']="""public class AudioRecord {
        public static final int STATE_INITIALIZED=1;
        public static int getMinBufferSize(int r,int c,int e){return 8192;}
        public AudioRecord(int source,int r,int c,int e,int n){}
        public int getState(){return 1;}
        public void startRecording(){}
        public void release(){}
        public void stop(){}
        public int read(byte[] b,int p,int n){return -1;}
    }"""
    s['android.media.ImageReader']=s['android.media.ImageReader'].replace('    public Image acquireNextImage()', '    public Image acquireLatestImage(){return acquireNextImage();} public Image acquireNextImage()')
    s['android.media.Image']=s['android.media.Image'].replace('public class Image {','public class Image implements AutoCloseable { public static byte[] jpeg; public static long ts;').replace('return mismatch?124:123;', 'return jpeg==null?(mismatch?124:123):(ts+=100000000L);').replace('wrap(new byte[]{7,2,5})', 'wrap(jpeg==null?new byte[]{7,2,5}:jpeg)')
    sm='android.hardware.camera2.params.StreamConfigurationMap'
    s[sm]=s[sm].replace('    public Size[] getOutputSizes(Class<?> type)', '    public long getOutputMinFrameDuration(Class<?> type,Size size){return 33333334L;} public Size[] getOutputSizes(Class<?> type)')
    mi='android.media.MediaCodecInfo'
    s[mi]=s[mi].replace('public class MediaCodecInfo {','public class MediaCodecInfo {public static boolean lower=false;').replace('return w<=3840&&h<=2160&&fps<=120;', 'return w<=3840&&h<=2160&&fps<=120||lower&&w==4096&&h==3072&&fps<=15;')
    test='in.f6.camera.EngineTest'
    s[test]=s[test].replace('Optics.Dim size=new Optics.Dim(1920,1080);','Optics.Dim size=controls.motion?new Optics.Dim(4096,3072):new Optics.Dim(1920,1080);')
    s[test]=s[test].replace('    public static void main(String[] args){','    public static void main(String[] args)throws Exception{')
    s[test]=s[test].replace('        System.out.println("PASS · 28 simulated', """
        Optics.Dim full=new Optics.Dim(4096,3072);
        java.util.List<RecordingModes.Choice> rejected=RecordingModes.list(camera(0),full);
        assert rejected.size()==1&&rejected.get(0).codec==RecordingModes.JPEG;
        assert RecordingModes.list(camera(1),full).isEmpty();
        MediaCodecInfo.lower=true;
        java.util.List<RecordingModes.Choice> slower=RecordingModes.list(camera(0),full);
        assert slower.size()>1&&slower.get(0).high==15;
        for(RecordingModes.Choice v:slower)assert v.high<=15;
        MediaCodecInfo.lower=false;
        c=new Controls();c.setSlow(120);c.setHdr(true);
        rejected.get(0).apply(c);
        assert !c.hdr&&!c.slowMotion()&&c.motion&&!c.hevc;
        assert RecordingModes.persisted(rejected,rejected.get(0).key()).matches(c);
        java.util.List<RecordingModes.Choice> hd=RecordingModes.list(camera(0),new Optics.Dim(1920,1080));
        assert RecordingModes.direct(hd,c).codec==RecordingModes.AVC;
        Image.jpeg=java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("test.jpg"));
        t=new EngineTest(true,false,c);t.engine.record(0,false);t.h.pump();
        CaptureRequest q=CameraCaptureSession.lastRepeat;
        assert t.recordings==1&&q.targets.size()==2;
        assert q.values.get(CaptureRequest.JPEG_ORIENTATION).equals(0);
        assert q.values.get(CaptureRequest.JPEG_QUALITY).equals((byte)85);
        ImageReader jpeg=(ImageReader)q.targets.get(1).owner;
        for(int k=0;k<5;k++)jpeg.deliver();
        t.engine.stop();t.h.pump();
        assert t.store.gallery.size()==1&&t.store.gallery.get(0).title.endsWith(".mov")&&t.saves==1;
        t.done();
        System.out.println("PASS · no MP4 encoder, 15 fps ceiling, 3072p MOV record and publish, return to 1080p");
        System.out.println("PASS · 28 simulated""")
