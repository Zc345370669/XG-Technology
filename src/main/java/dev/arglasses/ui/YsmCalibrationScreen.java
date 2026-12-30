package dev.arglasses.ui;

import dev.arglasses.compat.YsmBridge;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.equipment.GlassesKind;
import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.projection.YsmFit;
import dev.arglasses.projection.YsmProfiles;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** 布局编辑器 -> 本地草稿 + 实时预览 -> 原子保存；不会修改真实装备。 */
final class YsmCalibrationScreen extends ConsoleScreen {
    private static final String[] PARAMETERS = {"x", "y", "z", "lens", "pitch", "yaw", "roll", "scale"};
    private static final int[] PARAMETER_INDEX = {0,1,2,7,3,4,5,6};
    private final Screen parent;
    private final ProjectionSettings draft;
    private GlassesKind kind = GlassesKind.LEFT;
    private ItemStack optic = ItemStack.EMPTY;
    private String model = YsmProfiles.DEFAULT, detected;
    private YsmFit displayedFit, observedFit;
    private GlassesKind observedKind;
    private boolean rotationPage, dragging;
    private float yaw, pitch;
    private int split;

    YsmCalibrationScreen(Screen parent) { this(parent, ClientEvents.editProjection()); }

    YsmCalibrationScreen(Screen parent, ProjectionSettings draft) {
        super("ysm.arglasses.title");
        this.parent = parent;
        this.draft = draft;
    }

    @Override protected void init() {
        super.init();
        optic = Equipment.stack(kind);
        split = left + panelWidth * 44 / 100;
        controls();
    }

    private static Component label(String key, Object... args) {
        return Component.translatable("ysm.arglasses." + key, args);
    }

    private void controls() {
        clearWidgets();
        int x = split + 4, w = left + panelWidth - 6 - x;
        int stride = Math.clamp((panelHeight - 55) / 7, 12, 20);
        int height = stride - 1;
        int row = top + 20;
        button(x, row, w / 2 - 2, height, Component.translatable("item.arglasses." + kind.itemId()), () -> {
            kind = kind == GlassesKind.LEFT ? GlassesKind.DUAL : GlassesKind.LEFT;
            optic = Equipment.stack(kind);
            controls();
        });
        button(x + w / 2, row, w - w / 2, height, label(rotationPage ? "rotation" : "position"), () -> {
            rotationPage = !rotationPage;
            controls();
        });
        var fit = model.equals(detected) && observedFit != null && observedKind == kind
                ? observedFit : draft.ysmFit(model, kind);
        displayedFit = fit;
        for (int i = 0; i < 4; i++) {
            int option = i + (rotationPage ? 4 : 0);
            int parameter = PARAMETER_INDEX[option];
            int y = row + (i + 1) * stride;
            float delta = parameter >= 3 && parameter <= 5 ? 5 : .025f;
            var text = label(PARAMETERS[option], String.format(Locale.ROOT, "%.2f", fit.value(parameter)));
            var readout = Button.builder(text, ignored -> {}).bounds(x, y, w - 38, height).build();
            readout.active = false;
            addRenderableWidget(readout);
            button(x + w - 36, y, 17, height, Component.literal("−"), () -> update(fit.offset(parameter, -delta)));
            button(x + w - 17, y, 17, height, Component.literal("+"), () -> update(fit.offset(parameter, delta)));
        }
        button(x, row + stride * 5, w, height, label(fit.bodyFallback() ? "estimated" : "attach"), () -> update(fit.toggleAnchor()));
        button(x, row + stride * 6, w, height, label("reset"), () -> update(null));
        button(x, top + panelHeight - 20, w, 16, Component.translatable("layout.arglasses.save"), () -> {
            if (ClientEvents.saveProjection(draft)) onClose();
        });
    }

    private void button(int x, int y, int w, int h, Component title, Runnable press) {
        addRenderableWidget(new HologramButton(x, y, w, h, title, ignored -> press.run()));
    }

    private void update(YsmFit fit) {
        draft.ysmProfiles.set(model, kind, fit);
        observedFit = fit;
        controls();
    }

    private void foundModel(String id, YsmFit fit) {
        detected = id;
        observedFit = fit;
        observedKind = kind;
    }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        console(g);
        detected = YsmProfiles.DEFAULT;
        observedFit = null;
        int x = left + 4, width = split - x - 4;
        var player = minecraft.player;
        if (player != null) {
            YsmBridge.calibrate(g, x, top + 20, split - 4, top + panelHeight - 34,
                    Math.max(12, Math.min(width * 3 / 5, (panelHeight - 60) / 2)),
                    yaw, pitch, player, optic, draft, this::foundModel);
        }
        String title = model.isEmpty() ? label("default_profile").getString() : model;
        g.drawString(font, font.plainSubstrByWidth(title, width), x + 1, top + panelHeight - 25, TEXT, false);
        g.drawString(font, font.plainSubstrByWidth(label("drag").getString(), width), x + 1, top + panelHeight - 13, MUTED, false);
    }

    @Override public void render(GuiGraphics g, int x, int y, float partial) {
        super.render(g, x, y, partial);
        if (!model.equals(detected) || observedFit != null && !observedFit.equals(displayedFit)) {
            model = detected;
            controls();
        }
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 0 && x >= left && x < split && y >= top + 19 && y < top + panelHeight - 26) {
            dragging = true;
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (button != 0 || !dragging) return super.mouseDragged(x, y, button, dx, dy);
        yaw = Math.clamp(yaw - (float)dx / 40, -5, 5);
        pitch = Math.clamp(pitch - (float)dy / 50, -2, 2);
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (button == 0 && dragging) {
            dragging = false;
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
}
