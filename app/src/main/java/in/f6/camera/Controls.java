package in.f6.camera;

import static in.f6.camera.Optics.*;

/** Pure state for one camera and mode. The worker always gets a copy. */
final class Controls implements Cloneable {
    static final int FLASH_OFF=0,FLASH_AUTO=1,FLASH_ON=2,TORCH=3;
    static final int ST_AUTO=0,ST_OFF=1,ST_OPTICAL=2,ST_VIDEO=3;
    static final int AF_DEFAULT=-1, AF_OFF=0,AF_SINGLE=1,AF_MACRO=2,AF_VIDEO=3,AF_PHOTO=4;
    float zoom=1, focus=-1;
    int iso,ev,wb,flash,stabilization,af=AF_DEFAULT,kelvin;
    long exposure;
    boolean light,aeLock,awbLock,streamUse,hdr,hevc,videoPro,info;
    int burst=1,quality=97,process,noise=-1,edge=-1,aberration=-1,hot=-1,shade=-1,tone=-1;
    Grade grade;
    boolean keepOriginal;
    boolean colorAllowed(){
        return !hdr&&!slowMotion()&&(space==null||"SRGB".equals(space));
    }
    Grade activeGrade(){return colorAllowed()?grade:null;}
    boolean motion;
    int motionQuality=85;
    int fpsLow,fpsHigh,slow,bitrate;
    String space;
    Dim preview,slowSize;
    Controls copy() {
        try {return (Controls)super.clone();}
        catch(CloneNotSupportedException impossible){throw new AssertionError(impossible);}
    }
    boolean manual() { return exposure>0&&iso>0; }
    boolean flashAE(){return flash==FLASH_AUTO||flash==FLASH_ON;}
    boolean slowMotion(){return slow>0;}
    int rate(){return slow>0?slow:fpsHigh>0?fpsHigh:30;}
    void setFlash(int v) {
        flash=v;light=v==TORCH;
        if(flashAE()) {aeLock=false;burst=1;}
        if(v==FLASH_AUTO)autoExposure();
    }
    void setBurst(int n) {
        burst=n;
        if(n>1){if(flashAE())setFlash(FLASH_OFF);process=0;}
    }
    void process(int format) {
        process=format;
        if(process!=0){burst=1;streamUse=false;space=null;}
    }
    void setMotion(){
        setSlow(0);setHdr(false);
        motion=true;hevc=false;bitrate=0;space=null;preview=null;
        streamUse=false;fpsLow=fpsHigh=0;stabilization=ST_AUTO;
    }
    void setSlow(int value){
        slow=value;
        if(value==0)slowSize=null;
        if(value>0){
            motion=false;autoExposure();focus=-1;af=AF_DEFAULT;wb=kelvin=0;awbLock=false;
            fpsHigh=fpsLow=0;hdr=false;videoPro=false;preview=null;space=null;
            noise=edge=aberration=hot=shade=tone=-1;
            streamUse=false;stabilization=ST_OFF;bitrate=0;
        }
    }
    void setHdr(boolean v){
        motion=false;hdr=v;space=null;
        if(v){hevc=true;setSlow(0);streamUse=false;tone=-1;}
    }
    void setWB(int index,int temperature) {
        wb=index;kelvin=temperature;awbLock=false;
    }
    void useManual(int measuredIso,long measuredTime,int low,int high,long tMin,long tMax) {
        if(manual())return;
        iso=clamp(measuredIso>0?measuredIso:100,low,high);
        exposure=clamp(measuredTime>0?measuredTime:10000000L,tMin,tMax);
        ev=0;aeLock=false;
        if(flash==FLASH_AUTO)setFlash(FLASH_OFF);
    }
    void autoExposure() { iso=0; exposure=0; ev=0;aeLock=false; }
    int bits(Dim size) {
        if(bitrate>0)return bitrate*1000000;
        double base=size.area()*(double)rate()*(hevc?.215:.29);
        return (int)Math.max(500000,Math.min(120000000,Math.round(base)));
    }
}
