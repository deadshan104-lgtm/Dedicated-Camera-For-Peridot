package in.f6.camera;

import java.util.*;
import android.util.Range;
import static in.f6.camera.Optics.*;

/** A Camera2 output alone doesn't establish that a given encoder can accept it. */
final class RecordingModes {
    static final int AVC=0,HEVC=1,HLG=2,JPEG=3;
    static final class Choice {
        final Dim size;
        final int codec,low,high;
        Choice(Dim d,int codec,int low,int high){size=d;this.codec=codec;this.low=low;this.high=high;}
        String name(){return codec==JPEG?"Motion JPEG":codec==HLG?"HEVC · HLG10":codec==HEVC?"HEVC":"H.264";}
        String key(){return size.w+"x"+size.h+"/"+codec+"/"+low+"/"+high;}
        boolean matches(Controls c){
            if(c.slowMotion())return false;
            if(c.motion)return codec==JPEG;
            return codec==(c.hdr?HLG:c.hevc?HEVC:AVC)&&c.rate()==high&&(c.fpsLow==0||c.fpsLow==low);
        }
        void apply(Controls c) {
            if(codec==JPEG){c.setMotion();return;}
            c.setSlow(0);c.setHdr(codec==HLG);c.hevc=codec!=AVC;c.fpsLow=low;c.fpsHigh=high;
            c.preview=null;c.streamUse=false;c.space=null;c.bitrate=0;
            if(c.manual())c.exposure=Math.min(c.exposure,1000000000L/high);
        }
    }
    static List<Choice> list(Lens lens,Dim size){
        List<Choice> all=new ArrayList<>();
        List<Range<Integer>> rates=new ArrayList<>(lens.features.rates);
        rates.sort((a,b)->a.getUpper().equals(b.getUpper())?Integer.compare(b.getLower(),a.getLower()):
                Integer.compare(b.getUpper(),a.getUpper()));
        if(rates.isEmpty()&&size.h<3072)rates.add(new Range<>(30,30));
        if(!lens.features.encoders.isEmpty()||size.h<3072) {
            for(Range<Integer> range:rates) {
                int hi=range.getUpper(),lo=range.getLower();
                if(hi<=0||lo<=0||lo>hi||!lens.features.reaches(size,hi))continue;
                for(int codec:new int[]{AVC,HEVC,HLG}){
                    if(codec==HLG&&!lens.features.hlg)continue;
                    if(lens.features.encoder(size,hi,codec!=AVC,codec==HLG))all.add(new Choice(size,codec,lo,hi));
                }
            }
        }
        if(lens.photos.contains(size))all.add(new Choice(size,JPEG,0,0));
        return all;
    }
    static Choice persisted(List<Choice> choices,String key){
        for(Choice choice:choices)if(choice.key().equals(key))return choice;
        return null;
    }
    static Choice direct(List<Choice> choices,Controls controls){
        for(Choice choice:choices)if(choice.matches(controls)&&!controls.motion)return choice;
        int rate=controls.slowMotion()||controls.motion?30:controls.rate();
        for(Choice choice:choices)if(choice.high==rate&&choice.codec<HLG&&!controls.hdr)return choice;
        return null;
    }
}
