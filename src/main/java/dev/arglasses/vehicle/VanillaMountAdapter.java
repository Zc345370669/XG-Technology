package dev.arglasses.vehicle;

import java.util.List;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;

/** 原版乘坐快照。乘员身份取自实体控制乘客，保持原版输入、摄像和 HUD 所有权。 */
final class VanillaMountAdapter implements VehicleAdapters.Adapter {
    @Override public boolean matches(ResourceLocation type, Entity mount) {
        return type.getNamespace().equals("minecraft");
    }

    @Override public VehicleReading read(LocalPlayer player, Entity mount) {
        var passengers = mount.getPassengers();
        if (player.getVehicle() != mount || !passengers.contains(player)) return null;
        boolean drives = mount.getControllingPassenger() == player;
        var kind = mount instanceof Boat ? VehicleReading.Kind.SHIP
                : mount instanceof AbstractMinecart || mount instanceof LivingEntity
                ? VehicleReading.Kind.GROUND : VehicleReading.Kind.UNKNOWN;
        var role = drives ? VehicleReading.Role.DRIVER : VehicleReading.Role.PASSENGER;
        var speed = mount.getDeltaMovement().scale(20);
        float health = mount instanceof LivingEntity living ? living.getHealth() : Float.NaN;
        float maximum = mount instanceof LivingEntity living ? living.getMaxHealth() : Float.NaN;
        return new VehicleReading(kind, role, mount.getDisplayName(), passengers.indexOf(player), -1,
                health, maximum, speed.horizontalDistance(), mount.getY(), speed.y,
                speed.dot(mount.getForward()), mount.getYRot(), mount.getXRot(), null, null, null, null,
                List.of(), false);
    }
}
