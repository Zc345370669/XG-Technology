package dev.arglasses.reconbird.client;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.navigation.AutonomyModule;
import dev.arglasses.reconbird.network.AutonomySettingsPayload;
import dev.arglasses.ui.ConsoleScreen;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** 单个设备的自主行为。编辑完成后一次性提交全部参数。 */
final class AutonomyScreen extends ConsoleScreen {
    private final Screen parent;
    private final ReconBirdEntity bird;
    private AutonomyModule.Behavior idle, completed;
    private boolean returnOnLoss, identify;
    private int distance, radius, heightOffset;

    AutonomyScreen(Screen parent, ReconBirdEntity bird) {
        super("camera.arglasses.autonomy");
        this.parent = parent;
        this.bird = bird;
        var settings = bird.autonomySettings();
        idle = settings.idle();
        completed = settings.completed();
        returnOnLoss = settings.returnOnLoss();
        identify = settings.identify();
        distance = settings.distance();
        radius = settings.radius();
        heightOffset = settings.height();
    }

    @Override protected void init() {
        super.init();
        int x = left + 8, w = panelWidth - 16;
        int step = Math.min(22, Math.max(14, (panelHeight - 28) / 8));
        int h = step - 2, y = top + 21;
        addRenderableWidget(behavior("default", idle, x, y, w, h, value -> idle = value));
        addRenderableWidget(behavior("completed", completed, x, y += step, w, h, value -> completed = value));
        addRenderableWidget(CycleButton.onOffBuilder(returnOnLoss).create(x, y += step, w, h, label("loss"),
                (button, value) -> returnOnLoss = value));
        addRenderableWidget(slider("distance", distance, 5, 24, x, y += step, w, h, value -> distance = value));
        addRenderableWidget(slider("radius", radius, 8, 32, x, y += step, w, h, value -> radius = value));
        addRenderableWidget(slider("height", heightOffset, 4, 24, x, y += step, w, h, value -> heightOffset = value));
        addRenderableWidget(CycleButton.onOffBuilder(identify).create(x, y += step, w, h, label("identify"),
                (button, value) -> identify = value));
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> save())
                .bounds(x, y + step, w, h).build());
    }

    private static Component label(String key) { return Component.translatable("camera.arglasses.autonomy." + key); }

    private static CycleButton<AutonomyModule.Behavior> behavior(String label, AutonomyModule.Behavior initial,
            int x, int y, int w, int h, java.util.function.Consumer<AutonomyModule.Behavior> setter) {
        return CycleButton.<AutonomyModule.Behavior>builder(value -> label(value.name().toLowerCase(java.util.Locale.ROOT)))
                .withValues(AutonomyModule.Behavior.values()).withInitialValue(initial)
                .create(x, y, w, h, label(label), (button, value) -> setter.accept(value));
    }

    private static AbstractSliderButton slider(String label, int initial, int min, int max,
            int x, int y, int w, int h, java.util.function.IntConsumer setter) {
        return new AbstractSliderButton(x, y, w, h, display(label, initial), (initial - min) / (double)(max - min)) {
            private int amount() { return min + (int)Math.round(value * (max - min)); }
            @Override protected void updateMessage() { setMessage(display(label, amount())); }
            @Override protected void applyValue() { setter.accept(amount()); }
        };
    }

    private static Component display(String name, int amount) { return label(name).copy().append("  " + amount); }

    private void save() {
        if (minecraft.getConnection() != null && !bird.isRemoved()
                && NetworkRegistry.hasChannel(minecraft.getConnection(), AutonomySettingsPayload.TYPE.id())) {
            PacketDistributor.sendToServer(new AutonomySettingsPayload(ClientBirdRequests.next(bird),
                    new AutonomyModule.Settings(idle, completed, returnOnLoss, distance, radius, heightOffset, identify)));
        }
        onClose();
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        console(g);
        super.render(g, mx, my, delta);
    }
}
