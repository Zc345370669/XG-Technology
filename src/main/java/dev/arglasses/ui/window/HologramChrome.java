package dev.arglasses.ui.window;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** 各窗口共用半开区间命中和全息标题按钮，投影窗口在自己的局部坐标调用。 */
public final class HologramChrome {
    private HologramChrome() {}

    public record Area(int x, int y, int width, int height) {
        public boolean contains(double mx, double my) {
            return mx >= x && my >= y && mx < x + width && my < y + height;
        }
    }

    public static void button(GuiGraphics g, Font font, Area area, String icon, boolean hovered, int color) {
        if (hovered) g.fill(area.x(), area.y(), area.x() + area.width(), area.y() + area.height(), 0x66329eb0);
        g.drawCenteredString(font, icon, area.x() + area.width() / 2,
                area.y() + (area.height() - font.lineHeight) / 2, color);
    }

    /** 只夹紧本帧的窗口位置，避免自适应结果覆盖玩家保存的偏移。 */
    public static float fitCenter(float center, float radius, int viewport, int margin) {
        float min = radius + margin;
        return min * 2 > viewport ? viewport * .5f : Math.clamp(center, min, viewport - min);
    }

    public static final class Feedback {
        private Component message = Component.empty();
        private long until;

        public void show(Component next, long now) {
            if (until > now && next.equals(message)) return;
            message = next;
            until = now + 2600;
        }

        public void clear() { message=Component.empty();until=0; }
        public Component message() { return message; }
        public int opacity(long now) { return (int)(255 * Math.clamp((until - now) / 420f, 0, 1)); }
    }
}
