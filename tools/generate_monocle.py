"""Build the editable left-eye optic and its NeoForge item assets from identical face charts."""
import base64
import json
import uuid
from pathlib import Path
from PIL import Image, ImageDraw

project = Path(__file__).resolve().parents[1]
assets = project / "src/main/resources/assets/arglasses"
studio = project / "design/monocle"
studio.mkdir(parents=True, exist_ok=True)
names = ["monocle_alloy", "monocle_optic"]
images = [Image.new("RGBA", (64, 64)) for _ in names]
metal, optic = images
pen = ImageDraw.Draw(metal)
# Discrete UV islands for brushed titanium, graphite, recessed enamel and emitters.
for y in range(16):
    for x in range(64):
        silver = y < 8
        base = (157, 172, 195) if silver else (37, 41, 55)
        delta = (7 - y % 8) * (4 if silver else 2) + (x // 11 % 3 - 1) * 5
        if x in (14, 37, 54): delta -= 13
        metal.putpixel((x,y), tuple(c+delta for c in base)+(255,))
pen.rectangle((0,18,35,39), fill="#111923")
pen.rectangle((0,18,35,39), outline="#405264")
font = {"A":["01110","11011","11011","11111","11011","11011","11011"],
        "R":["11110","11011","11011","11110","11100","11010","11011"]}
for i,ch in enumerate("AR"):
    for y,row in enumerate(font[ch]):
        for x,bit in enumerate(row):
            if bit=="1":
                u,v=6+i*13+x*2,22+y*2
                pen.rectangle((u-1,v-1,u+2,v+2),fill="#08788b")
for i,ch in enumerate("AR"):
    for y,row in enumerate(font[ch]):
        for x,bit in enumerate(row):
            if bit=="1":
                u,v=6+i*13+x*2,22+y*2
                pen.rectangle((u,v,u+1,v+1),fill="#adffff")
pen.rectangle((39,19,54,34),fill="#164453",outline="#61768c")
pen.rectangle((41,21,52,32),fill="#008897")
pen.polygon([(42,23),(47,26),(51,23),(50,28),(47,30),(44,28)],fill="#c6ffff")
pen.rectangle((0,42,31,46),fill="#0b6273")
pen.rectangle((1,43,30,45),fill="#22d8e7")
pen.line((3,44,28,44),fill="#bdffff")
# Face chart runs across a physical, stepped optical blank. The thinner tail rows
# reuse the corresponding part of the same chart so the glass has continuous UV.
p=ImageDraw.Draw(optic)
for y in range(32):
    for x in range(56):
        a=70+int(29*x/55)+int(14*y/31)
        optic.putpixel((x,y),(7,138+int(27*y/31),164+int(24*y/31),a))
p.line((1,1,53,1),fill=(85,252,255,175))
p.line((1,1,1,23),fill=(91,255,255,185),width=2)
for x,y,dx,dy in [(14,10,1,1),(31,10,-1,1),(14,23,1,-1),(31,23,-1,-1)]:
    p.line((x+dx*2,y,x,y,x,y+dy*2),fill=(55,241,248,208))
p.line((20,17,22,17),fill="#62ffff"); p.line((24,17,26,17),fill="#62ffff")
p.line((23,14,23,16),fill="#62ffff"); p.line((23,18,23,20),fill="#62ffff")
for y in (18,22,26): p.rectangle((37,y,49,y+1),fill=(33,251,255,225))
# The perimeter is painted along each bevel, including the exposed lower edge.
for left,right,top,bottom in [(0,55,0,21),(1,55,21,25),(3,54,25,29),(5,52,29,32)]:
    p.line((left,top,left,bottom-1),fill=(125,255,255,223))
    p.line((right-1,top,right-1,bottom-1),fill=(42,236,251,195))
p.line((5,31,51,31),fill=(120,255,255,232))
p.rectangle((0,36,15,39),fill=(66,242,251,198))
for i,img in enumerate(images):
    img.save(assets / ("textures/item/"+names[i]+".png"))
def write(path, data):
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2)+"\n")
def uid(name):
    return str(uuid.uuid5(uuid.NAMESPACE_URL,"arglasses/monocle/"+name))
groups = {name:[] for name in ["Frame and temple","AR module","Optical lens"]}
elements=[]
blocks=[]
directions = ["north","south","west","east","up","down"]
def part(group,name,bounds,swatch="black",overrides=None,angle=0,pivot=None,mask=None):
    # Design coordinates are measured from the wearer's centre towards the left.
    a,b,c,d,e,f=bounds
    low,high=[round(16-d,4),round(b,4),c],[round(16-a,4),round(e,4),f]
    base={"name":name,"from":low,"to":high,"faces":{}}
    if angle: base["rotation"]={"origin":pivot,"axis":"x","angle":angle}
    bb={"name":name,"type":"cube","uuid":uid(name),"from":low,"to":high,"box_uv":False,
        "origin":pivot or low,"rotation":[angle,0,0],"faces":{}}
    groups[group].append(bb["uuid"])
    for face in directions:
        if mask and face not in mask: continue
        w,h=(d-a,e-b) if face in ("north","south") else ((f-c,e-b) if face in ("east","west") else (d-a,f-c))
        row=0 if swatch=="silver" else 8
        index,uv,light=(0,[2,row,2+min(58,max(2,round(w*4))),row+min(8,max(2,round(h*3)))],False)
        if overrides and face in overrides: index,uv,light=overrides[face]
        base["faces"][face]={"texture":"#"+names[index],"uv":[n/4 for n in uv]}
        if light: base["faces"][face]["neoforge_data"]={"block_light":15,"sky_light":15,"ambient_occlusion":False}
        bb["faces"][face]={"texture":index,"uv":uv}
    elements.append(base);blocks.append(bb)

frame,module,lens=groups
part(frame,"Upper lens rail",(8.95,8.88,6.8,16.94,9.28,7.44))
part(frame,"Silver rail inlay",(9.2,9.28,6.87,15.55,9.40,7.35),"silver")
part(frame,"Outer hinge",(16.78,7.85,7.68,18.02,9.1,12.5))
part(frame,"Hinge cover",(16.98,9.08,10.75,17.99,9.30,12.68),"silver")
part(frame,"Graphite temple",(16.99,8.02,12.1,17.94,9.0,20.30))
part(frame,"Temple light channel",(17.94,8.17,13.7,18.05,8.76,17.92),overrides={"west":(0,[0,42,32,47],True)})
part(frame,"Angled ear tip",(17.01,8.03,20.02,17.92,8.99,23.60),angle=22.5,pivot=[-1.45,8.50,20.16])
part(module,"Control housing",(16.61,6.49,6.67,18.41,9.40,11.72))
part(module,"Titanium upper shell",(16.48,9.40,6.95,18.54,9.77,11.43),"silver")
part(module,"Titanium lower shell",(16.61,6.18,7.07,18.46,6.51,11.38),"silver")
part(module,"Rear collar",(16.68,6.78,11.72,18.26,9.17,12.04),"silver")
part(module,"Emitter shroud",(16.46,7.12,6.21,18.28,9.05,6.70))
part(module,"Front status lamp",(16.62,7.29,6.13,18.12,8.89,6.22),overrides={"north":(0,[39,19,55,35],True)})
part(module,"AR enamel faceplate",(18.41,6.83,7.35,18.58,9.12,11.38),overrides={"west":(0,[0,18,36,40],True)})
# The north chart reads left-to-right with increasing wearer-left coordinate.
rows=[(0,55,0,21),(1,55,21,25),(3,54,25,29),(5,52,29,32)]
for i,(l,r,t,bt) in enumerate(rows):
    minx,maxx=8.85+l*.144,8.85+r*.144
    low,high=9.0-bt*.15,9.0-t*.15
    uv=[l,t,r,bt]
    faces={k:(1,[0,36,16,40],False) for k in directions}
    faces["north"]=(1,uv,True)
    faces["south"]=(1,[r,t,l,bt],False)
    part(lens,"Lens bevel "+str(i+1),(minx,low,6.54,maxx,high,6.83),overrides=faces,
         mask=["north","south","east","west"]+(["up"] if i==0 else [])+["down"])
display={"gui":{"rotation":[18,140,-8],"translation":[-5.57,0.42,0],"scale":[0.65]*3},
         "ground":{"translation":[0,2,0],"scale":[0.53]*3},
         "fixed":{"rotation":[0,155,0],"translation":[3.5,0,0],"scale":[0.80]*3},
         "firstperson_righthand":{"rotation":[0,140,10],"translation":[0,3,0],"scale":[0.77]*3},
         "firstperson_lefthand":{"rotation":[0,220,-10],"translation":[0,3,0],"scale":[0.77]*3}}
model={"render_type":"minecraft:translucent","gui_light":"front","textures":{s:"arglasses:item/"+s for s in names},
       "elements":elements,"display":display}
model["textures"]["particle"]="#monocle_alloy"
geometry=assets/"models/item/monocle"
geometry.mkdir(exist_ok=True)
write(geometry/"left.json",model)
write(assets/"models/item/left_glasses.json",{"parent":"arglasses:item/monocle/left"})
textures=[]
for i,s in enumerate(names):
    file=assets/("textures/item/"+s+".png")
    textures.append({"name":s+".png","id":str(i),"uuid":uid(s),"source":"data:image/png;base64,"+base64.b64encode(file.read_bytes()).decode(),"mode":"bitmap","saved":True,"namespace":"arglasses","folder":"item","width":64,"height":64,"uv_width":64,"uv_height":64,"visible":True})
write(studio/"ARGlasses_Left.bbmodel",{"meta":{"format_version":"4.10","model_format":"java_block","box_uv":False},
      "name":"ARGlasses Left","resolution":{"width":64,"height":64},"elements":blocks,
      "outliner":[{"name":n,"origin":[0,8,7],"uuid":uid(n),"children":children,"isOpen":True} for n,children in groups.items()],
      "textures":textures,"display":display})
