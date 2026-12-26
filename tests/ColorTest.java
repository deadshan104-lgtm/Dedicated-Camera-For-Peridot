package in.f6.camera;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class ColorTest {
    static Cube read(String value)throws Exception{
        return Cube.read(new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8)));
    }
    static void reject(String value)throws Exception{
        try{read(value);throw new AssertionError("Malformed file was accepted");}
        catch(IOException expected){}
    }
    static void match(int a,int b,int tol){
        for(int shift=0;shift<24;shift+=8)assert Math.abs((a>>shift&255)-(b>>shift&255))<=tol:
                Integer.toHexString(a)+" vs "+Integer.toHexString(b);
    }
    static void pixels(Grade g,int rgb,int expected,int tol) {
        int[] pixel={rgb};g.apply(pixel,1);match(pixel[0],expected,tol);
    }
    static byte[] rgba(int[] values){
        ByteBuffer b=ByteBuffer.allocate(values.length*4);
        for(int c:values)b.putInt((c<<8)|255);
        return b.array();
    }
    static void exif(boolean little) {
        ByteBuffer f=ByteBuffer.allocate(100);
        f.putShort((short)0xffd8).putShort((short)0xffe1).putShort((short)94);
        f.put(new byte[]{69,120,105,102,0,0});
        f.order(little?ByteOrder.LITTLE_ENDIAN:ByteOrder.BIG_ENDIAN);
        f.putShort((short)(little?0x4949:0x4d4d)).putShort((short)42).putInt(8);
        f.putShort((short)1).putShort((short)0x112).putShort((short)3).putInt(1).putShort((short)6).putShort((short)0).putInt(26);
        f.putShort((short)2);
        f.putShort((short)0x201).putShort((short)4).putInt(1).putInt(60);
        f.putShort((short)0x202).putShort((short)4).putInt(1).putInt(5);
        f.position(72);
        f.put(new byte[]{-1,-40,72,-1,-39});
        byte[] saved={-1,-40,-1,-37,0,2,-1,-39};
        byte[] restored=PhotoTags.restore(f.array(),saved);
        assert restored.length==104&&restored[72]==0&&restored[74]==0;
        assert ByteBuffer.wrap(restored).order(f.order()).getShort(30)==6;
        assert ByteBuffer.wrap(restored).getInt(34)==0;
        assert restored[99]==-37;
    }
    public static void main(String[] args)throws Exception{
        Path out=Paths.get(args[0]);
        String header="\ufeffTITLE \"Swap red and blue\"\r\n# test\nLUT_3D_SIZE 2\n";
        String swap=header+"0 0 0\n0 0 1\n0 1 0\n0 1 1\n1 0 0\n1 0 1\n1 1 0\n1 1 1 # end";
        Cube src=read(swap);
        assert src.title.equals("Swap red and blue")&&src.size==2;
        Grade g=Grade.bake(0,src,100,0,0,0);
        Random random=new Random(3072);
        for(int i=0;i<50000;i++){
            int v=random.nextInt();pixels(g,v,(v&255)<<16|(v&65280)|(v>>16&255),1);
        }
        pixels(Grade.bake(0,src,50,0,0,0),0xff0000,0x800080,1);
        assert Grade.bake(1,null,0,52,11,12)==null;
        assert Grade.bake(0,null,100,0,0,0)==null;
        Cube line=read("LUT_1D_SIZE 2\nLUT_1D_INPUT_RANGE 0.25 0.75\n1 1 1\n0 0 0");
        pixels(Grade.bake(0,line,100,0,0,0),0x0080ff,0xff7f00,2);
        Cube domain=read("DOMAIN_MIN 0 0 0\nDOMAIN_MAX 1 .5 1\nLUT_1D_SIZE 2\n0 0 0\n1 1 1");
        pixels(Grade.bake(0,domain,100,0,0,0),0xff4020,0xff8020,1);
        reject("nonsense");reject(header);reject(swap+"\n1 0 0");reject(swap+"\nLUT_1D_SIZE 4");
        reject("LUT_3D_SIZE 66\n");reject("LUT_1D_SIZE -2\n");
        reject("LUT_1D_SIZE 2\nNaN 0 0\n1 1 1");reject("LUT_1D_SIZE 2\nInfinity 0 0\n1 1 1");
        reject("LUT_1D_SIZE 2\nDOMAIN_MIN 1 0 0\n0 0 0\n1 1 1");
        reject("LUT_1D_SIZE 2\n0 0\n1 1 1");reject("LUT_3D_SIZE 9999999999999");
        exif(false);exif(true);
        for(int r=1;r<Grade.NAMES.length;r++){
            Grade v=Grade.bake(r,null,100,0,0,0);
            assert v!=null;
            int[] atlas=v.atlas();
            ByteBuffer rgba=v.rgba();
            for(int i=0;i<v.colors.length;i++){
                int x=i%v.n,y=i/v.n%v.n,z=i/(v.n*v.n);
                assert v.colors[i]==atlas[y*v.n*v.n+z*v.n+x];
                assert rgba.getInt()==(v.colors[i]<<8|255);
            }
        }
        ByteArrayOutputStream dense=new ByteArrayOutputStream();
        dense.write("LUT_3D_SIZE 65\n".getBytes(StandardCharsets.UTF_8));
        byte[] row="0.2 0.4 0.6\n".getBytes(StandardCharsets.UTF_8);
        for(int i=0;i<65*65*65;i++)dense.write(row);
        Grade large=Grade.bake(0,Cube.read(new ByteArrayInputStream(dense.toByteArray())),100,0,0,0);
        assert large.n==65;
        pixels(large,0xabc123,0x336699,0);
        assert Grade.bake(0,read("LUT_1D_SIZE 2\n0 0 0\n1 1 1"),100,0,0,0).n==33;
        Cube sample;
        try(InputStream input=new FileInputStream("examples/F6-Cinema.cube")){sample=Cube.read(input);}
        assert sample.size==17&&sample.title.equals("F6 Cinema");
        File file=out.resolve("lut.bin").toFile();sample.store(file);
        Grade cinema=Grade.bake(0,Cube.load(file),82,12,-7,5);
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        cinema.export(data,"Example");
        Cube exported=Cube.read(new ByteArrayInputStream(data.toByteArray()));
        assert exported.size==33&&exported.title.equals("Example");
        Grade roundTrip=Grade.bake(0,exported,100,0,0,0);
        assert Arrays.equals(roundTrip.colors,cinema.colors);
        Controls controls=new Controls();controls.grade=cinema;
        assert controls.activeGrade()==cinema;controls.setHdr(true);assert controls.activeGrade()==null;
        controls.setHdr(false);controls.setSlow(120);assert controls.activeGrade()==null;
        controls.setSlow(0);controls.space="DISPLAY_P3";assert controls.activeGrade()==null;
        controls.space="SRGB";assert controls.activeGrade()==cinema;
        Files.write(out.resolve("preview.sksl"),Shaders.PREVIEW.getBytes(StandardCharsets.UTF_8));
        Files.write(out.resolve("record.vert"),Shaders.VERTEX.getBytes(StandardCharsets.UTF_8));
        Files.write(out.resolve("record.frag"),Shaders.FRAGMENT.getBytes(StandardCharsets.UTF_8));
        int[] test=new int[256*128];
        for(int i=0;i<test.length;i++)test[i]=random.nextInt()|0xff000000;
        Files.write(out.resolve("source.rgba"),rgba(test));
        cinema.apply(test,test.length);
        Files.write(out.resolve("target.rgba"),rgba(test));
        Files.write(out.resolve("volume.rgba"),rgba(cinema.colors));
        Files.write(out.resolve("atlas.rgba"),rgba(cinema.atlas()));
        System.out.println("PASS · 1D/3D LUTs, 50000 RGB swaps, invalid files, little/big endian EXIF, presets and .cube export");
    }
}
