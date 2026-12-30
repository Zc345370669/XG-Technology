package dev.arglasses.compat.structure;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

/** 可选移动结构广义碰撞与地图定位。任何宿主接口变更均保留保守的实体边界。 */
public final class DynamicStructures {
    private record Adapter(String id, Predicate<Entity> provider) {}
    private enum Shape { FREE, BLOCKED, UNAVAILABLE }
    private record Host(Method structure,Method local,Method global,Method colliders,Field bounds,
                        Field size,Field[] coordinates,boolean train) {}
    private static final CopyOnWriteArrayList<Adapter> ADAPTERS = new CopyOnWriteArrayList<>();
    private static final ClassValue<Boolean> CREATE = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            for (var c=type;c!=null;c=c.getSuperclass())
                if (c.getName().equals("com.simibubi.create.content.contraptions.AbstractContraptionEntity")) return true;
            return false;
        }
    };
    private static final ClassValue<java.util.Optional<Host>> TRANSFORMS=new ClassValue<>() {
        @Override protected java.util.Optional<Host> computeValue(Class<?> type) {
            if (!CREATE.get(type)) return java.util.Optional.empty();
            try {
                Method structure=type.getMethod("getContraption");
                Class<?> data=structure.getReturnType();
                Method colliders=data.getMethod("getSimplifiedEntityColliders");
                Class<?> list=colliders.getReturnType();
                String[] names={"centerX","centerY","centerZ","extentsX","extentsY","extentsZ"};
                Field[] fields=new Field[names.length];
                for (int i=0;i<fields.length;i++) fields[i]=list.getField(names[i]);
                return java.util.Optional.of(new Host(structure,type.getMethod("toLocalVector",Vec3.class,float.class),
                        type.getMethod("toGlobalVector",Vec3.class,float.class),colliders,data.getField("bounds"),
                        list.getField("size"),fields,type.getName().contains("CarriageContraption")));
            } catch (ReflectiveOperationException | LinkageError failure) {
                LogUtils.getLogger().warn("Create collision transform unavailable for {}",type.getName());
                return java.util.Optional.empty();
            }
        }
    };
    static { if (ModList.get().isLoaded("create")) register("create",ent -> CREATE.get(ent.getClass())); }
    private DynamicStructures() {}

    public static void register(String id,Predicate<Entity> provider) { ADAPTERS.add(new Adapter(id,provider)); }
    public static boolean active() { return !ADAPTERS.isEmpty(); }
    public static boolean isDynamic(Entity entity) {
        for (var adapter:ADAPTERS) {
            try { if (adapter.provider().test(entity)) return true; }
            catch (RuntimeException | LinkageError ex) {
                ADAPTERS.remove(adapter);
                LogUtils.getLogger().warn("Disabled structure adapter {}",adapter.id(),ex);
            }
        }
        return false;
    }

    public static boolean blocks(Entity moving,AABB sweep) {
        if (!active()) return false;
        return !moving.level().getEntities(moving,sweep.inflate(3.02),e -> isDynamic(e)
                && crosses(e,sweep)).isEmpty();
    }

    /** 用实体前一刻的真实位移保守检查下一刻。旋转和薄型结构仍由宿主碰撞盒决定。 */
    private static boolean crosses(Entity entity,AABB sweep) {
        AABB bounds=entity.getBoundingBox();
        if(bounds.intersects(sweep) && overlaps(entity,sweep)!=Shape.FREE) return true;
        var delta=new Vec3(entity.getX()-entity.xo,entity.getY()-entity.yo,entity.getZ()-entity.zo);
        double speed=delta.lengthSqr();
        if(!Double.isFinite(speed) || speed<.0025 || entity.tickCount<2) return false;
        if(speed>9) delta=delta.scale(3/Math.sqrt(speed));
        if(!bounds.expandTowards(delta).intersects(sweep)) return false;
        for(int step=1;step<=4;step++) {
            Vec3 shift=delta.scale(step*.25);
            if(bounds.move(shift).intersects(sweep) && overlaps(entity,sweep.move(shift.reverse()))!=Shape.FREE) return true;
        }
        return false;
    }

    public static boolean occludes(Entity observer,Vec3 from,Vec3 to) {
        if (!active()) return false;
        var candidates=observer.level().getEntities(observer,new AABB(from,to).inflate(.05),DynamicStructures::isDynamic);
        for (var candidate:candidates) {
            var bounds=candidate.getBoundingBox().inflate(.02);
            if (!bounds.contains(from) && bounds.clip(from,to).isEmpty()) continue;
            int steps=Math.max(1,(int)Math.ceil(from.distanceTo(to)*3));
            for (int i=0;i<steps;i++) {
                var start=from.lerp(to,i/(double)steps);
                var end=from.lerp(to,(i+1d)/steps);
                var section=new AABB(start,end).inflate(.012);
                if (bounds.intersects(section) && overlaps(candidate,section)!=Shape.FREE) return true;
            }
        }
        return false;
    }

    private static Shape overlaps(Entity entity,AABB sweep) {
        var host=TRANSFORMS.get(entity.getClass()).orElse(null);
        if (host==null) return Shape.UNAVAILABLE;
        try {
            Object structure=host.structure().invoke(entity);
            if (structure==null) return Shape.UNAVAILABLE;
            Object list=host.colliders().invoke(structure);
            if (list==null) return Shape.UNAVAILABLE;
            int size=host.size().getInt(list);
            if (size<1 || size>512) return Shape.UNAVAILABLE;
            AABB local=null;
            for (int i=0;i<8;i++) {
                var corner=new Vec3((i&1)==0?sweep.minX:sweep.maxX,(i&2)==0?sweep.minY:sweep.maxY,
                        (i&4)==0?sweep.minZ:sweep.maxZ);
                var transformed=(Vec3)host.local().invoke(entity,corner,1f);
                if (!Double.isFinite(transformed.lengthSqr())) return Shape.UNAVAILABLE;
                var one=new AABB(transformed,transformed);
                local=local==null?one:local.minmax(one);
            }
            double[][] parts=new double[6][];
            for (int i=0;i<6;i++) {
                parts[i]=(double[])host.coordinates()[i].get(list);
                if (parts[i].length<size) return Shape.UNAVAILABLE;
            }
            for (int i=0;i<size;i++) {
                if (local.intersects(parts[0][i]-parts[3][i],parts[1][i]-parts[4][i],parts[2][i]-parts[5][i],
                        parts[0][i]+parts[3][i],parts[1][i]+parts[4][i],parts[2][i]+parts[5][i])) return Shape.BLOCKED;
            }
            return Shape.FREE;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return Shape.UNAVAILABLE;
        }
    }

    public static Vec3 mapPosition(Entity entity) {
        var host=TRANSFORMS.get(entity.getClass()).orElse(null);
        if (host==null) return entity.getBoundingBox().getCenter();
        try {
            Object structure=host.structure().invoke(entity);
            if (structure==null || !(host.bounds().get(structure) instanceof AABB box)) return entity.position();
            var point=(Vec3)host.global().invoke(entity,box.getCenter(),1f);
            if (Double.isFinite(point.lengthSqr())) return point;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            // 实际实体位置是可用的降级路径。
        }
        return entity.position();
    }

    public static boolean train(Entity entity) {
        return TRANSFORMS.get(entity.getClass()).map(Host::train).orElse(false);
    }
}
