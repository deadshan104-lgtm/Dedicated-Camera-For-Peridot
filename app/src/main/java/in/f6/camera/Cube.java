package in.f6.camera;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.StringTokenizer;

/** A single 1D or 3D .cube. Blue changes slowest and red changes fastest. */
final class Cube {
    static final int LIMIT=24*1024*1024;
    final int size;
    final boolean curve;
    final String title;
    private final float[] min,max,table;

    private Cube(int n,boolean curve,String title,float[] lo,float[] hi,float[] data) {
        size=n;this.curve=curve;this.title=title;min=lo;max=hi;table=data;
    }
    static String safe(String name){
        if(name==null)return "";
        String s=name.replaceAll("[\\p{C}\"/\\\\]","").trim();
        return s.length()>40?s.substring(0,40):s;
    }
    private static float number(String s) {
        float f=Float.parseFloat(s);
        if(!Float.isFinite(f)||Math.abs(f)>1000000)throw new NumberFormatException();
        return f;
    }
    private static IOException bad(int line){
        return new IOException("Invalid .cube data on line "+line+".");
    }
    static Cube read(InputStream in) throws IOException {
        if(in==null)throw new IOException("Couldn't open this file.");
        // The file picker also accepts files of unknown type. Limit total input and each line.
        Reader input=new BufferedReader(new InputStreamReader(new FilterInputStream(in){
            int remaining=LIMIT;
            @Override public int read(byte[] buffer,int offset,int count)throws IOException{
                int read=super.read(buffer,offset,Math.min(count,remaining+1));
                if(read>0&&(remaining-=read)<0)throw new IOException("Choose a LUT under 24 MB.");
                return read;
            }
        }, StandardCharsets.UTF_8),65536);
        StringBuilder buffer=new StringBuilder(96);
        int n=0,pos=0,line=0;
        float[] lo={0,0,0},hi={1,1,1},data=null;
        String title="";
        boolean one=false,lower=false,upper=false;
        for(boolean end=false;!end;){
            ++line;buffer.setLength(0);
            int ch;
            while((ch=input.read())!=-1&&ch!='\n'&&ch!='\r'){
                if(ch==0xfeff&&line==1&&buffer.length()==0)continue;
                if(buffer.length()>=4096)throw bad(line);
                buffer.append((char)ch);
            }
            end=ch==-1;
            int comment=buffer.indexOf("#");
            if(comment>=0)buffer.setLength(comment);
            StringTokenizer t=new StringTokenizer(buffer.toString());
            if(!t.hasMoreTokens())continue;
            String key=t.nextToken();
            int count=t.countTokens();
            try{
                switch(key){
                    case "TITLE":
                        if(pos!=0)throw bad(line);
                        title=safe(buffer.substring(buffer.indexOf(key)+5));continue;
                    case "LUT_1D_SIZE": case "LUT_3D_SIZE":
                        if(data!=null)throw new IOException("Choose one 1D or 3D table per file.");
                        if(count!=1)throw bad(line);
                        one=key.equals("LUT_1D_SIZE");
                        n=Integer.parseInt(t.nextToken());
                        if(n<2||n>(one?65536:65))throw new IOException("Use 2–65 points per 3D axis or 2–65536 1D entries.");
                        data=new float[(one?n:n*n*n)*3];continue;
                    case "DOMAIN_MIN": case "DOMAIN_MAX":
                        boolean low=key.equals("DOMAIN_MIN");
                        if(count!=3||pos!=0||(low?lower:upper))throw bad(line);
                        for(int i=0;i<3;i++)(low?lo:hi)[i]=number(t.nextToken());
                        if(low)lower=true;else upper=true;
                        continue;
                    case "LUT_1D_INPUT_RANGE": case "LUT_3D_INPUT_RANGE":
                        if(count!=2||pos!=0||lower||upper)throw bad(line);
                        lo[0]=lo[1]=lo[2]=number(t.nextToken());
                        hi[0]=hi[1]=hi[2]=number(t.nextToken());
                        lower=upper=true;continue;
                    default:
                        if(data==null||count!=2||pos>=data.length)throw bad(line);
                        data[pos++]=number(key);
                        data[pos++]=number(t.nextToken());
                        data[pos++]=number(t.nextToken());
                }
            }catch(NumberFormatException ex){throw bad(line);}
        }
        if(data==null||pos!=data.length)throw new IOException("Missing .cube entries. Check the LUT size.");
        for(int i=0;i<3;i++)if(!(hi[i]>lo[i]))throw new IOException("The LUT input range is invalid.");
        return new Cube(n,one,title,lo,hi,data);
    }

    private float position(int i,float v){return Math.min(1,Math.max(0,(v-min[i])/(max[i]-min[i])))*(size-1);}
    private static float blend(float a,float b,float p){return a+(b-a)*p;}
    private float pair(int idx,float x){return blend(table[idx],table[idx+3],x);}
    void sample(float r,float g,float b,float[] out) {
        if(curve){
            for(int i=0;i<3;i++){
                float v=position(i,i==0?r:i==1?g:b);
                int j=Math.min(size-2,(int)v);
                out[i]=pair(j*3+i,v-j);
            }
            return;
        }
        float x=position(0,r),y=position(1,g),z=position(2,b);
        int a=Math.min(size-2,(int)x),d=Math.min(size-2,(int)y),e=Math.min(size-2,(int)z);
        x-=a;y-=d;z-=e;
        int dy=size*3,dz=dy*size;
        for(int i=0;i<3;i++){
            int k=3*a+d*dy+e*dz+i;
            out[i]=blend(blend(pair(k,x),pair(k+dy,x),y),
                         blend(pair(k+dz,x),pair(k+dz+dy,x),y),z);
        }
    }

    // Compact cache of parsed values. Only the app writes these private files.
    void store(File file)throws IOException{
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file),65536))){
            out.writeInt(0x46364c31);out.writeUTF(title);out.writeInt(size);out.writeBoolean(curve);
            for(float f:min)out.writeFloat(f);
            for(float f:max)out.writeFloat(f);
            for(float f:table)out.writeFloat(f);
        }
    }
    static Cube load(File file)throws IOException{
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(file),65536))){
            if(in.readInt()!=0x46364c31)throw new IOException("Invalid LUT cache");
            String name=in.readUTF();
            int n=in.readInt();boolean one=in.readBoolean();
            if(n<2||n>(one?65536:65))throw new IOException("Invalid LUT size");
            float[] lo=new float[3],hi=new float[3],data=new float[(one?n:n*n*n)*3];
            for(int i=0;i<3;i++)lo[i]=in.readFloat();
            for(int i=0;i<3;i++)hi[i]=in.readFloat();
            for(int i=0;i<data.length;i++)data[i]=in.readFloat();
            return new Cube(n,one,name,lo,hi,data);
        }
    }
}
