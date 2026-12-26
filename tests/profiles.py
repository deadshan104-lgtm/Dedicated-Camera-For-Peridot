"""Camera2 metadata fixtures for the two reported F6 lenses.
Synthetic sensor ranges and encoder values exercise controls missing from the report.
"""
import re
# Stream lists and every AE target range transcribed from the supplied report.
rear = '4096x3072 4096x2304 4096x2304 3072x3072 4096x2160 3840x2160 4000x1800 2880x2160 2464x2464 3200x1800 3200x1440 3200x1440 1944x1944'
front = '2592x1944 2592x1458 1944x1944'
shared = '2560x1440 2592x1168 1920x1440 2400x1080 1920x1080 1600x1200 1440x1080 1280x960 1600x720 1280x720 960x720 800x600 720x480 640x480 352x288 320x240 176x144'
rear_rates = [(10,10),(15,15),(24,24),(14,30),(30,30)]
front_rates = [(10,10),(10,15),(15,15),(24,24),(10,30),(25,30),(30,30)]

def rate_code(ranges):
    return 'new Range[]{'+','.join('new Range<Integer>(%d,%d)'%r for r in ranges)+'}'

def add(sources,app):
    del sources['in.f6.camera.Lens'], sources['in.f6.camera.Features']
    sources['android.util.Range']=sources['android.util.Range'].replace('public T low,high;', 'public T low,high;public T getLower(){return low;}public T getUpper(){return high;}')
    sources['android.graphics.Rect']=sources['android.graphics.Rect'].replace('public Rect(){','public Rect(int l,int t,int r,int b){left=l;top=t;right=r;bottom=b;} public Rect(){')
    sources['android.graphics.ImageFormat']='public class ImageFormat {public static final int JPEG=256,RAW_SENSOR=32,YUV_420_888=35,PRIVATE=34;}'
    sources['android.util.Rational']='public class Rational {public float floatValue(){return 1f/6f;} public String toString(){return "1/6";}}'
    sources['android.util.Size']='public class Size {int w,h; public Size(int w,int h){this.w=w;this.h=h;} public int getWidth(){return w;}public int getHeight(){return h;}}'
    sources['android.hardware.camera2.params.DynamicRangeProfiles']="""public class DynamicRangeProfiles {
        public static final long HLG10=2L,STANDARD=1L;
        public java.util.List<Long> getSupportedProfiles(){return java.util.Arrays.asList(1L,2L);}
    }"""
    sources['android.hardware.camera2.params.ColorSpaceProfiles']="""import java.util.*;import android.graphics.ColorSpace;
    public class ColorSpaceProfiles {
        public Set<ColorSpace.Named> getSupportedColorSpacesForDynamicRange(int format,long range){
            return Collections.singleton(range==1?ColorSpace.Named.SRGB:ColorSpace.Named.BT2020_HLG);
        }
    }"""
    sources['android.hardware.camera2.params.StreamConfigurationMap']="""
import android.util.*;
@SuppressWarnings("unchecked")
public class StreamConfigurationMap {
    Size[] sizes;
    public StreamConfigurationMap(boolean front) {
        String[] list=(front?"FRONT_SIZES":"REAR_SIZES").split(" ");
        sizes=new Size[list.length];
        for(int i=0;i<list.length;i++){String[] d=list[i].split("x");sizes[i]=new Size(Integer.parseInt(d[0]),Integer.parseInt(d[1]));}
    }
    public Size[] getOutputSizes(Class<?> type){return sizes;}
    public Size[] getOutputSizes(int format){return format==32?new Size[]{sizes[0]}:sizes;}
    public Size[] getHighResolutionOutputSizes(int f){return null;}
    public Size[] getInputSizes(int format){return new Size[]{sizes[0]};}
    public int[] getInputFormats(){return new int[]{34,35};}
    public int[] getValidOutputFormatsForInput(int f){return new int[]{256};}
    public Size[] getHighSpeedVideoSizes(){return new Size[]{new Size(1920,1080)};}
    public Range<Integer>[] getHighSpeedVideoFpsRangesFor(Size s){return new Range[]{new Range<>(30,120),new Range<>(120,120)};}
}""".replace("FRONT_SIZES",front+" "+shared).replace("REAR_SIZES",rear+" "+shared)
    sources['android.media.MediaFormat']='public class MediaFormat { public static final String MIMETYPE_VIDEO_AVC="video/avc",MIMETYPE_VIDEO_HEVC="video/hevc"; }'
    sources['android.media.MediaCodecList']='public class MediaCodecList { public static int REGULAR_CODECS=0; public MediaCodecList(int v){} public MediaCodecInfo[] getCodecInfos(){return new MediaCodecInfo[]{new MediaCodecInfo()};}}'
    sources['android.media.MediaCodecInfo']="""
public class MediaCodecInfo {
    public boolean isEncoder(){return true;}public boolean isAlias(){return false;}
    public String[] getSupportedTypes(){return new String[]{"video/avc","video/hevc"};}
    public CodecCapabilities getCapabilitiesForType(String mime){return new CodecCapabilities();}
    public static class CodecProfileLevel {
       public static int HEVCProfileMain10=2,HEVCProfileMain10HDR10=4,HEVCProfileMain10HDR10Plus=8;
       public int profile=2;
    }
    public static class CodecCapabilities {
        public static int COLOR_FormatSurface=1;
        public int[] colorFormats={1};
        public CodecProfileLevel[] profileLevels={new CodecProfileLevel()};
        public CodecCapabilities getVideoCapabilities(){return this;}
        public boolean areSizeAndRateSupported(int w,int h,int fps){return w<=3840&&h<=2160&&fps<=120;}
    }
}"""
    camera='android.hardware.camera2.CameraManager'
    sources[camera]=sources[camera].replace('public CameraDevice device;', '''public CameraDevice device;
    public String[] getCameraIdList(){return new String[]{"1","0"};}
    public CameraCharacteristics getCameraCharacteristics(String id)throws CameraAccessException{return new CameraCharacteristics(id.equals("1"));}''')
    meta=(app/'Lens.java').read_text()+(app/'Features.java').read_text()
    keys=set(re.findall(r'(?:read|\.get)\(([A-Z][A-Z_0-9]+)[),]',meta))
    constants=set(re.findall(r'\b(?:CONTROL|INFO|LENS|REQUEST|SENSOR|SCALER|EDGE|SHADING|HOT|NOISE|TONEMAP|COLOR|FLASH)_[A-Z_0-9]+',meta))-keys
    constants.discard("CONTROL_ZOOM_RATIO")
    constants.update({"CONTROL_AE_MODE_ON"})
    vals={"CONTROL_AF_MODE_OFF":0,"CONTROL_AF_MODE_AUTO":1,"CONTROL_AF_MODE_MACRO":2,"CONTROL_AF_MODE_CONTINUOUS_VIDEO":3,
        "CONTROL_AF_MODE_CONTINUOUS_PICTURE":4,"REQUEST_AVAILABLE_CAPABILITIES_COLOR_SPACE_PROFILES":20}
    fields="".join("public static final int "+k+"="+str(vals.get(k,100+i))+";" for i,k in enumerate(sorted(constants)))
    fields+="".join("public static final Key "+k+'=new Key("'+k+'");' for k in sorted(keys))
    sources['android.hardware.camera2.CameraCharacteristics']="""
import java.util.*; import android.graphics.*; import android.util.*;
import android.hardware.camera2.params.*;
@SuppressWarnings({"rawtypes","unchecked"})
public class CameraCharacteristics {
    public static class Key<T>{String name;Key(String n){name=n;}}
    FIELDS
    boolean front;
    public CameraCharacteristics(boolean f){front=f;}
    public List<Integer> getAvailableCaptureRequestKeys(){return Arrays.asList(CaptureRequest.CONTROL_ZOOM_RATIO,
            CaptureRequest.COLOR_CORRECTION_TRANSFORM,CaptureRequest.COLOR_CORRECTION_GAINS);}
    public <T> T get(Key<T> key){return (T)value(key.name);}
    private Object value(String name) {
        switch(name) {
            case "LENS_FACING":return front?LENS_FACING_FRONT:LENS_FACING_BACK;
            case "SENSOR_ORIENTATION":return front?270:90;
            case "SENSOR_INFO_ACTIVE_ARRAY_SIZE":return front?new Rect(0,0,2592,1944):new Rect();
            case "SCALER_STREAM_CONFIGURATION_MAP":return new StreamConfigurationMap(front);
            case "INFO_SUPPORTED_HARDWARE_LEVEL":return INFO_SUPPORTED_HARDWARE_LEVEL_3;
            case "REQUEST_AVAILABLE_CAPABILITIES":return new int[]{CAPABILITIES};
            case "SENSOR_INFO_SENSITIVITY_RANGE":return new Range<>(50,6400);
            case "SENSOR_INFO_EXPOSURE_TIME_RANGE":return new Range<>(1000L,30000000000L);
            case "CONTROL_AE_COMPENSATION_RANGE":return new Range<>(-24,24);
            case "CONTROL_AE_COMPENSATION_STEP":return new Rational();
            case "CONTROL_ZOOM_RATIO_RANGE":return new Range<>(1f,10f);
            case "LENS_INFO_MINIMUM_FOCUS_DISTANCE":return front?0f:10f;
            case "CONTROL_AE_AVAILABLE_MODES":return front?new int[]{CONTROL_AE_MODE_OFF,CONTROL_AE_MODE_ON}:
                new int[]{CONTROL_AE_MODE_OFF,CONTROL_AE_MODE_ON,CONTROL_AE_MODE_ON_AUTO_FLASH,CONTROL_AE_MODE_ON_ALWAYS_FLASH};
            case "CONTROL_AF_AVAILABLE_MODES":return front?new int[]{0}:new int[]{0,1,2,3,4};
            case "CONTROL_MAX_REGIONS_AF":return front?0:1;
            case "CONTROL_MAX_REGIONS_AE":return 1;
            case "CONTROL_AWB_AVAILABLE_MODES":return new int[]{WHITE_MODES};
            case "CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES":return front?FRONT_RATES:REAR_RATES;
            case "CONTROL_AE_LOCK_AVAILABLE":case "CONTROL_AWB_LOCK_AVAILABLE":return true;
            case "LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION":return front?new int[]{0}:new int[]{0,LENS_OPTICAL_STABILIZATION_MODE_ON};
            case "FLASH_INFO_AVAILABLE":return !front;
            case "CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES":return new int[]{0,CONTROL_VIDEO_STABILIZATION_MODE_ON};
            case "REQUEST_AVAILABLE_COLOR_SPACE_PROFILES":return new ColorSpaceProfiles();
            case "REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES":return new DynamicRangeProfiles();
            case "SCALER_AVAILABLE_STREAM_USE_CASES":return new long[]{1L,2L,3L};
            default:return null;
        }
    }
}""".replace('FIELDS',fields).replace('{CAPABILITIES}', '{'+','.join(sorted(v for v in constants if v.startswith('REQUEST_AVAILABLE_CAPABILITIES_')))+'}').replace('WHITE_MODES',','.join(sorted(v for v in constants if v.startswith('CONTROL_AWB_MODE_')))).replace('FRONT_RATES',rate_code(front_rates)).replace('REAR_RATES',rate_code(rear_rates))
    keytypes={
      'Range<Integer>':'SENSOR_INFO_SENSITIVITY_RANGE CONTROL_AE_COMPENSATION_RANGE',
      'Range<Long>':'SENSOR_INFO_EXPOSURE_TIME_RANGE','Range<Float>':'CONTROL_ZOOM_RATIO_RANGE',
      'StreamConfigurationMap':'SCALER_STREAM_CONFIGURATION_MAP',
      'Integer':'INFO_SUPPORTED_HARDWARE_LEVEL LENS_FACING SENSOR_ORIENTATION CONTROL_MAX_REGIONS_AF CONTROL_MAX_REGIONS_AE TONEMAP_MAX_CURVE_POINTS',
      'Float':'SCALER_AVAILABLE_MAX_DIGITAL_ZOOM LENS_INFO_MINIMUM_FOCUS_DISTANCE',
      'Long':'SENSOR_INFO_MAX_FRAME_DURATION','Boolean':'FLASH_INFO_AVAILABLE CONTROL_AE_LOCK_AVAILABLE CONTROL_AWB_LOCK_AVAILABLE',
      'Rect':'SENSOR_INFO_ACTIVE_ARRAY_SIZE','Rational':'CONTROL_AE_COMPENSATION_STEP',
      'Range<Integer>[]':'CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES',
      'ColorSpaceProfiles':'REQUEST_AVAILABLE_COLOR_SPACE_PROFILES','DynamicRangeProfiles':'REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES',
      'long[]':'SCALER_AVAILABLE_STREAM_USE_CASES'
    }
    types={key:t for t,names in keytypes.items() for key in names.split()}
    name='android.hardware.camera2.CameraCharacteristics'
    for key in keys:
        sources[name]=sources[name].replace(' Key '+key+'=',' Key<'+types.get(key,'int[]')+'> '+key+'=')
    test='in.f6.camera.EngineTest'
    sources[test]=sources[test].replace('new Lens()', 'camera(0)').replace('    public static void main(String[] args){','''
    static Lens camera(int index) {
        try {return Lens.discover(new CameraManager()).get(index);}
        catch(Exception e){throw new AssertionError(e);}
    }
    public static void main(String[] args){
        Lens rear=camera(0),front=camera(1);
        assert rear.id.equals("0")&&!rear.front&&front.id.equals("1")&&front.front;
        assert rear.features.macro&&rear.ois&&rear.features.autoFlash&&rear.features.alwaysFlash;
        assert !front.features.macro&&!front.ois&&!front.features.autoFlash&&!front.autoFocus&&!front.torch;
        assert rear.standard.equals(new Optics.Dim(4096,3072))&&front.standard.equals(new Optics.Dim(2592,1944));
        for(Lens lens:new Lens[]{rear,front}){
            int sizes=lens.front?20:28;
            assert lens.photos.size()==sizes&&lens.videos.size()==sizes&&lens.previews.size()==sizes;
            assert lens.photos.contains(new Optics.Dim(176,144));
            assert lens.features.rates.size()==(lens.front?7:5)&&lens.fps.getLower()==30;
            assert lens.features.evFraction.equals("1/6")&&lens.evMin==-24&&lens.evMax==24;
            assert lens.features.burst&&lens.raw&&lens.manual&&lens.features.manualWhite&&lens.eis;
            assert lens.white.size()==8&&lens.features.aeLock&&lens.features.awbLock;
            assert lens.features.color&&lens.features.hlg&&lens.features.stream&&lens.features.inputs.size()==2;
            assert lens.features.high.size()==1&&lens.features.high.get(lens.defaultVideo()).size()==1;
            assert !lens.features.encoder(new Optics.Dim(4096,3072),30,false,false);
            assert lens.features.encoder(lens.defaultVideo(),30,true,true);
            assert lens.defaultVideo().equals(new Optics.Dim(1920,1080));
            for(Optics.Dim photo:lens.photos)assert lens.previews.contains(lens.previewSize(new Controls(),photo));
        }
        System.out.println("PASS · F6 fixtures, 28 rear sizes and 5 FPS ranges, 20 front sizes and 7 FPS ranges");
''')

