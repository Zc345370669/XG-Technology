"""Generate AR Glasses' original 18×18 transparent pixel-art sprites."""
from pathlib import Path
from PIL import Image, ImageDraw

OUTPUT = Path(__file__).resolve().parents[1] / "src/main/resources/assets/arglasses/textures/gui/slot"
OUTPUT.mkdir(parents=True, exist_ok=True)

OCTAGON = [(3, 0), (14, 0), (17, 3), (17, 14), (14, 17), (3, 17), (0, 14), (0, 3)]
CORNERS = [
    [(6, 0), (3, 0), (0, 3), (0, 6)],
    [(11, 0), (14, 0), (17, 3), (17, 6)],
    [(0, 11), (0, 14), (3, 17), (6, 17)],
    [(11, 17), (14, 17), (17, 14), (17, 11)],
]

def sprite(name, paint):
    image = Image.new("RGBA", (18, 18))
    paint(ImageDraw.Draw(image))
    image.save(OUTPUT / f"{name}.png", optimize=True)

def background(draw):
    draw.polygon(OCTAGON, fill=(3, 17, 28, 219))
    for point in (6, 12):
        draw.line([(2, point), (15, point)], fill=(11, 42, 57, 215))
        draw.line([(point, 2), (point, 15)], fill=(11, 42, 57, 215))
    draw.line([(4, 15), (13, 15)], fill=(16, 69, 86, 220))

def corners(draw):
    for corner in CORNERS:
        draw.line(corner, fill=(95, 232, 255, 255))
    for x, y in ((2, 4), (15, 4), (2, 13), (15, 13)):
        draw.point((x, y), fill=(110, 235, 255, 190))

def selected(draw):
    draw.line(OCTAGON + OCTAGON[:1], fill=(206, 144, 44, 255))
    for corner in CORNERS:
        draw.line(corner, fill=(255, 229, 134, 255))

sprite("background", background)
sprite("frame", lambda draw: draw.line(OCTAGON + OCTAGON[:1], fill=(32, 147, 202, 255)))
sprite("corners", corners)
sprite("selected", selected)
sprite("scanline", lambda draw: draw.line([(2, 8), (15, 8)], fill=(74, 222, 255, 108)))
sprite("glint", lambda draw: draw.line([(8, 0), (10, 0)], fill=(193, 255, 255, 255)))
sprite("particle", lambda draw: draw.point((9, 9), fill=(147, 244, 255, 204)))
