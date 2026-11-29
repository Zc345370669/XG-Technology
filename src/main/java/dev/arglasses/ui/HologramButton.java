package dev.arglasses.ui;

import dev.arglasses.hologram.HologramInteraction;
import dev.arglasses.projection.HologramPalette;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.SpatialPlane;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import org.joml.Vector2f;

/** 保留原生按钮的键盘、焦点和操作回调，每次点击命中上一帧实际绘制的按钮面。 */
final class HologramButton extends Button {
    private SpatialPlane lastPlane;
    private final Vector2f local = new Vector2f();
    private final HologramInteraction feedback = new HologramInteraction();

    HologramButton(int x, int y, int width, int height, Component text, OnPress action) {
        super(x, y, width, height, text, action, DEFAULT_NARRATION);
    }

    private boolean surfaceHit(double x, double y) {
        if (lastPlane == null) return anchorHit(x, y);
        var point = lastPlane.intersect(x, y, local);
        return point.x >= -getWidth()*.5f && point.x < getWidth()*.5f
                && point.y >= -getHeight()*.5f && point.y < getHeight()*.5f;
    }

    private boolean anchorHit(double x, double y) {
        return x >= getX() && x < getX() + getWidth() && y >= getY() && y < getY() + getHeight();
    }

    @Override protected boolean clicked(double x, double y) { return active && visible && surfaceHit(x, y); }
    @Override public boolean isMouseOver(double x, double y) { return clicked(x, y); }

    @Override public void onClick(double x, double y) {
        feedback.press(0, Util.getMillis());
        super.onClick(x, y);
    }

    @Override protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
        var opts = ClientEvents.projection();
        long now = Util.getMillis();
        feedback.update(active && (surfaceHit(mouseX, mouseY) || feedback.hovered() == 0 && anchorHit(mouseX, mouseY)) ? 0 : -1, now, opts.hoverSpeed, opts.hoverFeedback);
        float reduced = opts.reduceHover ? .35f : 1;
        float depth = feedback.depth(0, opts.hoverDistance * reduced, opts.hoverCompression * reduced);
        if (!opts.hoverFeedback || depth == 0 && feedback.hover(0) == 0) {
            lastPlane = null;
            super.renderWidget(g, mouseX, mouseY, partial);
            return;
        }
        float cx = getX()+getWidth()*.5f, cy = getY()+getHeight()*.5f;
        // 主要位移在光轴上，限制最大横向偏移，避免相邻控件抢占事件。
        float focal = Math.max(330, getWidth() * 7);
        lastPlane = SpatialPlane.create(cx, cy, depth, 1, 0, 0, 0, focal, getWidth());
        isHovered = surfaceHit(mouseX, mouseY) && active;
        HologramRenderer.project(g, lastPlane, cx, cy, 1, () -> {
            super.renderWidget(g, mouseX, mouseY, partial);
            float glow = feedback.hover(0) * opts.hoverGlow * HologramRenderer.adaptiveGlow();
            float pulse = opts.hoverRipples && !opts.reduceHover ? feedback.pulse(0, now) : 0;
            HologramRenderer.spatialStroke(g, getX()+2, getY()+getHeight()-2, getX()+getWidth()-2,
                    getY()+getHeight()-2, .6f, HologramPalette.color(HologramPalette.CYAN,.45f*glow+.3f*pulse), glow*.5f);
        });
    }
}
