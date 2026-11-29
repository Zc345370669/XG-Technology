package dev.arglasses.ui;

import dev.arglasses.ballistic.VanillaTrajectory;
import dev.arglasses.scan.TargetPanels;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Clears presentation-only caches on mode, seat and selected weapon transitions.
 * Never mutates player inventory, vehicle control or external mod state.
 */
final class HudTransitionGuard {
    private static Level level;
    private static Entity player;
    private static Entity mount;
    private static int selectedSlot = -1;
    private static Item handItem;
    private static Item offhandItem;
    private static net.minecraft.client.CameraType cameraType;
    private static boolean scanning;
    private static boolean gameplayReady;
    private static boolean initialized;

    private HudTransitionGuard() {}

    static void tick(Minecraft mc, boolean scanEnabled) {
        if (mc.player == null || mc.level == null) {
            clear();
            return;
        }
        Entity nextMount = mc.player.getVehicle();
        int nextSlot = mc.player.getInventory().selected;
        ItemStack hand = mc.player.getMainHandItem();
        Item nextItem = hand.isEmpty() ? null : hand.getItem();
        ItemStack offhand = mc.player.getOffhandItem();
        Item nextOffhand = offhand.isEmpty() ? null : offhand.getItem();
        var nextCamera = mc.options.getCameraType();
        boolean contextChanged = !initialized || level != mc.level || player != mc.player || mount != nextMount;
        boolean viewChanged = !initialized || cameraType != nextCamera;
        boolean weaponChanged = !initialized || selectedSlot != nextSlot || handItem != nextItem
                || offhandItem != nextOffhand;
        boolean scanChanged = !initialized || scanning != scanEnabled;
        // Pause, menus and phone UI suspend combat readouts without changing the held item.
        boolean nextGameplay = mc.screen == null && !mc.isPaused()
                && !dev.arglasses.compat.Compatibility.phoneActive(mc);
        boolean gameplayChanged = !initialized || gameplayReady != nextGameplay;
        if (contextChanged || scanChanged) {
            TargetPanels.clear();
            ClientEvents.clearTransientScanCard();
        }
        if (contextChanged || weaponChanged || scanChanged || gameplayChanged || viewChanged) {
            VanillaTrajectory.clear();
        }
        if (contextChanged || weaponChanged || gameplayChanged || viewChanged) {
            dev.arglasses.hologram.WeaponImpulseTracker.reset();
            TaczAmmoHud.reset();
        }
        if (contextChanged || gameplayChanged || viewChanged) {
            MountedAim.clearPresentation();
        }
        level = mc.level;
        player = mc.player;
        mount = nextMount;
        selectedSlot = nextSlot;
        handItem = nextItem;
        offhandItem = nextOffhand;
        cameraType = nextCamera;
        scanning = scanEnabled;
        gameplayReady = nextGameplay;
        initialized = true;
    }

    static void clear() {
        if (initialized) {
            TargetPanels.clear();
            VanillaTrajectory.clear();
            ClientEvents.clearTransientScanCard();
            dev.arglasses.hologram.WeaponImpulseTracker.reset();
            TaczAmmoHud.reset();
            MountedAim.clearPresentation();
        }
        level = null;
        mount = null;
        player = null;
        selectedSlot = -1;
        handItem = null;
        offhandItem = null;
        cameraType = null;
        scanning = false;
        gameplayReady = false;
        initialized = false;
    }
}
