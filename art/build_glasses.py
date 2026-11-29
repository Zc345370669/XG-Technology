#!/usr/bin/env python3
"""Generate the authored AR eyewear models and 64×64 material atlas."""
import json
from pathlib import Path
from PIL import Image, ImageDraw

root = Path(__file__).resolve().parents[1]
assets = root / 'src/main/resources/assets/arglasses'
texture_dir = assets / 'textures/item/optics'
texture_dir.mkdir(parents=True, exist_ok=True)
faces = ('north', 'south', 'down', 'up', 'west', 'east')
material_tiles = {
    'frame': (0,0), 'metal': (1,0), 'isolator': (2,0), 'logo': (3,0),
    'lens': (0,1), 'lens_reverse': (1,1), 'emissive': (2,1), 'readout': (3,1)
}
atlas = Image.new('RGBA', (64, 64))
textures = {'atlas': 'arglasses:item/optics/atlas', 'particle': '#atlas'}

def swatch(name, color):
    img = Image.new('RGBA', (16, 16), color)
    return img, ImageDraw.Draw(img)

def save(name, image):
    x, y = material_tiles[name]
    atlas.paste(image, (x*16, y*16))

def alloy(name, base, highlights):
    image, d = swatch(name, base)
    d.line((0, 0, 15, 0), highlights[0])
    d.line((0, 1, 15, 1), highlights[1])
    d.rectangle((0, 12, 15, 15), fill=highlights[2])
    d.rectangle((2, 4, 3, 10), fill=highlights[1])
    d.line((13, 3, 13, 11), highlights[2])
    save(name, image)

alloy('frame', '#242635', ('#535a72', '#363a4b', '#171a26'))
alloy('metal', '#abb8c9', ('#eef7fc', '#d3dfef', '#646e84'))
alloy('isolator', '#101925', ('#405465', '#293949', '#090d14'))
image, d = swatch('lens', (32, 198, 238, 89))
for y in range(16):
    d.line((0, y, 15, y), (18 + y, 149 + y * 5, 181 + y * 4, 69 + y * 4))
d.line((0, 15, 15, 15), (89, 235, 252, 202))
d.line((0, 0, 15, 0), (106, 222, 254, 125))
for x in (3, 7, 11):
    d.line((x, 2, x, 13), (46, 203, 233, 81))
save('lens', image)
reverse = image.copy()
save('lens_reverse', reverse)
image, d = swatch('emissive', '#26bdd9')
d.rectangle((0, 3, 15, 12), fill='#68f1fb')
d.rectangle((0, 6, 15, 9), fill='#deffff')
save('emissive', image)
image, d = swatch('logo', '#142938')
d.line((1, 2, 14, 2), '#36647a')
d.line((1, 13, 14, 13), '#36647a')
for start, glyph in [(2, ('0110','1001','1111','1001','1001')),
                     (9, ('1110','1001','1110','1010','1001'))]:
    for row, line in enumerate(glyph):
        for column, mark in enumerate(line):
            if mark == '1':
                d.point((start+column, 5+row), '#a9fbff')
save('logo', image)
image, d = swatch('readout', (0, 0, 0, 0))
for line in [(2, 6, 4, 6), (2, 6, 2, 8), (9, 6, 11, 6), (11, 6, 11, 8),
             (2, 10, 2, 12), (2, 12, 4, 12), (9, 12, 11, 12), (11, 10, 11, 12),
             (12, 12, 15, 12), (12, 14, 15, 14), (13, 4, 15, 4)]:
    d.line(line, fill=(101, 246, 255, 192))
save('readout', image)
atlas.save(texture_dir / 'atlas.png')

def make(kind):
    parts = {key: [] for key in ('frame', 'glass', 'light', 'details')}
    def box(name, start, end, material, group='frame', visible=faces, turn=None, mirrored=False):
        tile_x, tile_y = material_tiles[material]
        u0, v0 = tile_x*4, tile_y*4
        # Keep a sub-texel inset so adjacent atlas tiles cannot bleed at material transitions.
        uv = [u0+.04, v0+.04, u0+3.96, v0+3.96]
        if mirrored:
            uv[0], uv[2] = uv[2], uv[0]
        def fit(point):
            return [point[0], point[1], round(point[2]*.5+3.325, 4)]
        element = {'name': name, 'from': fit(start), 'to': fit(end),
                   'faces': {side: {'texture': '#atlas', 'uv': uv} for side in visible}}
        if turn:
            axis, angle, origin = turn
            element['rotation'] = {'origin': fit(origin), 'axis': axis, 'angle': angle}
        if group in ('light', 'details'):
            element['shade'] = False
            element['neoforge_data'] = {'block_light': 15, 'sky_light': 15, 'ambient_occlusion': False}
        parts[group].append(element)

    def half(side):
        mirror = side == 'left'
        def part(name, start, end, material, group='frame', visible=faces, turn=None):
            if mirror:
                start, end = (16-end[0], *start[1:]), (16-start[0], *end[1:])
                visible = tuple({'west':'east', 'east':'west'}.get(face, face) for face in visible)
                if turn:
                    axis, angle, origin = turn
                    turn = axis, -angle if axis in ('y','z') else angle, (16-origin[0], *origin[1:])
            # UV orientation is reversed by the face definition when looking from the opposite side.
            box(side + ' ' + name, start, end, material, group, visible, turn, mirror and material == 'readout')
        part('segmented brow', (8.48,9.65,2.35),(14.25,10.53,3.63),'frame')
        part('brow upper bevel', (8.7,10.53,2.58),(13.96,10.76,3.4),'frame')
        part('silver brow cap', (13.7,9.75,2.25),(15.35,10.7,3.82),'metal')
        part('outer edge', (14.32,7.1,2.62),(14.85,9.72,3.24),'frame')
        part('hinge pod', (14.78,8.54,2.29),(16,10.83,5.45),'frame')
        part('hinge shell', (14.71,10.64,2.72),(16.05,11.04,5.4),'metal')
        part('hinge underside', (14.82,8.36,2.91),(16.055,8.78,5.41),'metal')
        part('hinge trim rim', (16.004,8.75,2.7),(16.04,10.63,5.45),'metal', visible=('east',))
        part('temple rail', (14.98,9.23,5.45),(15.82,10.19,13.44),'frame')
        part('temple isolator', (14.98,9.27,7.26),(15.85,10.23,8.18),'metal')
        part('temple isolator seam', (14.97,9.26,7.46),(15.87,10.24,7.65),'isolator')
        part('temple terminal', (14.91,8.94,12.86),(15.86,9.91,16),'frame',
             turn=('x',22.5,(15.45,9.9,13.03)))
        part('ear grip', (14.89,8.89,14.1),(15.88,9.25,15.78),'isolator',
             turn=('x',22.5,(15.45,9.9,13.03)))
        part('nose pad', (8.63,7.31,2.69),(9.06,8.87,3.2),'metal',
             turn=('z',22.5,(8.84,8.85,2.96)))
        part('nose pad cushion', (8.6,7.54,3.21),(9.02,8.56,3.39),'isolator',
             turn=('z',22.5,(8.84,8.85,2.96)))
        part('lens main face', (9.03,7.20,2.74),(14.31,9.67,2.93),'lens','glass',('north','east','west'))
        part('lens step', (9.68,6.69,2.74),(14.05,7.20,2.93),'lens','glass',('north','east','west','down'))
        part('back coated face', (9.03,7.20,2.79),(14.31,9.67,2.94),'lens_reverse','glass',('south',))
        part('back coated step', (9.68,6.69,2.79),(14.05,7.20,2.94),'lens_reverse','glass',('south',))
        part('brow light', (9.26,9.79,2.33),(13.58,10.02,2.35),'emissive','light',('north',))
        part('hinge LED', (15.12,9.03,2.267),(15.72,9.77,2.29),'emissive','light',('north',))
        part('temple circuit a', (15.824,9.54,8.46),(15.847,9.72,11.8),'emissive','light',('east',))
        part('temple circuit b', (15.824,9.56,12.05),(15.847,9.66,13.19),'emissive','light',('east',))
        part('rear circuit tail', (15.14,9.47,15.98),(15.68,9.63,16.02),'emissive','light',('south',),
             turn=('x',22.5,(15.45,9.9,13.03)))
        part('AR identification', (16.045,8.91,2.91),(16.055,10.52,5.22),'logo','light',('east',))
        part('illuminated lens rim', (9.7,6.69,2.701),(14.02,6.77,2.72),'emissive','light',('north',))
        part('illuminated outer corner', (14.03,6.77,2.703),(14.1,7.19,2.728),'emissive','light',('north',))
        part('optical readout', (10.42,7.19,2.711),(13.98,9.43,2.73),'readout','details',('north',))

    for side in ('left', 'right'):
        if kind in ('dual', side):
            half(side)
        else:
            x = 1 if side == 'left' else 14
            box(side+' temple counterweight', (x,9.4,3.2),(x+1,10.24,14.5),'frame')
            box(side+' side contact', (x,9.42,14.04),(x+1,10.25,15.3),'metal')
            a,b = (1.7,8.4) if side == 'left' else (7.6,14.3)
            box('monocular support brow', (a,9.79,3.01),(b,10.5,3.85),'frame')
    box('central nose bridge', (7.13,9.42,2.61),(8.87,10.45,3.59),'frame')
    box('bridge accent', (7.55,9.93,2.54),(8.45,10.2,2.62),'metal',visible=('north','up'))
    display = {
      'gui': {'rotation': [20,152,-5], 'translation': [0,-.8,0], 'scale':[.86]*3},
      'ground': {'translation':[0,2,0],'scale':[.52]*3},
      'fixed': {'rotation':[0,180,0], 'scale':[1.05]*3},
      'firstperson_righthand': {'rotation':[10,150,8],'translation':[0,3,0],'scale':[.84]*3},
      'firstperson_lefthand': {'rotation':[10,210,-8],'translation':[0,3,0],'scale':[.84]*3},
      'thirdperson_righthand': {'rotation':[20,0,0],'scale':[.66]*3},
      'thirdperson_lefthand': {'rotation':[20,0,0],'scale':[.66]*3}
    }
    children = {name: {'ambientocclusion': False, 'textures': textures, 'render_type':
                'arglasses:optics_light' if name in ('light','details') else ('minecraft:translucent' if name == 'glass' else 'minecraft:solid'), 'elements': elements}
                for name, elements in parts.items()}
    model = {'loader':'neoforge:composite', 'gui_light':'front', 'textures':textures,
             'display':display, 'item_render_order':['frame','light','glass','details'], 'children':children}
    # Vanilla Java Block/Item geometry import for Blockbench, with an unpacked editable model.
    editable = {'credit':'Original ARGlasses geometry', 'texture_size':[64,64], 'textures':textures,
                'display':display, 'elements':[e for group in parts.values() for e in group]}
    for path, data in [(assets/'models/item'/f'{kind}_glasses.json',model),
                       (root/'art'/f'{kind}_glasses.blockbench.json',editable)]:
        path.write_text(json.dumps(data, indent=2)+'\n')

for variant in ('dual',):
    make(variant)
