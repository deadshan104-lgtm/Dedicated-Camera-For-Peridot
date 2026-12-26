package in.f6.camera;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.TextureView;
import android.view.View;
import java.util.Arrays;

/** Small luminance sample from the source texture, graded without the UI overlays. */
final class Histogram extends View {
    private final Bitmap sample=Bitmap.createBitmap(96,64,Bitmap.Config.ARGB_8888);
    private final int[] pixels=new int[96*64],bins=new int[64];
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape=new Path();
    private long next;
    private float max;
    Histogram(Context context){
        super(context);
        setContentDescription("Live luminance histogram");
        setBackground(CameraViews.pill(0xb3111216,CameraViews.dp(context,10)));
        setVisibility(GONE);
    }
    void update(TextureView view,Grade transform){
        if(getVisibility()!=VISIBLE||SystemClock.uptimeMillis()<next||!view.isAvailable())return;
        next=SystemClock.uptimeMillis()+270;
        try{
            if(view.getBitmap(sample)==null)return;
            sample.getPixels(pixels,0,96,0,0,96,64);
        }catch(RuntimeException e){return;}
        if(transform!=null)transform.apply(pixels,pixels.length);
        Arrays.fill(bins,0);max=1;
        for(int c:pixels){
            int i=(54*(c>>16&255)+183*(c>>8&255)+19*(c&255))>>10;
            max=Math.max(max,++bins[i]);
        }
        invalidate();
    }
    @Override public void onDraw(Canvas canvas){
        int pad=CameraViews.dp(getContext(),6);
        float w=getWidth()-2*pad,h=getHeight()-2*pad;
        canvas.translate(pad,pad);
        paint.setColor(0x60ffffff);
        for(int i=1;i<4;i++)canvas.drawLine(w*i/4,0,w*i/4,h,paint);
        shape.reset();shape.moveTo(0,h);
        for(int i=0;i<64;i++)shape.lineTo(i*w/63,h*(1-(float)Math.sqrt(bins[i]/max)));
        shape.lineTo(w,h);shape.close();paint.setColor(0xdffdfcf6);
        canvas.drawPath(shape,paint);
        paint.setColor(CameraViews.GOLD);canvas.drawLine(0,h,w,h,paint);
    }
}
