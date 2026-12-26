#!/usr/bin/env python3
"""Read the installed entry points, permissions and class definitions of a built APK."""
import os, pathlib, zipfile, sys, subprocess, struct, zlib
path = pathlib.Path(sys.argv[1])
tools = pathlib.Path(os.environ.get("SDK_TOOLS", pathlib.Path(os.environ.get("ANDROID_HOME","."))/"build-tools/35.0.0"))
info = subprocess.check_output([tools/"aapt2", "dump", "badging",path],text=True)
assert "package: name='in.f6.camera' versionCode='4' versionName='3.0.0'" in info
assert "launchable-activity: name='in.f6.camera.MainActivity'" in info
assert "application-label:'F6 Camera'" in info
assert "minSdkVersion:'30'" in info and "targetSdkVersion:'35'" in info
permissions = [line.split("'")[1] for line in info.splitlines() if line.startswith("uses-permission:")]
assert sorted(permissions)==["android.permission.CAMERA","android.permission.RECORD_AUDIO"]
with zipfile.ZipFile(path) as z:
    assert len(set(z.namelist()))==len(z.namelist()) and z.testzip() is None
    assert all(n.startswith('res/') or n in {'AndroidManifest.xml','resources.arsc','classes.dex'} for n in z.namelist())
    resource=z.getinfo('resources.arsc')
    assert resource.compress_type==zipfile.ZIP_STORED
    with path.open('rb') as f:
        f.seek(resource.header_offset+26)
        names,extra=struct.unpack('<HH',f.read(4))
        assert (f.tell()+names+extra)%4==0
    dex=z.read('classes.dex')
read=lambda off:struct.unpack_from('<I',dex,off)[0]
assert dex[:4]==b'dex\n' and len(dex)==read(32) and read(8)==zlib.adler32(dex[12:])
def string(i):
    offset=read(read(60)+4*i)
    while dex[offset]>=128:offset+=1
    return dex[offset+1:dex.index(b'\x00',offset+1)].decode('utf-8','replace')
types=[string(read(read(68)+i*4)) for i in range(read(64))]
classes=[types[read(read(100)+i*32)] for i in range(read(96))]
for name in ['MainActivity','CameraEngine','Media','ProPanel','Requests','CameraViews','Lens','Optics','Controls','Streams','Features','HdrRecorder','JpegMov','MovViewer','MotionRecorder','RecordingModes','Cube','Grade','JpegGrade','PhotoTags','LutVideo','LiveLook','ColorStudio']:
    assert 'Lin/f6/camera/'+name+';' in classes,name
assert all(c.startswith('Lin/f6/camera/') for c in classes)
for dependency in ['android/hardware/camera2/CameraManager','android/hardware/camera2/CameraDevice',
        'android/hardware/camera2/DngCreator','android/media/ImageReader','android/media/MediaRecorder','android/media/ImageWriter',
        'android/hardware/camera2/CameraConstrainedHighSpeedCaptureSession','android/media/MediaCodec',
        'android/media/MediaMuxer','android/hardware/camera2/params/SessionConfiguration',
        'android/hardware/camera2/params/ColorSpaceProfiles','android/graphics/RuntimeShader','android/opengl/EGLExt',
        'android/opengl/GLES30','android/graphics/BitmapShader']:
    assert 'L'+dependency+';' in types,dependency
assert 'Landroid/hardware/Camera;' not in types
print(f"PASS · {len(classes)} DEX classes, Camera2 references, resources, permissions and launcher")
subprocess.run([tools/"apksigner","verify","--min-sdk-version","30",path],check=True)
print("PASS · APK signature")
