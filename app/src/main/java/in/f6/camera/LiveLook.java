package in.f6.camera;

import android.graphics.*;
import android.view.TextureView;

/** API 33+. Only the preview has zebra and focus overlays. */
@android.annotation.TargetApi(33)
final class LiveLook {
    private RuntimeShader shader;
    private Grade last;
    private BitmapShader pixels;
    void set(TextureView screen,Grade grade,int zebra,boolean peak){
        if(grade==null&&zebra==0&&!peak){
            screen.setRenderEffect(null);last=null;pixels=null;shader=null;return;
        }
        if(shader==null)shader=new RuntimeShader(Shaders.PREVIEW);
        if(pixels==null||grade!=last){
            int n=grade==null?1:grade.n;
            Bitmap bitmap=Bitmap.createBitmap(grade==null?new int[]{Color.BLACK}:grade.atlas(),n*n,n,Bitmap.Config.ARGB_8888);
            pixels=new BitmapShader(bitmap,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
            pixels.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            shader.setInputBuffer("table",pixels);
            shader.setFloatUniform("n",(float)n);
            last=grade;
        }
        shader.setFloatUniform("zebra",zebra*.01f);
        shader.setFloatUniform("peak",peak?1f:0f);
        shader.setFloatUniform("stepPx",Math.max(1f,screen.getResources().getDisplayMetrics().density*.6f));
        screen.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader,"scene"));
        screen.invalidate();
    }
}
