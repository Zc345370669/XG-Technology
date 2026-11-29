package dev.arglasses.display;

import com.mojang.logging.LogUtils;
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
import net.neoforged.fml.ModList;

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
        Tacz.opticPlayer=null;
        Tacz.opticView=null;
        Tacz.opticTick=Integer.MIN_VALUE;
        Tacz.reticlePlayer = null;
        Tacz.reticleStack = ItemStack.EMPTY;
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

    private static final class Tacz {
        private static final Method GUN, COUNT, CHAMBER, INVENTORY, ID, INDEX, DATA, BOLT;
        private static boolean failed, unavailableReported;
        private record State(Method operator,Method aiming,Method reload,Method state,Method reloading,
                             Method mode,Method zoom,Method cooldown) {}
        private static State stateApi() {
            var mod=ModList.get().getModContainerById("tacz");
            if(mod.isEmpty() || !mod.get().getModInfo().getVersion().toString().equals("1.2.0"))return null;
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
        private static LocalPlayer opticPlayer;
        private static int opticTick=Integer.MIN_VALUE;
        private static Optic opticView;
        private static LocalPlayer reticlePlayer;
        private static ItemStack reticleStack = ItemStack.EMPTY;
        private static int reticleTick = Integer.MIN_VALUE;
        private static Reticle reticleState = Reticle.UNAVAILABLE;

        private static Reticle reticle(LocalPlayer player) {
            if (STATE == null || GUN == null) return Reticle.UNAVAILABLE;
            var stack = player.getMainHandItem();
            if (player == reticlePlayer && stack == reticleStack && player.tickCount == reticleTick) return reticleState;
            reticlePlayer = player;
            reticleStack = stack;
            reticleTick = player.tickCount;
            reticleState = Reticle.UNAVAILABLE;
            try {
                if (GUN.invoke(null, stack) == null) return reticleState;
                var operator = STATE.operator.invoke(null, player);
                var reload = STATE.reload.invoke(operator);
                if ((boolean) STATE.aiming.invoke(operator) || LocalAim.active(player)) reticleState = Reticle.ADS;
                else if (reload != null) reticleState = (boolean) STATE.reloading.invoke(STATE.state.invoke(reload))
                        ? Reticle.RELOAD : Reticle.HIP;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
            return reticleState;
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
            if (STATE==null) return null;
            try {
                var loader=WeaponReadout.class.getClassLoader();
                var gun=Class.forName("com.tacz.guns.api.item.IGun",false,loader);
                var data=Class.forName("com.tacz.guns.resource.pojo.data.gun.GunData",false,loader);
                var attachments=Class.forName("com.tacz.guns.util.AttachmentDataUtils",false,loader);
                var ammo=Class.forName("com.tacz.guns.client.gameplay.ClientAmmoCount",false,loader);
                return new Counts(attachments.getMethod("getAmmoCountWithAttachment",ItemStack.class,data),
                        ammo.getMethod("getCached",LocalPlayer.class,ItemStack.class,gun));
            } catch (ReflectiveOperationException | LinkageError unavailable) { return null; }
        }

        private static Optic optic(LocalPlayer player) {
            if (player==null || STATE==null || GUN==null) return null;
            if (player==opticPlayer && opticTick==player.tickCount) return opticView;
            opticPlayer=player;
            opticTick=player.tickCount;
            opticView=null;
            try {
                var stack=player.getMainHandItem();
                var gun=GUN.invoke(null,stack);
                if (gun==null || !(boolean)STATE.aiming.invoke(STATE.operator.invoke(null,player))) return null;
                float zoom=(float)STATE.zoom.invoke(gun,stack);
                if (Float.isFinite(zoom) && zoom>0) opticView=new Optic(zoom);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
            return opticView;
        }

        private static NativeAmmo nativeAmmo(LocalPlayer player, ItemStack stack,Object gun,Object data,
                                              ResourceLocation weapon, boolean inventoryFeed) {
            if (COUNTS==null) return null;
            try {
                // 直供枪械使用库存池，原厂枪包可以完全不声明弹匣容量。
                int cap=inventoryFeed ? 0 : (int)COUNTS.capacity.invoke(null,stack,data);
                int reserve=(int)COUNTS.reserve.invoke(null,player,stack,gun);
                if (inventoryFeed ? reserve<0 : cap<=0) return null;
                return new NativeAmmo(weapon,cap,reserve);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { return null; }
        }

        static {
            Method gun = null, count = null, chamber = null, inventory = null, id = null, index = null, data = null, bolt = null;
            if (ModList.get().isLoaded("tacz")) {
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

        private static Ammo readState(LocalPlayer player,ItemStack stack,Object gun,int count,boolean loaded,NativeAmmo counters) {
            if(STATE!=null)try {
                var operator=STATE.operator.invoke(null,player);
                var fire=STATE.mode.invoke(gun,stack);
                String mode=fire instanceof Enum<?> value?value.name():null;
                boolean aimed=(boolean)STATE.aiming.invoke(operator);
                var reload=STATE.reload.invoke(operator);
                boolean reloading=reload!=null&&(boolean)STATE.reloading.invoke(STATE.state.invoke(reload));
                float zoom=(float)STATE.zoom.invoke(gun,stack);
                return new Ammo(count,loaded,true,mode,reloading,aimed,Float.isFinite(zoom)&&zoom>0?zoom:1,
                        (long)STATE.cooldown.invoke(operator)>0,counters);
            } catch(ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
            return new Ammo(count,loaded,true);
        }

        private static Ammo read(LocalPlayer player, ItemStack stack) {
            if (GUN == null || COUNT == null || CHAMBER == null || INVENTORY == null || ID == null
                    || INDEX == null || DATA == null || BOLT == null || failed || stack.isEmpty()) return null;
            try {
                Object gun = GUN.invoke(null, stack);
                if (gun == null) return null;
                Object id = ID.invoke(gun, stack);
                if (!(id instanceof ResourceLocation weapon)) return null;
                var index = (Optional<?>)INDEX.invoke(null, id);
                if (index.isEmpty()) return null;
                Object data=DATA.invoke(index.get());
                Object bolt = BOLT.invoke(data);
                if (!(bolt instanceof Enum<?> kind)) return null;
                boolean chambered = !kind.name().equals("OPEN_BOLT") && (boolean)CHAMBER.invoke(gun, stack);
                int count = (int)COUNT.invoke(gun, stack);
                boolean inventoryFeed = (boolean)INVENTORY.invoke(gun, stack);
                var counters = nativeAmmo(player, stack, gun, data, weapon, inventoryFeed);
                if (inventoryFeed) {
                    if (counters == null) return null;
                    count = counters.reserve() + (chambered ? 1 : 0);
                }
                return count<0?null:readState(player,stack,gun,count,chambered,counters);
            } catch (java.lang.reflect.InvocationTargetException modData) {
                if (!unavailableReported) {
                    unavailableReported = true;
                    LogUtils.getLogger().debug("ARGlasses: TaCZ 暂未提供当前枪械的弹药数据", modData);
                }
                return null;
            } catch (ReflectiveOperationException | LinkageError e) {
                failed = true;
                LogUtils.getLogger().warn("ARGlasses: TaCZ ammo display suspended", e);
                return null;
            }
        }
    }
}
