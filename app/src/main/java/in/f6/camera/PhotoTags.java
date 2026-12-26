package in.f6.camera;

import java.util.Arrays;

/** Keep the camera's EXIF, including orientation, without exposing a stale thumbnail. */
final class PhotoTags {
    private static int u16(byte[] b,int p,boolean little){
        return (b[p+(little?1:0)]&255)<<8|(b[p+(little?0:1)]&255);
    }
    private static int i32(byte[] b,int p,boolean little){
        return u16(b,p+(little?2:0),little)<<16|u16(b,p+(little?0:2),little);
    }
    static byte[] restore(byte[] camera,byte[] saved) {
        int p=2;
        while(p+4<=camera.length&&(camera[p]&255)==255) {
            int marker=camera[p+1]&255;
            if(marker==218||marker==217)break;
            int length=u16(camera,p+2,false)+2;
            if(length<4||length>camera.length-p)break;
            if(marker==225&&length>=18&&camera[p+4]=='E'&&camera[p+5]=='x'&&camera[p+6]=='i'
                    &&camera[p+7]=='f'&&camera[p+8]==0&&camera[p+9]==0){
                byte[] out=new byte[saved.length+length];
                System.arraycopy(saved,0,out,0,2);
                System.arraycopy(camera,p,out,2,length);
                System.arraycopy(saved,2,out,2+length,saved.length-2);
                dropThumb(out,12,length+2);
                return out;
            }
            p+=length;
        }
        return saved;
    }
    private static void dropThumb(byte[] b,int base,int end){
        boolean le=b[base]=='I';
        if(u16(b,base+2,le)!=42)return;
        int ifd=i32(b,base+4,le);
        if(ifd<8||ifd>end-base-2)return;
        int link=base+ifd+2+12*u16(b,base+ifd,le);
        if(link>end-4)return;
        int thumb=i32(b,link,le);
        Arrays.fill(b,link,link+4,(byte)0);
        if(thumb<8||thumb>end-base-2)return;
        int entries=u16(b,base+thumb,le),at=0,len=0;
        for(int j=0;j<entries;j++){
            int p=base+thumb+2+12*j;
            if(p>end-12)return;
            int tag=u16(b,p,le);
            if(tag==0x201)at=i32(b,p+8,le);
            if(tag==0x202)len=i32(b,p+8,le);
        }
        if(at>thumb&&len>=2&&at<=end-base-len&&u16(b,base+at,false)==0xffd8)
            Arrays.fill(b,base+at,base+at+len,(byte)0);
    }
}
