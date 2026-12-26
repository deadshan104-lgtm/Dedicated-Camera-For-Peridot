package in.f6.camera;

import android.graphics.ColorSpace;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.media.*;
import android.os.Build;
import android.os.Handler;
import android.view.Surface;
import java.util.*;
import android.util.Range;
import static android.hardware.camera2.CameraMetadata.*;
import static in.f6.camera.Optics.*;

/** Session features are separate from the normal JPEG path. */
final class Streams {
    private final Lens lens;
    private final Dim output;
    private final Handler work;
    private final Controls chosen;
    private ImageReader input;
    private ImageWriter writer;
    private ColorSpaceTransform balance;
    private Dim inputSize;

    Streams(Lens lens,Dim out,Handler h,Controls settings){
        this.lens=lens;output=out;work=h;chosen=settings.copy();
    }
    void remember(TotalCaptureResult result,Controls c){
        if(c.kelvin==0&&c.wb==0) {
            ColorSpaceTransform x=result.get(CaptureResult.COLOR_CORRECTION_TRANSFORM);
            if(x!=null)balance=x;
        }
    }
    void adjust(CaptureRequest.Builder b,Controls c){
        if(c.kelvin>0&&balance!=null)b.set(CaptureRequest.COLOR_CORRECTION_TRANSFORM,balance);
    }
    void open(CameraDevice device,List<Surface> outputs,boolean recording,boolean movie,boolean filtered,
              CameraCaptureSession.StateCallback cb,ImageReader.OnImageAvailableListener incoming) throws CameraAccessException {
        if(chosen.slowMotion()&&recording){
            device.createConstrainedHighSpeedCaptureSession(outputs,cb,work);return;
        }
        if(chosen.process!=0&&!movie){
            inputSize=lens.features.input(chosen.process,output);
            if(inputSize==null)throw new IllegalArgumentException("No reprocessing input for output");
            input=ImageReader.newInstance(inputSize.w,inputSize.h,chosen.process,3);
            input.setOnImageAvailableListener(incoming,work);
            outputs.add(input.getSurface());
            InputConfiguration in=new InputConfiguration(inputSize.w,inputSize.h,chosen.process);
            device.createReprocessableCaptureSession(in,outputs,cb,work);
            return;
        }
        if(!chosen.hdr&&!chosen.streamUse&&chosen.space==null&&!(filtered&&Build.VERSION.SDK_INT>=33)) {
            device.createCaptureSession(outputs,cb,work);return;
        }
        List<OutputConfiguration> configs=new ArrayList<>();
        for(int i=0;i<outputs.size();i++){
            OutputConfiguration o=new OutputConfiguration(outputs.get(i));
            if(Build.VERSION.SDK_INT>=33) {
                // The filtered input is a SurfaceTexture. Give it the clock used by MediaRecorder.
                if(filtered&&i==1){
                    o.setTimestampBase(OutputConfiguration.TIMESTAMP_BASE_MONOTONIC);
                    o.setMirrorMode(OutputConfiguration.MIRROR_MODE_NONE);
                }
                if(movie&&chosen.hdr)o.setDynamicRangeProfile(DynamicRangeProfiles.HLG10);
                if(chosen.streamUse&&lens.features.stream&&!chosen.slowMotion()) {
                    long use=i==0?SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW:
                            movie?SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_RECORD:SCALER_AVAILABLE_STREAM_USE_CASES_STILL_CAPTURE;
                    if(lens.features.uses.contains(use))o.setStreamUseCase(use);
                }
            }
            configs.add(o);
        }
        SessionConfiguration cfg=new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,configs,work::post,cb);
        if(Build.VERSION.SDK_INT>=34&&chosen.space!=null)cfg.setColorSpace(ColorSpace.Named.valueOf(chosen.space));
        device.createCaptureSession(cfg);
    }
    void repeat(CameraCaptureSession session,CaptureRequest.Builder request,CameraCaptureSession.CaptureCallback listener)
            throws CameraAccessException {
        if(session instanceof CameraConstrainedHighSpeedCaptureSession){
            CameraConstrainedHighSpeedCaptureSession fast=(CameraConstrainedHighSpeedCaptureSession)session;
            request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,new Range<Integer>(chosen.slow,chosen.slow));
            fast.setRepeatingBurst(fast.createHighSpeedRequestList(request.build()),listener,work);
        }else session.setRepeatingRequest(request.build(),listener,work);
    }
    Surface inputTarget() {return input.getSurface();}
    boolean owns(ImageReader reader){return reader==input;}
    void process(CameraDevice device,CameraCaptureSession session,Image image,TotalCaptureResult result,
                 Surface dest,int angle,Controls c,CameraCaptureSession.CaptureCallback cb) throws CameraAccessException {
        boolean transferred=false;
        try{
            Long ts=result.get(CaptureResult.SENSOR_TIMESTAMP);
            if(ts!=null&&ts.longValue()!=image.getTimestamp())throw new IllegalStateException("Incorrect input timestamp");
            if(writer==null)writer=ImageWriter.newInstance(session.getInputSurface(),2);
            CaptureRequest.Builder b=device.createReprocessCaptureRequest(result);
            b.addTarget(dest);b.set(CaptureRequest.JPEG_ORIENTATION,angle);b.set(CaptureRequest.JPEG_QUALITY,(byte)c.quality);
            Requests.finish(b,c);
            writer.queueInputImage(image);transferred=true;
            session.capture(b.build(),cb,work);
        }finally{ if(!transferred)image.close(); }
    }
    void close(){
        if(writer!=null){writer.close();writer=null;}
        if(input!=null){input.close();input=null;}
    }
}
