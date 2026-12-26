package in.f6.camera;

import android.media.*;
import android.view.Surface;
import android.os.SystemClock;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import static android.media.MediaFormat.*;
import static in.f6.camera.Optics.*;

/** Native 10-bit HLG path. Keep video buffers on the GPU/codec surface. */
final class HdrRecorder {
    Surface surface;
    Runnable onFailure;
    private MediaCodec video,audio;
    private AudioRecord microphone;
    private MediaMuxer mux;
    private Thread pump;
    private volatile boolean ending;
    private volatile Exception failure;
    private final int[] tracks={-1,-1};
    private final long[] first={-1,-1},last={-1,-1};
    private int audioIn=-1,queuedBytes;
    private boolean muxing,videoDone,audioDone,audioEnd;
    private long samples;
    private final ArrayDeque<Packet> pending=new ArrayDeque<>();
    private static final int RATE=48000;
    private static final class Packet {
        final int type;
        final ByteBuffer bytes;
        final MediaCodec.BufferInfo data=new MediaCodec.BufferInfo();
        Packet(int type,ByteBuffer buf,MediaCodec.BufferInfo info) {
            this.type=type;
            bytes=ByteBuffer.allocateDirect(info.size);
            bytes.put(buf).flip();
            data.set(0,info.size,info.presentationTimeUs,info.flags);
        }
    }

    HdrRecorder(FileDescriptor fd,Dim size,boolean sound,int angle,Controls c)throws IOException {
        try{
            MediaFormat format=createVideoFormat(MIMETYPE_VIDEO_HEVC,size.w,size.h);
            format.setInteger(KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            format.setInteger(KEY_PROFILE,MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10);
            format.setInteger(KEY_BIT_RATE,c.bits(size));
            format.setInteger(KEY_FRAME_RATE,c.rate());
            format.setInteger(KEY_I_FRAME_INTERVAL,1);
            format.setInteger(KEY_MAX_B_FRAMES,0);
            format.setInteger(KEY_COLOR_STANDARD,COLOR_STANDARD_BT2020);
            format.setInteger(KEY_COLOR_RANGE,COLOR_RANGE_LIMITED);
            format.setInteger(KEY_COLOR_TRANSFER,COLOR_TRANSFER_HLG);
            String encoder=new MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(format);
            video=encoder==null?MediaCodec.createEncoderByType(MIMETYPE_VIDEO_HEVC):MediaCodec.createByCodecName(encoder);
            video.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
            surface=video.createInputSurface();
            video.start();
            if(sound){
                MediaFormat a=createAudioFormat(MIMETYPE_AUDIO_AAC,RATE,1);
                a.setInteger(KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);
                a.setInteger(KEY_BIT_RATE,128000);
                audio=MediaCodec.createEncoderByType(MIMETYPE_AUDIO_AAC);
                audio.configure(a,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
                audio.start();
                int bytes=AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
                microphone=new AudioRecord(MediaRecorder.AudioSource.CAMCORDER,RATE,AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,Math.max(16384,bytes*4));
                if(microphone.getState()!=AudioRecord.STATE_INITIALIZED)throw new IOException("Microphone initialization failed");
            } else audioDone=true;
            mux=new MediaMuxer(fd,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            mux.setOrientationHint(angle);
        }catch(IOException|RuntimeException e){release();throw e;}
    }
    void start(){
        if(microphone!=null)microphone.startRecording();
        pump=new Thread(this::encode,"F6 HEVC writer");pump.start();
    }
    private void encode(){
        boolean signaled=false;
        long deadline=0;
        try{
            while(!videoDone||!audioDone){
                if(ending&&!signaled) {
                    signaled=true;deadline=SystemClock.elapsedRealtime()+3000;
                    video.signalEndOfInputStream();
                    if(microphone!=null)microphone.stop();
                }
                if(signaled&&SystemClock.elapsedRealtime()>deadline)throw new IOException("Encoder timeout");
                if(audio!=null&&!audioEnd)feedAudio(signaled);
                if(!videoDone)videoDone=drain(video,0,2000);
                if(!audioDone)audioDone=drain(audio,1,videoDone?2000:0);
            }
        }catch(Exception e){
            failure=e;
            if(!ending&&onFailure!=null)onFailure.run();
        }
    }
    private void feedAudio(boolean stop)throws IOException{
        if(audioIn<0)audioIn=audio.dequeueInputBuffer(0);
        if(audioIn<0)return;
        int n=0;
        if(!stop){
            ByteBuffer in=audio.getInputBuffer(audioIn);
            in.clear();
            n=microphone.read(in,Math.min(4096,in.remaining()),AudioRecord.READ_NON_BLOCKING);
            if(n<0)throw new IOException("Microphone read failed");
            if(n==0)return;
        }
        audio.queueInputBuffer(audioIn,0,n,samples*1000000L/RATE,stop?MediaCodec.BUFFER_FLAG_END_OF_STREAM:0);
        audioEnd=stop;samples+=n/2;audioIn=-1;
    }
    private boolean drain(MediaCodec codec,int type,long wait)throws IOException{
        MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
        int index=codec.dequeueOutputBuffer(info,wait);
        if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
            MediaFormat actual=codec.getOutputFormat();
            if(type==0){
                int profile=actual.getInteger(KEY_PROFILE,-1);
                if(profile==MediaCodecInfo.CodecProfileLevel.HEVCProfileMain||
                   actual.getInteger(KEY_COLOR_TRANSFER,COLOR_TRANSFER_HLG)!=COLOR_TRANSFER_HLG)
                    throw new IOException("Encoder declined the requested HDR profile");
            }
            tracks[type]=mux.addTrack(actual);
            if(!muxing&&tracks[0]>=0&&(audio==null||tracks[1]>=0)){
                mux.start();muxing=true;
                while(!pending.isEmpty()){
                    Packet p=pending.removeFirst();mux.writeSampleData(tracks[p.type],p.bytes,p.data);
                }
            }
        }else if(index>=0) {
            try {
                if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                    ByteBuffer data=codec.getOutputBuffer(index);
                    data.position(info.offset);data.limit(info.offset+info.size);
                    if(first[type]<0)first[type]=info.presentationTimeUs;
                    info.presentationTimeUs=Math.max(info.presentationTimeUs-first[type],last[type]+1);
                    last[type]=info.presentationTimeUs;
                    if(muxing)mux.writeSampleData(tracks[type],data,info);
                    else {
                        queuedBytes+=info.size;
                        if(queuedBytes>12000000)throw new IOException("Missing track");
                        pending.add(new Packet(type,data,info));
                    }
                }
            }finally{codec.releaseOutputBuffer(index,false);}
            if((info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0)return true;
        }
        return false;
    }
    void stop()throws IOException{
        ending=true;
        try{pump.join(4500);}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}
        if(pump.isAlive()||failure!=null||!muxing||last[0]<0)throw new IOException("HDR recording failed",failure);
        mux.stop();muxing=false;
    }
    void release(){
        ending=true;
        if(microphone!=null)try{microphone.release();}catch(RuntimeException ignored){}
        if(video!=null)try{video.release();}catch(RuntimeException ignored){}
        if(audio!=null)try{audio.release();}catch(RuntimeException ignored){}
        if(mux!=null)try{mux.release();}catch(RuntimeException ignored){}
        if(surface!=null)surface.release();
        pending.clear();
    }
}
