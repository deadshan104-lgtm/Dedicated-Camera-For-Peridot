package in.f6.camera;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Immutable SDR color transform, shared by the viewfinder, photo and movie paths. */
final class Grade {
    static final String[] NAMES={"Original","Amber","Teal & orange","Soft film","Chrome","Vivid","Noir","Dusk","Portrait"};
    final int n;
    final int[] colors;
    private final int[] offset=new int[256],weight=new int[256];
    private final long[] packed;
    private static final long MASK=0x7ff007ff007ffL;

    private Grade(int size,int[] rgb){
        n=size;colors=rgb;
        for(int i=0;i<256;i++){
            int x=i*(n-1);
            int k=Math.min(n-2,x/255);
            offset[i]=k;
            weight[i]=((x-k*255)*256+127)/255;
        }
        // 20 bits per channel allow simultaneous RGB interpolation with 3 fractional bits.
        packed=new long[rgb.length];
        for(int i=0;i<rgb.length;i++){
            int c=rgb[i];
            packed[i]=((long)(c>>16&255)<<43)|((long)(c>>8&255)<<23)|((c&255)<<3);
        }
    }
    private static int channel(float x){return Math.max(0,Math.min(255,(int)(x*255+.5f)));}
    private static float curve(float x){return x+.48f*x*(1-x)*(2*x-1);}
    private static void recipe(int which,float r,float g,float b,float[] v){
        float l=.2126f*r+.7152f*g+.0722f*b,shadow=(1-l)*(1-l),sun=l*(1-l)*4;
        switch(which){
            case 1:
                r=curve(r)+sun*.092f;g+=sun*.026f;b=b*.94f-sun*.068f+shadow*.032f;break;
            case 2:
                r=curve(r)-.074f*shadow+.097f*sun;
                g=curve(g)+.064f*shadow+.012f*sun;b=curve(b)+.102f*shadow-.079f*sun;break;
            case 3:
                r=.072f+.76f*r+.14f*l;g=.066f+.75f*g+.14f*l;b=.103f+.66f*b+.14f*l;break;
            case 4:
                r=curve(l+(r-l)*.78f)-.02f*sun;g=curve(l+(g-l)*.86f)+.013f*sun;
                b=curve(l+(b-l)*.86f)+.036f*sun;break;
            case 5:
                r=curve(l+1.27f*(r-l));g=curve(l+1.27f*(g-l));b=curve(l+1.27f*(b-l));break;
            case 6:
                r=g=b=curve((.32f*r+.56f*g+.12f*b-.5f)*1.13f+.5f);break;
            case 7:
                r=.03f+.92f*r+.063f*sun;g=.02f+.92f*g-.038f*sun;b=.096f+.84f*b+.049f*sun;break;
            case 8:
                r=.025f+.83f*r+.14f*l+.047f*sun;g=.022f+.84f*g+.14f*l+.023f*sun;
                b=.024f+.82f*b+.14f*l+.006f*sun;break;
        }
        v[0]=r;v[1]=g;v[2]=b;
    }
    /** A contact sheet shows each built-in at full strength before fine adjustments. */
    static void thumbnail(int which,int[] pixels){
        if(which==0)return;
        float[] v=new float[3];
        for(int i=0;i<pixels.length;i++){
            int c=pixels[i];
            recipe(which,(c>>16&255)/255f,(c>>8&255)/255f,(c&255)/255f,v);
            pixels[i]=0xff000000|channel(v[0])<<16|channel(v[1])<<8|channel(v[2]);
        }
    }
    static Grade bake(int look,Cube custom,int intensity,int contrast,int saturation,int warmth) {
        if(intensity==0||look==0&&custom==null&&contrast==0&&saturation==0&&warmth==0)return null;
        int n=custom!=null&&!custom.curve?Math.max(33,custom.size):33;
        int[] rgb=new int[n*n*n];
        float[] v=new float[3];
        float scale=1f/(n-1),mix=intensity*.01f,k=1+contrast*.006f,s=1+saturation*.01f,w=warmth*.0012f;
        int index=0;
        for(int z=0;z<n;z++)for(int y=0;y<n;y++)for(int x=0;x<n;x++){
            float r=x*scale,g=y*scale,b=z*scale;
            if(custom!=null)custom.sample(r,g,b,v);else recipe(look,r,g,b,v);
            float l=v[0]*.2126f+v[1]*.7152f+v[2]*.0722f;
            float rr=(l+(v[0]-l)*s-.5f)*k+.5f+w;
            float gg=(l+(v[1]-l)*s-.5f)*k+.5f;
            float bb=(l+(v[2]-l)*s-.5f)*k+.5f-w;
            rgb[index++]=0xff000000|channel(r+(rr-r)*mix)<<16|channel(g+(gg-g)*mix)<<8|channel(b+(bb-b)*mix);
        }
        return new Grade(n,rgb);
    }
    // Pack RGBA bytes for GLES. The texture coordinates are (red,green,blue).
    ByteBuffer rgba(){
        ByteBuffer bytes=ByteBuffer.allocateDirect(colors.length*4);
        for(int c:colors)bytes.putInt((c<<8)|255);
        bytes.flip();return bytes;
    }
    int[] atlas(){
        int[] pixels=new int[colors.length];
        for(int z=0;z<n;z++)for(int y=0;y<n;y++)
            System.arraycopy(colors,(z*n+y)*n,pixels,(y*n+z)*n,n);
        return pixels;
    }

    private static long lerp(long a,long b,int f){return (a*(256-f)+b*f+128L*0x10000100001L)>>>8&MASK;}
    void apply(int[] pixels,int count){
        final long[] m=packed;
        final int slice=n*n;
        for(int i=0;i<count;i++){
            int c=pixels[i],r=c>>16&255,g=c>>8&255,b=c&255;
            int a=offset[r]+offset[g]*n+offset[b]*slice;
            int x=weight[r],y=weight[g],z=weight[b];
            long lo=lerp(lerp(m[a],m[a+1],x),lerp(m[a+n],m[a+n+1],x),y);
            a+=slice;
            long hi=lerp(lerp(m[a],m[a+1],x),lerp(m[a+n],m[a+n+1],x),y);
            long rgb=lerp(lo,hi,z)+0x40000400004L;
            pixels[i]=0xff000000|(((int)(rgb>>>43))&255)<<16|(((int)(rgb>>>23))&255)<<8|((int)(rgb>>>3)&255);
        }
    }

    void export(OutputStream stream,String name)throws IOException {
        if(stream==null)throw new IOException("Could not create file");
        BufferedWriter writer=new BufferedWriter(new OutputStreamWriter(stream,StandardCharsets.UTF_8),65536);
        writer.write("TITLE \""+Cube.safe(name)+"\"\nLUT_3D_SIZE "+n+"\nDOMAIN_MIN 0 0 0\nDOMAIN_MAX 1 1 1\n");
        String[] value=new String[256];
        for(int i=0;i<256;i++)value[i]=Float.toString(i/255f);
        for(int c:colors){
            writer.write(value[(c>>16)&255]);writer.write(' ');writer.write(value[(c>>8)&255]);
            writer.write(' ');writer.write(value[c&255]);writer.write('\n');
        }
        writer.flush();
    }
}
