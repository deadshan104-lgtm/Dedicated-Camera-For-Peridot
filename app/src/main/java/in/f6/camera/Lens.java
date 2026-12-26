package in.f6.camera;

import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.MediaRecorder;
import android.util.Range;
import android.util.Rational;
import android.util.Size;
import android.util.Log;

import java.util.*;

import static android.hardware.camera2.CameraCharacteristics.*;
import static in.f6.camera.Optics.*;

final class Lens {
    final String id;
    final CameraCharacteristics c;
    final boolean front, torch, raw, autoFocus, continuous, continuousVideo, manual, ratioZoom, ois, eis;
    final int angle,afAreas,aeAreas,isoMin,isoMax,evMin,evMax;
    final float focusMax, evStep,zoomMin,zoomMax;
    final long speedMin,speedMax;
    final Rect sensor;
    final List<Dim> photos,previews,videos;
    final Dim rawSize,standard;
    final List<Integer> white=new ArrayList<>();
    final Range<Integer> fps;
    final String level;
    final Features features;
    String label;

    private static boolean has(int[] set,int value) {
        if(set!=null)for(int v:set)if(v==value)return true;
        return false;
    }

    private static List<Dim> sizes(Size[] source) {
        List<Dim> out=new ArrayList<>();
        if(source!=null)for(Size s:source) {
            Dim d=new Dim(s.getWidth(),s.getHeight());
            if(d.w>0&&d.h>0&&!out.contains(d))out.add(d);
        }
        out.sort((a,b)->Integer.compare(b.area(),a.area()));
        return out;
    }

    private <T> T read(Key<T> key,T fallback) {
        T value=c.get(key); return value==null?fallback:value;
    }

    private Lens(String identifier, CameraCharacteristics info) {
        id=identifier; c=info;
        int[] caps=info.get(REQUEST_AVAILABLE_CAPABILITIES);
        front=read(LENS_FACING,LENS_FACING_BACK)==LENS_FACING_FRONT;
        angle=read(SENSOR_ORIENTATION,90);
        sensor=read(SENSOR_INFO_ACTIVE_ARRAY_SIZE,new Rect(0,0,4000,3000));
        StreamConfigurationMap map=c.get(SCALER_STREAM_CONFIGURATION_MAP);
        if(map==null) throw new IllegalArgumentException("No public stream map");
        previews=sizes(map.getOutputSizes(SurfaceTexture.class));
        photos=sizes(map.getOutputSizes(ImageFormat.JPEG));
        if(previews.isEmpty()||photos.isEmpty())throw new IllegalArgumentException("No JPEG or viewfinder stream");
        standard=normal(photos,front);
        // Slower, high-resolution streams are selectable, never forced at startup.
        for(Dim d:sizes(map.getHighResolutionOutputSizes(ImageFormat.JPEG)))
            if(!photos.contains(d))photos.add(d);
        photos.sort((a,b)->Integer.compare(b.area(),a.area()));
        videos=sizes(map.getOutputSizes(MediaRecorder.class));
        Dim sensorOut=null;
        if(has(caps,REQUEST_AVAILABLE_CAPABILITIES_RAW)) {
            List<Dim> options=sizes(map.getOutputSizes(ImageFormat.RAW_SENSOR));
            if(!options.isEmpty()) {
                sensorOut=options.get(0);
                for(Dim d:options) if(d.w==sensor.width()&&d.h==sensor.height())sensorOut=d;
            }
        }
        rawSize=sensorOut; raw=rawSize!=null;
        int[] af=c.get(CONTROL_AF_AVAILABLE_MODES);
        autoFocus=has(af,CONTROL_AF_MODE_AUTO);
        continuous=has(af,CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        continuousVideo=has(af,CONTROL_AF_MODE_CONTINUOUS_VIDEO);
        focusMax=has(af,CONTROL_AF_MODE_OFF)?read(LENS_INFO_MINIMUM_FOCUS_DISTANCE,0f):0f;
        afAreas=read(CONTROL_MAX_REGIONS_AF,0);
        aeAreas=read(CONTROL_MAX_REGIONS_AE,0);
        torch=read(FLASH_INFO_AVAILABLE,false);
        ois=has(c.get(LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION),LENS_OPTICAL_STABILIZATION_MODE_ON);
        eis=has(c.get(CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES),CONTROL_VIDEO_STABILIZATION_MODE_ON);
        int[] awb=c.get(CONTROL_AWB_AVAILABLE_MODES);
        white.add(CONTROL_AWB_MODE_AUTO);
        for(int v:new int[]{CONTROL_AWB_MODE_INCANDESCENT,CONTROL_AWB_MODE_FLUORESCENT,
                CONTROL_AWB_MODE_DAYLIGHT,CONTROL_AWB_MODE_CLOUDY_DAYLIGHT,CONTROL_AWB_MODE_SHADE,
                CONTROL_AWB_MODE_TWILIGHT,CONTROL_AWB_MODE_WARM_FLUORESCENT}) if(has(awb,v))white.add(v);
        Range<Integer> iso=c.get(SENSOR_INFO_SENSITIVITY_RANGE);
        Range<Long> speed=c.get(SENSOR_INFO_EXPOSURE_TIME_RANGE);
        manual=has(caps,REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)&&iso!=null&&speed!=null
                &&has(c.get(CONTROL_AE_AVAILABLE_MODES),CONTROL_AE_MODE_OFF);
        isoMin=manual?Math.max(1,iso.getLower()):50;
        isoMax=manual?iso.getUpper():3200;
        speedMin=manual?Math.max(1L,speed.getLower()):100000L;
        speedMax=manual?Math.min(30000000000L,Math.min(read(SENSOR_INFO_MAX_FRAME_DURATION,
                speed.getUpper()),speed.getUpper())):100000000L;
        Range<Integer> compensation=c.get(CONTROL_AE_COMPENSATION_RANGE);
        Rational step=c.get(CONTROL_AE_COMPENSATION_STEP);
        evMin=compensation==null?0:compensation.getLower();
        evMax=compensation==null?0:compensation.getUpper();
        evStep=step==null?0f:step.floatValue();
        Range<Float> zoom=c.get(CONTROL_ZOOM_RATIO_RANGE);
        ratioZoom=zoom!=null&&c.getAvailableCaptureRequestKeys().contains(CaptureRequest.CONTROL_ZOOM_RATIO);
        zoomMin=ratioZoom?zoom.getLower():1f;
        zoomMax=ratioZoom?zoom.getUpper():read(SCALER_AVAILABLE_MAX_DIGITAL_ZOOM,1f);
        Range<Integer> best=null;
        Range<Integer>[] ranges=c.get(CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
        if(ranges!=null)for(Range<Integer> r:ranges) {
            if(r.getUpper()==30&&(best==null||r.getLower()>best.getLower()))best=r;
        }
        fps=best;
        features=new Features(c,map,caps);
        switch(read(INFO_SUPPORTED_HARDWARE_LEVEL,-1)) {
            case INFO_SUPPORTED_HARDWARE_LEVEL_3: level="Level 3"; break;
            case INFO_SUPPORTED_HARDWARE_LEVEL_FULL: level="Full"; break;
            case INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED: level="Limited"; break;
            case INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY: level="Legacy"; break;
            case INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL: level="External"; break;
            default: level="Unknown";
        }
    }

    static List<Lens> discover(CameraManager manager) throws CameraAccessException {
        List<Lens> found=new ArrayList<>();
        for(String id:manager.getCameraIdList()) {
            try { found.add(new Lens(id,manager.getCameraCharacteristics(id))); }
            catch(CameraAccessException|RuntimeException e) { Log.w("F6Camera","Skipping lens "+id,e); }
        }
        found.sort(Comparator.comparingInt(a->a.front?2:("0".equals(a.id)?0:1)));
        int back=0,front=0;
        for(Lens lens:found) {
            if(lens.front)lens.label=(++front==1?"Front":"Front "+front);
            else lens.label=(++back==1?"Main":"Back "+back);
        }
        return found;
    }
    Dim defaultVideo() {
        for(Dim size:videos)if(size.w==1920&&size.h==1080)return size;
        for(Dim size:videos)if(size.h<=1080&&size.w<=1920)return size;
        return videos.isEmpty()?null:videos.get(0);
    }
    Dim safePhoto() {
        for(Dim size:photos)if(size.area()<standard.area()&&size.w<=3264&&size.near(4./3))return size;
        return standard;
    }
    Dim previewSize(Controls control,Dim output) {
        if(control.slowMotion())return output;
        if(control.preview!=null&&previews.contains(control.preview))return control.preview;
        return preview(previews,output);
    }
    void defaultRate(Controls control) {
        if(fps!=null) {control.fpsLow=fps.getLower();control.fpsHigh=fps.getUpper();}
    }
    static String whiteName(int v) {
        switch(v) {
            case CONTROL_AWB_MODE_INCANDESCENT:return "Bulb";
            case CONTROL_AWB_MODE_FLUORESCENT:return "Fluor.";
            case CONTROL_AWB_MODE_DAYLIGHT:return "Day";
            case CONTROL_AWB_MODE_CLOUDY_DAYLIGHT:return "Cloud";
            case CONTROL_AWB_MODE_SHADE:return "Shade";
            case CONTROL_AWB_MODE_TWILIGHT:return "Dusk";
            case CONTROL_AWB_MODE_WARM_FLUORESCENT:return "Warm";
            default:return "Auto";
        }
    }
}
