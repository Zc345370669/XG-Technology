package dev.arglasses.vehicle;

import dev.arglasses.compat.OptionalHosts;
import dev.arglasses.client.TickReadouts;
import static dev.arglasses.vehicle.VehicleReading.Kind;
import static dev.arglasses.vehicle.VehicleReading.Feed;
import static dev.arglasses.vehicle.VehicleReading.Role;
import static dev.arglasses.vehicle.VehicleReading.Weapon;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/** 仅绑定发行 JAR 0.8.9.2 的可核对符号。采样只在客户端 tick 读取，渲染期间不做反射。 */
public final class SuperbVehicleAdapter implements VehicleAdapters.Adapter {
    @Override public boolean matches(ResourceLocation id,Entity entity) { return id.getNamespace().equals("superbwarfare"); }
    @Override public VehicleReading read(LocalPlayer player,Entity entity) { return readVehicle(player,entity,true); }
    public static boolean available() { return Hooks.INSTANCE!=null; }

    private record Seat(String type, int index) {}
    private static final TickReadouts<Seat> SEATS = new TickReadouts<>();
    private static final TickReadouts<Aircraft> AIRCRAFT = new TickReadouts<>();

    public record Aircraft(String weapon, Float roll) {}

    static void clearClient() {
        SEATS.clear();
        AIRCRAFT.clear();
    }

    private static Seat seat(LocalPlayer player, Entity mount) {
        return SEATS.read(player.level(), player, player.tickCount, mount, () -> {
            var a = Hooks.INSTANCE;
            if (a == null || !a.vehicle.isInstance(mount) || player.getVehicle() != mount) return null;
            try {
                int index = (int) a.seat.invoke(mount, player);
                return index < 0 ? null : new Seat(((Enum<?>) a.type.invoke(mount)).name(), index);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        });
    }

    /** 当完整接管仪表不可用时保留已有飞行备用读数，包含原生飞艇和无人机。 */
    public static Aircraft aircraft(LocalPlayer player, Entity mount) {
        if (player == null || mount == null || player.getVehicle() != mount
                || mount.isRemoved() || !mount.isAlive()) return null;
        return AIRCRAFT.read(player.level(), player, player.tickCount, mount, () -> {
            var position = seat(player, mount);
            if (position == null || !isAircraft(position.type())) return null;
            var a = Hooks.INSTANCE;
            try {
                if ((boolean) a.wreck.invoke(mount)) return null;
                var reading = VehicleAdapters.read(player, mount);
                Float roll = reading == null ? finite((float) a.roll.invoke(mount)) : reading.roll();
                var name = LegacyAircraft.NAME;
                String weapon = name == null ? null : (String) name.invoke(mount, position.index());
                return new Aircraft(weapon, roll);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        });
    }

    static boolean isAircraft(String type) {
        return switch (type) {
            case "AIRPLANE", "HELICOPTER", "AIRSHIP", "DRONE" -> true;
            default -> false;
        };
    }

    private static final class LegacyAircraft {
        static final Method NAME = name();
        private static Method name() {
            if (!available()) return null;
            try { return Hooks.INSTANCE.vehicle.getMethod("getGunName", int.class); }
            catch (ReflectiveOperationException | LinkageError unavailable) { return null; }
        }
    }

    public static Component modeKey() {
        var key = Keys.FIRE_MODE;
        return key == null ? null : key.getTranslatedKeyMessage();
    }

    private static final class Keys {
        static final net.minecraft.client.KeyMapping FIRE_MODE = bind();
        private static net.minecraft.client.KeyMapping bind() {
            if (Hooks.INSTANCE == null) return null;
            try {
                return (net.minecraft.client.KeyMapping)Hooks.find("init.ModKeyMappings").getField("FIRE_MODE").get(null);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
    }

    /** 按实际座次、当前炮位和宿主 HUD 模式划分驾驶、火控与观察。 */
    public static dev.arglasses.client.optic.OpticPolicy.View opticView(LocalPlayer player) {
        var a = Hooks.INSTANCE;
        var optic = OpticalAccess.INSTANCE;
        if (a == null || optic == null) return null;
        try {
            var mount = player.getVehicle();
            if (a.vehicle.isInstance(mount)) {
                var position = seat(player, mount);
                if (position == null) return null;
                int seat = position.index();
                int selected = (int)a.selected.invoke(mount, seat);
                boolean zoomed = optic.vehicleZoom.getBoolean(null);
                Object gun = selected < 0 ? null : a.byIndex.invoke(mount, seat, selected);
                String sight = gun == null ? "" : (String)a.get.invoke(gun, optic.zoomReticle.get(null));
                var mode = dev.arglasses.client.optic.OpticPolicy.Mode.VEHICLE_DRIVER;
                if (gun != null && (seat != 0 || zoomed)) mode = dev.arglasses.client.optic.OpticPolicy.Mode.VEHICLE_GUNNER;
                if (zoomed && ("@VehicleCommonCannonZooming".equals(sight)
                        || (boolean)optic.nacelle.invoke(null, player)))
                    mode = dev.arglasses.client.optic.OpticPolicy.Mode.TANK_OBSERVER;
                return new dev.arglasses.client.optic.OpticPolicy.View(mode, null, null, true);
            }
            if (optic.handZoom.getBoolean(null) && a.gunItem.isInstance(player.getMainHandItem().getItem()))
                return new dev.arglasses.client.optic.OpticPolicy.View(
                        dev.arglasses.client.optic.OpticPolicy.Mode.SMALL_OPTIC, null, null, true);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            optic.reportOnce(unavailable);
        }
        return null;
    }

    private static final class OpticalAccess {
        private static final OpticalAccess INSTANCE = bind();
        final Field vehicleZoom, handZoom, zoomReticle;
        final Method nacelle;
        private boolean reported;

        private OpticalAccess() throws ReflectiveOperationException {
            var client = Hooks.find("event.ClientEventHandler");
            vehicleZoom = client.getField("zoomVehicle");
            handZoom = client.getField("zoom");
            nacelle = client.getMethod("isNacelleCam", net.minecraft.world.entity.player.Player.class);
            zoomReticle = Hooks.find("data.gun.GunProp").getField("CROSSHAIR_ZOOMING");
        }

        private static OpticalAccess bind() {
            if (Hooks.INSTANCE == null) return null;
            try { return new OpticalAccess(); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                com.mojang.logging.LogUtils.getLogger().warn("ARGlasses could not bind Superb Warfare optic state", unavailable);
                return null;
            }
        }

        void reportOnce(Throwable failure) {
            if (reported) return;
            reported = true;
            com.mojang.logging.LogUtils.getLogger().warn("ARGlasses Superb Warfare optic state unavailable", failure);
        }
    }

    public record Hand(Component name,Weapon data,boolean replace) {}

    public static Hand handheld(LocalPlayer player,ItemStack stack) {
        var a=Hooks.INSTANCE;
        if(a==null || stack.isEmpty() || !a.gunItem.isInstance(stack.getItem())) return null;
        try {
            if (a.vehicle.isInstance(player.getVehicle()) && (boolean)a.banHand.invoke(player.getVehicle(), player)) return null;
            Object data=a.from.invoke(null,stack);
            var result=a.weapon(data,player,stack.getHoverName(),null,false);
            return result==null?null:new Hand(stack.getHoverName(),result.weapon,result.safe);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){return null;}
    }

    static VehicleReading readVehicle(LocalPlayer player,Entity mount,boolean allowStrip) {
        var a=Hooks.INSTANCE;
        if(a==null || !a.vehicle.isInstance(mount) || !mount.isAlive() || mount.isRemoved()) return null;
        try {
            if((boolean)a.wreck.invoke(mount)) return null;
            var position = seat(player, mount);
            if (position == null) return null;
            String type = position.type();
            Kind kind = VehicleReading.classify(type);
            if (kind == Kind.UNKNOWN) return null;
            int seat = position.index();
            Object info=a.seatData.invoke(mount,seat);
            if(info==null) return null;
            List<?> keys=(List<?>)a.weaponKeys.invoke(info);
            boolean driver=seat==0 && mount.getFirstPassenger()==player && !type.equals("ARTILLERY") && !type.equals("DEFENSE");
            Role role=driver?Role.DRIVER:keys.isEmpty()?Role.PASSENGER:
                    type.equals("ARTILLERY")||type.equals("DEFENSE")?Role.OPERATOR:Role.GUNNER;
            int selected=keys.isEmpty()?-1:(int)a.selected.invoke(mount,seat);
            float hp=(float)a.health.invoke(mount), hpMax=(float)a.maxHealth.invoke(mount);
            if(!Float.isFinite(hp) || !Float.isFinite(hpMax) || hp<=0 || hpMax<=0 ||
                    !Double.isFinite(mount.getY()) || !Float.isFinite(mount.getYRot()) || !Float.isFinite(mount.getXRot())) return null;
            var v=mount.getDeltaMovement();
            if(!Double.isFinite(v.lengthSqr()))return null;
            var weapons=new ArrayList<Weapon>(Math.min(keys.size(),9));
            boolean complete=allowStrip && !keys.isEmpty() && keys.size()<=9 && selected>=0 && selected<keys.size()
                    && (boolean)a.banHand.invoke(mount,player);
            if(role!=Role.PASSENGER && keys.size()<=9) for(int i=0;i<keys.size();i++){
                String key=(String)keys.get(i);
                Object data=a.byIndex.invoke(mount,seat,i);
                var fallback = Component.literal(key);
                var weapon = data == null ? null : a.weapon(data, mount, fallback, key, true);
                if (weapon == null) {
                    complete = false;
                    weapons.add(Weapon.unknown(fallback));
                    continue;
                }
                if(i == selected) {
                    int heat = (int)a.weaponHeat.invoke(mount,seat);
                    weapon = new Count(weapon.weapon.withHeat(heat >= 0 ? Math.min(100, heat) : null), weapon.safe);
                }
                weapons.add(weapon.weapon);
                complete &= weapon.safe;
            }
            if(weapons.size()!=keys.size()){weapons.clear();complete=false;}
            if (Boolean.getBoolean("arglasses.vehicleProfile") && mount.tickCount % 80 == 0 && !weapons.isEmpty()) {
                com.mojang.logging.LogUtils.getLogger().info("SBW HUD {} seat={} strip={} feeds={}",
                        mount.getType().getDescriptionId(), seat, complete,
                        weapons.stream().map(w -> w.feed() + ":" + w.ammo()).toList());
            }
            Float roll=kind==Kind.PLANE||kind==Kind.HELICOPTER ? finite((float)a.roll.invoke(mount)):null;
            // 只在存在本座武器时显示炮塔读数。舰船多炮塔保持各自宿主表示。
            Float turret=kind==Kind.GROUND && !weapons.isEmpty()?finite((float)a.turret.invoke(mount,1f)):null;
            int maxEnergy=(boolean)a.hasEnergy.invoke(mount) ? (int)a.maxEnergy.invoke(mount) : 0;
            int rawEnergy=maxEnergy>0?(int)a.energy.invoke(mount):-1;
            Integer energy=rawEnergy>=0 && rawEnergy<=maxEnergy ? rawEnergy : null;
            return new VehicleReading(kind,role,mount.getDisplayName().copy(),seat,selected,hp,hpMax,
                    v.length()*20,mount.getY(),v.y*20,v.dot(net.minecraft.world.phys.Vec3.directionFromRotation(0,mount.getYRot()))*20,(mount.getYRot()%360+360)%360,-mount.getXRot(),roll,turret,
                    energy,maxEnergy>0?maxEnergy:null,weapons,complete);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){return null;}
    }

    public record MountedShot(String weapon, String projectile, dev.arglasses.ballistic.RealtimeIntercept.Launch launch) {}

    /** 只读接入已核对版本的离散运动，并且不创建真实弹丸。 */
    public static MountedShot mountedShot(LocalPlayer player, Entity mount, VehicleReading reading) {
        var base=Hooks.INSTANCE;
        var a=AimAccess.INSTANCE;
        if(base==null || a==null || reading==null || reading.role()==Role.PASSENGER
                || reading.selected()<0 || mount.isInWater()) return null;
        boolean apocalypse=mount.getClass().getName().equals("com.liucodex.doggiesnewvehicle.armored.DnvApocalypseEntity")
                && reading.role()==Role.DRIVER && reading.seat()==0 && reading.selected()==0;
        if (apocalypse && !OptionalHosts.installed("doggiesnewvehicle")) return null;
        if(!apocalypse && !a.knownLaunch.get(mount.getClass())) return null;
        try {
            String key=(String)a.name.invoke(mount,reading.seat());
            Object gun=base.byIndex.invoke(mount,reading.seat(),reading.selected());
            if(key==null || gun==null || (int)base.get.invoke(gun,a.delay.get(null))!=0) return null;
            // DNV 1.20 Apocalypse 主炮经 submitNativeShot 委派给 SBW；
            // 使用 DNV 覆写后的左右炮口矩阵，跳过自定义火箭与导弹。
            if(apocalypse && !key.equals("MainL") && !key.equals("MainR")) return null;
            Object descriptor=base.get.invoke(gun,a.projectile.get(null));
            if(a.customData.get(descriptor)!=null) return null;
            String id=(String)a.projectileId.invoke(descriptor);
            double range=switch(id) {
                case "superbwarfare:projectile", "superbwarfare:cannon_shell", "superbwarfare:small_cannon_shell" -> 256;
                default -> 0;
            };
            if(range==0 || apocalypse && !id.equals("superbwarfare:cannon_shell")) return null;
            var origin=(net.minecraft.world.phys.Vec3)a.origin.invoke(mount,key,1f);
            var bore=(net.minecraft.world.phys.Vec3)a.bore.invoke(mount,key,1f);
            double speed=((Number)base.get.invoke(gun,a.speed.get(null))).floatValue();
            // 此版本的开关改变速度模长，不给弹丸叠加载具速度向量。
            if((boolean)base.get.invoke(gun,a.speedFactor.get(null))) speed=(float)(mount.getRootVehicle().getDeltaMovement().length()*speed);
            double gravity=((Number)base.get.invoke(gun,a.gravity.get(null))).floatValue();
            int ticks=Math.min(96,(int)base.get.invoke(gun,a.life.get(null)));
            var flight=new dev.arglasses.ballistic.RealtimeIntercept.Flight(speed,gravity,1,0,ticks,range);
            if(!flight.valid() || !mount.level().getFluidState(net.minecraft.core.BlockPos.containing(origin)).isEmpty()) return null;
            var launch=new dev.arglasses.ballistic.RealtimeIntercept.Launch(origin,bore,net.minecraft.world.phys.Vec3.ZERO,flight);
            return launch.valid()?new MountedShot(key,id,launch):null;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
            if(Boolean.getBoolean("arglasses.aimProfile") && mount.tickCount%40==0)
                com.mojang.logging.LogUtils.getLogger().info("AR QA launch unavailable",unavailable);
            return null;
        }
    }

    public static Kind kind(Entity entity) {
        var a=Hooks.INSTANCE;
        if(a==null || !a.vehicle.isInstance(entity) || !entity.isAlive() || entity.isRemoved()) return Kind.UNKNOWN;
        try {
            if((boolean)a.wreck.invoke(entity) || (float)a.health.invoke(entity)<=0) return Kind.UNKNOWN;
            return VehicleReading.classify(((Enum<?>)a.type.invoke(entity)).name());
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){return Kind.UNKNOWN;}
    }

    private static final class AimAccess {
        static final AimAccess INSTANCE=bind();
        final Method name,origin,bore,projectileId;
        final Field speed,gravity,life,projectile,speedFactor,delay,customData;
        final ClassValue<Boolean> knownLaunch=new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> type) {
                var base=Hooks.INSTANCE;
                try {
                    // 由宿主专用发射器实现的武器留给原 HUD。
                    return type.getMethod("vehicleShoot",LivingEntity.class,String.class,net.minecraft.world.phys.Vec3.class)
                            .getDeclaringClass()==base.vehicle
                            && type.getMethod("vehicleShoot",LivingEntity.class,String.class,java.util.UUID.class,
                                    net.minecraft.world.phys.Vec3.class).getDeclaringClass()==base.vehicle;
                }catch(ReflectiveOperationException|LinkageError unavailable){return false;}
            }
        };
        AimAccess(Hooks base)throws ReflectiveOperationException {
            Class<?> prop=base.get.getParameterTypes()[0];
            Class<?> info=Hooks.find("data.gun.ProjectileInfo");
            name=LegacyAircraft.NAME;
            if (name == null) throw new NoSuchMethodException("getGunName");
            origin=base.vehicle.getMethod("getShootPos",String.class,float.class);
            bore=base.vehicle.getMethod("getShootVec",String.class,float.class);
            projectileId=info.getMethod("getItemId");
            customData=info.getField("data");
            speed=prop.getField("VELOCITY");
            gravity=prop.getField("GRAVITY");
            life=prop.getField("PROJECTILE_LIFE");
            projectile=prop.getField("PROJECTILE");
            speedFactor=prop.getField("ADD_SHOOTER_DELTA_MOVEMENT");
            delay=prop.getField("SHOOT_DELAY_TIME");
        }
        static AimAccess bind() {
            var base=Hooks.INSTANCE;
            if(base==null)return null;
            try{return new AimAccess(base);}
            catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
                com.mojang.logging.LogUtils.getLogger().warn("ARGlasses: Superb Warfare mounted prediction signatures unavailable",unavailable);
                return null;
            }
        }
    }

    private static Float finite(float value){return Float.isFinite(value)?value:null;}
    private record Count(Weapon weapon,boolean safe) {}

    private static final class Hooks {
        static final Hooks INSTANCE=bind();
        final Class<?> vehicle,gunItem;
        final Method type,seat,seatData,weaponKeys,selected,health,maxHealth,roll,turret,maxEnergy,energy,hasEnergy,weaponHeat,banHand,byIndex,mountAmmo,wreck,
                from,get,consumer,consumerType,backpack,melee,count,hasInfinite,reload,intValue,modeValue,doubleValue;
        final Field mag,consumers,name,ammo,reserve,virtual,timer,mode,icon,heat;

        private Hooks() throws ReflectiveOperationException {
            vehicle=find("entity.vehicle.base.VehicleEntity"); gunItem=find("item.gun.GunItem");
            wreck=vehicle.getMethod("isWreck");
            Class<?> data=find("data.gun.GunData"), prop=find("data.gun.GunProp");
            type=vehicle.getMethod("getVehicleType"); seat=vehicle.getMethod("getSeatIndex",Entity.class);
            seatData=vehicle.getMethod("getSeat",int.class); weaponKeys=seatData.getReturnType().getMethod("weapons");
            selected=vehicle.getMethod("getWeaponIndex",int.class); health=vehicle.getMethod("getHealth");
            maxHealth=vehicle.getMethod("getMaxHealth"); roll=vehicle.getMethod("getRoll"); turret=vehicle.getMethod("getTurretYaw",float.class);
            maxEnergy=vehicle.getMethod("getMaxEnergy"); energy=vehicle.getMethod("getEnergy");
            hasEnergy=vehicle.getMethod("hasEnergyStorage");
            weaponHeat=vehicle.getMethod("getWeaponHeat",int.class);
            banHand=vehicle.getMethod("banHand",LivingEntity.class);
            byIndex=vehicle.getMethod("getGunData",int.class,int.class); mountAmmo=vehicle.getMethod("getAmmoCount",String.class);
            from=data.getMethod("from",ItemStack.class); get=data.getMethod("get",prop);
            mag=prop.getField("MAGAZINE"); consumers=prop.getField("AMMO_CONSUMER"); name=prop.getField("NAME");
            consumer=data.getMethod("selectedAmmoConsumer"); consumerType=consumer.getReturnType().getMethod("getType");
            backpack=data.getMethod("useBackpackAmmo"); melee=data.getMethod("meleeOnly");
            count=data.getMethod("countBackupAmmo",Entity.class); hasInfinite=data.getMethod("hasInfiniteBackupAmmo",Entity.class);
            reload=data.getMethod("reloading");
            ammo=data.getField("ammo"); reserve=data.getField("backupAmmoCount"); virtual=data.getField("virtualAmmo");
            timer=data.getField("shootTimer"); mode=data.getField("fireMode");
            icon=prop.getField("ICON"); heat=data.getField("heat");
            intValue=ammo.getType().getMethod("get"); modeValue=mode.getType().getMethod("get");
            doubleValue=heat.getType().getMethod("get");
        }
        private int number(Field field,Object data)throws ReflectiveOperationException {
            return ((Number)intValue.invoke(field.get(data))).intValue();
        }
        Count weapon(Object data, Entity owner, Component fallback, String key, boolean mounted) throws ReflectiveOperationException {
            if ((boolean)melee.invoke(data)) return null;
            Object type=consumerType.invoke(consumer.invoke(data));
            if (!(type instanceof Enum<?> ammoType)) return null;
            String category = ammoType.name();
            boolean direct = (boolean)backpack.invoke(data);
            boolean energyWeapon = category.equals("ENERGY");
            boolean unlimited = category.equals("INFINITE");
            boolean physical = category.equals("PLAYER_AMMO") || category.equals("ITEM");
            if (!physical && !energyWeapon && !unlimited || energyWeapon && !mounted) {
                if (Boolean.getBoolean("arglasses.vehicleProfile") && owner.tickCount % 80 == 0)
                    com.mojang.logging.LogUtils.getLogger().info("SBW HUD unsupported consumer {} for {}", category, key);
                return null;
            }
            int current = mounted ? (int)mountAmmo.invoke(owner,key)
                    : direct ? (int)count.invoke(data,owner) : number(ammo,data);
            Integer backup = null;
            int capacity = 0;
            Feed feed;
            if (unlimited || current == Integer.MAX_VALUE) {
                feed = Feed.INFINITE;
                current = Integer.MAX_VALUE;
            } else if (energyWeapon) {
                int max = (int)maxEnergy.invoke(owner), stored = (int)energy.invoke(owner);
                if (max <= 0 || stored < 0 || stored > max) return null;
                feed = Feed.ENERGY;
                current = (int)(100L * stored / max);
            } else if (direct) {
                feed = Feed.DIRECT;
            } else {
                feed = Feed.MAGAZINE;
                capacity = (int)get.invoke(data,mag.get(null));
                if (mounted) {
                    int cached = number(reserve,data);
                    backup = cached != 0 ? cached : (int)count.invoke(data,owner);
                } else {
                    backup = (boolean)hasInfinite.invoke(data,owner) ? Integer.MAX_VALUE
                            : (int)count.invoke(data,owner) - number(virtual,data);
                }
            }
            Object fire = modeValue.invoke(mode.get(data));
            String firingMode = fire instanceof Enum<?> e ? e.name() : null;
            Object n = get.invoke(data,name.get(null));
            Component label = mounted && n instanceof String value && !value.isBlank()
                    ? (value.startsWith("weapon.") || value.startsWith("item.") ? Component.translatable(value,"") : Component.literal(value))
                    : fallback;
            Object iconValue = get.invoke(data, icon.get(null));
            double temperature = ((Number)doubleValue.invoke(heat.get(data))).doubleValue();
            Integer heatLevel = Double.isFinite(temperature) && temperature > 0
                    ? Math.round((float)Math.min(100, temperature)) : null;
            int choices = ((List<?>)get.invoke(data,consumers.get(null))).size();
            var weapon = new Weapon(label,current,capacity,backup,Math.max(0,number(timer,data)),
                    (boolean)reload.invoke(data),firingMode,heatLevel,feed,
                    iconValue instanceof ResourceLocation resource ? resource : null, choices);
            return new Count(weapon, weapon.complete());
        }

        private static Class<?> find(String suffix)throws ClassNotFoundException{
            return Class.forName("com.atsuishio.superbwarfare."+suffix,false,SuperbVehicleAdapter.class.getClassLoader());
        }
        private static Hooks bind(){
            if (!OptionalHosts.superb()) return null;
            try{return new Hooks();}
            catch(ReflectiveOperationException|RuntimeException|LinkageError failure){
                com.mojang.logging.LogUtils.getLogger().warn("ARGlasses 无法绑定卓越前线 0.8.9.2 的只读载具数据",failure);
                return null;
            }
        }
    }
}
