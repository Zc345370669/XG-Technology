# ARGlasses eyewear

Open a `*.blockbench.json` file with the Java Block/Item model editor and load
`src/main/resources/assets/arglasses/textures/item/optics/atlas.png` for its
`atlas` texture. The dual item uses an original 64×64 RGBA atlas. Its tiles
encode frame, silver, isolator, AR plaque, front and back optics, light bars
and optical markings. Generated cube names identify the left and right parts.

The editable Minecraft geometry is exported in the Java JSON format. The
game's composite wrapper has separate opaque structure, full-bright lighting,
translucent glass and translucent markings passes. An export from a standard
Java model editor does not preserve all NeoForge lighting metadata; keep the
composite wrapper if changing the in-game asset. To rebuild the checked-in
assets, edit `build_glasses.py` and run it with Python 3 and Pillow.

The left eye uses its own editable `../design/monocle/ARGlasses_Left.bbmodel`.
The project embeds both 64×64 textures and groups the frame, AR module and
lens separately. Run `python3 tools/generate_glasses.py` from the project root
to regenerate the two released variants. The left item's export uses NeoForge per-face
lighting, so keep those face properties when updating its in-game JSON.
