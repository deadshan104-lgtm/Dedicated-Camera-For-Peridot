package in.f6.camera;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.io.*;

public final class MovTest {
    public static void main(String[] args)throws Exception{
        Path box=Paths.get(args[0]);
        byte[] frame=Files.readAllBytes(box.resolve("test.jpg"));
        int[] times={0,95,204,302,455,557,689,719,814,936};
        for(int angle:new int[]{0,90,180,270}){
            boolean sound=angle!=180;
            Path f=box.resolve("clip"+angle+".mov");
            try(RandomAccessFile raf=new RandomAccessFile(f.toFile(),"rw")){
                FileChannel file=raf.getChannel();
                JpegMov clip=new JpegMov(file,4096,3072,angle);
                byte[] pcm=new byte[9600];
                for(int j=0;j<times.length;j++){
                    clip.frame(ByteBuffer.wrap(frame),1234567000000L+times[j]*1000000L);
                    if(sound) {
                        ByteBuffer data=ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN);
                        for(int s=0;s<4800;s++)data.putShort((short)(Math.sin(2*Math.PI*440*s/48000)*3000));
                        clip.sound(pcm,9600);
                    }
                }
                clip.finish(1000);
                JpegMov.Index index=JpegMov.index(file);
                assert index.w==4096&&index.h==3072&&index.rotation==angle;
                assert index.duration==1000&&index.frames.size()==10;
                assert index.audio.size()==(sound?10:0);
                for(int j=0;j<times.length;j++){
                    JpegMov.Sample sample=index.frames.get(j);
                    assert sample.ms==times[j]&&sample.bytes==frame.length;
                    ByteBuffer buffer=ByteBuffer.allocate(sample.bytes);
                    JpegMov.read(file,sample.pos,buffer);
                    assert java.util.Arrays.equals(buffer.array(),frame);
                }
            }
        }
        try(RandomAccessFile raf=new RandomAccessFile(box.resolve("invalid.mov").toFile(),"rw")){
            JpegMov writer=new JpegMov(raf.getChannel(),1920,1080,90);
            boolean rejected=false;
            try{writer.frame(ByteBuffer.wrap(frame),1);}catch(IOException e){rejected=true;}
            assert rejected&&writer.count()==0;
            try{writer.finish(1000);throw new AssertionError("empty clip");}catch(IOException expected){}
        }
        System.out.println("PASS · native 4096 × 3072 frame sizes, timestamps, index, audio and rotations");
    }
}
