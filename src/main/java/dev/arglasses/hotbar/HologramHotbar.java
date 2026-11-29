package dev.arglasses.hotbar;

import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.HologramRenderer.Panel;
import dev.arglasses.ui.LayoutSettings.Transform;
import dev.arglasses.ui.ClientEvents;
import dev.arglasses.projection.ProjectionSettings.Effect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

public final class HologramHotbar {
    private final Carousel motion = new Carousel();
    public void reset() { motion.reset(); }

    public void draw(GuiGraphics g, Inventory inventory, long time, Transform transform) {
        if (!transform.visible()) return;
        double offset = motion.update(inventory.selected, time, transform.animated() ? ClientEvents.projection().hotbarSpeed : 0);
        draw(g, inventory, inventory.selected, offset, time, transform);
    }

    public static void draw(GuiGraphics g, Inventory inventory, int selected, double offset, long time, Transform transform) {
        HologramRenderer.screen(g, transform.panel(), () -> {
            paintPass(g,inventory,selected,offset,transform,false);
            g.flush();
            paintPass(g,inventory,selected,offset,transform,true);
        });
    }

    /** 先整批提交格框，后提交物品与附魔/耐久/数量。两批使用同一个轮播时刻。 */
    private static void paintPass(GuiGraphics g,Inventory inventory,int selected,double offset,Transform transform,boolean content) {
        for(int distance=4;distance>0;distance--) {
            drawCell(g,inventory,Carousel.index(selected,-distance),Carousel.wrap(-distance+offset),transform,false,content);
            drawCell(g,inventory,Carousel.index(selected,distance),Carousel.wrap(distance+offset),transform,false,content);
        }
        drawCell(g,inventory,selected,0,transform,true,content);
    }

    private static void drawCell(GuiGraphics g, Inventory inventory, int index, double position,
                                 Transform style, boolean selected, boolean content) {
        var settings = ClientEvents.projection();
        float center = Math.max(0, 1 - (float) Math.abs(position));
        float x = (float) position * settings.hotbarSpacing;
        float y = (float) (Math.abs(position) * style.arc()) - center * 2;
        float scale = 1 + (settings.hotbarCenterScale - 1) * (selected ? 1 : center * .2f);
        float distance = (float) Math.abs(position);
        float edge = selected ? 1 : Math.clamp((4.5f - distance) * 2, 0, 1)
                * Math.clamp((distance - .7f) / .25f, 0, 1);
        if (edge < .08f) return;
        float depth = settings.effect(Effect.DEPTH) ? distance * settings.hotbarDepth : 0;
        // 只改变格子材质的法向层级，连续移动和原版选中索引仍由 Carousel 持有。
        float recess = selected ? -.9f : Math.min(3,depth*.1f);
        HologramRenderer.screen(g, new Panel(x, y, depth, 0, 0, 0, scale), () -> {
            int tint = style.tinted(selected ? 0xabf7ff : 0x58adcf);
            if(!content) {
                float width=settings.hotbarSpacing/scale+.35f;
                HologramRenderer.cavity(g,-width*.5f,-21,width,19,recess,selected ? 7.7f : 4.4f,1.8f,
                        style.argb(.49f*edge*style.background(),0x173948),
                        style.argb((selected?.54f:.32f)*edge,0x296b85),
                        style.argb((selected?.91f:.49f)*edge*style.border(),tint),style.glow()*(selected?1:.28f),0);
                return;
            }
            ItemStack stack = inventory.getItem(index);
            if (stack.isEmpty()) return;
            g.setColor(1, 1, 1, style.opacity() * edge * dev.arglasses.projection.HologramPalette.opacity() * dev.arglasses.projection.HologramPalette.info());
            try {
                g.renderItem(stack, -8, -20, index);
                g.renderItemDecorations(Minecraft.getInstance().font, stack, -8, -20);
            } finally {
                g.setColor(1, 1, 1, 1);
            }
        });
    }
}
