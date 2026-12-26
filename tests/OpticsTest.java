package in.f6.camera;
import java.util.*;
import static in.f6.camera.Optics.*;

public final class OpticsTest {
    private static int checks;
    private static void check(boolean ok,String name){
        if(!ok)throw new AssertionError(name);
        checks++;
    }
    private static void close(double a,double b,String name){check(Math.abs(a-b)<1e-5,name);}
    public static void main(String[] args) {
        Dim main=new Dim(4096,3072),selfie=new Dim(2592,1944),
            smaller=new Dim(4000,3000),wide=new Dim(1920,1080),big=new Dim(8192,6144);
        List<Dim> sizes=Arrays.asList(wide,smaller,big,main,selfie);
        check(normal(sizes,false)==main,"F6 rear camera");
        check(normal(sizes,true)==selfie,"F6 front camera");
        check(normal(Arrays.asList(smaller,wide,big),false)==smaller,"No exact F6 match");
        check(normal(Collections.emptyList(),true)==null,"No output");
        Dim preview43=new Dim(1440,1080);
        List<Dim> surfaces=Arrays.asList(new Dim(3840,2160),wide,new Dim(640,480),preview43,main);
        check(preview(surfaces,main)==preview43,"4:3 preview");
        check(preview(surfaces,new Dim(3840,2160))==wide,"UHD video with 1080p viewfinder");
        check(preview(Collections.singletonList(wide),main)==wide,"Single preview");
        check(main.mp().equals("12.6 MP")&&selfie.mp().equals("5 MP"),"Resolution labels");
        check(jpegAngle(90,false,-1)==90,"Unknown angle");
        int[] back={90,180,270,0},front={270,180,90,0},tags={1,6,3,8};
        for(int i=0;i<4;i++) {
            check(jpegAngle(90,false,i*90)==back[i],"Back rotation");
            check(jpegAngle(270,true,i*90)==front[i],"Selfie rotation");
            check(exif(i*90)==tags[i],"DNG EXIF");
            for(boolean mirrored:new boolean[]{true,false}) {
                double[] center=meter(.5f,.5f,mirrored,i*90,4./3,16./9);
                close(center[0],.5,"Meter center X");close(center[1],.5,"Meter center Y");
                for(int x=0;x<=10;x++)for(int y=0;y<=10;y++) {
                    double[] pt=meter(x*.1f,y*.1f,mirrored,i*90,4./3,16./9);
                    check(pt[0]>=0&&pt[0]<=1&&pt[1]>=.125-1e-5&&pt[1]<=.875+1e-5,"Cropped video area");
                }
            }
        }
        double[] topLeft=meter(0,0,false,90,4./3,4./3);
        close(topLeft[0],0,"Left position on rear sensor");
        close(topLeft[1],1,"Top position on rear sensor");
        double[] right=meter(1,0,true,270,4./3,4./3);
        close(right[0],1,"Front sensor X");close(right[1],0,"Front sensor Y");
        long prev=0;
        for(int i=0;i<=1000;i++){
            long ns=logValue(i,125000L,30000000000L);
            check(ns>=prev&&ns>=125000L&&ns<=30000000000L,"Monotonic shutter");
            check(position(ns,125000L,30000000000L)==i,"Reversible shutter");
            prev=ns;
        }
        check(logValue(0,50,6400)==50&&logValue(1000,50,6400)==6400,"ISO boundary");
        check(logValue(700,200,200)==200&&position(400,200,200)==0,"Fixed ISO");
        check(seconds(8000000L).equals("1/125"),"Shutter display");
        check(seconds(2500000000L).equals("2.5s"),"Long exposure display");
        check(time(3700000).equals("61:40"),"Video duration");
        Controls c=new Controls();
        check(!c.manual()&&c.focus<0&&c.zoom==1&&!c.light,"Safe camera defaults");
        c.ev=2;c.useManual(500,5000000L,50,6400,50000L,1000000000L);
        check(c.iso==500&&c.exposure==5000000L&&c.ev==0&&c.manual(),"AE to manual transition");
        c.useManual(800,8500000L,50,6400,50000L,1000000000L);
        check(c.iso==500&&c.exposure==5000000L,"Second change preserves exposure");
        Controls frozen=c.copy();
        c.autoExposure();c.light=true;c.zoom=3;
        check(!c.manual()&&c.iso==0&&c.exposure==0,"Manual reset");
        check(frozen.manual()&&frozen.zoom==1&&!frozen.light,"Immutable request snapshot");
        c.useManual(9999,99,50,6400,50000L,1000000000L);
        check(c.iso==6400&&c.exposure==50000L,"Sensor range clamp");
        for(int k=2000;k<=10000;k+=100){
            float[] gains=gains(k);
            check(gains[0]>=1&&gains[0]<=8&&gains[3]>=1&&gains[3]<=8,"WB bounds");
            check(gains[1]==1&&gains[2]==1,"green channels");
        }
        for(int i=-24;i<=24;i++){
            String label=ev(i/6f);
            check(Math.abs(Float.parseFloat(label)-i/6f)<0.006,"1/6 EV");
        }
        c=new Controls();c.setFlash(Controls.FLASH_AUTO);
        c.useManual(250,10000000L,50,6400,50000L,1000000000L);
        check(!c.flashAE()&&c.manual(),"Auto flash yields to manual exposure");
        c.setFlash(Controls.FLASH_AUTO);
        check(!c.manual()&&!c.aeLock,"Auto flash restores metering");
        c.setBurst(5);
        check(!c.flashAE()&&c.burst==5,"Burst disables flash");
        c.streamUse=true;c.space="SRGB";c.process(34);
        check(c.burst==1&&!c.streamUse&&c.space==null,"Reprocessing uses compatible streams");
        c.setBurst(3);check(c.process==0,"Burst disables reprocessing");
        c=new Controls();c.setHdr(true);c.setSlow(120);
        check(!c.hdr&&c.slowMotion()&&c.rate()==120&&!c.manual(),"High speed restores auto");
        c.setHdr(true);check(!c.slowMotion()&&c.hdr&&c.hevc,"HLG requires HEVC");
        check(aspect(new Dim(4096,2160)).equals("256:135"),"DCI ratio");
        check(aspect(new Dim(4000,1800)).equals("20:9"),"Wide ratio");
        System.out.println("PASS · "+checks+" checks for optics and control state");
    }
}
