package dev.arglasses.vehicle;

import com.mojang.logging.LogUtils;
import dev.arglasses.weapon.WeaponCapabilities.Charge;
import dev.arglasses.weapon.WeaponCapabilities.ChargePhase;
import dev.arglasses.weapon.WeaponCapabilities.Heat;
import dev.arglasses.weapon.WeaponCapabilities.Sample;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/** 0.8.9.2 的可选读数。热量、供弹与车辆蓄力从各自宿主字段读取。 */
public final class SuperbWeaponEffects {
    private static Entity chargingMount;
    private static long chargingSeat, cycle;
    private static float priorRatio;
    private static int priorEnergy;

    private SuperbWeaponEffects() {}

    public static Sample read(LivingEntity player, ItemStack stack, Entity mount, long seat) {
        var api = Binding.INSTANCE;
        if (mount != chargingMount || seat != chargingSeat) {
            chargingMount = mount;
            chargingSeat = seat;
            resetCharge();
        }
        if (api == null) return Sample.EMPTY;
        try {
            Object gun = null;
            boolean mounted = api.vehicle.isInstance(mount);
            if (mounted) gun = api.getMounted.invoke(mount, player);
            if (gun == null && api.hand.isInstance(stack.getItem())
                    && (!mounted || !Boolean.TRUE.equals(api.banHand.invoke(mount, player)))) {
                gun = api.from.invoke(null, stack);
                mounted = false;
            }
            if (gun == null) {
                resetCharge();
                return Sample.EMPTY;
            }
            var heat = api.safeHeat(gun);
            return new Sample(heat, mounted ? api.readCharge(mount, gun) : api.readHandCharge(gun, heat));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            resetCharge();
            if (!api.reported) {
                api.reported = true;
                LogUtils.getLogger().warn("ARGlasses could not read Superb Warfare weapon effects", error);
            }
            return Sample.EMPTY;
        }
    }

    private static void resetCharge() {
        priorRatio = 0;
        priorEnergy = -1;
    }

    private static final class Binding {
        private static final String PREFIX = "com.atsuishio.superbwarfare.";
        static final Binding INSTANCE = bind();
        final Class<?> hand, vehicle;
        final Method from, getMounted, banHand, get, heatValue, lockedValue;
        final Field perShot, heat, locked;
        final ChargeBinding chargeApi;
        final HandChargeBinding handCharge;
        boolean reported, heatReported;

        Binding() throws ReflectiveOperationException {
            Class<?> gun = type("data.gun.GunData"), prop = type("data.gun.GunProp");
            hand = type("item.gun.GunItem");
            vehicle = type("entity.vehicle.base.VehicleEntity");
            from = gun.getMethod("from", ItemStack.class);
            getMounted = vehicle.getMethod("getGunData", Entity.class);
            banHand = vehicle.getMethod("banHand", LivingEntity.class);
            get = gun.getMethod("get", prop);
            heat = gun.getField("heat");
            heatValue = heat.getType().getMethod("get");
            locked = gun.getField("overHeat");
            lockedValue = locked.getType().getMethod("get");
            perShot = prop.getField("HEAT_PER_SHOOT");
            chargeApi = ChargeBinding.bind(vehicle, prop);
            handCharge = HandChargeBinding.bind(gun, prop);
        }

        Heat safeHeat(Object gun) {
            try { return readHeat(gun); }
            catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                if (!heatReported) {
                    heatReported = true;
                    LogUtils.getLogger().warn("ARGlasses could not read Superb Warfare heat", error);
                }
                return null;
            }
        }

        Heat readHeat(Object gun) throws ReflectiveOperationException {
            double gain = ((Number)get.invoke(gun, perShot.get(null))).doubleValue();
            double value = ((Number)heatValue.invoke(heat.get(gun))).doubleValue();
            if (!Double.isFinite(gain) || gain <= 0 || !Double.isFinite(value) || value < 0) return null;
            return new Heat((float)Math.clamp(value / 100, 0, 1), Boolean.TRUE.equals(lockedValue.invoke(locked.get(gun))));
        }

        Charge readCharge(Entity owner, Object gun) {
            if (chargeApi == null || !chargeApi.implementation.isInstance(owner)) return null;
            try {
                // 宿主自身用射线发射机制选择同步蓄力；确认当前炮位就是实际充能的炮。
                if (chargeApi.getMain.invoke(owner, "Main") != gun) return null;
                Object projectile = get.invoke(gun, chargeApi.projectile.get(null));
                if (!(chargeApi.projectileId.invoke(projectile) instanceof String id) || !id.strip().equalsIgnoreCase("ray")) return null;
                float ratio = ((Number)chargeApi.progress.invoke(owner)).floatValue();
                int energy = ((Number)chargeApi.energy.invoke(owner)).intValue();
                int cost = ((Number)get.invoke(gun, chargeApi.cost.get(null))).intValue();
                if (!Float.isFinite(ratio) || ratio < 0 || ratio > 1 || energy < 0) return null;
                if (priorRatio == 0 && ratio > 0) cycle++;
                ChargePhase phase;
                if (ratio == 1) phase = ChargePhase.HELD;
                else if (priorRatio == 1 && ratio < priorRatio && cost > 0 && priorEnergy - (long)energy >= cost)
                    phase = ChargePhase.FIRED;
                else if (ratio == 0) phase = priorRatio > 0 ? ChargePhase.CANCELED : ChargePhase.IDLE;
                else phase = ChargePhase.CHARGING;
                priorRatio = ratio;
                priorEnergy = energy;
                return new Charge(ratio, phase, cycle);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                resetCharge();
                if (!chargeApi.reported) {
                    chargeApi.reported = true;
                    LogUtils.getLogger().warn("ARGlasses could not read Superb Warfare charge", error);
                }
                return null;
            }
        }

        Charge readHandCharge(Object gun, Heat heat) {
            if (handCharge == null) return null;
            try { return handCharge.read(this, gun, heat); }
            catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                if (!handCharge.reported) {
                    handCharge.reported = true;
                    LogUtils.getLogger().warn("ARGlasses could not read Superb Warfare held charge", error);
                }
                return null;
            }
        }

        static Class<?> type(String name) throws ClassNotFoundException {
            return Class.forName(PREFIX + name, false, SuperbWeaponEffects.class.getClassLoader());
        }

        static Binding bind() {
            var mod = ModList.get().getModContainerById("superbwarfare");
            if (mod.isEmpty() || !mod.get().getModInfo().getVersion().toString().equals("0.8.9.2")) return null;
            try { return new Binding(); }
            catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                LogUtils.getLogger().warn("ARGlasses could not bind Superb Warfare weapon effects", error);
                return null;
            }
        }
    }

    /** 读取宿主射击门槛和本地宿主进度。仅在宿主声明发射后清空进度时启用。 */
    private static final class HandChargeBinding {
        final Field operating, ticks, dataTag, delay, clearOnFire;
        final Method reloading;
        UUID observed;
        int lastDelay;
        long serial;
        float lastRatio, lastHeat;
        boolean reported;

        HandChargeBinding(Class<?> gun, Class<?> prop) throws ReflectiveOperationException {
            Class<?> client = Binding.type("event.ClientEventHandler");
            operating = client.getField("lastOperatingGunUUID");
            ticks = client.getField("holdingFireKeyTicks");
            dataTag = gun.getField("gunDataTag");
            delay = prop.getField("SHOOT_DELAY");
            clearOnFire = prop.getField("CLEAR_HOLD_PROGRESS_AFTER_SHOOT");
            reloading = gun.getMethod("reloading");
        }

        Charge read(Binding api, Object gun, Heat heat) throws ReflectiveOperationException {
            int required = ((Number)api.get.invoke(gun, delay.get(null))).intValue();
            if (required <= 0 || !Boolean.TRUE.equals(api.get.invoke(gun, clearOnFire.get(null)))) return null;
            var tag = (CompoundTag)dataTag.get(gun);
            if (!(operating.get(null) instanceof UUID current) || !tag.hasUUID("UUID") || !current.equals(tag.getUUID("UUID")))
                return null;
            float temperature = heat == null ? -1 : heat.ratio();
            if (!current.equals(observed) || required != lastDelay) {
                observed = current;
                lastDelay = required;
                lastRatio = 0;
                lastHeat = temperature;
                serial++;
            }
            boolean reload = Boolean.TRUE.equals(reloading.invoke(gun));
            float ratio = reload ? 0 : Math.clamp(ticks.getInt(null) / (float)required, 0, 1);
            ChargePhase phase;
            // 同一枪、同一射击模式下，宿主填至门槛后清空，且真实热量上升，才认定释放。
            if (!reload && ratio == 0 && lastRatio >= 1f - 1f / required && lastHeat >= 0 && temperature > lastHeat) {
                phase = ChargePhase.FIRED;
                ratio = 1;
            } else if (ratio == 0) {
                phase = lastRatio > 0 ? ChargePhase.CANCELED : ChargePhase.IDLE;
            } else {
                if (lastRatio == 0) serial++;
                phase = ratio == 1 ? ChargePhase.HELD : ChargePhase.CHARGING;
            }
            lastRatio = phase == ChargePhase.FIRED ? 0 : ratio;
            lastHeat = temperature;
            return new Charge(ratio, phase, serial);
        }

        static HandChargeBinding bind(Class<?> gun, Class<?> prop) {
            try { return new HandChargeBinding(gun, prop); }
            catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                LogUtils.getLogger().warn("ARGlasses could not bind Superb Warfare held charge", error);
                return null;
            }
        }
    }

    private static final class ChargeBinding {
        final Class<?> implementation;
        final Method getMain, projectileId, progress, energy;
        final Field projectile, cost;
        boolean reported;

        ChargeBinding(Class<?> vehicle, Class<?> prop) throws ReflectiveOperationException {
            implementation = Binding.type("entity.vehicle.AnnihilatorEntity");
            getMain = vehicle.getMethod("getGunData", String.class);
            projectile = prop.getField("PROJECTILE");
            cost = prop.getField("AMMO_COST_PER_SHOOT");
            projectileId = Binding.type("data.gun.ProjectileInfo").getMethod("getId");
            progress = vehicle.getMethod("getChargeProgress");
            energy = vehicle.getMethod("getEnergy");
        }

        static ChargeBinding bind(Class<?> vehicle, Class<?> prop) {
            try { return new ChargeBinding(vehicle, prop); }
            catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                LogUtils.getLogger().warn("ARGlasses could not bind Superb Warfare charge", error);
                return null;
            }
        }
    }
}
