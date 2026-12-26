package in.f6.camera;

import android.graphics.Rect;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.util.Range;
import static in.f6.camera.Controls.*;
import static android.hardware.camera2.CaptureRequest.*;
import static in.f6.camera.Optics.*;

final class Requests {
    private static Rect crop(Lens lens,float zoom) {
        Rect region=new Rect(lens.sensor);
        if(!lens.ratioZoom&&zoom>1) {
            region.inset((int)(region.width()*(1-1/zoom)/2),(int)(region.height()*(1-1/zoom)/2));
        }
        return region;
    }

    static MeteringRectangle point(Lens lens,float zoom,Dim preview,float x,float y) {
        Rect region=crop(lens,zoom);
        // With CONTROL_ZOOM_RATIO, metering uses the post-zoom coordinate system.
        double[] rel=meter(x,y,lens.front,lens.angle,(double)region.width()/region.height(),preview.ratio());
        int side=Math.max(1,Math.min(region.width(),region.height())/8);
        int left=clamp(region.left+(int)(rel[0]*region.width())-side/2,region.left,region.right-side);
        int top=clamp(region.top+(int)(rel[1]*region.height())-side/2,region.top,region.bottom-side);
        return new MeteringRectangle(left,top,side,side,MeteringRectangle.METERING_WEIGHT_MAX);
    }

    static void apply(Builder b,Lens lens,Controls c,boolean video,boolean still,MeteringRectangle point) {
        b.set(CONTROL_MODE,CONTROL_MODE_AUTO);
        if(lens.ratioZoom)b.set(CONTROL_ZOOM_RATIO,clamp(c.zoom,lens.zoomMin,lens.zoomMax));
        else if(c.zoom>1)b.set(SCALER_CROP_REGION,crop(lens,c.zoom));
        Features f=lens.features;
        if(lens.torch) {
            int flash=c.light?FLASH_MODE_TORCH:(still&&!video&&c.manual()&&c.flash==FLASH_ON?FLASH_MODE_SINGLE:FLASH_MODE_OFF);
            b.set(FLASH_MODE,flash);
        }
        if(video&&c.slowMotion())return; // high speed sessions override the 3A controls
        if(c.manual()&&lens.manual) {
            long ns=clamp(c.exposure,lens.speedMin,lens.speedMax);
            if(!still)ns=Math.min(ns,Math.max(lens.speedMin,100000000L));
            long frame=video?1000000000L/c.rate():33333333L;
            if(video)ns=Math.min(frame,ns);
            b.set(CONTROL_AE_MODE,CONTROL_AE_MODE_OFF);
            b.set(SENSOR_SENSITIVITY,clamp(c.iso,lens.isoMin,lens.isoMax));
            b.set(SENSOR_EXPOSURE_TIME,ns);
            b.set(SENSOR_FRAME_DURATION,Math.max(frame,ns));
        } else {
            int ae=CONTROL_AE_MODE_ON;
            if(!video&&lens.torch&&c.flash==FLASH_AUTO&&f.autoFlash)ae=CONTROL_AE_MODE_ON_AUTO_FLASH;
            if(!video&&lens.torch&&c.flash==FLASH_ON&&f.alwaysFlash)ae=CONTROL_AE_MODE_ON_ALWAYS_FLASH;
            b.set(CONTROL_AE_MODE,ae);
            if(f.aeLock)b.set(CONTROL_AE_LOCK,c.aeLock&&!c.flashAE());
            if(lens.evMax>lens.evMin)b.set(CONTROL_AE_EXPOSURE_COMPENSATION,clamp(c.ev,lens.evMin,lens.evMax));
            if(point!=null&&lens.aeAreas>0)b.set(CONTROL_AE_REGIONS,new MeteringRectangle[]{point});
            if(c.fpsHigh>0)b.set(CONTROL_AE_TARGET_FPS_RANGE,new Range<>(c.fpsLow,c.fpsHigh));
            else if(video&&!c.motion&&lens.fps!=null)b.set(CONTROL_AE_TARGET_FPS_RANGE,lens.fps);
        }
        if(c.focus>=0&&lens.focusMax>0) {
            b.set(CONTROL_AF_MODE,CONTROL_AF_MODE_OFF);
            b.set(LENS_FOCUS_DISTANCE,clamp(c.focus,0,lens.focusMax));
        } else {
            int af=c.af;
            if(point!=null&&lens.autoFocus&&lens.afAreas>0&&c.af!=AF_MACRO)af=CONTROL_AF_MODE_AUTO;
            if(af<0||!Features.has(f.af,af)) {
                if(video&&lens.continuousVideo)af=CONTROL_AF_MODE_CONTINUOUS_VIDEO;
                else if(lens.continuous)af=CONTROL_AF_MODE_CONTINUOUS_PICTURE;
                else if(lens.autoFocus)af=CONTROL_AF_MODE_AUTO;
                else af=CONTROL_AF_MODE_OFF;
            }
            if(Features.has(f.af,af))b.set(CONTROL_AF_MODE,af);
            if(point!=null&&lens.afAreas>0)b.set(CONTROL_AF_REGIONS,new MeteringRectangle[]{point});
        }
        if(c.kelvin>0&&f.manualWhite) {
            b.set(CONTROL_AWB_MODE,CONTROL_AWB_MODE_OFF);
            b.set(COLOR_CORRECTION_MODE,COLOR_CORRECTION_MODE_TRANSFORM_MATRIX);
            float[] g=gains(c.kelvin);
            b.set(COLOR_CORRECTION_GAINS,new RggbChannelVector(g[0],g[1],g[2],g[3]));
            b.set(COLOR_CORRECTION_TRANSFORM,new ColorSpaceTransform(new int[]{1,1,0,1,0,1,0,1,1,1,0,1,0,1,0,1,1,1}));
        } else {
            if(lens.white.size()>1)b.set(CONTROL_AWB_MODE,lens.white.get(clamp(c.wb,0,lens.white.size()-1)));
            if(f.awbLock)b.set(CONTROL_AWB_LOCK,c.awbLock&&c.wb==0);
        }
        boolean electronic=video&&!c.motion&&lens.eis&&(c.stabilization==ST_AUTO||c.stabilization==ST_VIDEO);
        boolean optical=lens.ois&&!electronic&&(c.stabilization==ST_AUTO||c.stabilization==ST_OPTICAL);
        if(lens.eis)b.set(CONTROL_VIDEO_STABILIZATION_MODE,electronic?CONTROL_VIDEO_STABILIZATION_MODE_ON:CONTROL_VIDEO_STABILIZATION_MODE_OFF);
        if(lens.ois)b.set(LENS_OPTICAL_STABILIZATION_MODE,optical?LENS_OPTICAL_STABILIZATION_MODE_ON:LENS_OPTICAL_STABILIZATION_MODE_OFF);
        finish(b,c);
        if(c.hot>=0)b.set(HOT_PIXEL_MODE,c.hot);
        if(c.shade>=0)b.set(SHADING_MODE,c.shade);
        if(c.aberration>=0)b.set(COLOR_CORRECTION_ABERRATION_MODE,c.aberration);
        if(c.tone>=0&&!c.hdr) {
            b.set(TONEMAP_MODE,c.tone);
            if(c.tone==TONEMAP_MODE_GAMMA_VALUE)b.set(TONEMAP_GAMMA,2.2f);
            if(c.tone==TONEMAP_MODE_PRESET_CURVE)b.set(TONEMAP_PRESET_CURVE,TONEMAP_PRESET_CURVE_SRGB);
            if(c.tone==TONEMAP_MODE_CONTRAST_CURVE) {
                float[] curve={0,0,.05f,.20f,.18f,.45f,.5f,.76f,.8f,.93f,1,1};
                b.set(TONEMAP_CURVE,new TonemapCurve(curve,curve,curve));
            }
        }
    }
    static void finish(Builder b,Controls c) {
        if(c.noise>=0)b.set(NOISE_REDUCTION_MODE,c.noise);
        if(c.edge>=0)b.set(EDGE_MODE,c.edge);
    }
}
