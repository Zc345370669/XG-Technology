package dev.arglasses.ui;

import dev.arglasses.display.WeaponReadout;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;

import static dev.arglasses.ui.WeaponVehicleHudTakeoverManager.*;

final class TakeoverDiagnostics extends ConsoleScreen {
    record Context(String weaponSource, String weapon, String vehicleSource, String vehicle, String seat, String mountedWeapon) {
        static final Context EMPTY = new Context("—", "—", "—", "—", "—", "—");
        static Context read(Minecraft mc, WeaponReadout.Ammo ammo) {
            var player = mc.player;
            if (player == null) return EMPTY;
            var item = player.getMainHandItem();
            var vehicle = player.getVehicle();
            var reading = VehicleHud.riding(mc);
            String mountedWeapon = "—";
            if (reading != null && reading.selected() >= 0 && reading.selected() < reading.weapons().size())
                mountedWeapon = reading.weapons().get(reading.selected()).name().getString();
            var nativeAmmo = ammo == null ? null : ammo.nativeAmmo();
            var itemId = BuiltInRegistries.ITEM.getKey(item.getItem());
            return new Context(item.isEmpty() ? "—" : itemId.getNamespace(),
                    item.isEmpty() ? "—" : (nativeAmmo != null ? nativeAmmo.weapon().toString() : item.getHoverName().getString()),
                    vehicle == null ? "—" : BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.getType()).getNamespace(),
                    vehicle == null ? "—" : vehicle.getDisplayName().getString(),
                    reading == null ? "—" : (reading.seat() + 1) + " / " + reading.role(), mountedWeapon);
        }
    }
    record Snapshot(Context context, Map<Element, Observation> elements) {
        static final Snapshot EMPTY = new Snapshot(Context.EMPTY, Map.of());
    }
    private final Screen parent;
    private final Snapshot snapshot;
    private int first;
    private final String taczVersion = net.neoforged.fml.ModList.get().getModContainerById("tacz")
            .map(host -> host.getModInfo().getVersion().toString()).orElse("—");

    TakeoverDiagnostics(Screen parent, Snapshot snapshot) {
        super("takeover.arglasses.diagnostics");
        this.parent = parent;
        this.snapshot = snapshot;
    }

    @Override protected void init() {
        super.init();
        int y = top + panelHeight - 23;
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> onClose())
                .bounds(left + panelWidth - 80, y, 74, 18).build());
        addRenderableWidget(Button.builder(Component.literal("↑"), button -> page(-rows()))
                .bounds(left + 7, y, 25, 18).build());
        addRenderableWidget(Button.builder(Component.literal("↓"), button -> page(rows()))
                .bounds(left + 36, y, 25, 18).build());
    }

    private int rows() { return Math.max(1, (panelHeight - 78) / 12); }
    private void page(int by) { first = Math.clamp(first + by, 0, Math.max(0, Element.values().length - rows())); }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0) return false;
        page(vertical < 0 ? 1 : -1);
        return true;
    }

    @Override public void renderBackground(GuiGraphics g, int x, int y, float partial) { console(g); }
    @Override public void onClose() { minecraft.setScreen(parent); }

    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        super.render(g, mx, my, partial);
        var ctx = snapshot.context();
        int w = panelWidth - 14;
        fittedText(g, Component.translatable("takeover.arglasses.frame").append(" · TaCZ " + taczVersion + " · " + WeaponReadout.taczStatus() + " · AR " + (minecraft.player != null && dev.arglasses.equipment.Equipment.kind(dev.arglasses.equipment.Equipment.worn(minecraft.player)) != null ? "✓" : "—")), 7, 20, w, MUTED);
        fittedText(g, Component.translatable("takeover.arglasses.hand", ctx.weaponSource(), ctx.weapon()), 7, 31, w, TEXT);
        fittedText(g, Component.translatable("takeover.arglasses.vehicle", ctx.vehicleSource(), ctx.vehicle(), ctx.seat(), ctx.mountedWeapon()), 7, 42, w, TEXT);
        var all = Element.values();
        for (int i = first; i < Math.min(first + rows(), all.length); i++) {
            var element = all[i];
            var observation = snapshot.elements().get(element);
            var status = observation == null ? Status.UNSUPPORTED : observation.status();
            var reason = observation != null ? observation.reason() : switch (element) {
                case WARNING, TARGET_LOCK, VEHICLE_HEADING, VEHICLE_SPEED, VEHICLE_ALTITUDE, VEHICLE_HEALTH, VEHICLE_ARMOR, VEHICLE_FUEL, VEHICLE_ENERGY -> Reason.HOST_DETAIL;
                default -> Reason.NOT_OBSERVED;
            };
            var label = Component.translatable("takeover.arglasses.element." + key(element));
            var message = Component.literal(status.name() + " · ").append(Component.translatable("takeover.arglasses.reason." + key(reason)));
            if (observation != null && observation.source() != null) message.append(" · " + observation.source());
            int y = 55 + (i - first) * 12;
            fittedText(g, label, 7, y, w / 3, TEXT);
            fittedText(g, message, 7 + w / 3, y, w * 2 / 3, status == Status.ACTIVE ? 0xff7de5a1 : TEXT);
        }
    }

    private static String key(Enum<?> value) { return value.name().toLowerCase(java.util.Locale.ROOT); }
}
