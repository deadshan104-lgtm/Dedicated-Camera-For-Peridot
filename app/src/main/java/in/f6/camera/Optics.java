package in.f6.camera;

import java.util.*;
import static java.lang.Math.*;

/** Hardware-independent math. All angles are clockwise and in degrees. */
final class Optics {
    static final int VIDEO=0, PHOTO=1, PRO=2;

    static final class Dim {
        final int w,h;
        Dim(int w,int h) { this.w=w; this.h=h; }
        int area() { return w*h; }
        double ratio() { return w/(double)h; }
        boolean near(double aspect) { return abs(ratio()-aspect)<0.026; }
        String mp() {
            double value=round(area()/100000.0)/10.0;
            return (value==floor(value)?String.valueOf((int)value):String.valueOf(value))+" MP";
        }
        String video() { return w==3840&&h==2160?"4K":w==4096&&h==2160?"DCI 4K":h+"p"; }
        @Override public String toString() { return w+" × "+h; }
        @Override public boolean equals(Object o) { return o instanceof Dim&&w==((Dim)o).w&&h==((Dim)o).h; }
        @Override public int hashCode() { return w*65537+h; }
    }

    static int clamp(int i,int lo,int hi) { return max(lo,min(i,hi)); }
    static float clamp(float i,float lo,float hi) { return max(lo,min(i,hi)); }
    static long clamp(long i,long lo,long hi) { return max(lo,min(i,hi)); }

    static int jpegAngle(int sensor,boolean front,int degrees) {
        int turn=degrees<0?0:((degrees+45)/90)*90;
        return (sensor+(front?-turn:turn)+360)%360;
    }
    static int exif(int angle) {
        switch (angle) { case 90:return 6; case 180:return 3; case 270:return 8; default:return 1; }
    }

    /** F6 binned sizes, when exposed by this lens. Prefer 4:3 to preserve the whole frame. */
    static Dim normal(List<Dim> sizes,boolean front) {
        if (sizes.isEmpty()) return null;
        Dim target=front?new Dim(2592,1944):new Dim(4096,3072);
        for(Dim d:sizes)if(d.equals(target))return d;
        Dim best=null;
        double score=Double.MAX_VALUE;
        for(Dim d:sizes) {
            double cost=abs(log((double)d.area()/target.area()))+(d.near(4.0/3)?0:3);
            if(cost<score) { score=cost; best=d; }
        }
        return best;
    }

    static Dim preview(List<Dim> sizes, Dim output) {
        if(sizes.isEmpty())return null;
        Dim best=null;
        double score=Double.MAX_VALUE;
        for(Dim d:sizes) {
            double cost=(d.w>1920||d.h>1080?100:0)
                    +(d.near(output.ratio())?0:10)
                    +abs(d.ratio()-output.ratio())*5
                    +abs(log(d.h/1080.0));
            if(cost<score) { score=cost; best=d; }
        }
        return best;
    }

    /** Map portrait viewfinder coordinates to the displayed sensor crop. */
    static double[] meter(float viewX,float viewY,boolean front,int rotation,
                          double sensorRatio,double streamRatio) {
        double x=clamp(viewX,0f,1f), y=clamp(viewY,0f,1f);
        if(front) x=1-x;
        double u=x,v=y;
        switch(rotation) {
            case 90: u=y;v=1-x;break;
            case 180: u=1-x;v=1-y;break;
            case 270: u=1-y;v=x;break;
        }
        if(streamRatio>sensorRatio)v=.5+(v-.5)*sensorRatio/streamRatio;
        else u=.5+(u-.5)*streamRatio/sensorRatio;
        return new double[]{u,v};
    }

    static long logValue(int p,long low,long high) {
        if (low>=high) return low;
        return clamp(round(low*pow((double)high/low,clamp(p,0,1000)/1000.)),low,high);
    }
    static int position(long value,long low,long high) {
        if (low>=high) return 0;
        return (int)round(1000*log((double)clamp(value,low,high)/low)/log((double)high/low));
    }
    static String seconds(long nanos) {
        if(nanos<=0)return "Auto";
        if(nanos<250000000L)return "1/"+round(1e9/nanos);
        return tidy(nanos/1e9)+"s";
    }
    static String tidy(double n) {
        String s=String.format(Locale.US,"%.2f",n);
        return s.endsWith(".00")?s.substring(0,s.length()-3):(s.endsWith("0")?s.substring(0,s.length()-1):s);
    }
    static String ev(float value) { return (value>0?"+":"")+tidy(value); }
    static String aspect(Dim d) {
        if(d.near(4./3))return "4:3";
        if(d.near(16./9))return "16:9";
        if(d.near(20./9))return "20:9";
        if(d.near(1))return "1:1";
        int a=d.w,b=d.h;
        while(b!=0){int k=a%b;a=b;b=k;}
        return (d.w/a)+":"+(d.h/a);
    }
    static String range(int low,int high) {return (low==high?String.valueOf(high):low+"–"+high)+" fps";}
    static float[] gains(int k) {
        double t=clamp(k,2000,10000)/100.;
        double r=t<=66?255:329.698727446*pow(t-60,-.1332047592);
        double g=t<=66?99.4708025861*log(t)-161.1195681661:288.1221695283*pow(t-60,-.0755148492);
        double b=t>=66?255:138.5177312231*log(t-10)-305.044792731;
        float red=clamp((float)(2.0*g/min(255,r)),1,8);
        float blue=clamp((float)(1.65*g/min(255,b)),1,8);
        return new float[]{red,1,1,blue};
    }
    static String time(long ms) {
        long sec=ms/1000;
        return String.format(Locale.US,"%02d:%02d",sec/60,sec%60);
    }
}
