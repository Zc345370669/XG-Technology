package dev.arglasses.client.camera;

import dev.arglasses.client.TickReadouts;
import dev.arglasses.client.mixin.ClientEntityAccess;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;

/** 同一只鸟的各观察口共享本地邻域候选，逐个观察口仍独立检查视野、遮挡和目标有效性。 */
public final class ReconContacts {
    private static final TickReadouts<Neighborhood> CONTACTS = new TickReadouts<>();

    private ReconContacts() {}

    private static final class Neighborhood {
        double range = -1;
        AABB origin;
        List<LivingEntity> living = List.of();
    }

    public static List<LivingEntity> nearby(Minecraft client, ReconBirdEntity bird, double range) {
        var level = client.level;
        if (level == null || level != bird.level() || bird.isRemoved()) return List.of();
        var sample = CONTACTS.read(level, client.player, (int) level.getGameTime(), bird, Neighborhood::new);
        var origin = bird.getBoundingBox();
        if (range > sample.range || !origin.equals(sample.origin)) {
            sample.origin = origin;
            sample.range = range;
            sample.living = List.copyOf(level.getEntitiesOfClass(LivingEntity.class, origin.inflate(range)));
        }
        if (range == sample.range) return sample.living;
        var bounds = origin.inflate(range);
        return sample.living.stream().filter(entity -> bounds.intersects(entity.getBoundingBox())).toList();
    }

    public static Entity loaded(ClientLevel level, UUID id) {
        if (level == null || id == null) return null;
        var entity = ((ClientEntityAccess) level).arglasses$entities().get(id);
        return entity == null || entity.isRemoved() ? null : entity;
    }

    public static void clear() { CONTACTS.clear(); }
}
