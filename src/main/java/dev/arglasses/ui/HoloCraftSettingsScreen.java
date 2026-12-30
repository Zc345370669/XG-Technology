package dev.arglasses.ui;

import dev.arglasses.craft.HoloCraftConfig;
import dev.arglasses.ui.backpack.CraftBookPanel;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

final class HoloCraftSettingsScreen extends Screen {
    private final Screen parent;

    HoloCraftSettingsScreen(Screen parent) {
        super(CraftBookPanel.text("settings"));
        this.parent = parent;
    }

    @Override protected void init() {
        int x = width / 2 - 107, y = height / 2 - 47;
        toggle("animation", HoloCraftConfig.ANIMATE, x, y);
        toggle("jei", HoloCraftConfig.JEI, x, y + 24);
        toggle("emi", HoloCraftConfig.EMI, x, y + 48);
        addRenderableWidget(Button.builder(CraftBookPanel.text("reset"), button -> {
            HoloCraftConfig.ANIMATE.set(true);
            HoloCraftConfig.JEI.set(true);
            HoloCraftConfig.EMI.set(true);
            HoloCraftConfig.SPEC_CLIENT.save();
            rebuildWidgets();
        }).bounds(x, y + 81, 104, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose())
                .bounds(x + 110, y + 81, 104, 20).build());
    }

    private void toggle(String id, ModConfigSpec.BooleanValue value, int x, int y) {
        addRenderableWidget(Button.builder(state(id, value), button -> {
            value.set(!value.get());
            HoloCraftConfig.SPEC_CLIENT.save();
            button.setMessage(state(id, value));
        }).bounds(x, y, 214, 20).build());
    }

    private Component state(String id, ModConfigSpec.BooleanValue value) {
        return CraftBookPanel.text(id).copy().append(" · ").append(Component.translatable(value.get() ? "options.on" : "options.off"));
    }

    @Override public void render(GuiGraphics graphics, int x, int y, float partial) {
        super.render(graphics, x, y, partial);
        graphics.drawCenteredString(font, title, width / 2, height / 2 - 68, 0xffa9f6ff);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
}
