package dev.arglasses.hologram;

import dev.arglasses.vehicle.VehicleReading;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * 载具武器弹药快照到全息视觉冲击的只读桥接。
 * 不修改实际射击、后坐力、炮口或弹道；缺少可信数据时不推断开火。
 */
public final class VehicleWeaponImpulseTracker {
    private static Object owner, level;
    private static Entity mount;
    private static int seat = -1, selected = -1, rounds = -1, capacity = -1;
    private static VehicleReading.Role role;
    private static String ammoMode;
    private static String weaponName;

    private VehicleWeaponImpulseTracker() {}

    public static void reset() {
        owner = level = null;
        mount = null;
        seat = selected = rounds = capacity = -1;
        role = null;
        ammoMode = null;
        weaponName = null;
    }

    public static void tick(Minecraft mc, Entity vehicle, VehicleReading reading) {
        if (mc.player == null || mc.level == null || mc.isPaused() || mc.screen != null
                || vehicle == null || vehicle.isRemoved() || !vehicle.isAlive()
                || mc.player.getVehicle() != vehicle || reading == null
                || reading.role() == VehicleReading.Role.PASSENGER
                || reading.selected() < 0 || reading.selected() >= reading.weapons().size()) {
            reset();
            return;
        }
        var weapon = reading.weapons().get(reading.selected());
        if (weapon == null || weapon.name() == null || weapon.capacity() <= 0
                || weapon.rounds() < 0 || weapon.rounds() > weapon.capacity() || weapon.reloading()) {
            reset();
            return;
        }
        String name = weapon.name().getString();
        boolean same = owner == mc.player && level == mc.level && mount == vehicle
                && seat == reading.seat() && role == reading.role()
                && selected == reading.selected() && capacity == weapon.capacity()
                && java.util.Objects.equals(ammoMode, weapon.mode())
                && name.equals(weaponName);
        int spent = rounds - weapon.rounds();
        // 大幅弹量跳变可能是同步、换弹或切换弹种；不作为可靠射击事件。
        if (same && spent > 0 && spent <= 8) {
            int pulses = Math.min(spent, 3);
            Vec3 forward = vehicle.getLookAngle();
            ProjectionFeedback.externalImpulse(new Vec3(-forward.x * .09 * pulses,
                    .045 * pulses, -forward.z * .09 * pulses));
        }
        owner = mc.player;
        level = mc.level;
        mount = vehicle;
        seat = reading.seat();
        role = reading.role();
        ammoMode = weapon.mode();
        selected = reading.selected();
        capacity = weapon.capacity();
        weaponName = name;
        rounds = weapon.rounds();
    }
}
