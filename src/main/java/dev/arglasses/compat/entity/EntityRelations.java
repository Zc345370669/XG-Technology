package dev.arglasses.compat.entity;

import com.mojang.logging.LogUtils;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.monster.Enemy;

/** 对可识别的随从提供友方、未知关系。把未经确认的随从留在中立状态。 */
public final class EntityRelations {
    public enum Relation { DEFAULT, FRIEND, NEUTRAL, HOSTILE, UNKNOWN }
    @FunctionalInterface public interface Relationship {
        Relation read(LivingEntity entity,Entity viewer,UUID owner);
    }
    private static final CopyOnWriteArrayList<Relationship> RELATIONSHIPS=new CopyOnWriteArrayList<>();

    /** 返回 DEFAULT 表示让原版规则处理；返回 UNKNOWN 保留来源不明的关系。 */
    public static void registerRelationship(Relationship adapter) { RELATIONSHIPS.addIfAbsent(adapter); }

    public static Relation identify(LivingEntity entity,Entity viewer,UUID owner,Entity camera) {
        if (friendlyTo(entity,viewer,owner)) return Relation.FRIEND;
        if (entity instanceof Mob mob && mob.getTarget()!=null
                && protectedEntity(mob.getTarget(),viewer,owner,camera)) return Relation.HOSTILE;
        if (entity instanceof NeutralMob neutral) {
            UUID angryAt=neutral.getPersistentAngerTarget();
            if (neutral.getRemainingPersistentAngerTime()>0 && angryAt!=null
                    && (angryAt.equals(owner) || (viewer!=null && angryAt.equals(viewer.getUUID()))))
                return Relation.HOSTILE;
        }
        for (var adapter:RELATIONSHIPS) {
            try {
                var result=adapter.read(entity,viewer,owner);
                if (result!=null && result!=Relation.DEFAULT) return result;
            } catch (RuntimeException | LinkageError ex) {
                RELATIONSHIPS.remove(adapter);
                LogUtils.getLogger().warn("Disabled camera relationship adapter",ex);
            }
        }
        var follower=of(entity,viewer,owner);
        if (follower!=Relation.DEFAULT) return follower;
        if (entity instanceof NeutralMob || entity instanceof Player) return Relation.NEUTRAL;
        if (entity instanceof Enemy) return Relation.HOSTILE;
        if (BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getNamespace().equals("minecraft")) return Relation.NEUTRAL;
        return Relation.UNKNOWN;
    }

    private static boolean protectedEntity(LivingEntity target,Entity viewer,UUID owner,Entity camera) {
        return target==viewer || target==camera || target.getUUID().equals(owner) || friendlyTo(target,viewer,owner);
    }

    private static boolean friendlyTo(Entity entity,Entity viewer,UUID owner) {
        return (viewer!=null && viewer.isAlliedTo(entity)) || (entity instanceof OwnableEntity pet && owner!=null
                && owner.equals(pet.getOwnerUUID()));
    }

    private record Provider(String id, Predicate<Entity> reader) {}
    private static final CopyOnWriteArrayList<Provider> FOLLOWERS = new CopyOnWriteArrayList<>();
    private static final ClassValue<Boolean> MAID = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            for (var c=type;c!=null;c=c.getSuperclass())
                if(c.getName().equals("com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid")) return true;
            return false;
        }
    };

    static { registerFollowerType("touhou_little_maid", entity -> MAID.get(entity.getClass())); }
    private EntityRelations() {}

    /** 扩展可以识别其原生附属实体，已安装的宿主类由扩展方检查。 */
    public static void registerFollowerType(String id, Predicate<Entity> reader) {
        FOLLOWERS.add(new Provider(id, reader));
    }

    public static Relation of(Entity entity,Entity viewer,UUID owner) {
        if (entity==null) return Relation.DEFAULT;
        for (var adapter:FOLLOWERS) {
            try {
                if (!adapter.reader().test(entity)) continue;
                if (entity instanceof TamableAnimal animal) {
                    UUID master=animal.getOwnerUUID();
                    if (owner!=null && owner.equals(master)) return Relation.FRIEND;
                }
                return viewer!=null && viewer.isAlliedTo(entity) ? Relation.FRIEND : Relation.NEUTRAL;
            } catch (RuntimeException | LinkageError ex) {
                FOLLOWERS.remove(adapter);
                LogUtils.getLogger().warn("Disabled follower adapter {}",adapter.id(),ex);
            }
        }
        return Relation.DEFAULT;
    }

    public static boolean friendly(Entity entity,Entity player,UUID owner) { return of(entity,player,owner)==Relation.FRIEND; }
    public static boolean hostile(Entity entity,Entity player,UUID owner) { return of(entity,player,owner)==Relation.DEFAULT && entity instanceof Enemy; }
}
