package dev.arglasses.arsenal;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

/** 服务端保护区事件。取消任一检查可拒绝该位置的任务、发射或命中。 */
public final class ArsenalPermission extends Event implements ICancellableEvent {
    public enum Check { START, ORIGIN, IMPACT }
    private final ServerPlayer owner;
    private final BlockPos point;
    private final Check check;

    public ArsenalPermission(ServerPlayer owner, BlockPos point, Check check) {
        this.owner=owner;
        this.point=point.immutable();
        this.check=check;
    }

    public ServerPlayer owner() { return owner; }
    public BlockPos point() { return point; }
    public Check check() { return check; }
}
