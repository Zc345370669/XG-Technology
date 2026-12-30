package dev.arglasses.reconbird.module.recon;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.navigation.BirdCommandService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;

/** 侦察查询入口：服务端先核验主人，避免把目标信息暴露给其他玩家。 */
public final class ReconQueryService {
    private ReconQueryService() {}
    public record Snapshot(Vec3 origin, float yaw, float pitch, UUID target,
                           Vec3 targetPosition, int visibleCount, long scanTick) {}
    public static Snapshot snapshot(ServerPlayer player, ReconBirdEntity bird) {
        if (!BirdCommandService.controlAuthorized(player, bird)) return null;
        ReconCameraModule camera = bird.getBirdModules().require("recon_camera", ReconCameraModule.class);
        return new Snapshot(camera.cameraOrigin(bird), camera.cameraYaw(bird), camera.cameraPitch(bird),
                camera.nearestTarget(), camera.lastKnownPosition(), camera.visibleCount(), camera.lastScanTick());
    }
}
