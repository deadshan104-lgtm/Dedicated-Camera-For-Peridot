"""Generate a local 4096x3072 fixture, exercise the MOV writer and decode the result."""
from pathlib import Path
import json
import subprocess as sp
import sys
import tempfile
import shutil
here=Path(__file__).resolve().parent
src=here.parent/'app/src/main/java/in/f6/camera'
def generate(folder):
    sp.run(['ffmpeg','-nostdin','-loglevel','error','-y','-f','lavfi','-i',
        'testsrc2=size=4096x3072:rate=1','-frames:v','1','-q:v','5','-threads','1',
        str(folder/'test.jpg')],check=True)

def inspect(path,angle,sound,num=10):
    info=json.loads(sp.check_output(['ffprobe','-v','error','-show_streams','-of','json',str(path)]))
    video=info['streams'][0]
    assert video['codec_name']=='mjpeg' and int(video['nb_frames'])==num
    assert (video['width'],video['height'])==(4096,3072)
    rotation=next((s['rotation'] for s in video.get('side_data_list',[]) if 'rotation' in s),0)
    assert rotation%360==(-angle)%360
    if num==10:
        assert abs(float(video['duration'])-1)<.002
        times=sp.check_output(['ffprobe','-v','error','-select_streams','v','-show_entries','packet=pts_time','-of','csv=p=0',str(path)],text=True)
        assert [round(1000*float(v)) for v in times.split()]==[0,95,204,302,455,557,689,719,814,936]
    if sound:
        audio=info['streams'][1]
        assert audio['codec_name']=='pcm_s16le' and audio['sample_rate']=='48000' and audio['channels']==1
        assert abs(float(audio['duration'])-1)<.002
    else:
        assert len(info['streams'])==1
    sp.run(['ffmpeg','-nostdin','-xerror','-loglevel','error','-threads','1','-i',str(path),
       '-fps_mode','passthrough','-enc_time_base:v','1:1000','-f','null','-'],check=True)

if __name__=='__main__':
    if not shutil.which('ffmpeg') or not shutil.which('ffprobe'):
        sys.exit('Install FFmpeg and ffprobe for video tests.')
    with tempfile.TemporaryDirectory() as folder:
        out=Path(folder)
        generate(out)
        sp.run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','-encoding','UTF-8','-d',out,src/'JpegMov.java',here/'MovTest.java'],check=True)
        sp.run(['java','-ea','-cp',out,'in.f6.camera.MovTest',out],check=True)
        for angle in (0,90,180,270):
            inspect(out/f'clip{angle}.mov',angle,angle!=180)
        print('PASS · FFprobe and FFmpeg decoded four full-size MOV files with varying timing')
