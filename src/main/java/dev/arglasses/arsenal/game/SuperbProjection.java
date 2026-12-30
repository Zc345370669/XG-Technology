package dev.arglasses.arsenal.game;

import com.mojang.logging.LogUtils;
import dev.arglasses.ARGlasses;
import dev.arglasses.arsenal.ArsenalMissions;
import dev.arglasses.arsenal.ArsenalPlan;
import dev.arglasses.arsenal.ProjectionAirframe;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/** Calls the host's vehicle GunData and native shell factory without constructing a vehicle. */
@EventBusSubscriber(modid=ARGlasses.ID)
public final class SuperbProjection implements ProjectionAdapter {
    public interface GuardedShell {}
    public static final SuperbProjection INSTANCE=new SuperbProjection();
    public static final ResourceLocation LAV=ResourceLocation.parse("superbwarfare:lav_25");
    public static final ResourceLocation A10=ResourceLocation.parse("superbwarfare:a_10a");
    private static final String SHELL="superbwarfare:small_cannon_shell";
    private static final ThreadLocal<Capture> CAPTURE=new ThreadLocal<>();
    private record Capture(ServerLevel level,Entity owner,String expected,List<Projectile> shells) {}
    private record Recipe(Object source,Object gun,Weapon weapon,double spread) {}
    private final Map<ResourceLocation,Recipe> recipes=new java.util.HashMap<>();
    private boolean reported;

    private SuperbProjection() {}

    @Override public List<ArsenalPlan.Content> catalog(Iterable<ResourceLocation> visibleModels) {
        var result=new ArrayList<ArsenalPlan.Content>(2);
        for (var id:visibleModels) {
            var weapon=weapon(id);
            if (weapon!=null) result.add(weapon.content());
        }
        return List.copyOf(result);
    }

    private static Class<?> host(String name) throws ClassNotFoundException {
        return Class.forName("com.atsuishio.superbwarfare."+name,false,SuperbProjection.class.getClassLoader());
    }

    private Recipe recipe(ResourceLocation id) throws ReflectiveOperationException {
        var profileShape = ProjectionAirframe.find(id);
        if (profileShape == null || !ModList.get().isLoaded("superbwarfare")) return null;
        if (!GuardedShell.class.isAssignableFrom(host("entity.projectile.SmallCannonShellEntity"))) return null;
        Object profile=host("data.vehicle.VehicleData").getMethod("getDefault",String.class).invoke(null,id.toString());
        Object data=((Map<?,?>)profile.getClass().getMethod("weapons").invoke(profile)).get("Cannon");
        if (data==null) return null;
        var existing=recipes.get(id);
        if (existing!=null && existing.source==data) return existing;
        var info=data.getClass().getMethod("projectile").invoke(data);
        if (!SHELL.equals(info.getClass().getMethod("getItemId").invoke(info))) return null;
        // No custom spawn NBT, AI rounds, or alternate projectile factories are admitted.
        if (info.getClass().getField("data").get(info) instanceof com.google.gson.JsonObject json && !json.isEmpty()) return null;
        var item=BuiltInRegistries.ITEM.get(ResourceLocation.parse("superbwarfare:vehicle_gun"));
        if (item==net.minecraft.world.item.Items.AIR) return null;
        var supplierType=Class.forName("kotlin.jvm.functions.Function0",false,SuperbProjection.class.getClassLoader());
        var supplier=Proxy.newProxyInstance(supplierType.getClassLoader(),new Class<?>[]{supplierType},(proxy,method,args)->data);
        Object gun=host("data.gun.GunData").getMethod("from",ItemStack.class,supplierType)
                .invoke(null,new ItemStack(item),supplier);
        var prop=host("data.gun.GunProp");
        var get=gun.getClass().getMethod("get",prop);
        var effective=get.invoke(gun,prop.getField("PROJECTILE").get(null));
        if (!SHELL.equals(effective.getClass().getMethod("getItemId").invoke(effective))) return null;
        int rpm=((Number)get.invoke(gun,prop.getField("RPM").get(null))).intValue();
        double spread=((Number)get.invoke(gun,prop.getField("SPREAD").get(null))).doubleValue();
        if (rpm<1 || !Double.isFinite(spread) || spread<0 || spread>8) return null;
        var weapon=new Weapon(new ArsenalPlan.Content(id,profileShape.type()),
                Math.max(6,(int)Math.ceil(1200d/rpm)),48,1);
        var resolved=new Recipe(data,gun,weapon,spread);
        recipes.put(id,resolved);
        return resolved;
    }

    @Override public Weapon weapon(ResourceLocation id) {
        try {
            var recipe=recipe(id);
            return recipe==null?null:recipe.weapon;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            report(failure);
            return null;
        }
    }

    @Override public List<Projectile> prepare(ServerPlayer owner,ResourceLocation id,Vec3 origin,Vec3 aim,UUID mission,int sequence) {
        if (CAPTURE.get()!=null) return List.of();
        try {
            var config=recipe(id);
            if (config==null) return List.of();
            var gun=host("data.gun.GunData");
            var parameter=host("data.gun.ShootParameters");
            var params=parameter.getConstructor(Entity.class,Entity.class,ServerLevel.class,Vec3.class,Vec3.class,
                    gun,double.class,boolean.class,UUID.class,Vec3.class)
                    .newInstance(null,owner,owner.serverLevel(),origin,aim.subtract(origin).normalize(),config.gun,
                            config.spread,false,null,null);
            var stack=(ItemStack)gun.getField("stack").get(config.gun);
            var capture=new Capture(owner.serverLevel(),owner,SHELL,new ArrayList<>(1));
            CAPTURE.set(capture);
            try {
                stack.getItem().getClass().getMethod("shootBullet",parameter).invoke(stack.getItem(),params);
            } finally {
                CAPTURE.remove();
            }
            var properties=host("entity.projectile.IBulletProperties");
            var result=new ArrayList<Projectile>(1);
            for (var shot:capture.shells) {
                properties.getMethod("setExplosionDestroy",boolean.class).invoke(shot,false);
                shot.getClass().getMethod("antiAir",boolean.class).invoke(shot,false);
                properties.getMethod("setFireLevel",int.class).invoke(shot,0);
                properties.getMethod("setDragonBreath",boolean.class).invoke(shot,false);
                ArsenalMissions.tagNativeShot(shot,mission);
                result.add(shot);
            }
            return List.copyOf(result);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            report(failure);
            return List.of();
        }
    }

    // Only accept the unmodified default SBW 0.8.9.2 entry. Never construct a vehicle or fallback entity.
    private static final String DEFAULT_BOMB="superbwarfare:mk_82";
    private boolean bombReported;
    public static boolean nativeBomb(Projectile p) {
        return p instanceof GuardedShell && DEFAULT_BOMB.equals(BuiltInRegistries.ENTITY_TYPE.getKey(p.getType()).toString());
    }
    public List<Projectile> prepareBomb(ServerPlayer owner,Vec3 point,Vec3 motion,UUID mission) {
        if(CAPTURE.get()!=null || !ModList.get().isLoaded("superbwarfare")) return List.of();
        try {
            var version=ModList.get().getModContainerById("superbwarfare").orElseThrow().getModInfo().getVersion().toString();
            if(!version.equals("0.8.9.2"))return List.of();
            var actual=host("entity.projectile.Mk82Entity");
            if(!GuardedShell.class.isAssignableFrom(actual))return List.of();
            var profile=host("data.vehicle.VehicleData").getMethod("getDefault",String.class).invoke(null,A10.toString());
            Object data=((Map<?,?>)profile.getClass().getMethod("weapons").invoke(profile)).get("Bomb");
            if(data==null)return List.of();
            var info=data.getClass().getMethod("projectile").invoke(data);
            if(!defaultBomb(info))return List.of();
            var item=BuiltInRegistries.ITEM.get(ResourceLocation.parse("superbwarfare:vehicle_gun"));
            if(item==net.minecraft.world.item.Items.AIR)return List.of();
            var supplierType=Class.forName("kotlin.jvm.functions.Function0",false,SuperbProjection.class.getClassLoader());
            var supplier=Proxy.newProxyInstance(supplierType.getClassLoader(),new Class<?>[]{supplierType},(proxy,method,args)->data);
            var gun=host("data.gun.GunData");
            var stack=new ItemStack(item);
            var instance=gun.getMethod("from",ItemStack.class,supplierType).invoke(null,stack,supplier);
            var prop=host("data.gun.GunProp");
            var get=gun.getMethod("get",prop);
            if(!defaultBomb(get.invoke(instance,prop.getField("PROJECTILE").get(null))))return List.of();
            double spread=((Number)get.invoke(instance,prop.getField("SPREAD").get(null))).doubleValue();
            if(!Double.isFinite(spread)||spread<0)return List.of();
            var parameter=host("data.gun.ShootParameters");
            var params=parameter.getConstructor(Entity.class,Entity.class,ServerLevel.class,Vec3.class,Vec3.class,
                    gun,double.class,boolean.class,UUID.class,Vec3.class)
                    .newInstance(null,owner,owner.serverLevel(),point,motion,instance,spread,false,null,null);
            var capture=new Capture(owner.serverLevel(),owner,DEFAULT_BOMB,new ArrayList<>(1));
            CAPTURE.set(capture);
            try {
                item.getClass().getMethod("shootBullet",parameter).invoke(item,params);
            } finally { CAPTURE.remove(); }
            if(capture.shells.size()!=1 || capture.shells.getFirst().getClass()!=actual)
                throw new IllegalStateException("No verified detached native object");
            var shot=capture.shells.getFirst();
            // Block changes are disallowed for all XG projections, even before ExplosionEvent.
            var props=host("entity.projectile.IBulletProperties");
            props.getMethod("setExplosionDestroy",boolean.class).invoke(shot,false);
            if(!Boolean.FALSE.equals(actual.getMethod("hasExplosionDestroy").invoke(shot)))return List.of();
            ArsenalMissions.tagNativeShot(shot,mission);
            return List.of(shot);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            if(!bombReported)LogUtils.getLogger().warn("SBW optional Bomb skipped",failure);
            bombReported=true;
            return List.of();
        }
    }
    private static boolean defaultBomb(Object info) throws ReflectiveOperationException {
        return info!=null && DEFAULT_BOMB.equals(info.getClass().getMethod("getItemId").invoke(info))
            && (!(info.getClass().getField("data").get(info) instanceof com.google.gson.JsonObject json) || json.isEmpty());
    }

    /** Collect the verified synchronous spawn, then let the mission register it with its owner and tag. */
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void captureNativeShell(EntityJoinLevelEvent event) {
        var capture=CAPTURE.get();
        if (capture==null || event.getLevel()!=capture.level) return;
        event.setCanceled(true);
        if (capture.shells.isEmpty() && event.getEntity() instanceof Projectile shot && shot instanceof GuardedShell
                && capture.expected.equals(BuiltInRegistries.ENTITY_TYPE.getKey(shot.getType()).toString()) && shot.getOwner()==capture.owner) {
            capture.shells.add(shot);
        }
    }

    private void report(Throwable failure) {
        if (reported) return;
        reported=true;
        LogUtils.getLogger().warn("Superb Warfare Arsenal adapter unavailable",failure);
    }
}
