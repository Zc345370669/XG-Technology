package dev.arglasses.ui;

import dev.arglasses.display.AmmoMotion;
import dev.arglasses.display.AmmoOptions.Parameter;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.projection.SpatialPlane;
import java.util.Locale;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** 原布局编辑器的弹药设置页。预览与游戏共用数字和动画绘制方法。 */
final class AmmoSettingsScreen extends ConsoleScreen {
    private final LayoutEditor parent;
    private final LayoutSettings.Transform style;
    private final ProjectionSettings settings = ClientEvents.editProjection();
    private final AmmoMotion motion = new AmmoMotion();
    private final Button[] numbers = new Button[Parameter.values().length];
    private long phaseAt;
    private int previewMode, current;

    AmmoSettingsScreen(LayoutEditor parent, LayoutSettings.Transform style) {
        super("ammo.arglasses.title");
        this.parent = parent;
        this.style = style.move(-style.x(), -style.y());
    }

    @Override protected void init() {
        super.init();
        var entries = Parameter.values();
        for (int i = 0; i < entries.length; i++) {
            var option = entries[i];
            int col = panelWidth / 2, x = i < 7 ? 4 : col + 3, y = 22 + i % 7 * 18;
            int valueX = x + col - 71;
            button(valueX - 16, y, 15, Component.literal("−"), () -> adjust(option, -option.step));
            numbers[i] = button(valueX, y, 40, value(option), () -> {
                settings.ammo.set(option, option.initial);
                numbers[option.ordinal()].setMessage(value(option));
            });
            button(valueX + 41, y, 15, Component.literal("+"), () -> adjust(option, option.step));
        }
        button(5, panelHeight - 20, 72, key("reset"), () -> {
            settings.ammo.reset();
            for (var option : entries) numbers[option.ordinal()].setMessage(value(option));
        });
        button(79, panelHeight - 20, 96, key("preview." + previewMode), () -> {
            previewMode = (previewMode + 1) % 3;
            phaseAt = 0;
            rebuildWidgets();
        });
        button(panelWidth - 58, panelHeight - 20, 54, Component.translatable("layout.arglasses.save"), () -> {
            if (ClientEvents.saveProjection(settings)) onClose();
        });
    }

    private Button button(int x, int y, int width, Component title, Runnable action) {
        return addRenderableWidget(Button.builder(title, pressed -> action.run()).bounds(left + x, top + y, width, 16).build());
    }

    private void adjust(Parameter option, float amount) {
        settings.ammo.set(option, settings.ammo.get(option) + amount);
        numbers[option.ordinal()].setMessage(value(option));
    }

    private Component value(Parameter option) {
        return Component.literal(option == Parameter.DURATION ? Math.round(settings.ammo.get(option)) + "ms"
                : String.format(Locale.ROOT, "%.2f", settings.ammo.get(option)));
    }

    private static Component key(String suffix) { return Component.translatable("ammo.arglasses." + suffix); }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        console(g);
        var entries = Parameter.values();
        for (int i = 0; i < entries.length; i++) {
            int col = i < 7 ? 4 : panelWidth / 2 + 3;
            fittedText(g, Component.translatable(entries[i].key()), col, 26 + i % 7 * 18, panelWidth / 2 - 90, TEXT);
        }
        long now = Util.getMillis();
        if (phaseAt == 0 || now - phaseAt > 1450) {
            motion.reset();
            phaseAt = now;
            current = switch (previewMode) { case 1 -> 12; case 2 -> 20; default -> 11; };
        }
        if (now - phaseAt >= 370 && previewMode != 0) current = previewMode == 1 ? 11 : 19;
        motion.observe(current, 30, false, previewMode != 0, now);
        var plane = SpatialPlane.create(left + panelWidth * .64f, top + panelHeight - 52, style.depth(),
                Math.min(1.2f, style.scale()), style.pitch(), style.yaw(), style.roll(), 420, 72).perspective(style.perspective());
        HologramRenderer.projectLocal(g, plane, 1, 0,
                () -> StackedAmmoHud.preview(g, style, settings.ammo, motion, now, current, 30, 1, 1, true));
        super.render(g, mouseX, mouseY, partial);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
}
