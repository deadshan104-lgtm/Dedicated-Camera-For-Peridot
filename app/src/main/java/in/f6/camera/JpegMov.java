package in.f6.camera;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.*;

/**
 * Streaming QuickTime writer for camera-native JPEG samples and optional
 * 48 kHz mono signed little-endian PCM. Only the sample index stays in memory.
 */
final class JpegMov {
    static final int AUDIO=48000, CLOCK=1000;
    private static final long MARK=0x46364d4f56494458L; // F6MOVIDX
    private static final int MAX_ENTRIES=600000;
    static final class Sample {
        final long pos;
        final int bytes,ms;
        Sample(long pos,int size,int time){this.pos=pos;bytes=size;ms=time;}
    }
    static final class Index {
        int w,h,rotation,duration,pcm;
        final List<Sample> frames=new ArrayList<>(),audio=new ArrayList<>();
    }
    private final Index idx=new Index();
    private final FileChannel file;
    private long first=-1;
    private boolean closed;
    private static final class Boxes extends ByteArrayOutputStream {
        final DataOutputStream d=new DataOutputStream(this);
        int open(String name)throws IOException{
            int at=count;d.writeInt(0);d.writeBytes(name);return at;
        }
        void done(int at){ByteBuffer.wrap(buf).putInt(at,count-at);}
        void zero(int n){for(int i=0;i<n;i++)write(0);}
        void ints(int... values)throws IOException{for(int i:values)d.writeInt(i);}
        void shorts(int... values)throws IOException{for(int i:values)d.writeShort(i);}
        ByteBuffer bytes(){return ByteBuffer.wrap(buf,0,count);}
    }
    JpegMov(FileChannel channel,int w,int h,int angle)throws IOException{
        file=channel;idx.w=w;idx.h=h;idx.rotation=angle;
        file.truncate(0);file.position(0);
        Boxes b=new Boxes();
        int f=b.open("ftyp");b.d.writeBytes("qt  ");b.d.writeInt(512);b.d.writeBytes("qt  ");b.done(f);
        b.ints(1);b.d.writeBytes("mdat");b.d.writeLong(0L); // 64-bit size patched at completion
        write(b.bytes());
    }
    private void write(ByteBuffer data)throws IOException{
        while(data.hasRemaining())if(file.write(data)<=0)throw new IOException("No more space for video");
    }
    private static ByteBuffer validate(ByteBuffer source,int w,int h)throws IOException{
        ByteBuffer b=source.slice();
        int end=b.limit();
        if(end<12||end>64*1024*1024||b.getShort(0)!=(short)0xffd8)throw new IOException("Missing JPEG header");
        int p=2;
        boolean found=false;
        while(p+4<=end&&(b.get(p)&255)==255) {
            while(p<end&&(b.get(p)&255)==255)p++;
            if(p+3>end)break;
            int kind=b.get(p++)&255;
            if(kind==0xda||kind==0xd9)break;
            int n=b.getShort(p)&65535;
            if(n<2||p+n>end)break;
            if(kind==0xc0||kind==0xc1||kind==0xc2){
                if(n<8||(b.getShort(p+3)&65535)!=h||(b.getShort(p+5)&65535)!=w)
                    throw new IOException("Camera returned a different frame size");
                found=true;break;
            }
            p+=n;
        }
        if(!found)throw new IOException("Invalid JPEG dimensions");
        while(end>=2&&b.getShort(end-2)!=(short)0xffd9)end--;
        if(end<=p)throw new IOException("Incomplete JPEG");
        b.limit(end);return b;
    }
    synchronized void frame(ByteBuffer jpeg,long timestampNs)throws IOException{
        if(closed)return;
        ByteBuffer data=validate(jpeg,idx.w,idx.h);
        if(idx.frames.size()>=MAX_ENTRIES)throw new IOException("Frame limit");
        if(first<0)first=timestampNs;
        int t=(int)Math.max(0L,(timestampNs-first+500000)/1000000);
        if(!idx.frames.isEmpty())t=Math.max(t,idx.frames.get(idx.frames.size()-1).ms+1);
        Sample frame=new Sample(file.position(),data.remaining(),t);
        write(data);idx.frames.add(frame);
    }
    synchronized void sound(byte[] pcm,int n)throws IOException{
        if(closed||n==0)return;
        if(idx.audio.size()>=MAX_ENTRIES||n%2!=0||n>pcm.length||n<0)throw new IOException("Invalid audio chunk");
        Sample a=new Sample(file.position(),n,idx.pcm/48);
        write(ByteBuffer.wrap(pcm,0,n));idx.audio.add(a);idx.pcm+=n/2;
    }
    synchronized int count(){return idx.frames.size();}
    synchronized String stats(){
        int n=idx.frames.size();
        if(n<2)return "Starting";
        Sample last=idx.frames.get(n-1);
        double fps=(n-1)*1000./Math.max(1,last.ms);
        return String.format(Locale.US,"%.1f fps · %.0f MB",fps,(last.pos+last.bytes)/1000000.);
    }
    synchronized void finish(long elapsedMs)throws IOException{
        if(closed)return;
        closed=true;
        if(idx.frames.size()<2)throw new IOException("Fewer than two video frames");
        int last=idx.frames.get(idx.frames.size()-1).ms;
        idx.duration=Math.max(last+1,idx.pcm>0?(idx.pcm+47)/48:(int)Math.min(elapsedMs,last+1500));
        long end=file.position();
        ByteBuffer size=ByteBuffer.allocate(8);size.putLong(end-20);size.flip();
        file.position(28);write(size);file.position(end);
        int duration=Math.max(idx.duration,(idx.pcm+47)/48);
        Boxes b=new Boxes();
        int moov=b.open("moov");
        int mvhd=b.open("mvhd");
        b.ints(0,0,0,CLOCK,duration,65536);b.shorts(256);b.zero(10);
        matrix(b,0);b.zero(24);b.ints(idx.pcm==0?2:3);b.done(mvhd);
        track(b,false);
        if(idx.pcm>0)track(b,true);
        b.done(moov);
        // Optional seek table for the app's own viewer. Other players skip the free atom.
        int free=b.open("free");
        long indexPos=end+free;
        b.ints(idx.w,idx.h,idx.rotation,idx.duration,idx.frames.size(),idx.audio.size());
        for(Sample s:idx.frames){b.d.writeLong(s.pos);b.ints(s.bytes,s.ms);}
        for(Sample s:idx.audio){b.d.writeLong(s.pos);b.ints(s.bytes,s.ms);}
        b.d.writeLong(indexPos);b.d.writeLong(MARK);b.done(free);
        write(b.bytes());file.force(false);
    }
    private void matrix(Boxes b,int r)throws IOException{
        int one=65536,x=idx.w*one,y=idx.h*one,u=1<<30;
        switch(r){
            case 90:b.ints(0,one,0,-one,0,0,y,0,u);break;
            case 180:b.ints(-one,0,0,0,-one,0,x,y,u);break;
            case 270:b.ints(0,-one,0,one,0,0,0,x,u);break;
            default:b.ints(one,0,0,0,one,0,0,0,u);
        }
    }
    private void track(Boxes b,boolean audio)throws IOException{
        int track=b.open("trak"),tk=b.open("tkhd");
        b.ints(7,0,0,audio?2:1,0,audio?(idx.pcm+47)/48:idx.duration);
        b.zero(8);b.shorts(0,0,audio?256:0,0);
        matrix(b,audio?0:idx.rotation);b.ints(audio?0:idx.w<<16,audio?0:idx.h<<16);b.done(tk);
        int mdia=b.open("mdia"),mdhd=b.open("mdhd");
        b.ints(0,0,0,audio?AUDIO:CLOCK,audio?idx.pcm:idx.duration);b.shorts(0,0);b.done(mdhd);
        handler(b,"mhlr",audio?"soun":"vide");
        int minf=b.open("minf");
        int header=b.open(audio?"smhd":"vmhd");
        if(audio)b.ints(0,0);else b.ints(1,0,0);b.done(header);
        handler(b,"dhlr","url ");
        int dinf=b.open("dinf"),dref=b.open("dref");
        b.ints(0,1);int url=b.open("url ");b.ints(1);b.done(url);b.done(dref);b.done(dinf);
        int stbl=b.open("stbl");
        int stsd=b.open("stsd");b.ints(0,1);
        int desc=b.open(audio?"sowt":"jpeg");
        b.zero(6);b.shorts(1);
        if(audio){
            b.zero(8);b.shorts(1,16,0,0);b.ints(AUDIO<<16);
        }else {
            b.shorts(0,0);b.d.writeBytes("appl");b.ints(0,512);
            b.shorts(idx.w,idx.h);b.ints(72<<16,72<<16,0);b.shorts(1);
            b.write(11);b.d.writeBytes("Motion JPEG");b.zero(20);b.shorts(24,-1);
        }
        b.done(desc);b.done(stsd);
        List<Sample> samples=audio?idx.audio:idx.frames;
        int n=samples.size();
        int stts=b.open("stts");b.ints(0);
        if(audio)b.ints(1,idx.pcm,1);
        else {
            b.ints(n);
            for(int i=0;i<n;i++){
                int stop=i+1<n?samples.get(i+1).ms:idx.duration;
                b.ints(1,stop-samples.get(i).ms);
            }
        }
        b.done(stts);
        int sc=b.open("stsc");b.ints(0);
        if(!audio)b.ints(1,1,1,1);
        else {
            int entries=0,prev=-1;
            for(Sample s:samples)if(s.bytes!=prev){entries++;prev=s.bytes;}
            b.ints(entries);prev=-1;
            for(int i=0;i<n;i++){
                int len=samples.get(i).bytes;
                if(len!=prev){b.ints(i+1,len/2,1);prev=len;}
            }
        }
        b.done(sc);
        int sz=b.open("stsz");b.ints(0,audio?2:0,audio?idx.pcm:n);
        if(!audio)for(Sample s:samples)b.ints(s.bytes);
        b.done(sz);
        int offsets=b.open("co64");b.ints(0,n);for(Sample s:samples)b.d.writeLong(s.pos);
        b.done(offsets);
        b.done(stbl);b.done(minf);b.done(mdia);b.done(track);
    }
    private static void handler(Boxes b,String type,String subtype)throws IOException{
        int box=b.open("hdlr");b.ints(0);b.d.writeBytes(type);b.d.writeBytes(subtype);b.zero(13);b.done(box);
    }
    static void read(FileChannel file,long pos,ByteBuffer target)throws IOException{
        while(target.hasRemaining()){
            int n=file.read(target,pos);
            if(n<=0)throw new EOFException();
            pos+=n;
        }
        target.flip();
    }
    static Index index(FileChannel file)throws IOException{
        long end=file.size();
        if(end<84)throw new IOException("No video");
        ByteBuffer suffix=ByteBuffer.allocate(16);
        read(file,end-16,suffix);
        long at=suffix.getLong();
        if(suffix.getLong()!=MARK||at<36||at>end-48||end-at>32L*MAX_ENTRIES+48)
            throw new IOException("No F6 index");
        ByteBuffer data=ByteBuffer.allocate((int)(end-at-16));
        read(file,at,data);
        if(data.getInt()!=end-at||data.getInt()!=0x66726565)throw new IOException("Invalid index");
        Index i=new Index();
        i.w=data.getInt();i.h=data.getInt();i.rotation=data.getInt();i.duration=data.getInt();
        int count=data.getInt(),audio=data.getInt();
        if(count<2||audio<0||count>MAX_ENTRIES||audio>MAX_ENTRIES||data.remaining()!=16*(count+audio)||
           i.w<1||i.h<1||i.w>16384||i.h>16384||i.duration<=0)throw new IOException("Invalid clip");
        for(int k=0;k<count+audio;k++){
            long pos=data.getLong();int size=data.getInt(),ms=data.getInt();
            if(size<1||size>(k<count?67108864:131072)||pos<36||pos>at-size||ms<0)throw new IOException("Invalid sample");
            (k<count?i.frames:i.audio).add(new Sample(pos,size,ms));
        }
        return i;
    }
}
