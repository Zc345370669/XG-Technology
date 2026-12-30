package dev.arglasses.ui;

import dev.arglasses.core.config.FusionConfig;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

import static dev.arglasses.core.config.FusionConfig.*;

/** 机械鸟镜头参数独立于玩家视野和悬浮窗口布局。 */
final class BirdLensScreen extends ConsoleScreen {
    private record Option(String name, ModConfigSpec.DoubleValue config, double min, double max) {}
    private static final List<Option> VIEW = List.of(
            new Option("fov", LENS_FOV, 80, 130), new Option("sensitivity", LENS_SENSITIVITY, .2, 3),
            new Option("yaw", LENS_YAW, 0, 165), new Option("pitch_limit", LENS_PITCH, 0, 85),
            new Option("smooth", LENS_SMOOTH, 3, 48));
    private static final List<Option> MOTION = List.of(
            gain("bob", LENS_BOB), gain("flap", LENS_FLAP), gain("bank", LENS_BANK),
            gain("acceleration", LENS_ACCEL), gain("pitch", LENS_TILT), gain("hover", LENS_HOVER),
            gain("airflow", LENS_AIRFLOW), gain("impact", LENS_IMPACT),
            new Option("damping", LENS_DAMPING, 4, 26), new Option("return_speed", LENS_RETURN, 4, 35),
            new Option("mount_animation", LENS_BODY_COUPLING, 0, 1),
            new Option("gimbal_response", LENS_GIMBAL_RESPONSE, 3, 24));
    private final Screen parent;
    private boolean motion;

    BirdLensScreen(Screen parent) {
        super("lens.arglasses.title");
        this.parent = parent;
    }

    private static Option gain(String name, ModConfigSpec.DoubleValue spec) { return new Option(name, spec, 0, 2.5); }
    private static Component key(String name) { return Component.translatable("lens.arglasses." + name); }

    @Override protected void init() {
        super.init();
        int column = (panelWidth - 18) / 2;
        addRenderableWidget(Button.builder(key(motion ? "view" : "motion"), b -> {
            motion = !motion;
            rebuildWidgets();
        }).bounds(left + 6, top + 23, column, 18).build());
        var mode = Button.builder(motion ? preset() : toggle("free_look", LENS_FREE_LOOK.get()), b -> {
            if (motion) {
                var modes = LensMotion.values();
                LENS_MOTION.set(modes[(LENS_MOTION.get().ordinal() + 1) % modes.length]);
                b.setMessage(preset());
            } else {
                LENS_FREE_LOOK.set(!LENS_FREE_LOOK.get());
                b.setMessage(toggle("free_look", LENS_FREE_LOOK.get()));
            }
        }).bounds(left + 12 + column, top + 23, column, 18).build();
        addRenderableWidget(mode);

        List<Option> options = motion ? MOTION : VIEW;
        for (int i = 0; i < options.size(); i++) {
            var option = options.get(i);
            int x = left + 6 + (i % 2) * (column + 6), y = top + 47 + i / 2 * 18;
            addRenderableWidget(new AbstractSliderButton(x, y, column, 17, Component.empty(),
                    (option.config.get() - option.min) / (option.max - option.min)) {
                { updateMessage(); }
                @Override protected void updateMessage() {
                    setMessage(key(option.name).copy().append(String.format(Locale.ROOT, " %.2f", option.config.get())));
                }
                @Override protected void applyValue() {
                    option.config.set(Math.clamp(Math.round((option.min + value * (option.max - option.min)) * 100) / 100d,
                            option.min, option.max));
                    if (motion && option.config != LENS_DAMPING && option.config != LENS_RETURN) {
                        LENS_MOTION.set(LensMotion.CUSTOM);
                        mode.setMessage(preset());
                    }
                }
            });
        }
        if (motion) addRenderableWidget(Button.builder(toggle("enabled", LENS_FEEDBACK.get()), b -> {
            LENS_FEEDBACK.set(!LENS_FEEDBACK.get());
            b.setMessage(toggle("enabled", LENS_FEEDBACK.get()));
        }).bounds(left + 6, top + 47 + (MOTION.size() + 1) / 2 * 18, column, 17).build());
        int y = top + panelHeight - 22;
        addRenderableWidget(Button.builder(Component.translatable("layout.arglasses.reset"), b -> {
            for (var option : VIEW) option.config.set(option.config.getDefault());
            for (var option : MOTION) option.config.set(option.config.getDefault());
            LENS_FREE_LOOK.set(LENS_FREE_LOOK.getDefault());
            LENS_FEEDBACK.set(LENS_FEEDBACK.getDefault());
            LENS_MOTION.set(LENS_MOTION.getDefault());
            rebuildWidgets();
        }).bounds(left + 6, y, column, 17).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(left + 12 + column, y, column, 17).build());
    }

    private static Component preset() { return key("preset_" + LENS_MOTION.get().name().toLowerCase(Locale.ROOT)); }
    private static Component toggle(String name, boolean value) {
        return key(name).copy().append(" ").append(Component.translatable(value ? "options.on" : "options.off"));
    }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) { console(g); }

    @Override public void onClose() {
        FusionConfig.CLIENT.save();
        minecraft.setScreen(parent);
    }
}
