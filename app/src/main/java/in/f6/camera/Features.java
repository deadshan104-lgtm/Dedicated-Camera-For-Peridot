package in.f6.camera;

import android.graphics.ColorSpace;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.*;
import android.media.*;
import android.os.Build;
import android.util.*;
import java.util.*;
import static android.hardware.camera2.CameraCharacteristics.*;
import static in.f6.camera.Optics.*;

/** Per-camera capabilities, with optional vendor data isolated from ordinary photo startup. */
final class Features {
    final boolean autoFlash,alwaysFlash,aeLock,awbLock,manualWhite,burst,macro,stream,tenBit,color;
    boolean hlg;
    final int[] edge,noise,hot,shade,aberration,tone;
    final int[] af;
    final List<Range<Integer>> rates=new ArrayList<>();
    final Map<Dim,List<Integer>> high=new LinkedHashMap<>();
    final Map<Integer,List<Dim>> inputs=new LinkedHashMap<>();
    final List<String> photoSpaces=new ArrayList<>(),videoSpaces=new ArrayList<>(),hdrSpaces=new ArrayList<>();
    final List<Long> uses=new ArrayList<>();
    final List<MediaCodecInfo> encoders=new ArrayList<>();
    final String evFraction;
    private final StreamConfigurationMap config;
    boolean reaches(Dim size,int rate){
        try{
            long ns=config.getOutputMinFrameDuration(MediaRecorder.class,new Size(size.w,size.h));
            return ns<=0||ns*rate<=1005000000L;
        }catch(RuntimeException ignored){return true;}
    }
    final int maxTone;
    private static final int PRIV=ImageFormat.PRIVATE;
    static boolean has(int[] a,int m) { if(a!=null)for(int v:a)if(v==m)return true; return false; }
    static int[] modes(int[] a){return a==null?new int[0]:a;}
    static List<Dim> dims(Size[] sizes) {
        List<Dim> out=new ArrayList<>();
        if(sizes!=null)for(Size s:sizes) {
            Dim d=new Dim(s.getWidth(),s.getHeight());if(!out.contains(d))out.add(d);
        }
        out.sort((a,b)->Integer.compare(b.area(),a.area()));
        return out;
    }
    Features(CameraCharacteristics c,StreamConfigurationMap map,int[] caps) {
        config=map;
        int[] ae=c.get(CONTROL_AE_AVAILABLE_MODES);
        af=modes(c.get(CONTROL_AF_AVAILABLE_MODES));
        autoFlash=has(ae,CONTROL_AE_MODE_ON_AUTO_FLASH);
        alwaysFlash=has(ae,CONTROL_AE_MODE_ON_ALWAYS_FLASH);
        macro=has(af,CONTROL_AF_MODE_MACRO);
        aeLock=Boolean.TRUE.equals(c.get(CONTROL_AE_LOCK_AVAILABLE));
        awbLock=Boolean.TRUE.equals(c.get(CONTROL_AWB_LOCK_AVAILABLE));
        Rational step=c.get(CONTROL_AE_COMPENSATION_STEP);
        evFraction=step!=null?step.toString():"";
        manualWhite=has(caps,REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING)
                &&has(c.get(CONTROL_AWB_AVAILABLE_MODES),CONTROL_AWB_MODE_OFF)
                &&c.getAvailableCaptureRequestKeys().contains(CaptureRequest.COLOR_CORRECTION_GAINS)
                &&c.getAvailableCaptureRequestKeys().contains(CaptureRequest.COLOR_CORRECTION_TRANSFORM);
        burst=has(caps,REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE);
        noise=modes(c.get(NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES));
        edge=modes(c.get(EDGE_AVAILABLE_EDGE_MODES));
        hot=modes(c.get(HOT_PIXEL_AVAILABLE_HOT_PIXEL_MODES));
        shade=modes(c.get(SHADING_AVAILABLE_MODES));
        aberration=modes(c.get(COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES));
        tone=modes(c.get(TONEMAP_AVAILABLE_TONE_MAP_MODES));
        Integer points=c.get(TONEMAP_MAX_CURVE_POINTS);maxTone=points==null?0:points;
        Range<Integer>[] normal=c.get(CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
        if(normal!=null)for(Range<Integer> r:normal)if(!rates.contains(r))rates.add(r);
        if(has(caps,REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO))try{
            for(Size s:map.getHighSpeedVideoSizes()) {
                List<Integer> fixed=new ArrayList<>();
                for(Range<Integer> r:map.getHighSpeedVideoFpsRangesFor(s))
                    if(r.getLower().equals(r.getUpper())&&r.getUpper()>30&&!fixed.contains(r.getUpper()))fixed.add(r.getUpper());
                if(!fixed.isEmpty()) {Collections.sort(fixed);high.put(new Dim(s.getWidth(),s.getHeight()),fixed);}
            }
        }catch(RuntimeException e){Log.w("F6Camera","High speed map",e);}
        for(int format:new int[]{ImageFormat.YUV_420_888,PRIV})try{
            int capability=format==PRIV?REQUEST_AVAILABLE_CAPABILITIES_PRIVATE_REPROCESSING:REQUEST_AVAILABLE_CAPABILITIES_YUV_REPROCESSING;
            if(!has(caps,capability)||!has(map.getInputFormats(),format)||
                    !has(map.getValidOutputFormatsForInput(format),ImageFormat.JPEG))continue;
            List<Dim> eligible=dims(map.getInputSizes(format));
            eligible.retainAll(dims(map.getOutputSizes(format)));
            if(!eligible.isEmpty())inputs.put(format,eligible);
        }catch(RuntimeException e){Log.w("F6Camera","No input/output pair",e);}
        stream=Build.VERSION.SDK_INT>=33&&has(caps,REQUEST_AVAILABLE_CAPABILITIES_STREAM_USE_CASE);
        tenBit=Build.VERSION.SDK_INT>=33&&has(caps,REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT);
        color=Build.VERSION.SDK_INT>=34&&has(caps,REQUEST_AVAILABLE_CAPABILITIES_COLOR_SPACE_PROFILES);
        if(stream)try{
            long[] list=c.get(SCALER_AVAILABLE_STREAM_USE_CASES);
            if(list!=null)for(long u:list)uses.add(u);
        }catch(RuntimeException ignored){}
        if(tenBit)try{
            DynamicRangeProfiles p=c.get(REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES);
            hlg=p!=null&&p.getSupportedProfiles().contains(DynamicRangeProfiles.HLG10);
        }catch(RuntimeException ignored){}
        if(color)try{
            ColorSpaceProfiles p=c.get(REQUEST_AVAILABLE_COLOR_SPACE_PROFILES);
            if(p!=null) {
                Set<ColorSpace.Named> sdr=p.getSupportedColorSpacesForDynamicRange(PRIV,DynamicRangeProfiles.STANDARD);
                Set<ColorSpace.Named> jpeg=p.getSupportedColorSpacesForDynamicRange(ImageFormat.JPEG,DynamicRangeProfiles.STANDARD);
                for(ColorSpace.Named n:sdr) {
                    videoSpaces.add(n.name());
                    if(jpeg.contains(n))photoSpaces.add(n.name());
                }
                if(hlg)for(ColorSpace.Named n:p.getSupportedColorSpacesForDynamicRange(PRIV,DynamicRangeProfiles.HLG10))
                    if(n.name().equals("BT2020_HLG"))hdrSpaces.add(n.name());
            }
        }catch(RuntimeException e){Log.w("F6Camera","Color spaces",e);}
        try{
            for(MediaCodecInfo info:new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos())
                if(info.isEncoder()&&!info.isAlias())encoders.add(info);
        }catch(RuntimeException e){Log.w("F6Camera","Encoders",e);}
    }
    List<String> spaces(boolean movie,boolean hdr) {return hdr?hdrSpaces:movie?videoSpaces:photoSpaces;}
    Dim input(int format,Dim jpeg) {
        List<Dim> choices=inputs.get(format);if(choices==null)return null;
        if(choices.contains(jpeg))return jpeg;
        for(Dim d:choices)if(d.w>=jpeg.w&&d.h>=jpeg.h&&d.near(jpeg.ratio()))return d;
        for(Dim d:choices)if(d.w>=jpeg.w&&d.h>=jpeg.h)return d;
        return null;
    }
    private final Map<String,Boolean> supported=new HashMap<>();
    boolean encoder(Dim d,int fps,boolean hevc,boolean hdr) {
        String key=d+"/"+fps+"/"+hevc+"/"+hdr;
        if(supported.containsKey(key))return supported.get(key);
        String mime=(hdr||hevc)?MediaFormat.MIMETYPE_VIDEO_HEVC:MediaFormat.MIMETYPE_VIDEO_AVC;
        boolean ok=encoders.isEmpty()&&!hdr;
        for(MediaCodecInfo info:encoders)try {
            if(!Arrays.asList(info.getSupportedTypes()).contains(mime))continue;
            MediaCodecInfo.CodecCapabilities cap=info.getCapabilitiesForType(mime);
            if(!has(cap.colorFormats,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface))continue;
            if(!cap.getVideoCapabilities().areSizeAndRateSupported(d.w,d.h,fps))continue;
            if(hdr) {
                boolean ten=false;
                for(MediaCodecInfo.CodecProfileLevel p:cap.profileLevels)
                    if(p.profile==MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10||
                       p.profile==MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10||
                       p.profile==MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus)ten=true;
                if(!ten)continue;
            }
            ok=true; break;
        }catch(RuntimeException ignored){}
        supported.put(key,ok);return ok;
    }
}
