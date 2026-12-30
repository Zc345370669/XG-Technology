"""镜腿入位与校准锁闭。短促阻尼金属共振配低频止动声，不循环播放。"""
import numpy as np
import subprocess
from pathlib import Path
out=Path('src/main/resources/assets/arglasses/sounds/optic')
rng=np.random.default_rng(4208)
sr=48000
for name,peaks in [('seat',[(0,910,.035),(.058,1420,.047)]),('settle',[(0,610,.065),(.022,1150,.04),(.09,370,.12)])]:
 t=np.arange(int(.65*sr))/sr
 x=np.zeros_like(t)
 for offset,hz,decay in peaks:
  u=np.maximum(t-offset,0.)
  x+=(1-np.exp(-u*3200))*(.4*np.exp(-u*250)*rng.normal(size=len(u))+.31*np.exp(-u/decay)*np.sin(6.283*hz*u)+.39*np.exp(-u*35)*np.sin(6.283*(140*u+.87*(1-np.exp(-44*u))))+.09*np.exp(-u*80)*np.sin(6.283*hz*1.72*u))
 subprocess.run(['ffmpeg','-loglevel','error','-y','-f','f32le','-ar',str(sr),'-ac','1','-i','pipe:0','-c:a','libvorbis','-q:a','6',str(out/(name+'.ogg'))],input=(.43*x).astype('<f4').tobytes(),check=True)
