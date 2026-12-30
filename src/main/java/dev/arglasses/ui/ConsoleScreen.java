package dev.arglasses.ui;

import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.HologramPalette;
import dev.arglasses.projection.HologramRenderer.Panel;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public abstract class ConsoleScreen extends Screen {
    protected static final int TEXT = 0xffe0f7ff;
    protected static final int MUTED = 0xff6098ac;
    protected int left;
    protected int top;
    protected int panelWidth;
    protected int panelHeight;

    protected ConsoleScreen(String key) { super(key.equals("smart.arglasses.terminal")?OpticText.label(key):Component.translatable(key)); }

    @Override
    protected void init() {
        panelWidth = Math.min(width - 8, 396);
        panelHeight = Math.min(height - 8, 208);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
    }

    protected void console(GuiGraphics g) {
        g.fill(0, 0, width, height, -64, 0x7202070d);
        HologramRenderer.screen(g, new Panel(left, top, 0, 0, 0, 0, 1), () -> {
            HologramRenderer.surface(g, 0, 0, panelWidth, panelHeight, HologramPalette.tint(0x499cc7), 1, .65f, 1, .65f, 5);
            g.fill(1, 16, panelWidth - 1, 17, 0xff1e6682);
            g.drawString(font, title, 7, 5, TEXT, false);
        });
    }

    protected void text(GuiGraphics g, Component label, int x, int y, int color) {
        g.drawString(font, label, left + x, top + y, color, false);
    }

    /** 根据实际字体宽度限制标签，文字随当前游戏语言即时解析。 */
    protected void fittedText(GuiGraphics g, Component label, int x, int y, int available, int color) {
        float scale = Math.min(1, Math.max(1,available)/(float)Math.max(1,font.width(label)));
        g.pose().pushPose();
        g.pose().translate(left+x, top+y+(1-scale)*font.lineHeight*.5f, 0);
        g.pose().scale(scale,scale,1);
        g.drawString(font,label,0,0,color,false);
        g.pose().popPose();
    }

    protected static boolean hit(double x, double y, int rx, int ry, int w, int h) {
        return x >= rx && x < rx + w && y >= ry && y < ry + h;
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
