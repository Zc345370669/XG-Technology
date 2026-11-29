package dev.arglasses.ui;

import dev.arglasses.api.HudReservations;
import dev.arglasses.api.WeaponEffectSources;
import dev.arglasses.ballistic.VanillaTrajectory;
import dev.arglasses.client.camera.ReconWindow;
import dev.arglasses.compat.Compatibility;
import dev.arglasses.display.MountedReadout;
import dev.arglasses.display.WeaponReadout;
import dev.arglasses.ui.LayoutSettings.Element;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModList;

/** 读取实际运行通道、来源、异常回退与图层归属。导出只包含注册表标识、模组版本及技术状态。 */
final class CompatibilityScreen extends ConsoleScreen {
    private final ProjectionScreen parent;
    private List<String> report = List.of();
    private int first;

    CompatibilityScreen(ProjectionScreen parent) {
        super("compat.arglasses.title");
        this.parent = parent;
    }

    @Override protected void init() {
        super.init();
        refresh();
        int y = top + panelHeight - 21;
        button(5, y, 26, Component.literal("↑"), () -> scroll(-rows()));
        button(33, y, 26, Component.literal("↓"), () -> scroll(rows()));
        button(66, y, 70, key("refresh"), this::refresh);
        button(139, y, 69, key("copy"), () -> minecraft.keyboardHandler.setClipboard(String.join("\n", report)));
        button(panelWidth - 61, y, 56, Component.translatable("gui.back"), this::onClose);
    }

    private void button(int x, int y, int width, Component text, Runnable action) {
        addRenderableWidget(Button.builder(text, b -> action.run()).bounds(left + x, y, width, 16).build());
    }

    private int rows() { return Math.max(1, (panelHeight - 47) / 12); }

    private void scroll(int amount) {
        first = Math.clamp(first + amount, 0, Math.max(0, report.size() - rows()));
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0) return false;
        scroll(vertical < 0 ? 2 : -2);
        return true;
    }

    private void refresh() {
        if (minecraft == null) return;
        var mc = minecraft;
        var p = mc.player;
        var lines = new ArrayList<String>();
        var item = p == null ? null : p.getMainHandItem();
        var mount = p == null ? null : p.getVehicle();
        var effects = WeaponEffectsHud.reading();
        var ammo = p == null || item.isEmpty() ? null : WeaponReadout.tacz().read(p, item).orElse(null);
        var mounted = VehicleHud.riding(mc);
        var superb = p == null ? null : dev.arglasses.vehicle.SuperbVehicleAdapter.handheld(p, item);
        lines.add(key("weapon", item == null || item.isEmpty() ? "—" : BuiltInRegistries.ITEM.getKey(item.getItem())).getString());
        lines.add(key("vehicle", mount == null ? "—" : BuiltInRegistries.ENTITY_TYPE.getKey(mount.getType())).getString());
        lines.add(key("mechanisms", ammo == null
                ? superb != null ? "SBW " + superb.data().feed()
                : item != null && item.getItem() instanceof net.minecraft.world.item.ProjectileWeaponItem ? "Minecraft projectile" : "—"
                : ammo.nativeAmmo() == null ? "TaCZ / —" : "TaCZ / " + (ammo.reloading() ? "reload" : "ammo")).getString());
        if (mounted != null && mounted.selected() >= 0 && mounted.selected() < mounted.weapons().size())
            lines.add(key("mounted", mounted.kind() + " / " + mounted.weapons().get(mounted.selected()).feed()).getString());
        lines.add(key("channel", "HEAT", effects.heatSource() == null ? key("fallback").getString() : effects.heatSource(),
                ClientEvents.layout().get(Element.WEAPON_HEAT).visible()).getString());
        lines.add(key("channel", "CHARGE", effects.chargeSource() == null ? key("fallback").getString() : effects.chargeSource(),
                ClientEvents.layout().get(Element.WEAPON_CHARGE).visible()).getString());
        lines.add(Component.translatable("compat.arglasses.prediction", VanillaTrajectory.source(mc)).getString());
        lines.add(key("camera", ReconWindow.diagnostics(mc)).getString());
        lines.add(key("hud", Compatibility.aimOwnership(mc)).getString());
        lines.add("TaCZ · " + WeaponReadout.taczStatus());
        lines.add("Superb Warfare · " + MountedReadout.superbStatus());
        ClientEvents.takeoverDiagnostics().elements().forEach((layer, observed) ->
                lines.add(layer + " · " + observed.status() + " · " + observed.reason()));
        lines.addAll(WeaponEffectSources.diagnostics());
        lines.addAll(HudReservations.diagnostics());
        lines.add(key("installed").getString());
        ModList.get().getMods().stream().sorted(Comparator.comparing(mod -> mod.getModId())).forEach(
                mod -> lines.add(mod.getModId() + " " + mod.getVersion()));
        report = List.copyOf(lines);
        scroll(0);
    }

    private static Component key(String suffix, Object... args) {
        return Component.translatable("diagnostics.arglasses." + suffix, args);
    }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        console(g);
        for (int i = 0; i < rows() && first + i < report.size(); i++) {
            String line = report.get(first + i);
            text(g, Component.literal(font.plainSubstrByWidth(line, panelWidth - 16)), 7, 21 + i * 12, TEXT);
        }
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
}
