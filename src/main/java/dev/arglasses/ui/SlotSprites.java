package dev.arglasses.ui;

import dev.arglasses.ARGlasses;
import net.minecraft.resources.ResourceLocation;

public enum SlotSprites {
    BACKGROUND("background"), FRAME("frame"), CORNERS("corners"), SELECTED("selected"),
    SCAN("scanline"), GLINT("glint"), PARTICLE("particle");

    final ResourceLocation texture;
    SlotSprites(String name) { texture = ARGlasses.id("textures/gui/slot/" + name + ".png"); }
}
