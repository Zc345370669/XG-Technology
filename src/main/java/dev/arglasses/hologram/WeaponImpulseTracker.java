package dev.arglasses.hologram;

import dev.arglasses.display.TaczPanelSource;
import dev.arglasses.display.WeaponReadout;
import dev.arglasses.ui.ClientEvents;
import java.lang.reflect.Method;
import net.neoforged.bus.api.Event;
import net.neoforged.fml.LogicalSide;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * 只读枪械弹药变化与全息冲击之间的桥接。不会修改枪械后坐力、射击或弹道。
 * 仅在同一 TaCZ 枪械的弹药确实减少时触发视觉反馈；没有可靠读数则保持静默。
 */
public final class WeaponImpulseTracker {
    private static ResourceLocation weapon;
    private static ItemStack previousStack = ItemStack.EMPTY;
    private static int rounds = -1;
    private static Object owner, level;
    private static final boolean PROFILE = Boolean.getBoolean("arglasses.weaponProfile");

    private record FireEvent(Method shooter, Method stack, Method side) {}
    private static final class TaCZ {
        static final FireEvent EVENT = bind();

        private static FireEvent bind() {
            var host = ModList.get().getModContainerById("tacz");
            if (host.isEmpty() || !"1.2.0".equals(host.get().getModInfo().getVersion().toString())) return null;
            try {
                var type = Class.forName("com.tacz.guns.api.event.common.GunFirePostEvent", false,
                        WeaponImpulseTracker.class.getClassLoader()).asSubclass(Event.class);
                var access = new FireEvent(type.getMethod("getShooter"), type.getMethod("getGunItemStack"),
                        type.getMethod("getLogicalSide"));
                NeoForge.EVENT_BUS.addListener(type, event -> fire(event, access));
                return access;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
    }

    private static void fire(Event event, FireEvent access) {
        var mc = Minecraft.getInstance();
        try {
            if (access.side().invoke(event) != LogicalSide.CLIENT) return;
            var player = mc.player;
            if (player == null || access.shooter().invoke(event) != player
                    || !(access.stack().invoke(event) instanceof ItemStack firedStack)) return;
            var weaponId = TaczPanelSource.weaponId(firedStack);
            if (weaponId == null) return;
            int slot = player.getInventory().selected;
            // 宿主仅向观察者广播远端射击。本地按玩家、槽位和枪械 ID 校验，
            // 同一枪械同步弹量时更换 ItemStack 实例也能保留对应反馈。
            mc.execute(() -> {
                if (player != mc.player || slot != player.getInventory().selected
                        || !TaczPanelSource.stillHeld(player.getMainHandItem(), weaponId)
                        || player.isPassenger() || mc.screen != null || mc.isPaused()
                        || !ClientEvents.visible() || dev.arglasses.compat.Compatibility.phoneActive(mc)) return;
                impulse(mc, 1);
                ClientEvents.taczShotFeedback();
                if (PROFILE) com.mojang.logging.LogUtils.getLogger().info("AR TaCZ local fire visual impulse");
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // 可选宿主的事件结构无法确认时忽略该样本。
        }
    }

    private static void impulse(Minecraft mc, int shots) {
        Vec3 look = mc.player.getLookAngle();
        ProjectionFeedback.externalImpulse(new Vec3(-look.x * .065 * shots, .035 * shots, -look.z * .065 * shots));
    }

    private WeaponImpulseTracker() {}

    public static void reset() {
        weapon = null;
        previousStack = ItemStack.EMPTY;
        rounds = -1;
        owner = level = null;
    }

    public static void tick(Minecraft mc, WeaponReadout.Ammo ammo) {
        if (TaCZ.EVENT != null) return;
        if (mc.player == null || mc.level == null || mc.player.isPassenger()
                || mc.screen != null || mc.isPaused() || ammo == null || !ammo.gun()
                || ammo.nativeAmmo() == null || ammo.reloading()) {
            reset();
            return;
        }
        var stack = mc.player.getMainHandItem();
        var id = ammo.nativeAmmo().weapon();
        int current = ammo.amount();
        if (stack.isEmpty() || id == null || current < 0) {
            reset();
            return;
        }
        // 同一堆栈的弹药组件可变化。服务器替换整个堆栈时重新取样，避免同型号换枪误报。
        boolean same = owner == mc.player && level == mc.level && id.equals(weapon)
                && previousStack == stack;
        if (same && ammo.cooldown() && rounds > current && rounds - current <= 8) {
            impulse(mc, Math.min(rounds - current, 3));
        }
        owner = mc.player;
        level = mc.level;
        weapon = id;
        previousStack = stack;
        rounds = current;
    }
}
