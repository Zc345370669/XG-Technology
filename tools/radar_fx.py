"""从工程根目录重建单声道脉冲、气动及机械音效，依赖 numpy、scipy 与 ffmpeg。"""
import subprocess,json
from pathlib import Path
import numpy as np
from scipy.signal import butter,sosfilt
root=Path('src/main/resources/assets/arglasses')
db=root/'sounds.json'
data=json.loads(db.read_text())
fs=44100
# 波形、噪声与机械冲击都单独合成。末端留衰减，避免循环或重入时爆音。
for i,(key,d) in enumerate([('radar/lock',1.17),('radar/send',1.55),('radar/echo',.65),('radar/fade',1.21),
    ('arsenal/breach',1.13),('arsenal/jet',1.96),('arsenal/servo',.84),('arsenal/rotor',1.71),('arsenal/seal',1.04),
    ('optic/upgrade',1.24),('optic/deploy',.93),('optic/wear',.85),('optic/stow',.91),('optic/route',.67)]):
    rng=np.random.default_rng(776+i)
    t=np.arange(int(d*fs))/fs
    u=t/d
    def band(lo,hi):
        y=sosfilt(butter(3,[lo,hi],fs=fs,btype='bandpass',output='sos'),rng.normal(size=len(u)))
        return y/y.std()
    def sweep(f):
        return np.sin(np.cumsum(f+0*u)*2*np.pi/fs)
    def strike(delay,f,strength=1):
        a=np.maximum(t-delay,0)
        return strength*(t>delay)*(1-np.exp(-a*2000))*(band(710,4800)*np.exp(-a*102)+sweep(f*(1+.32*np.exp(-a*39)))*np.exp(-a*22))
    hiss=band(620,2550)
    body=band(48,205)
    rush=band(210,815)
    if i==0:
        v=(.64*sweep(48+104*u**2)+.16*sweep(195+765*u**3)+.19*rush+.25*body)*(.08+u**1.7)*np.clip((.93-u)*9,0,1)+strike(.72,99,.5)
    elif i==1:
        v=2*sweep(46+211*np.exp(-t*29))*np.exp(-t*3)+(.75*body+.56*rush+.23*hiss)*np.exp(-t*3.8)+.31*sweep(401-342*u**.5)*np.exp(-u*3)
    elif i==2:
        v=sum(strike(n*.038,630-72*n,.42) for n in range(6))+.23*rush*np.exp(-5*t)
    elif i==3:
        v=(body*.3+(.6*sweep(102-54*u)+.15*sweep(416-279*u))*(.6+.4*np.cos(t*21)))*np.exp(-u*4)
    elif i in [4,8]:
        q=u if i==4 else 1-u
        v=(.55*body+.31*hiss*np.abs(sweep(26+110*u))+.7*sweep(67+685*q**4))*np.exp(-5*q)+strike(.04 if i==4 else .89,84)
    elif i==5:
        v=(.37*body+.46*rush+.13*hiss+.2*sweep(740-470*np.tanh(5*u-1.85)))/(1+20*(u-.37)**2)
    elif i==7:
        v=(.57*body+.29*rush+.34*sweep(58+28*u))*(.18+.8*np.maximum(sweep(15+6*u),0)**2)*np.sin(np.pi*u)**.55
    else:
        dur={6:.09,9:.17,10:.075,11:.065,12:.121,13:.041}[i]
        v=sum(strike(.012+j*dur,180+34*i+75*j,.77/(1+.28*j)) for j in range(4))
        v+=.27*(sweep(100+i*20+(1-u if i in [6,12] else u)**2*(65*i))+.4*hiss)*np.sin(np.pi*u)**2
        v+=strike(.68*d,52+i*3,1.18)
    v+=.12*np.pad(v[:-2917],(2917,0))
    v=np.tanh(v)*np.minimum(1,t*200)*np.minimum(1,(1-u)*5)
    subprocess.run(['ffmpeg','-loglevel','error','-y','-f','f32le','-ar',str(fs),'-ac','1','-i','pipe:0','-c:a','libvorbis','-q:a','5',str(root/'sounds'/(key+'.ogg'))],input=(v*.73).astype('<f4').tobytes(),check=True)
    data.setdefault(key.replace('/','.'),{'sounds':[{'name':'arglasses:'+key,'attenuation_distance':80}]})
db.write_text(json.dumps(data,ensure_ascii=False,indent=2)+'\n')
