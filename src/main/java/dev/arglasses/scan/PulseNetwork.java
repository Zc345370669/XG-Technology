package dev.arglasses.scan;

import dev.arglasses.ARGlasses;
import dev.arglasses.core.smart.PlayerTech;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.upgrade.ScanTiers;
import dev.arglasses.upgrade.UpgradeModule;
import dev.arglasses.upgrade.Upgrades;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** 服务器决定扫描起点与范围。客户端只提交操作类型，不提交世界坐标。 */
public final class PulseNetwork {
    private static final int MIN_INTERVAL = 12;
    private static final WeakHashMap<ServerPlayer, Gate> GATES = new WeakHashMap<>();
    private static Consumer<Reply> receiver = ignored -> {};

    private PulseNetwork() {}
    private static final class Gate { int lastTick = Integer.MIN_VALUE / 2; long sequence; }

    public static int range(Player player) {
        return Math.min(100, ScanTiers.distance(Upgrades.level(player, UpgradeModule.SCAN_DISTANCE))
                + (int)PlayerTech.bonus(player, PlayerTech.Module.SCAN));
    }

    public record Request(boolean directed, long sequence) implements CustomPacketPayload {
        private static final Type<Request> TYPE = new Type<>(ARGlasses.id("pulse_request"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of(
                (b, p) -> { b.writeBoolean(p.directed); b.writeVarLong(p.sequence); },
                b -> new Request(b.readBoolean(), b.readVarLong()));
        @Override public Type<Request> type() { return TYPE; }
    }

    public enum Status { APPROVED, INVALID, COOLDOWN }

    public record Reply(long sequence, Status status, ResourceLocation dimension, Vec3 origin,
                        BlockPos block, Direction face, int radius, int depth) implements CustomPacketPayload {
        private static final Type<Reply> TYPE = new Type<>(ARGlasses.id("pulse_reply_cp4"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Reply> CODEC = StreamCodec.of((b,p) -> {
            b.writeVarLong(p.sequence); b.writeEnum(p.status); b.writeResourceLocation(p.dimension);
            b.writeDouble(p.origin.x); b.writeDouble(p.origin.y); b.writeDouble(p.origin.z);
            b.writeBlockPos(p.block); b.writeEnum(p.face); b.writeVarInt(p.radius); b.writeByte(p.depth);
        }, b -> new Reply(b.readVarLong(), b.readEnum(Status.class), b.readResourceLocation(),
                new Vec3(b.readDouble(), b.readDouble(), b.readDouble()), b.readBlockPos(),
                b.readEnum(Direction.class), Math.clamp(b.readVarInt(), 0, 100),Math.min(6,b.readUnsignedByte())));
        @Override public Type<Reply> type() { return TYPE; }
    }

    public static void bindClient(Consumer<Reply> handler) { receiver = handler; }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE, Request.CODEC, (request, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                Reply reply = authorize(player, request);
                if (reply != null) PacketDistributor.sendToPlayer(player, reply);
            }
        });
        registrar.playToClient(Reply.TYPE, Reply.CODEC, (reply, context) -> receiver.accept(reply));
    }

    /** 同一请求只处理一次。验证射线上各区块已加载后才执行实际碰撞检测。 */
    /**
     * 在服务端从玩家实际位置重算射线、距离、权限与升级能力。
     * @param player 网络上下文中的真实请求者
     * @param req 方向模式与序列号，不接收客户端自报的深度
     * @return 仅本次有效的扫描响应。拒绝响应不得携带地下深度
     */
    private static Reply authorize(ServerPlayer player, Request req) {
        var gate = GATES.computeIfAbsent(player, ignored -> new Gate());
        if (req.sequence <= gate.sequence) return null;
        gate.sequence = req.sequence;
        int tick = player.server.getTickCount();
        if (tick - gate.lastTick < MIN_INTERVAL) return reject(player, req, Status.COOLDOWN);
        gate.lastTick = tick;
        if (!player.isAlive() || player.isSpectator() || player.getCamera() != player
                || player.containerMenu != player.inventoryMenu || !Equipment.canEquip(Equipment.worn(player)))
            return reject(player, req, Status.INVALID);
        int radius = range(player);
        var from = req.directed ? player.getEyePosition() : player.position().add(0,.75,0);
        var to = req.directed ? from.add(player.getLookAngle().scale(radius)) : from.add(0,-2.25,0);
        var world = player.serverLevel();
        var ray = new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player);
        var hit = BlockGetter.traverseBlocks(from,to,ray,(context,pos) -> {
            if (!world.hasChunkAt(pos)) return net.minecraft.world.phys.BlockHitResult.miss(from,Direction.UP,pos.immutable());
            var state=world.getBlockState(pos);
            return world.clipWithInteractionOverride(from,to,pos,context.getBlockShape(state,world,pos),state);
        }, ignored -> null);
        if (hit == null || hit.getType() != HitResult.Type.BLOCK
                || player.position().distanceToSqr(hit.getLocation()) > radius * radius)
            return reject(player, req, Status.INVALID);
        return new Reply(req.sequence, Status.APPROVED, world.dimension().location(), hit.getLocation(),
                hit.getBlockPos(), hit.getDirection(), radius,
                dev.arglasses.arsenal.ArsenalConfig.MINERAL.get()&&player.hasPermissions(2)
                    ?Math.clamp(Upgrades.level(player,UpgradeModule.SCAN_CAPACITY),0,6):0);
    }

    private static Reply reject(ServerPlayer player, Request req, Status status) {
        return new Reply(req.sequence, status, player.level().dimension().location(), Vec3.ZERO, BlockPos.ZERO, Direction.UP, 0,0);
    }
}
