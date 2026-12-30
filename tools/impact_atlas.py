"""按自绘二次贝塞尔路径超采样，生成命中数字图集。依赖 Pillow 和 NumPy。"""
from PIL import Image,ImageDraw
import numpy as np
curves=['M54 39 Q54 15 34 15 Q14 15 14 39 L14 67 Q14 91 34 91 Q54 91 54 67 L54 39',
'M17 29 L35 16 L40 16 L40 89',
'M14 33 Q14 15 34 15 Q53 15 53 34 Q53 43 42 53 L15 80 L15 89 L55 89',
'M15 17 L53 17 L53 24 L32 49 Q54 48 54 68 Q54 91 32 91 Q13 91 13 76',
'M39 16 L11 62 L11 69 L57 69 M46 39 L46 90',
'M53 17 L16 17 L15 50 Q53 39 53 67 Q53 91 33 91 Q15 91 13 77',
'M49 16 Q13 16 13 59 L13 69 Q13 91 34 91 Q54 91 54 69 Q54 39 14 54',
'M12 17 L55 17 L55 24 L28 90',
'M34 51 Q15 49 15 33 Q15 15 34 15 Q53 15 53 33 Q53 49 34 51 Q13 54 13 71 Q13 91 34 91 Q55 91 55 71 Q55 54 34 51',
'M19 91 Q54 91 54 48 L54 35 Q54 15 34 15 Q14 15 14 36 Q14 65 53 50',
'M33 83 L33 90']
S=4
im=Image.new('RGBA',(11*72*S,108*S))
g=ImageDraw.Draw(im)
for i,line in enumerate(curves):
 pts=[]
 for seg in line.split():
  if seg[0] in 'MLQ':
   mode=seg[0];coords=[int(seg[1:])]
  else:coords.append(int(seg))
  if len(coords)!=(4 if mode=='Q' else 2): continue
  if mode=='M':pts=[np.array(coords)]
  else:
   a=pts[-1];b=np.array(coords[-2:]);c=np.array(coords[:2]) if mode=='Q' else (a+b)/2
   pts.extend([(1-t)**2*a+2*t*(1-t)*c+t*t*b for t in np.arange(.05,1.01,.05)])
   g.line([((i*72+x+(102-y)*.066)*S,y*S) for x,y in pts],fill='white',width=11*S,joint='curve')
im.resize((792,108),Image.Resampling.LANCZOS).save('src/main/resources/assets/arglasses/textures/gui/impact.png')
