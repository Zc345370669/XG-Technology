"""重建两种短促命中反馈。瞬态冲击、弹片反弹和阻尼金属共振均为过程合成。"""
import subprocess,json
from pathlib import Path
import numpy as np
from scipy.signal import butter,sosfilt
root=Path('src/main/resources/assets/arglasses')
db=root/'sounds.json'
data=json.loads(db.read_text())
for crit,id in enumerate(('impact','critical')):
    t=np.arange(6600+4200*crit)/44100
    rng=np.random.default_rng(711+crit)
    noise=sosfilt(butter(2,[550,4700],fs=44100,btype='bandpass',output='sos'),rng.normal(size=t.size))
    v=np.zeros(len(t))
    for delay,amp in [(0,1),(.022+.023*crit,.22+.3*crit)]:
        q=np.maximum(t-delay,0)
        v+=(1-np.exp(-q*2100))*amp*(2*noise*np.exp(-q*126)
            +.54*np.sin(6.283*(q*112-2.1*np.exp(-q*50)))*np.exp(-q*32)
            +(.11+crit*.18)*np.sin(q*6.283*(939+442*crit))*np.exp(-q*(52-crit*32)))
    v*=np.minimum(1,(t[-1]-t)*210)
    subprocess.run(['ffmpeg','-v','error','-y','-f','f32le','-ar','44100','-ac','1','-i','-','-c:a','libvorbis','-q:a','6',str(root/f'sounds/optic/{id}.ogg')],input=(v*.56/max(abs(v))).astype('<f4').tobytes(),check=True)
    data['optic.'+id]={'sounds':[{'name':'arglasses:optic/'+id,'volume':.55}]}
db.write_text(json.dumps(data,ensure_ascii=False,indent=2)+'\n')
