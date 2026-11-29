package dev.arglasses.reconbird.module.control;

import dev.arglasses.reconbird.ARReconBird;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/** Invalidate control in the old level even when its entities stop ticking immediately. */
@EventBusSubscriber(modid = ARReconBird.MOD_ID)
public final class BirdOwnerLifecycle {
    private BirdOwnerLifecycle() {}

    @SubscribeEvent
    public static void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            suspend(player.getServer().getLevel(event.getFrom()), player, false);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void playerDied(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) suspend(player.serverLevel(), player, false);
    }

    @SubscribeEvent
    public static void playerLeft(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ServerPlayer current = player.getServer().getPlayerList().getPlayer(player.getUUID());
            if (current == null || current == player) suspend(player.serverLevel(), player, true);
        }
    }

    private static void suspend(ServerLevel level, ServerPlayer owner,boolean logout) {
        if (level == null) return;
        for (var entity : level.getAllEntities()) {
            if (entity instanceof ReconBirdEntity bird && owner.getUUID().equals(bird.getOwnerId())) {
                bird.suspendOwnerControl(logout);
            }
        }
    }
}
