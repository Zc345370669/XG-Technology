package dev.arglasses.compat.firearm;

import dev.arglasses.display.TaczPanelSource;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.slf4j.LoggerFactory;

/** 绑定 TaCZ 1.2.0 同步弹射物字段。读取的数值已经由宿主应用配件、脚本和配置。 */
public final class TaczProjectileSamples {
    private static LocalPlayer shooter;
    private static ResourceLocation gun;
    private static int slot;
    private static Shot shot;
    private static net.minecraft.world.level.Level level;

    public record Shot(ResourceLocation ammo, Vec3 origin, Vec3 direction, Vec3 eye, Vec3 aim,
                       FirearmAdapter.ProjectileSample parameters) {}
    private static int tick;

    private record Access(Class<?> type, Method gunId, Method ammoId, Field gravity, Field friction, Field life) {}

    private static class OptionalHost {
        private static final Access API = bind();
        private static Access bind() {
            var mod = ModList.get().getModContainerById("tacz");
            if (mod.isEmpty() || !"1.2.0".equals(mod.get().getModInfo().getVersion().toString())) return null;
            try {
                Class<?> type = Class.forName("com.tacz.guns.entity.EntityKineticBullet", false,
                        TaczProjectileSamples.class.getClassLoader());
                var gravity = type.getDeclaredField("gravity");
                var friction = type.getDeclaredField("friction");
                var life = type.getDeclaredField("life");
                if (!gravity.trySetAccessible() || !friction.trySetAccessible() || !life.trySetAccessible()) return null;
                return new Access(type, type.getMethod("getGunId"), type.getMethod("getAmmoId"), gravity, friction, life);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                LoggerFactory.getLogger(TaczProjectileSamples.class).warn("TaCZ 弹射物字段不可读", failure);
                return null;
            }
        }
    }

    private TaczProjectileSamples() {}

    public static void capture(Projectile projectile) {
        if (!projectile.level().isClientSide()) return;
        var api = OptionalHost.API;
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (api == null || player == null || player.isPassenger() || projectile.getOwner() != player
                || !api.type().isInstance(projectile)) return;
        try {
            ItemStack held = player.getMainHandItem();
            if (!(api.gunId().invoke(projectile) instanceof ResourceLocation id)
                    || !id.equals(TaczPanelSource.weaponId(held))
                    || !(api.ammoId().invoke(projectile) instanceof ResourceLocation ammo)) return;
            double speed = projectile.getDeltaMovement().length();
            double gravity = api.gravity().getFloat(projectile), drag = 1 - api.friction().getFloat(projectile);
            int life = api.life().getInt(projectile);
            if (!Double.isFinite(speed) || speed <= 0 || !Double.isFinite(gravity) || gravity < 0
                    || !Double.isFinite(drag) || drag <= 0 || drag > 1 || life <= 0) return;
            shooter = player;
            gun = id;
            slot = player.getInventory().selected;
            level = player.level();
            tick = player.tickCount;
            var latest = new FirearmAdapter.ProjectileSample(speed, gravity, drag, life);
            shot = new Shot(ammo, projectile.position(), projectile.getDeltaMovement().normalize(),
                    player.getEyePosition(), player.getLookAngle(), latest);
            if (Boolean.getBoolean("arglasses.ballisticProfile") && player.tickCount % 8 == 0)
                LoggerFactory.getLogger(TaczProjectileSamples.class).info("AR TaCZ projectile: {} {}", ammo, latest);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            clear();
            LoggerFactory.getLogger(TaczProjectileSamples.class).debug("TaCZ 弹射物样本不可用", failure);
        }
    }

    public static Optional<FirearmAdapter.ProjectileSample> read(LocalPlayer player, ItemStack held) {
        return launch(player, held).map(Shot::parameters);
    }

    /** 位置、方向或装备场景变化时丢弃样本，只显示实际射出那一发的短时参考。 */
    public static Optional<Shot> launch(LocalPlayer player, ItemStack held) {
        return shot != null && shooter == player && player.level() == level
                && player.getInventory().selected == slot && player.tickCount >= tick && player.tickCount - tick <= 8
                && !player.isPassenger() && player.getEyePosition().distanceToSqr(shot.eye()) < .25
                && player.getLookAngle().dot(shot.aim()) > .997 && gun.equals(TaczPanelSource.weaponId(held))
                ? Optional.of(shot) : Optional.empty();
    }

    public static void clear() {
        shooter = null;
        gun = null;
        shot = null;
        level = null;
    }
}
