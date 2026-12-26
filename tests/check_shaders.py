"""Optional Linux checks of the real viewfinder and recording shaders on deterministic colors."""
import ctypes as ct
import os
import sys
from pathlib import Path
import numpy as np
import skia

os.environ.setdefault('EGL_PLATFORM','surfaceless')
os.environ.setdefault('PYOPENGL_PLATFORM','egl')
os.environ.setdefault('LIBGL_ALWAYS_SOFTWARE','1')
from OpenGL import EGL as e, GL as gl
from OpenGL.GL.shaders import compileProgram, compileShader

folder=Path(sys.argv[1])
def pixels(name,width=256):
    return np.fromfile(folder/(name+'.rgba'),dtype=np.uint8).reshape(-1,width,4)
src=pixels('source')
target=pixels('target').astype('int16')
def compare(name,arr):
    error=np.abs(arr.astype('int16')-target)
    print(f'{name} · {arr.shape[0]*arr.shape[1]} pixels · max channel error {error.max()}, mean {error.mean():.3f}')
    assert error.max()<=3 and error.mean()<.6
effect=skia.RuntimeEffect.MakeForShader((folder/'preview.sksl').read_text())
shader=skia.RuntimeShaderBuilder(effect)
shader.setChild('scene',skia.Image.fromarray(src).makeShader())
lut=skia.Image.fromarray(pixels('atlas',33*33))
shader.setChild('table',lut.makeRawShader(samplingOptions=skia.SamplingOptions(skia.FilterMode.kLinear)))
for key,val in [('n',33.),('peak',0.),('zebra',0.),('stepPx',1.)]:shader.setUniform(key,val)
result=np.empty_like(src)
view=skia.Surface(result,colorType=skia.ColorType.kRGBA_8888_ColorType)
view.getCanvas().drawPaint(skia.Paint(Shader=shader.makeShader()))
compare('Skia viewfinder',result)
shader.setUniform('peak',1.)
shader.setUniform('zebra',.90)
view.getCanvas().drawPaint(skia.Paint(Shader=shader.makeShader()))
assert np.count_nonzero((result[:,:,:3]==[0,255,212]).all(axis=2))>10
assert np.count_nonzero((result[:,:,:3]==[31,26,23]).all(axis=2))>10
print('PASS · focus and highlight overlays')

# A camera texture and a recorder surface are represented by a real external EGL image and an RGBA pbuffer.
display=e.eglGetDisplay(e.EGL_DEFAULT_DISPLAY)
assert e.eglInitialize(display,None,None) and e.eglBindAPI(e.EGL_OPENGL_ES_API)
def spec(*args):
    return (e.EGLint*(len(args)+1))(*args,e.EGL_NONE)
configs=(e.EGLConfig*1)()
n=e.EGLint()
assert e.eglChooseConfig(display,spec(e.EGL_RENDERABLE_TYPE,0x40,e.EGL_SURFACE_TYPE,e.EGL_PBUFFER_BIT,
    e.EGL_RED_SIZE,8,e.EGL_GREEN_SIZE,8,e.EGL_BLUE_SIZE,8,e.EGL_ALPHA_SIZE,8),configs,1,n) and n.value>0
surface=e.eglCreatePbufferSurface(display,configs[0],spec(e.EGL_WIDTH,256,e.EGL_HEIGHT,128))
context=e.eglCreateContext(display,configs[0],e.EGL_NO_CONTEXT,spec(e.EGL_CONTEXT_CLIENT_VERSION,3))
assert e.eglMakeCurrent(display,surface,surface,context)
print(gl.glGetString(gl.GL_VERSION).decode())
program=compileProgram(compileShader((folder/'record.vert').read_text(),gl.GL_VERTEX_SHADER),
        compileShader((folder/'record.frag').read_text(),gl.GL_FRAGMENT_SHADER),validate=False)
gl.glUseProgram(program)
gl.glViewport(0,0,256,128)
gl.glDisable(gl.GL_DITHER)
def bind(target):
    tex=int(gl.glGenTextures(1))
    gl.glBindTexture(target,tex)
    for name in (gl.GL_TEXTURE_MIN_FILTER,gl.GL_TEXTURE_MAG_FILTER):gl.glTexParameteri(target,name,gl.GL_LINEAR)
    for name in (gl.GL_TEXTURE_WRAP_S,gl.GL_TEXTURE_WRAP_T):gl.glTexParameteri(target,name,gl.GL_CLAMP_TO_EDGE)
    return tex
def uniform(name):return gl.glGetUniformLocation(program,name)
gl.glActiveTexture(gl.GL_TEXTURE1)
bind(gl.GL_TEXTURE_3D)
gl.glTexParameteri(gl.GL_TEXTURE_3D,gl.GL_TEXTURE_WRAP_R,gl.GL_CLAMP_TO_EDGE)
gl.glTexImage3D(gl.GL_TEXTURE_3D,0,gl.GL_RGBA8,33,33,33,0,gl.GL_RGBA,gl.GL_UNSIGNED_BYTE,pixels('volume',33))
gl.glUniform1i(uniform('lut'),1)
gl.glUniform1f(uniform('n'),33.)
gl.glActiveTexture(gl.GL_TEXTURE0)
source=bind(gl.GL_TEXTURE_2D)
gl.glTexImage2D(gl.GL_TEXTURE_2D,0,gl.GL_RGBA8,256,128,0,gl.GL_RGBA,gl.GL_UNSIGNED_BYTE,src)
U=ct.c_uint
P=ct.c_void_p
def proc(name,ret,*args):return ct.CFUNCTYPE(ret,*args)(e.eglGetProcAddress(name.encode()))
image=proc('eglCreateImageKHR',P,P,P,U,P,P)(display,context,0x30b1,source,spec(0x30d2,1))
assert image
external=0x8d65
bind(external)
proc('glEGLImageTargetTexture2DOES',None,U,P)(external,image)
gl.glUniform1i(uniform('camera'),0)
gl.glUniform4f(uniform('box'),0.,0.,1.,1.)
gl.glDrawArrays(gl.GL_TRIANGLES,0,3)
arr=np.frombuffer(gl.glReadPixels(0,0,256,128,gl.GL_RGBA,gl.GL_UNSIGNED_BYTE),dtype=np.uint8).reshape(128,256,4)
compare('GLES external camera texture',arr[::-1])
proc('eglDestroyImageKHR',U,P,P)(display,image)
e.eglMakeCurrent(display,e.EGL_NO_SURFACE,e.EGL_NO_SURFACE,e.EGL_NO_CONTEXT)
e.eglDestroySurface(display,surface)
e.eglDestroyContext(display,context)
e.eglTerminate(display)
