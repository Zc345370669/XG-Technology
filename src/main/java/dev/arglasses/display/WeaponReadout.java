package dev.arglasses.display;

import com.mojang.logging.LogUtils;
import dev.arglasses.client.TickReadouts;
import dev.arglasses.compat.OptionalHosts;
import dev.arglasses.compat.firearm.FirearmAdapter;
import dev.arglasses.compat.firearm.TaczProjectileSamples;
import java.lang.reflect.Method;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;

/** 只读武器数据。TaCZ 1.2.0 使用公开 IGun 接口，弹药显示不改变射击或弹道状态。 */
public final class WeaponReadout {
    public record Ammo(int amount, boolean loaded, boolean gun, String mode, boolean reloading,
                       boolean scoped, float magnification, boolean cooldown, NativeAmmo nativeAmmo) {
        public Ammo(int amount,boolean loaded,boolean gun) {
            this(amount,loaded,gun,null,false,false,1,false,null);
        }
        public boolean low() { return amount >= 0 && (gun ? amount <= 3 : loaded ? amount == 0 : amount <= 2); }
    }

    public record NativeAmmo(ResourceLocation weapon, int capacity, int reserve) {}

    public record Optic(float zoom) {}
    public static Optic optic(LocalPlayer player) { return Tacz.optic(player); }

    /** 缺少弹匣的枪也可能走 TaCZ 的标准中心准星。射控和弹药各自判定。 */
    public enum Reticle { HIP, ADS, RELOAD, UNAVAILABLE }
    public static Reticle taczReticle(LocalPlayer player) { return Tacz.reticle(player); }

    private static final FirearmAdapter TACZ = new FirearmAdapter() {
        @Override public Optional<Ammo> read(LocalPlayer player, ItemStack weapon) {
            return Optional.ofNullable(Tacz.read(player, weapon));
        }

        @Override public Optional<ProjectileSample> lastProjectile(LocalPlayer player, ItemStack weapon) {
            return TaczProjectileSamples.read(player, weapon);
        }
    };

    private WeaponReadout() {}

    /** 对第三方功能提供只读 TaCZ 状态。未安装或版本不匹配时返回空样本。 */
    public static FirearmAdapter tacz() { return TACZ; }

    public static Ammo read(LocalPlayer player) {
        ItemStack stack = player.isUsingItem() ? player.getUseItem() : player.getMainHandItem();
        // 只有正在使用的副手弓或弩能改变武器读数，不抢占主手枪械。
        if (stack.is(Items.BOW) || stack.is(Items.CROSSBOW)) {
            int loaded = stack.getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY).getItems().size();
            if (player.getAbilities().instabuild) return new Ammo(-1, loaded > 0, false);
            if (loaded > 0) return new Ammo(loaded, true, false);
            return new Ammo(count(player, stack), false, false);
        }
        return TACZ.read(player, player.getMainHandItem()).orElse(null);
    }

    public static void clearClient() {
        TaczProjectileSamples.clear();
        Tacz.ACTORS.clear();
        Tacz.WEAPONS.clear();
        Tacz.AMMUNITION.clear();
        TaczPanelSource.reset();
    }

    public static String taczStatus() {
        return Tacz.GUN==null || Tacz.failed?"unavailable":Tacz.STATE==null?"public-ammo":"public-status";
    }

    private static int count(LocalPlayer player, ItemStack weapon) {
        if (!(weapon.getItem() instanceof ProjectileWeaponItem projectile)) return 0;
        var held = projectile.getSupportedHeldProjectiles(weapon);
        var inventory = projectile.getAllSupportedProjectiles(weapon);
        int total = held.test(player.getOffhandItem()) ? player.getOffhandItem().getCount() : 0;
        for (var stack : player.getInventory().items) {
            if (!stack.isEmpty() && inventory.test(stack)) total += stack.getCount();
        }
        return total;
    }

    record TaczWeapon(Object gun, ResourceLocation id, Object data, boolean inventoryFeed, float zoom) {}
    record TaczActor(Object operator, Object reload, String phase, boolean reloading, boolean aiming, boolean localAim) {}

    static TaczWeapon taczWeapon(LocalPlayer player, ItemStack stack) { return Tacz.weapon(player, stack); }
    static TaczActor taczActor(LocalPlayer player) { return Tacz.actor(player); }

    /** 弹丸或开火回调可以传入快照栈；这里只核对 ID，不将其写入当前武器读数。 */
    static ResourceLocation taczId(ItemStack stack) {
        return Tacz.id(stack);
    }

    private static final class Tacz {
        private static final Method GUN, COUNT, CHAMBER, INVENTORY, ID, INDEX, DATA, BOLT;
        private static boolean failed, unavailableReported;
        private record State(Method operator,Method aiming,Method reload,Method state,Method reloading,
                             Method mode,Method zoom,Method cooldown) {}
        private static State stateApi() {
            if (!OptionalHosts.tacz()) return null;
            try {
                var api=Class.forName("com.tacz.guns.api.item.IGun",false,WeaponReadout.class.getClassLoader());
                var operator=Class.forName("com.tacz.guns.api.entity.IGunOperator",false,api.getClassLoader());
                var reload=operator.getMethod("getSynReloadState");
                var state=reload.getReturnType().getMethod("getStateType");
                return new State(operator.getMethod("fromLivingEntity",net.minecraft.world.entity.LivingEntity.class),
                        operator.getMethod("getSynIsAiming"),reload,state,state.getReturnType().getMethod("isReloading"),
                        api.getMethod("getFireMode",ItemStack.class),api.getMethod("getAimingZoom",ItemStack.class),
                        operator.getMethod("getSynShootCoolDown"));
            }catch(ReflectiveOperationException | LinkageError ignored){return null;}
        }
        private static final State STATE=stateApi();
        private record Counts(Method capacity, Method reserve) {}
        private static final Counts COUNTS=countsApi();
        private static final TickReadouts<TaczActor> ACTORS = new TickReadouts<>();
        private static final TickReadouts<TaczWeapon> WEAPONS = new TickReadouts<>();
        private static final TickReadouts<Ammo> AMMUNITION = new TickReadouts<>();

        private static TaczActor actor(LocalPlayer player) {
            if (player == null || STATE == null) return null;
            return ACTORS.read(player.level(), player, player.tickCount, player, () -> readActor(player));
        }

        private static TaczActor readActor(LocalPlayer player) {
            try {
                var operator = STATE.operator.invoke(null, player);
                boolean aiming = (boolean) STATE.aiming.invoke(operator);
                var reload = STATE.reload.invoke(operator);
                var phase = reload == null ? null : STATE.state.invoke(reload);
                boolean reloading = phase != null && (boolean) STATE.reloading.invoke(phase);
                boolean localAim;
                try { localAim = LocalAim.active(player); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { localAim = false; }
                return new TaczActor(operator, reload, phase instanceof Enum<?> state ? state.name() : null,
                        reloading, aiming, localAim);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }

        private static Reticle reticle(LocalPlayer player) {
            if (player == null || STATE == null || weapon(player, player.getMainHandItem()) == null)
                return Reticle.UNAVAILABLE;
            var actor = actor(player);
            if (actor == null) return Reticle.UNAVAILABLE;
            if (actor.aiming() || actor.localAim()) return Reticle.ADS;
            if (actor.phase() == null) return Reticle.UNAVAILABLE;
            return actor.reloading() ? Reticle.RELOAD : Reticle.HIP;
        }

        private record LocalAim(Method convert, Method aiming, Method progress) {
            private static final LocalAim API = bind();

            private static LocalAim bind() {
                if (STATE == null) return null;
                try {
                    var type = Class.forName("com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator", false,
                            WeaponReadout.class.getClassLoader());
                    return new LocalAim(type.getMethod("fromLocalPlayer", LocalPlayer.class),
                            type.getMethod("isAim"), type.getMethod("getClientAimingProgress", float.class));
                } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    return null;
                }
            }

            private static boolean active(LocalPlayer player) throws ReflectiveOperationException {
                if (API == null) return false;
                var local = API.convert.invoke(null, player);
                return (boolean) API.aiming.invoke(local) || (float) API.progress.invoke(local, 1.0f) > .05f;
            }
        }

        private static Counts countsApi() {
            if (!OptionalHosts.tacz()) return null;
            return new Counts(counter(false),counter(true));
        }

        /** 备用池与弹匣容量由不同接口提供，缺少一个时保留另一个读数。 */
        private static Method counter(boolean reserve) {
            var loader=WeaponReadout.class.getClassLoader();
            try {
                if (reserve) {
                    var gun=Class.forName("com.tacz.guns.api.item.IGun",false,loader);
                    return Class.forName("com.tacz.guns.client.gameplay.ClientAmmoCount",false,loader)
                            .getMethod("getCached",LocalPlayer.class,ItemStack.class,gun);
                }
                var data=Class.forName("com.tacz.guns.resource.pojo.data.gun.GunData",false,loader);
                return Class.forName("com.tacz.guns.util.AttachmentDataUtils",false,loader)
                        .getMethod("getAmmoCountWithAttachment",ItemStack.class,data);
            } catch (ReflectiveOperationException | LinkageError error) {
                LogUtils.getLogger().warn("TaCZ {} unavailable",reserve ? "reserve" : "capacity",error);
                return null;
            }
        }
        private static int counterValue(Method method,Object... args) {
            if (method==null) return -1;
            try { return (int)method.invoke(null,args); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return -1; }
        }

        private static Optic optic(LocalPlayer player) {
            if (player == null) return null;
            var gun = weapon(player, player.getMainHandItem());
            if (gun == null) return null;
            var actor = actor(player);
            if (actor == null || !actor.aiming()) return null;
            float zoom = gun.zoom();
            return Float.isFinite(zoom) && zoom > 0 ? new Optic(zoom) : null;
        }

        private static NativeAmmo nativeAmmo(LocalPlayer player, ItemStack stack,Object gun,Object data,
                                              ResourceLocation weapon, boolean inventoryFeed) {
            if (COUNTS==null) return null;
            int cap=inventoryFeed ? 0 : counterValue(COUNTS.capacity,stack,data);
            int reserve=counterValue(COUNTS.reserve,player,stack,gun);
            if (inventoryFeed ? reserve<0 : cap<=0 && reserve<0) return null;
            return new NativeAmmo(weapon,cap,reserve);
        }

        static {
            Method gun = null, count = null, chamber = null, inventory = null, id = null, index = null, data = null, bolt = null;
            if (OptionalHosts.installed("tacz")) {
                try {
                    var api = Class.forName("com.tacz.guns.api.item.IGun", false, WeaponReadout.class.getClassLoader());
                    gun = api.getMethod("getIGunOrNull", ItemStack.class);
                    count = api.getMethod("getCurrentAmmoCount", ItemStack.class);
                    chamber = api.getMethod("hasBulletInBarrel", ItemStack.class);
                    inventory = api.getMethod("useInventoryAmmo", ItemStack.class);
                    id = api.getMethod("getGunId", ItemStack.class);
                    index = Class.forName("com.tacz.guns.api.TimelessAPI", false, api.getClassLoader())
                            .getMethod("getClientGunIndex", ResourceLocation.class);
                    data = Class.forName("com.tacz.guns.client.resource.index.ClientGunIndex", false, api.getClassLoader())
                            .getMethod("getGunData");
                    bolt = data.getReturnType().getMethod("getBolt");
                } catch (ReflectiveOperationException | LinkageError e) {
                    LogUtils.getLogger().warn("ARGlasses: TaCZ public ammo API unavailable", e);
                }
            }
            GUN = gun; COUNT = count; CHAMBER = chamber; INVENTORY = inventory;
            ID = id; INDEX = index; DATA = data; BOLT = bolt;
        }

        private static ResourceLocation id(ItemStack stack) {
            if (GUN == null || ID == null || stack.isEmpty()) return null;
            try {
                var gun = GUN.invoke(null, stack);
                return gun != null && ID.invoke(gun, stack) instanceof ResourceLocation key ? key : null;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return null; }
        }

        private static TaczWeapon weapon(LocalPlayer player, ItemStack stack) {
            if (player == null || GUN == null || ID == null || stack.isEmpty()) return null;
            return WEAPONS.read(player.level(), player, player.tickCount, stack, () -> readWeapon(stack));
        }

        private static TaczWeapon readWeapon(ItemStack stack) {
            try {
                var gun = GUN.invoke(null, stack);
                if (gun == null) return null;
                var id = ID.invoke(gun, stack);
                if (!(id instanceof ResourceLocation key)) return null;
                var index = INDEX == null ? Optional.empty() : (Optional<?>) INDEX.invoke(null, id);
                Object data = DATA == null || index.isEmpty() ? null : DATA.invoke(index.get());
                boolean feed = INVENTORY != null && (boolean) INVENTORY.invoke(gun, stack);
                float zoom = -1;
                if (STATE != null) {
                    try { zoom = (float) STATE.zoom.invoke(gun, stack); }
                    catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                        // 某个枪包没有可验证的倍率时继续提供基础武器数据。
                    }
                }
                return new TaczWeapon(gun, key, data, feed, zoom);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }

        private static Ammo readState(LocalPlayer player, ItemStack stack, TaczWeapon weapon,
                                      int count, boolean loaded, NativeAmmo counters) {
            var actor = actor(player);
            if (actor != null) try {
                var fire = STATE.mode.invoke(weapon.gun(), stack);
                String mode = fire instanceof Enum<?> value ? value.name() : null;
                float zoom = weapon.zoom();
                return new Ammo(count, loaded, true, mode, actor.reloading(), actor.aiming(),
                        Float.isFinite(zoom) && zoom > 0 ? zoom : 1,
                        (long) STATE.cooldown.invoke(actor.operator()) > 0, counters);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                // 原版回退只显示已经验证的数量。
            }
            return new Ammo(count, loaded, true, null, false, false, 1, false, counters);
        }

        private static Ammo read(LocalPlayer player, ItemStack stack) {
            if (player == null || COUNT == null || CHAMBER == null || INVENTORY == null || BOLT == null
                    || failed || stack.isEmpty()) return null;
            return AMMUNITION.read(player.level(), player, player.tickCount, stack, () -> readAmmo(player, stack));
        }

        private static Ammo readAmmo(LocalPlayer player, ItemStack stack) {
            var weapon = weapon(player, stack);
            if (weapon == null || weapon.data() == null) return null;
            try {
                Object bolt = BOLT.invoke(weapon.data());
                if (!(bolt instanceof Enum<?> kind)) return null;
                boolean chambered = !kind.name().equals("OPEN_BOLT") && (boolean) CHAMBER.invoke(weapon.gun(), stack);
                int count = (int) COUNT.invoke(weapon.gun(), stack);
                var counters = nativeAmmo(player, stack, weapon.gun(), weapon.data(), weapon.id(), weapon.inventoryFeed());
                if (weapon.inventoryFeed()) {
                    if (counters == null) return null;
                    count = counters.reserve() + (chambered ? 1 : 0);
                }
                return count < 0 ? null : readState(player, stack, weapon, count, chambered, counters);
            } catch (java.lang.reflect.InvocationTargetException modData) {
                if (!unavailableReported) {
                    unavailableReported = true;
                    LogUtils.getLogger().debug("ARGlasses: TaCZ 暂未提供当前枪械的弹药数据", modData);
                }
                return null;
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                failed = true;
                LogUtils.getLogger().warn("ARGlasses: TaCZ ammo display suspended", unavailable);
                return null;
            }
        }
    }
}
