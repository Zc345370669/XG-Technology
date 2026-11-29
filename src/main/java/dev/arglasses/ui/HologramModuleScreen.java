package dev.arglasses.ui;

import dev.arglasses.client.camera.ReconPanelProjection;
import dev.arglasses.client.camera.ReconWindow;
import dev.arglasses.core.config.FusionConfig;
import dev.arglasses.hologram.ProjectionFeedback.Pose;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.SpatialPlane;
import dev.arglasses.ui.LayoutSettings.Element;
import dev.arglasses.ui.LayoutSettings.Transform;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

/** 编辑布局的组件参数页。预览与运行使用相同几何和投影。 */
final class HologramModuleScreen extends ConsoleScreen {
    private record Slider(String key, double minimum, double maximum, DoubleSupplier read, DoubleConsumer write, Runnable reset) {}
    private record Toggle(String key, ModConfigSpec.BooleanValue value) {}
    private final Screen parent;
    private final Element element;
    private final Transform style;
    private final List<Slider> sliders;
    private final List<Toggle> toggles;

    HologramModuleScreen(Screen parent, Element element, Transform style) {
        super("layout.arglasses." + element.name().toLowerCase(Locale.ROOT));
        this.parent = parent;
        this.element = element;
        this.style = style.move(-style.x(), -style.y());
        sliders = switch (element) {
            case WEAPON_HEAT -> List.of(slider("radius", FusionConfig.HEAT_RADIUS, 26, 84),
                    slider("length", FusionConfig.HEAT_LENGTH, 2, 12), slider("width", FusionConfig.HEAT_WIDTH, .45, 2.5),
                    slider("speed", FusionConfig.HEAT_SPEED, .35, 2.5), slider("trail", FusionConfig.HEAT_TRAIL, 0, 1));
            case WEAPON_CHARGE -> List.of(slider("arrow", FusionConfig.CHARGE_SIZE, 5, 18),
                    slider("gather", FusionConfig.CHARGE_RANGE, 20, 72), slider("speed", FusionConfig.CHARGE_SPEED, .35, 2.5),
                    slider("trail", FusionConfig.CHARGE_TRAIL, 0, 1));
            case RECON_CAMERA -> List.of(slider("turn", FusionConfig.CAMERA_TURN, 0, 38),
                    slider("relative_width", FusionConfig.CAMERA_WIDTH, .12, .45),
                    slider("feed_alpha", FusionConfig.CAMERA_FEED_ALPHA, .15, 1),
                    slider("return", FusionConfig.CAMERA_RETURN, .35, 2.5),
                    slider("avoid_range", FusionConfig.CAMERA_AVOID_RANGE, .25, 2),
                    slider("combat_scale", FusionConfig.CAMERA_COMBAT_SCALE, .48, 1),
                    slider("scope_alpha", FusionConfig.CAMERA_SCOPE_ALPHA, 0, 1),
                    slider("ratio", FusionConfig.CAMERA_ASPECT, 1.25, 2.5),
                    slider("vertical_turn", FusionConfig.CAMERA_RISE, 0, 24));
            default -> throw new IllegalArgumentException(element.name());
        };
        toggles = element != Element.RECON_CAMERA ? List.of() : List.of(
                new Toggle("avoid", FusionConfig.CAMERA_AVOID),
                new Toggle("combat_avoid", FusionConfig.CAMERA_COMBAT_AVOID),
                new Toggle("combat_shrink", FusionConfig.CAMERA_COMBAT_SHRINK),
                new Toggle("camera_auto_side", FusionConfig.CAMERA_AUTO_SIDE),
                new Toggle("optic_mask", FusionConfig.HUD_OPTIC_MASK),
                new Toggle("full_focus", FusionConfig.HUD_FULL_FOCUS),
                new Toggle("observe_range", FusionConfig.HUD_OBSERVE_RANGE));
    }

    static boolean supports(Element element) {
        return element == Element.WEAPON_HEAT || element == Element.WEAPON_CHARGE || element == Element.RECON_CAMERA;
    }

    private static Slider slider(String key, ModConfigSpec.DoubleValue spec, double min, double max) {
        return new Slider(key, min, max, spec::get, spec::set, () -> spec.set(spec.getDefault()));
    }

    @Override protected void init() {
        super.init();
        int optionWidth = panelWidth / 2 - 8;
        int rowStep = Math.clamp((panelHeight - 47) / Math.max(8, sliders.size()), 12, 19);
        for (int i = 0; i < sliders.size(); i++) {
            var option = sliders.get(i);
            addRenderableWidget(new AbstractSliderButton(left + 5, top + 21 + i * rowStep, optionWidth, rowStep - 1,
                    Component.empty(), (option.read.getAsDouble() - option.minimum) / (option.maximum - option.minimum)) {
                { updateMessage(); }
                @Override protected void updateMessage() {
                    setMessage(key(option.key).append(" " + String.format(Locale.ROOT, "%.2f", option.read.getAsDouble())));
                }
                @Override protected void applyValue() {
                    double number = option.minimum + value * (option.maximum - option.minimum);
                    option.write.accept(Math.clamp(Math.round(number * 100) / 100d, option.minimum, option.maximum));
                }
            });
        }
        int x = left + panelWidth / 2 + 2;
        for (int i = 0; i < toggles.size(); i++) {
            var toggle = toggles.get(i);
            addRenderableWidget(Button.builder(toggleLabel(toggle), b -> {
                toggle.value.set(!toggle.value.get());
                b.setMessage(toggleLabel(toggle));
            }).bounds(x, top + 21 + i * rowStep, optionWidth, rowStep - 1).build());
        }
        if (element == Element.RECON_CAMERA) {
            addRenderableWidget(Button.builder(fitLabel(), b -> {
                var options = FusionConfig.CameraFit.values();
                var current = FusionConfig.CAMERA_FIT.get();
                FusionConfig.CAMERA_FIT.set(options[(current.ordinal() + 1) % options.length]);
                b.setMessage(fitLabel());
            }).bounds(x, top + 21 + toggles.size() * rowStep, optionWidth, rowStep - 1).build());
        }
        int y = top + panelHeight - 21;
        addRenderableWidget(Button.builder(Component.translatable("layout.arglasses.reset"), b -> {
            for (var option : sliders) option.reset.run();
            for (var toggle : toggles) toggle.value.set(toggle.value.getDefault());
            if (element == Element.RECON_CAMERA) FusionConfig.CAMERA_FIT.set(FusionConfig.CAMERA_FIT.getDefault());
            rebuildWidgets();
        }).bounds(left + 6, y, 80, 16).build());
        if (element == Element.RECON_CAMERA && panelWidth >= 245)
            addRenderableWidget(Button.builder(Component.translatable("lens.arglasses.title"),
                    b -> minecraft.setScreen(new BirdLensScreen(this)))
                    .bounds(left + panelWidth / 2 - 42, y, 84, 16).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(left + panelWidth - 68, y, 62, 16).build());
    }

    private static net.minecraft.network.chat.MutableComponent key(String name) { return Component.translatable("module.arglasses." + name); }

    private static Component toggleLabel(Toggle toggle) {
        return key(toggle.key).append(" ").append(Component.translatable(toggle.value.get() ? "options.on" : "options.off"));
    }

    private static Component fitLabel() {
        return key("fit_" + FusionConfig.CAMERA_FIT.get().name().toLowerCase(Locale.ROOT));
    }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        console(g);
        int lower = element == Element.RECON_CAMERA ? 27 + (toggles.size() + 1)
                * Math.clamp((panelHeight - 47) / Math.max(8, sliders.size()), 12, 19) : 20;
        float x = left + panelWidth * .75f, y = top + (lower + panelHeight - 23) * .5f;
        float scale = Math.min(.76f, Math.min(panelWidth / 320f, Math.max(16, panelHeight - lower - 23) / 108f));
        g.enableScissor(left + panelWidth / 2, top + lower,
                left + panelWidth - 3, top + panelHeight - 23);
        try {
            if (element == Element.RECON_CAMERA) {
                var plane = ReconPanelProjection.plane(style, x, y, Pose.STILL, false, scale,
                        ReconWindow.inwardTurn(), ReconWindow.canvasHeight());
                HologramRenderer.projectLocal(g, plane, 1, 0, () -> ReconWindow.preview(g, style));
            } else {
                var plane = SpatialPlane.create(x, y, style.depth(), scale, style.pitch(), style.yaw(), style.roll(), 440, 120)
                        .perspective(style.perspective());
                HologramRenderer.projectLocal(g, plane, 1, 0, () -> WeaponEffectsHud.preview(g, element, style));
            }
        } finally { g.disableScissor(); }
    }

    @Override public void onClose() {
        FusionConfig.CLIENT.save();
        minecraft.setScreen(parent);
    }
}
