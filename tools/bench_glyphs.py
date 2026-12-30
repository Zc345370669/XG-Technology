"""以 Noto Sans CJK SC 生成终端局部字库。常规构建直接复制 PNG 和 JSON。"""
from pathlib import Path
from PIL import Image,ImageDraw,ImageFont
import json,sys,math
r=Path('src/main/resources/assets/arglasses')
font=ImageFont.truetype(sys.argv[1],30,index=2)
text=''.join(str(v) for p in (r/'lang').glob('*.json') for v in json.loads(p.read_text()).values())
text+=Path("src/main/java/dev/arglasses/equipment/GlassesTitles.java").read_text()
for src in ['Trail','FieldGuide','GuideInk']:
 text+=Path("src/main/java/dev/arglasses/sandbox/"+src+".java").read_text()
chars=''.join(sorted(c for c in set(text+'−◈□×◢↗→') if 126<ord(c)<65536 and not c.isspace() and c!='§'))
n=32
rows=math.ceil(len(chars)/n)
im=Image.new('RGBA',(32*n,rows*32))
d=ImageDraw.Draw(im)
for i,c in enumerate(chars):
 x,y,u,v=d.textbbox((0,0),c,font=font)
 d.text((32*(i%n)+(32-u-x)//2,32*(i//n)+(32-y-v)//2),c,font=font,fill='white')
(r/'textures/font').mkdir(exist_ok=True)
im.save(r/'textures/font/bench.png')
(r/'font').mkdir(exist_ok=True)
(r/'font/bench.json').write_text(json.dumps({'providers':[{'type':'bitmap','file':'arglasses:font/bench.png','ascent':8,'height':9,'chars':[chars[i:i+n].ljust(n,'\0') for i in range(0,len(chars),n)]},{'type':'reference','id':'minecraft:default'}]},ensure_ascii=False,indent=2))
print(len(chars))
