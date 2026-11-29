package dev.arglasses.ui;

import dev.arglasses.display.WeaponPanelOptions;
import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.projection.SpatialPlane;
import dev.arglasses.projection.HologramRenderer;
import java.util.Locale;
import java.util.function.DoubleConsumer;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/** 武器面板的附加材质与可见字段。模拟预览从不调用 TaCZ 数据写入接口。 */
final class WeaponPanelScreen extends ConsoleScreen {
    private final LayoutEditor parent;
    private final LayoutSettings.Transform style;
    private final ProjectionSettings config = ClientEvents.editProjection();
    private int scene;
    private long started = Util.getMillis();

    WeaponPanelScreen(LayoutEditor parent, LayoutSettings.Transform style) {
        super("weapon.arglasses.title");
        this.parent = parent;
        this.style = style;
    }

    static Component key(String name, Object... args) {
        return Component.translatable("weapon.arglasses." + name, args);
    }

    @Override protected void init() {
        super.init();
        int x = left + 7, y = top + 21, column = Math.min(150, panelWidth / 2 - 12);
        add(x, y, column, key("takeover", power(config.ammoNumbers)), button -> {
            config.ammoNumbers = !config.ammoNumbers;
            button.setMessage(key("takeover", power(config.ammoNumbers)));
        });
        add(x, y + 17, column, key("aim", aim()), button -> {
            var choices = WeaponPanelOptions.Aim.values();
            config.weapon.aim = choices[(config.weapon.aim.ordinal() + 1) % choices.length];
            button.setMessage(key("aim", aim()));
        });
        int row = y + 34;
        var fields = config.weapon.fields;
        int half = (column - 3) / 2;
        for (var field : WeaponPanelOptions.Field.values()) {
            var name = key("field." + field.name().toLowerCase(Locale.ROOT));
            var button = add(x + field.ordinal() % 2 * (half + 3), row + field.ordinal() / 2 * 17, half,
                    key("toggle", name, power(fields.contains(field))), b -> {
                        if (!fields.remove(field)) fields.add(field);
                        b.setMessage(key("toggle", name, power(fields.contains(field))));
                    });
            if (field == WeaponPanelOptions.Field.AMMO)
                button.setTooltip(Tooltip.create(key("numbers_fallback")));
        }
        int adjustX = left + column + 18, adjustW = Math.min(75, (panelWidth - column - 27) / 2);
        value(adjustX, top+104, adjustW, () -> config.weapon.separation,
                v -> config.weapon.separation = Math.clamp((float)v, .5f, 1.8f), .1);
        value(adjustX + adjustW + 3, top+104, adjustW, () -> config.weapon.walls,
                v -> config.weapon.walls = Math.clamp((float)v, .15f, 1), .1);
        value(adjustX, top+143, adjustW, () -> config.weapon.speed,
                v -> config.weapon.speed = Math.clamp((float)v, .35f, 2.5f), .15);
        var hex = new EditBox(font, adjustX + adjustW + 4, top + 157, adjustW - 4, 15, key("edge"));
        hex.setMaxLength(6);
        hex.setValue(String.format(Locale.ROOT, "%06X", config.weapon.edgeColor));
        hex.setFilter(t -> t.matches("[0-9A-Fa-f]{0,6}"));
        hex.setResponder(t -> { if (t.length() == 6) config.weapon.edgeColor = Integer.parseInt(t,16); });
        addRenderableWidget(hex);
        int bottom = top + panelHeight - 22;
        int extraX = x + column + 3, extraWidth = left + panelWidth - 89 - extraX;
        if (extraWidth > 50) add(extraX, bottom, extraWidth, key("expanded", power(config.weapon.expanded)), button -> {
            config.weapon.expanded = !config.weapon.expanded;
            button.setMessage(key("expanded", power(config.weapon.expanded)));
        });
        add(x, bottom, column, key("scene", scene()), button -> {
            scene = (scene + 1) % 8;
            started = Util.getMillis();
            button.setMessage(key("scene", scene()));
        });
        add(left + panelWidth - 85, bottom, 78, Component.translatable("layout.arglasses.save"),
                button -> { if (ClientEvents.saveProjection(config)) onClose(); });
    }

    private static Component power(boolean active) {
        return Component.translatable(active ? "projection.arglasses.on" : "projection.arglasses.off");
    }

    private Component aim() { return key("aim." + config.weapon.aim.name().toLowerCase(Locale.ROOT)); }
    private Component scene() { return key("scene." + scene); }

    private Button add(int x, int y, int w, Component label, Button.OnPress press) {
        return addRenderableWidget(new HologramButton(x, y, w, 15, label, press));
    }

    private void value(int x, int y, int w, java.util.function.DoubleSupplier get,
                       DoubleConsumer set, double step) {
        add(x, y + 14, 18, Component.literal("−"), b -> set.accept(get.getAsDouble() - step));
        add(x + w - 18, y + 14, 18, Component.literal("+"), b -> set.accept(get.getAsDouble() + step));
    }

    /** Minecraft 先请求背景再画控件，这里提交透明画布和预览，避免被原版模糊覆盖。 */
    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        console(g);
        int column = Math.min(150, panelWidth / 2 - 12), x = column + 18;
        int w = Math.min(75, (panelWidth - column - 27) / 2);
        readout(g, x, 104, w, "separation", config.weapon.separation);
        readout(g, x+w+3, 104, w, "walls", config.weapon.walls);
        readout(g, x, 143, w, "speed", config.weapon.speed);
        fittedText(g, key("edge"), x+w+3, 143, w, MUTED);
        int remaining = panelWidth - column - 25;
        if (remaining > 60) {
            float s = Math.min(.9f, (remaining - 12) / 180f);
            var plane = SpatialPlane.create(left + column + 13 + remaining/2f, top + 66, 0, s, 12,
                    -17, 0, 400, 170);
            HologramRenderer.projectLocal(g, plane, 1, 0,
                    () -> TaczAmmoHud.preview(g, style.move(-style.x(),-style.y()), config.weapon, scene, started));
        }
    }

    private void readout(GuiGraphics g, int x, int y, int w, String label, float value) {
        fittedText(g, key(label), x, y, w, MUTED);
        fittedText(g, Component.literal(String.format(Locale.ROOT,"%.1f",value)), x+20, y+17, w-40, TEXT);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
}
