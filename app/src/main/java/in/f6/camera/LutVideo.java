package in.f6.camera;

import android.graphics.SurfaceTexture;
import android.opengl.*;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Surface;
import static android.opengl.EGL14.*;
import static android.opengl.GLES30.*;
import static android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES;

/** The camera worker owns this context, all GL callbacks and recorder shutdown. */
final class LutVideo {
    private EGLDisplay display=EGL_NO_DISPLAY;
    private EGLContext context=EGL_NO_CONTEXT;
    private EGLSurface window=EGL_NO_SURFACE;
    private final Surface output;
    private SurfaceTexture texture;
    private final float[] matrix=new float[16];
    private int box,program;
    private long last,offset;
    private boolean active,initialized;
    Surface input;
    Runnable onFailure;

    LutVideo(Surface output,Optics.Dim size,Grade grade){
        this.output=output;
        try {
            display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
            int[] scratch=new int[2];
            check(display!=EGL_NO_DISPLAY&&eglInitialize(display,scratch,0,scratch,1),"EGL display");
            initialized=true;
            EGLConfig[] configs=new EGLConfig[1];
            int[] spec={EGL_RENDERABLE_TYPE,0x40,EGL_SURFACE_TYPE,EGL_WINDOW_BIT,
                    EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,0x3142,1,EGL_NONE};
            check(eglChooseConfig(display,spec,0,configs,0,1,scratch,0)&&scratch[0]>0,"Recordable GL config");
            context=eglCreateContext(display,configs[0],EGL_NO_CONTEXT,new int[]{EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE},0);
            check(context!=EGL_NO_CONTEXT,"ES3 context");
            window=eglCreateWindowSurface(display,configs[0],output,new int[]{EGL_NONE},0);
            check(window!=EGL_NO_SURFACE&&eglMakeCurrent(display,window,window,context),"Recorder surface");
            program=glCreateProgram();
            attach(GL_VERTEX_SHADER,Shaders.VERTEX);attach(GL_FRAGMENT_SHADER,Shaders.FRAGMENT);
            glLinkProgram(program);
            glGetProgramiv(program,GL_LINK_STATUS,scratch,0);
            check(scratch[0]!=0,glGetProgramInfoLog(program));
            glUseProgram(program);
            glViewport(0,0,size.w,size.h);
            glDisable(GL_DITHER);
            glGenTextures(2,scratch,0);
            glActiveTexture(GL_TEXTURE1);
            bind(GL_TEXTURE_3D,scratch[1]);
            glTexParameteri(GL_TEXTURE_3D,GL_TEXTURE_WRAP_R,GL_CLAMP_TO_EDGE);
            glTexImage3D(GL_TEXTURE_3D,0,GL_RGBA8,grade.n,grade.n,grade.n,0,GL_RGBA,GL_UNSIGNED_BYTE,grade.rgba());
            glUniform1i(glGetUniformLocation(program,"lut"),1);
            glUniform1f(glGetUniformLocation(program,"n"),grade.n);
            glActiveTexture(GL_TEXTURE0);
            bind(GL_TEXTURE_EXTERNAL_OES,scratch[0]);
            glUniform1i(glGetUniformLocation(program,"camera"),0);
            box=glGetUniformLocation(program,"box");
            check(glGetError()==GL_NO_ERROR,"LUT texture upload");
            texture=new SurfaceTexture(scratch[0]);
            texture.setDefaultBufferSize(size.w,size.h);
            input=new Surface(texture);
            texture.setOnFrameAvailableListener(this::draw,new Handler(Looper.myLooper()));
        }catch(RuntimeException e){release();throw e;}
    }
    private static void check(boolean ok,String what){
        if(!ok)throw new IllegalStateException(what);
    }
    private void attach(int type,String source){
        int id=glCreateShader(type);
        glShaderSource(id,source);
        glCompileShader(id);
        int[] ok=new int[1];
        glGetShaderiv(id,GL_COMPILE_STATUS,ok,0);
        check(ok[0]!=0,glGetShaderInfoLog(id));
        glAttachShader(program,id);
        glDeleteShader(id);
    }
    private static void bind(int type,int id){
        glBindTexture(type,id);
        glTexParameteri(type,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
        glTexParameteri(type,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        glTexParameteri(type,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
        glTexParameteri(type,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
    }
    void start(){active=true;}
    private void draw(SurfaceTexture source){
        if(!active||source!=texture)return;
        try{
            source.updateTexImage();
            long pts=source.getTimestamp();
            if(pts<=0)pts=System.nanoTime();
            if(android.os.Build.VERSION.SDK_INT<33){
                if(last==0)offset=System.nanoTime()-pts;
                pts+=offset;
            }
            if(pts<=last)return;
            source.getTransformMatrix(matrix);
            // Keep the producer crop, but omit preview rotation and selfie mirroring.
            // MediaRecorder already carries the sensor orientation as a container hint.
            float x=matrix[12]+Math.min(0,matrix[0])+Math.min(0,matrix[4]);
            float y=matrix[13]+Math.min(0,matrix[1])+Math.min(0,matrix[5]);
            glUniform4f(box,x,y,Math.abs(matrix[0])+Math.abs(matrix[4]),Math.abs(matrix[1])+Math.abs(matrix[5]));
            glDrawArrays(GL_TRIANGLES,0,3);
            check(glGetError()==GL_NO_ERROR,"LUT video rendering");
            check(EGLExt.eglPresentationTimeANDROID(display,window,pts)&&eglSwapBuffers(display,window),"Video frame submission");
            last=pts;
        }catch(RuntimeException e){
            active=false;Log.w("F6Camera","LUT recording",e);
            if(onFailure!=null)onFailure.run();
        }
    }
    void release(){
        active=false;
        if(texture!=null){texture.setOnFrameAvailableListener(null);texture.release();texture=null;}
        if(input!=null){input.release();input=null;}
        if(initialized){
            eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
            if(window!=EGL_NO_SURFACE)eglDestroySurface(display,window);
            if(context!=EGL_NO_CONTEXT)eglDestroyContext(display,context);
            eglReleaseThread();eglTerminate(display);
            initialized=false;
        }
        output.release();
    }
}
