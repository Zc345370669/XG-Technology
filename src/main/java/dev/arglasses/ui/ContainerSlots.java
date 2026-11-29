package dev.arglasses.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.arglasses.ARGlasses;
import dev.arglasses.projection.ProjectionSettings.Effect;
import java.util.Set;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.BlastFurnaceScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.FurnaceScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen;
import net.minecraft.client.gui.screens.inventory.SmokerScreen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import org.joml.Matrix4f;

public final class ContainerSlots {
    private static final Set<Class<?>> SUPPORTED = Set.of(InventoryScreen.class, CraftingScreen.class, FurnaceScreen.class,
            BlastFurnaceScreen.class, SmokerScreen.class, ContainerScreen.class, ShulkerBoxScreen.class);

    private static final net.minecraft.resources.ResourceLocation BACKGROUND = ARGlasses.id("slot/background");
    private static final net.minecraft.resources.ResourceLocation FRAME = ARGlasses.id("slot/frame");
    private static final net.minecraft.resources.ResourceLocation CORNERS = ARGlasses.id("slot/corners");

    private ContainerSlots() {}

    public static void render(ContainerScreenEvent.Render.Background event) {
        var screen = event.getContainerScreen();
        if (!ClientEvents.visible() || !SUPPORTED.contains(screen.getClass())) return;
        draw(event.getGuiGraphics(), screen.getMenu().slots, screen.getGuiLeft() - 1, screen.getGuiTop() - 1);
    }

    static void draw(GuiGraphics g, java.util.List<net.minecraft.world.inventory.Slot> slots,
                     int originX, int originY) {
        draw(g, slots, originX, originY, ClientEvents.slotStyle(), true);
    }

    public static void draw(GuiGraphics g, java.util.List<net.minecraft.world.inventory.Slot> slots, int originX,
                            int originY, LayoutSettings.Transform style, boolean decorative) {
        if (!style.visible()) return;
        var settings = ClientEvents.projection();
        var sprites = Minecraft.getInstance().getGuiSprites();
        TextureAtlasSprite background = sprites.getSprite(BACKGROUND);
        TextureAtlasSprite frame = sprites.getSprite(FRAME);
        TextureAtlasSprite corners = sprites.getSprite(CORNERS);
        int glass = style.argb(settings.effect(Effect.GLASS) ? style.background() : .98f, 0xffffff);
        int border = style.argb(style.border(), 0xffffff);
        int glow = style.argb(style.glow() * Math.min(1, settings.intensity), 0xffffff);
        int shadow = style.argb(.36f * Math.min(1, settings.intensity), 0x70e6ff);
        boolean depth = decorative && settings.effect(Effect.DEPTH);
        boolean highlight = decorative && settings.effect(Effect.GLOW);
        g.flush();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, background.atlasLocation());
            Matrix4f matrix = g.pose().last().pose();
            BufferBuilder batch = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            for (var slot : slots) {
                if (!slot.isActive()) continue;
                int x = originX + slot.x;
                int y = originY + slot.y;
                if (x < -18 || x > g.guiWidth() || y < -18 || y > g.guiHeight()) continue;
                if (depth) quad(batch, matrix, frame, x + 2, y + 2, shadow);
                quad(batch, matrix, background, x, y, glass);
                quad(batch, matrix, frame, x, y, border);
                if (highlight) quad(batch, matrix, corners, x, y, glow);
            }
            var mesh = batch.build();
            if (mesh != null) BufferUploader.drawWithShader(mesh);
        } finally {
            RenderSystem.disableBlend();
        }
    }

    static void foreground(ContainerScreenEvent.Render.Foreground event) {
        var screen = event.getContainerScreen();
        if (!ClientEvents.visible() || !SUPPORTED.contains(screen.getClass())) return;
        var style = ClientEvents.slotStyle();
        if (!style.visible()) return;
        var projection = ClientEvents.projection();
        int budget = projection.slotBudget();
        var graphics = event.getGuiGraphics();
        long time = Util.getMillis();
        int phase = Math.floorMod(time / 220, 8);
        int spent = 0;
        for (var slot : screen.getMenu().slots) {
            if (!slot.isActive()) continue;
            int x = slot.x - 1, y = slot.y - 1;
            boolean hover = ConsoleScreen.hit(event.getMouseX() - screen.getGuiLeft(), event.getMouseY() - screen.getGuiTop(),
                    x, y, 18, 18);
            if (hover) HologramSlot.hover(graphics, x, y);
            if (spent < budget && (hover || (slot.index & 7) == phase)) {
                HologramSlot.effects(graphics, x, y, time, slot.index, style);
                spent++;
            }
        }
        graphics.flush();
    }

    private static void quad(BufferBuilder buffer, Matrix4f matrix, TextureAtlasSprite sprite, int x, int y, int tint) {
        buffer.addVertex(matrix, x, y, 0).setUv(sprite.getU0(), sprite.getV0()).setColor(tint);
        buffer.addVertex(matrix, x, y + 18, 0).setUv(sprite.getU0(), sprite.getV1()).setColor(tint);
        buffer.addVertex(matrix, x + 18, y + 18, 0).setUv(sprite.getU1(), sprite.getV1()).setColor(tint);
        buffer.addVertex(matrix, x + 18, y, 0).setUv(sprite.getU1(), sprite.getV0()).setColor(tint);
    }
}
