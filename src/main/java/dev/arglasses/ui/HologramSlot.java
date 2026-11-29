package dev.arglasses.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.HologramPalette;
import dev.arglasses.projection.ProjectionSettings.Effect;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;

public final class HologramSlot {
    public static final int SIZE = 18;
    private static final int HOVER = 0x906cf6ff;

    public record State(boolean hover, boolean selected, boolean disabled, boolean locked, long unlockedAt) {}
    public static final State NORMAL = new State(false, false, false, false, -1);

    private HologramSlot() {}

    /** x and y name the outer 18×18 cell. The 16×16 vanilla item begins at x+1, y+1. */
    public static void skin(GuiGraphics g, int x, int y, State state, long time, int seed, boolean animate) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            HologramRenderer.solid(g,x,y,SIZE,SIZE,0,3.8f,0x5610283e,0x7956cfea);
            sprite(g, SlotSprites.BACKGROUND, x, y);
            sprite(g, SlotSprites.FRAME, x, y);
            if (HologramRenderer.configured(Effect.GLOW)) sprite(g, SlotSprites.CORNERS, x, y);
            if (state.selected()) sprite(g, SlotSprites.SELECTED, x, y);
            if (state.disabled() || state.locked()) g.fill(x + 1, y + 1, x + 17, y + 17, 0xac02111c);
            if (state.locked()) lock(g, x, y);
            if (state.hover()) hover(g, x, y);
            if (animate && !state.disabled() && !state.locked()) effects(g, x, y, time, seed);
            long age = time - state.unlockedAt();
            if (state.unlockedAt() >= 0 && age >= 0 && age < 420 && HologramRenderer.configured(Effect.TRANSITION)) {
                int alpha = (int) (145 * (420 - age) / 420);
                g.fill(x + 1, y + 1, x + 17, y + 17, alpha << 24 | 0x8afcff);
            }
        } finally {
            RenderSystem.disableBlend();
        }
    }

    static void styled(GuiGraphics g, int x, int y, State state, long now, LayoutSettings.Transform style) {
        int rgb = style.color();
        float red = (rgb >> 16 & 255) / 255f, green = (rgb >> 8 & 255) / 255f, blue = (rgb & 255) / 255f;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            HologramRenderer.solid(g,x,y,SIZE,SIZE,0,4,style.argb(.35f,HologramPalette.GLASS),
                    style.argb(.62f,HologramPalette.CYAN));
            g.setColor(red, green, blue, style.opacity() * style.background());
            sprite(g, SlotSprites.BACKGROUND, x, y);
            g.setColor(red, green, blue, style.opacity() * style.border());
            sprite(g, SlotSprites.FRAME, x, y);
            if (state.selected()) sprite(g, SlotSprites.SELECTED, x, y);
            g.setColor(red, green, blue, style.opacity() * style.glow());
            if (HologramRenderer.configured(Effect.GLOW)) sprite(g, SlotSprites.CORNERS, x, y);
            g.setColor(1, 1, 1, 1);
            if (!state.disabled() && !state.locked()) effects(g, x, y, now, 0, style);
        } finally {
            g.setColor(1, 1, 1, 1);
            RenderSystem.disableBlend();
        }
        if (state.hover()) hover(g, x, y);
        if (state.disabled() || state.locked()) g.fill(x + 1, y + 1, x + 17, y + 17, 0xac02111c);
        if (state.locked()) lock(g, x, y);
        long age = now - state.unlockedAt();
        if (state.unlockedAt() >= 0 && age >= 0 && age < 420 && HologramRenderer.configured(Effect.TRANSITION)) {
            g.fill(x + 1, y + 1, x + 17, y + 17, style.argb((420 - age) / 760f, 0x8afcff));
        }
    }

    static void hover(GuiGraphics g, int x, int y) {
        g.fill(x + 3, y, x + 15, y + 1, HOVER);
        g.fill(x + 3, y + 17, x + 15, y + 18, HOVER);
    }

    static void effects(GuiGraphics g, int x, int y, long time, int seed) {
        effects(g, x, y, time, seed, ClientEvents.slotStyle());
    }

    static void effects(GuiGraphics g, int x, int y, long time, int seed, LayoutSettings.Transform style) {
        var projection = ClientEvents.projection();
        if (projection.effect(Effect.SCAN) && style.scan() > 0) {
            int row = Math.floorMod(time / 78 + seed * 3L, 14);
            g.fill(x + 2, y + 2 + row, x + 16, y + 3 + row, style.argb(.24f * style.scan(), 0x91f8ff));
        }
        if (projection.effect(Effect.SWEEP) && style.glow() > 0) {
            int sweep = 3 + Math.floorMod(time / 88 + seed, 10);
            g.fill(x + sweep, y, x + sweep + 3, y + 1, style.argb(.7f * style.glow(), 0xc9faff));
        }
        if (projection.effect(Effect.NOISE)) {
            int px = 2 + Math.floorMod(time / 167 + 11L * seed, 14);
            int py = 2 + Math.floorMod(time / 293 + 7L * seed, 14);
            g.fill(x + px, y + py, x + px + 1, y + py + 1, style.argb(.4f, 0x7ee5ff));
        }
    }

    private static void lock(GuiGraphics g, int x, int y) {
        g.fill(x + 6, y + 8, x + 12, y + 13, 0xff70bdd7);
        g.fill(x + 7, y + 5, x + 11, y + 6, 0xff70bdd7);
        g.fill(x + 6, y + 6, x + 7, y + 8, 0xff70bdd7);
        g.fill(x + 11, y + 6, x + 12, y + 8, 0xff70bdd7);
        g.fill(x + 8, y + 9, x + 10, y + 11, 0xff102e48);
    }

    private static void sprite(GuiGraphics g, SlotSprites sprite, int x, int y) {
        g.blit(sprite.texture, x, y, 0, 0, SIZE, SIZE, SIZE, SIZE);
    }

    public static void item(GuiGraphics g, ItemStack stack, int x, int y, int seed) {
        if (stack.isEmpty()) return;
        g.renderItem(stack, x + 1, y + 1, seed);
        g.renderItemDecorations(Minecraft.getInstance().font, stack, x + 1, y + 1);
    }
}
