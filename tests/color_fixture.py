"""Host test doubles for the Android bitmap codec and video surface. The LUT math is production code."""
def add(s):
    s['android.media.Image']=s['android.media.Image'].replace('public static long ts;', 'public static long ts;public static boolean isStill;').replace('return jpeg==null?', 'return jpeg==null||isStill?')
    s['android.graphics.ColorSpace']=s['android.graphics.ColorSpace'].replace('public enum','public static ColorSpace get(Named name){return new ColorSpace();} public enum')
    s['android.graphics.Bitmap']="""
    import java.awt.image.BufferedImage;
    import javax.imageio.ImageIO;
    public class Bitmap {
        BufferedImage img;
        public enum Config {ARGB_8888}
        public enum CompressFormat {JPEG}
        public void recycle(){img.flush();}
        public int getWidth(){return img.getWidth();}
        public int getHeight(){return img.getHeight();}
        public void getPixels(int[] data,int pos,int stride,int x,int y,int w,int h){
            img.getRGB(x,y,w,h,data,pos,stride);
        }
        public void setPixels(int[] data,int pos,int stride,int x,int y,int w,int h){
            img.setRGB(x,y,w,h,data,pos,stride);
        }
        public boolean compress(CompressFormat fmt,int quality,java.io.OutputStream out){
            try{return ImageIO.write(img,"jpeg",out);}
            catch(java.io.IOException e){return false;}
        }
    }"""
    s['android.graphics.BitmapFactory']="""
    public class BitmapFactory {
        public static class Options {
            public Bitmap.Config inPreferredConfig;
            public ColorSpace inPreferredColorSpace;
            public Bitmap inBitmap;
            public boolean inMutable;
        }
        public static Bitmap decodeByteArray(byte[] data,int start,int len,Options options){
            assert options.inMutable;
            try{
                Bitmap b=options.inBitmap==null?new Bitmap():options.inBitmap;
                b.img=javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(data,start,len));
                return b.img==null?null:b;
            }catch(Exception e){return null;}
        }
    }"""
    s['in.f6.camera.LutVideo']="""
    import android.view.Surface;
    final class LutVideo {
        final Surface input;
        static int live,starts;
        Runnable onFailure;
        LutVideo(Surface out,Optics.Dim size,Grade g){
            assert g!=null;live++;input=out;
        }
        void start(){starts++;}
        void release(){live--;}
    }"""
    test='in.f6.camera.EngineTest'
    s[test]=s[test].replace('        System.out.println("PASS · no MP4 encoder', """
        java.nio.file.Files.move(java.nio.file.Paths.get("actual.mov"),java.nio.file.Paths.get("original.mov"));
        Grade noir=Grade.bake(6,null,100,0,0,0);
        c.grade=noir;
        t=new EngineTest(true,false,c);t.engine.record(0,false);t.h.pump();
        jpeg=(ImageReader)CameraCaptureSession.lastRepeat.targets.get(1).owner;
        for(int k=0;k<3;k++)jpeg.deliver();
        t.engine.stop();t.h.pump();
        assert t.saves==1&&t.errors==0;
        t.done();
        Image.isStill=true;
        t=new EngineTest(false,true);
        t.engine.color(noir,true);t.engine.capture(0);t.h.pump();
        assert t.saves==1&&t.paired&&t.store.gallery.size()==3&&t.errors==0;
        assert t.store.gallery.get(0).title.endsWith("_Original.jpg");
        t.done();
        byte[] photo=JpegGrade.photo(Image.jpeg,noir,96);
        java.nio.file.Files.write(java.nio.file.Paths.get("noir.jpg"),photo);
        Image.jpeg=null;
        c=new Controls();c.grade=noir;c.keepOriginal=true;
        t=new EngineTest(false,false,c);
        t.engine.capture(0);t.h.pump();
        assert t.saves==1&&t.errors==0&&t.store.gallery.size()==1;
        t.done();
        t=new EngineTest(true,false,c);
        t.engine.record(0,true);t.h.pump();
        assert LutVideo.live==1&&LutVideo.starts==1&&t.recordings==1;
        assert CameraDevice.config.configs.get(1).clock==2&&CameraDevice.config.configs.get(1).mirror==0;
        t.engine.stop();t.h.pump();t.done();
        assert LutVideo.live==0&&t.saves==1;
        c.setSlow(120);t=new EngineTest(true,false,c);
        t.engine.record(0,false);t.h.pump();
        assert LutVideo.live==0&&t.recordings==1;
        t.engine.stop();t.h.pump();t.done();
        System.out.println("PASS · graded full-size JPEG and MOV, original plus DNG, JPEG recovery, MP4 routing and slow motion bypass");
        System.out.println("PASS · no MP4 encoder""")
