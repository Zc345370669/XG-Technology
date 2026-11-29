package dev.arglasses.ui;

import dev.arglasses.compat.Compatibility;
import dev.arglasses.display.WeaponPanelPolicy;
import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.vehicle.TakeoverSettings.Toggle;
import dev.arglasses.vehicle.VehicleReading;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;

import static dev.arglasses.ui.WeaponVehicleHudTakeoverManager.Element.*;
import static dev.arglasses.ui.WeaponVehicleHudTakeoverManager.Reason.*;
import static dev.arglasses.ui.WeaponVehicleHudTakeoverManager.Source.*;
import static dev.arglasses.ui.WeaponVehicleHudTakeoverManager.Status.*;

/** 原装绘图方提供锚点。这两个已验证的宿主入口均在镜头和武器判定之后调用。 */
public final class HostReticles {
    private static final String VEHICLE_TEXTURES = "textures/overlay/vehicle/crosshair/";
    private HostReticles() {}

    public static boolean hand(GuiGraphics g, ResourceLocation texture, float x, float y) {
        if (!texture.getNamespace().equals("superbwarfare") || !texture.getPath().equals("textures/overlay/crosshair/point.png")) return false;
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || player.getVehicle() != null) return false;
        var stack = player.getMainHandItem();
        if (!BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace().equals("superbwarfare")) return false;
        if (!mc.options.getCameraType().isFirstPerson() || !View.hip(false)) {
            ClientEvents.TAKEOVER.report(CROSSHAIR, SUPERB_HAND_RETICLE, AVAILABLE, HOST_OPTICS);
            return false;
        }
        return draw(g, mc, stack, SUPERB_HAND_RETICLE, Toggle.SBW, x, y);
    }

    public static boolean mounted(GuiGraphics g, ResourceLocation texture, float x, float y) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.getVehicle() == null || !texture.getNamespace().equals("superbwarfare")) return false;
        var vehicle = mc.player.getVehicle();
        String mod = BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.getType()).getNamespace();
        var source = switch (mod) {
            case "superbwarfare" -> SUPERB_MOUNT_RETICLE;
            case "doggiesnewvehicle", "doggievehicle" -> View.dnvVersion ? DNV_MOUNT_RETICLE : null;
            default -> null;
        };
        if (source == null) return false;
        var reading = VehicleHud.riding(mc);
        if (reading == null || reading.seat() < 0 || reading.selected() < 0 || reading.role() == VehicleReading.Role.PASSENGER) return false;
        var ledger = ClientEvents.TAKEOVER;
        if (!View.hip(true) || !mc.options.getCameraType().isFirstPerson()) {
            ledger.report(CROSSHAIR, source, AVAILABLE, HOST_OPTICS);
            return false;
        }
        if (texture.getPath().equals(VEHICLE_TEXTURES + "common_fixed_point.png")) {
            // 这一像素只伴随已接管的动态十字。独立出现时保留。
            return ledger.committed(CROSSHAIR, source, g, vehicle);
        }
        boolean ticks = switch (texture.getPath()) {
            case VEHICLE_TEXTURES + "us_apc.png", VEHICLE_TEXTURES + "ru_apc.png",
                 VEHICLE_TEXTURES + "common_gun.png", VEHICLE_TEXTURES + "common_cannon.png" -> true;
            default -> false;
        };
        if (!ticks && !texture.getPath().equals(VEHICLE_TEXTURES + "common_dynamic_cross.png")) {
            ledger.report(CROSSHAIR, source, UNSUPPORTED, HOST_DETAIL);
            return false;
        }
        if (!VehicleHud.replacesLegacy(mc) || !draw(g, mc, vehicle, source, Toggle.SBW, x, y)) return false;
        if (ticks) ledger.report(AIMING_SCALE, source, ACTIVE, REPLACED);
        return true;
    }

    private static boolean draw(GuiGraphics g, Minecraft mc, Object owner,
                                WeaponVehicleHudTakeoverManager.Source source, Toggle toggle, float x, float y) {
        var ledger = ClientEvents.TAKEOVER;
        var p = ClientEvents.projection();
        var style = ClientEvents.layout().get(LayoutSettings.Element.CROSSHAIR);
        var feature = ProjectionSettings.Feature.CROSSHAIR;
        if (!p.takeover.enabled(toggle) || !p.enabled.contains(feature) || p.display.mode(feature) == dev.arglasses.display.DisplayProfile.Mode.OFF
                || p.ownership.get(feature) == ProjectionSettings.Ownership.HOST || !style.visible() || style.opacity() < .25f) {
            ledger.report(CROSSHAIR, source, AVAILABLE, OPT_OUT);
            return false;
        }
        if (!ClientEvents.visible() || !ClientEvents.mainHudFrame(mc) || mc.screen != null
                || mc.options.hideGui || mc.isPaused() || mc.player.isScoping() || Compatibility.phoneActive(mc)) {
            ledger.report(CROSSHAIR, source, AVAILABLE, READINGS_OR_VISIBILITY);
            return false;
        }
        if (!Float.isFinite(x) || !Float.isFinite(y) || x < 9 || y < 9 || x > g.guiWidth()-9 || y > g.guiHeight()-9) {
            ledger.report(CROSSHAIR, source, FAILED, READINGS_OR_VISIBILITY);
            return false;
        }
        return ledger.replace(CROSSHAIR, source, g, owner, () -> WeaponPanelPolicy.commit(() -> {
            HudReadouts.reticle(g, style, Math.round(x), Math.round(y));
            return true;
        })) && ledger.consume(CROSSHAIR, source, g, owner);
    }

    private static final class View {
        private static final boolean dnvVersion = ModList.get().getModContainerById("doggiesnewvehicle")
                .map(host -> host.getModInfo().getVersion().toString().equals("1.1.64-sbw0.8.9.1")).orElse(false);
        private static final java.lang.reflect.Field mounted = field("zoomVehicle");
        private static final java.lang.reflect.Field hand = field("zoomTime");
        private static java.lang.reflect.Field field(String name) {
            try {
                return Class.forName("com.atsuishio.superbwarfare.event.ClientEventHandler", false,
                        HostReticles.class.getClassLoader()).getField(name);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
        static boolean hip(boolean vehicle) {
            try {
                return vehicle ? mounted != null && !mounted.getBoolean(null) : hand != null && hand.getDouble(null) <= .05;
            } catch (IllegalAccessException | RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }
}
