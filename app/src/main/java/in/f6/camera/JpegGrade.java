package in.f6.camera;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ColorSpace;
import java.io.*;
import java.nio.ByteBuffer;

/** Runs only on a camera or JPEG worker and keeps at most one decoded frame. */
final class JpegGrade implements AutoCloseable {
    private final Grade grade;
    private final int quality;
    private final BitmapFactory.Options options=new BitmapFactory.Options();
    private final Buffer out=new Buffer();
    private byte[] input;
    private int[] strip;
    private static final class Buffer extends ByteArrayOutputStream {
        ByteBuffer view(){return ByteBuffer.wrap(buf,0,count);}
    }
    JpegGrade(Grade grade,int quality){
        this.grade=grade;this.quality=quality;
        options.inPreferredColorSpace=ColorSpace.get(ColorSpace.Named.SRGB);
        options.inPreferredConfig=Bitmap.Config.ARGB_8888;
        options.inMutable=true;
    }
    static byte[] photo(byte[] original,Grade grade,int quality) throws IOException{
        try(JpegGrade painter=new JpegGrade(grade,quality)){
            painter.process(original,original.length);
            return PhotoTags.restore(original,painter.out.toByteArray());
        }
    }
    ByteBuffer frame(ByteBuffer bytes)throws IOException{
        int count=bytes.remaining();
        if(input==null||input.length<count)input=new byte[count+16384];
        bytes.get(input,0,count);
        process(input,count);
        return out.view();
    }
    private void process(byte[] bytes,int length)throws IOException{
        Bitmap b=BitmapFactory.decodeByteArray(bytes,0,length,options);
        if(b==null)throw new IOException("JPEG decoding failed");
        options.inBitmap=b;
        int w=b.getWidth(),h=b.getHeight();
        if(strip==null||strip.length<w*48)strip=new int[w*48];
        for(int y=0;y<h;y+=48){
            int rows=Math.min(h-y,48);
            b.getPixels(strip,0,w,0,y,w,rows);
            grade.apply(strip,w*rows);
            b.setPixels(strip,0,w,0,y,w,rows);
        }
        out.reset();
        if(!b.compress(Bitmap.CompressFormat.JPEG,quality,out))throw new IOException("JPEG compression failed");
    }
    @Override public void close(){
        if(options.inBitmap!=null){options.inBitmap.recycle();options.inBitmap=null;}
        input=null;strip=null;
    }
}
