package dev.arglasses.arsenal.game;

import com.mojang.logging.LogUtils;
import dev.arglasses.arsenal.ArsenalPlan;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.joml.Vector2d;

/** 通过 TaCZ 自身的枪包索引、配件缓存和动能弹构造器工作，专用服务端不解析客户端显示类。 */
public final class TaczProjection implements ProjectionAdapter {
    public static final TaczProjection INSTANCE = new TaczProjection();

    /** 只有加载了经审查的碰撞钩子才接受真实弹丸。 */
    public interface GuardedBullet {
        boolean arglasses$prepareOrigin(Vec3 origin);
    }

    private Api api;
    private boolean probed;
    private int failures;

    private record Api(Method lookup, Method data, Method bullet, Method type, Method pojo, Method display,
                       Method ammo, Method script, Method rpm, Method heat, Method amount, Method life,
                       Method explosion, Method isExplosive, Method ignite, Method ignitesEntity, Method ignitesBlock,
                       Method tracer, Method tracerInterval, Method factory, Method id, Method build,
                       Constructor<?> cache, Method evaluate, Method cacheValue, Object speedKey, Object spreadKey,
                       Object rangeKey, Object aimMode, Method fromOwner, Method getCache, Method setCache,
                       Constructor<?> projectile, Method shoot, Method shotgun) {
        static Api load() throws ReflectiveOperationException {
            Class<?> bulletEntity=host("entity.EntityKineticBullet");
            if (!GuardedBullet.class.isAssignableFrom(bulletEntity)) throw new IllegalStateException("Native impact guard missing");
            Class<?> index=host("resource.index.CommonGunIndex"), gun=host("resource.pojo.data.gun.GunData");
            Class<?> bullet=host("resource.pojo.data.gun.BulletData"), operator=host("api.entity.IGunOperator");
            Class<?> cache=host("resource.modifier.AttachmentCacheProperty"), property=host("api.GunProperty");
            Class<?> props=host("api.GunProperties"), spread=host("resource.pojo.data.gun.InaccuracyType");
            Class<?> builder=host("api.item.builder.GunItemBuilder");
            return new Api(host("api.TimelessAPI").getMethod("getCommonGunIndex",ResourceLocation.class),
                    index.getMethod("getGunData"),index.getMethod("getBulletData"),index.getMethod("getType"),
                    index.getMethod("getPojo"),host("resource.pojo.GunIndexPOJO").getMethod("getDisplay"),
                    gun.getMethod("getAmmoId"),gun.getMethod("getScript"),gun.getMethod("getRoundsPerMinute"),
                    gun.getMethod("hasHeatData"),bullet.getMethod("getBulletAmount"),bullet.getMethod("getLifeSecond"),
                    bullet.getMethod("getExplosionData"),host("resource.pojo.data.gun.ExplosionData").getMethod("isExplode"),
                    bullet.getMethod("getIgnite"),host("resource.pojo.data.gun.Ignite").getMethod("isIgniteEntity"),
                    host("resource.pojo.data.gun.Ignite").getMethod("isIgniteBlock"),bullet.getMethod("hasTracerAmmo"),
                    bullet.getMethod("getTracerCountInterval"),builder.getMethod("create"),builder.getMethod("setId",ResourceLocation.class),
                    builder.getMethod("build",HolderLookup.Provider.class),cache.getConstructor(),
                    cache.getMethod("eval",ItemStack.class,gun),cache.getMethod("getCache",property),
                    props.getField("AMMO_SPEED").get(null),props.getField("INACCURACY").get(null),
                    props.getField("EFFECTIVE_RANGE").get(null),spread.getField("AIM").get(null),
                    operator.getMethod("fromLivingEntity",LivingEntity.class),operator.getMethod("getCacheProperty"),
                    operator.getMethod("updateCacheProperty",cache),bulletEntity.getConstructor(Level.class,LivingEntity.class,
                    ItemStack.class,ResourceLocation.class,ResourceLocation.class,ResourceLocation.class,
                    boolean.class,gun,bullet),bulletEntity.getMethod("shoot",double.class,double.class,float.class,Vector2d.class),
                    bulletEntity.getMethod("applyShotgunDamageSpread",int.class));
        }
    }

    private record NativeWeapon(Weapon weapon,Object gun,Object bullet,ResourceLocation ammo,ResourceLocation display) {}
    private TaczProjection() {}

    private static Class<?> host(String name) throws ClassNotFoundException {
        return Class.forName("com.tacz.guns."+name,false,TaczProjection.class.getClassLoader());
    }

    private Api api() {
        if (!probed) {
            probed=true;
            if (ModList.get().isLoaded("tacz")) {
                try { api=Api.load(); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError failure) { report(failure); }
            }
        }
        return api;
    }

    private void report(Throwable failure) {
        if (failures++<3) LogUtils.getLogger().warn("Arsenal TaCZ capability unavailable: {}",failure.toString());
    }

    private NativeWeapon resolve(Api access,ResourceLocation id) throws ReflectiveOperationException {
        var index=((Optional<?>)access.lookup.invoke(null,id)).orElse(null);
        if (index==null) return null;
        var gun=access.data.invoke(index);
        var bullet=access.bullet.invoke(index);
        if (gun==null || bullet==null || (boolean)access.heat.invoke(gun)) return null;
        var script=(ResourceLocation)access.script.invoke(gun);
        if (script!=null && !reloadOnly(script,index)) return null;
        var explosion=access.explosion.invoke(bullet);
        var ignite=access.ignite.invoke(bullet);
        if ((explosion!=null && (boolean)access.isExplosive.invoke(explosion))
                || (ignite!=null && ((boolean)access.ignitesEntity.invoke(ignite) || (boolean)access.ignitesBlock.invoke(ignite)))) return null;
        int count=(int)access.amount.invoke(bullet), rpm=(int)access.rpm.invoke(gun);
        float life=(float)access.life.invoke(bullet);
        if (count<1 || count>16 || rpm<1 || !Float.isFinite(life) || life<=0) return null;
        var ammo=(ResourceLocation)access.ammo.invoke(gun);
        var display=(ResourceLocation)access.display.invoke(access.pojo.invoke(index));
        if (ammo==null || display==null) return null;
        var category=switch ((String)access.type.invoke(index)) {
            case "mg", "machine_gun", "sniper", "shotgun" -> ArsenalPlan.Type.HEAVY;
            case "pistol", "smg", "rifle" -> ArsenalPlan.Type.LIGHT;
            default -> null;
        };
        if (category==null) return null;
        // 任务自身的节流上限与原枪射速一起生效，禁止一批投影每刻持续扫描。
        int cooldown=Math.max(4,(int)Math.ceil(1200d/rpm));
        return new NativeWeapon(new Weapon(new ArsenalPlan.Content(id,category),cooldown,36,count),gun,bullet,ammo,display);
    }

    /** 已审查的宿主脚本仅扩充换弹。检查实载脚本导出，枪包覆盖后仍需满足该边界。 */
    private static boolean reloadOnly(ResourceLocation script,Object index) throws ReflectiveOperationException {
        if (!script.equals(ResourceLocation.fromNamespaceAndPath("tacz","xmag_reload_logic"))) return false;
        var lua=index.getClass().getMethod("getScript").invoke(index);
        if (lua==null) return false;
        var keys=(Object[])lua.getClass().getMethod("keys").invoke(lua);
        for (var key:keys) {
            if (!key.toString().equals("start_reload") && !key.toString().equals("tick_reload")) return false;
        }
        return keys.length==2;
    }

    @Override public List<ArsenalPlan.Content> catalog(Iterable<ResourceLocation> visibleModels) {
        var result=new ArrayList<ArsenalPlan.Content>();
        for (var id:visibleModels) {
            var weapon=weapon(id);
            if (weapon!=null) result.add(weapon.content());
        }
        return List.copyOf(result);
    }

    @Override public Weapon weapon(ResourceLocation id) {
        var access=api();
        if (access==null) return null;
        try {
            var nativeWeapon=resolve(access,id);
            return nativeWeapon==null ? null : nativeWeapon.weapon;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            report(failure);
            return null;
        }
    }

    @Override public List<Projectile> prepare(ServerPlayer owner,ResourceLocation id,Vec3 origin,Vec3 aim,UUID mission,int sequence) {
        var access=api();
        if (access==null) return List.of();
        try {
            var weapon=resolve(access,id);
            if (weapon==null) return List.of();
            var builder=access.id.invoke(access.factory.invoke(null),id);
            var gun=(ItemStack)access.build.invoke(builder,owner.registryAccess());
            if (gun.isEmpty()) return List.of();
            var cache=access.cache.newInstance();
            access.evaluate.invoke(cache,gun,weapon.gun);
            float speed=((Number)access.cacheValue.invoke(cache,access.speedKey)).floatValue()/20;
            float range=((Number)access.cacheValue.invoke(cache,access.rangeKey)).floatValue();
            var spread=(java.util.Map<?,?>)access.cacheValue.invoke(cache,access.spreadKey);
            float inaccuracy=((Number)spread.get(access.aimMode)).floatValue();
            if (!Float.isFinite(speed) || speed<=0 || !Float.isFinite(range) || range<=0
                    || !Float.isFinite(inaccuracy) || inaccuracy<0 || aim.distanceToSqr(origin)>range*range) return List.of();
            Vec3 delta=aim.subtract(origin);
            double pitch=-Math.toDegrees(Math.atan2(delta.y,delta.horizontalDistance()));
            double yaw=Math.toDegrees(Math.atan2(-delta.x,delta.z));
            var operator=access.fromOwner.invoke(null,owner);
            var previous=access.getCache.invoke(operator);
            boolean tracer=(boolean)access.tracer.invoke(weapon.bullet);
            int period=Math.max(1,(int)access.tracerInterval.invoke(weapon.bullet));
            var shots=new ArrayList<Projectile>(weapon.weapon.pellets());
            // 宿主构造器从射手读取缓存。只在同步构造期间临时使用独立缓存，不修改手持物品或射击状态。
            access.setCache.invoke(operator,cache);
            try {
                for (int pellet=0;pellet<weapon.weapon.pellets();pellet++) {
                    var shot=(Projectile)access.projectile.newInstance(owner.serverLevel(),owner,gun,weapon.ammo,id,
                            weapon.display,tracer && (sequence+pellet)%period==0,weapon.gun,weapon.bullet);
                    access.shotgun.invoke(shot,weapon.weapon.pellets());
                    if (!((GuardedBullet)shot).arglasses$prepareOrigin(origin)) return List.of();
                    shot.setPos(origin);
                    shot.getPersistentData().putUUID("XGArsenalMission",mission);
                    double angle=owner.getRandom().nextDouble()*Math.TAU;
                    double deviation=Math.sqrt(owner.getRandom().nextDouble())*inaccuracy;
                    access.shoot.invoke(shot,pitch,yaw,speed,new Vector2d(Math.cos(angle)*deviation,Math.sin(angle)*deviation));
                    shots.add(shot);
                }
            } finally {
                access.setCache.invoke(operator,previous);
            }
            return shots;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            report(failure);
            return List.of();
        }
    }
}
