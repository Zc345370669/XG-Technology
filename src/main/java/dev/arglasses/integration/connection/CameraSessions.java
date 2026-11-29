package dev.arglasses.integration.connection;

import dev.arglasses.ARGlasses;
import dev.arglasses.core.permission.DeviceAccess;
import dev.arglasses.core.permission.DevicePermission;
import dev.arglasses.core.persistence.DeviceDirectory;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.integration.targetsharing.SharedTarget;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 全息观察会话。服务端授权并在状态改变时同步，客户端从已加载区块渲染。
 * 观看租约与原有遥控租约独立，因此多名观察者可以同时观看。
 */
public final class CameraSessions {
    public static final UUID NO_DEVICE = new UUID(0, 0);
    private static final String SELECTION = "arglasses_camera_selection";
    private static final int LEASE_TICKS = 60;
    private static final int VIEW_DISTANCE_SQR = 128 * 128;
    private static final Map<ServerPlayer, Lease> LEASES = new WeakHashMap<>();
    private static Consumer<State> receiver = ignored -> {};
    private static Consumer<SharedTarget> detection = ignored -> {};

    private CameraSessions() {}

    public enum Status { DISCONNECTED, CONNECTING, ACTIVE, PAUSED_DIMENSION, UNLOADED, OUT_OF_RANGE, DENIED, TIMEOUT }
    private record Lease(long lastRequest, State state, UUID target) {}

    /** UUID 是候选索引，服务端会重新验证设备、装备、距离和授权。 */
    public record Request(UUID candidate, boolean viewing, boolean initial) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ARGlasses.id("camera_session"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of(
                (buf, msg) -> { buf.writeUUID(msg.candidate); buf.writeBoolean(msg.viewing); buf.writeBoolean(msg.initial); },
                buf -> new Request(buf.readUUID(), buf.readBoolean(), buf.readBoolean()));
        @Override public Type<Request> type() { return TYPE; }
    }

    /** ACTIVE 表示具有查看资格，渲染仍须核对客户端维度和实体 UUID。 */
    public record State(Status status, UUID device, int entityId) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(ARGlasses.id("camera_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of(
                (buf, msg) -> { buf.writeEnum(msg.status); buf.writeUUID(msg.device); buf.writeVarInt(msg.entityId); },
                buf -> new State(buf.readEnum(Status.class), buf.readUUID(), buf.readVarInt()));
        @Override public Type<State> type() { return TYPE; }
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(CameraSessions::entityJoined);
        NeoForge.EVENT_BUS.addListener(CameraSessions::commands);
        NeoForge.EVENT_BUS.addListener(CameraSessions::tick);
        NeoForge.EVENT_BUS.addListener(CameraSessions::logout);
    }

    public static void registerPayloads(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE, Request.CODEC, (msg, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) update(player, msg);
        });
        registrar.playToClient(State.TYPE, State.CODEC, (msg, ctx) -> receiver.accept(msg));
        registrar.playToClient(SharedTarget.TYPE, SharedTarget.CODEC, (msg, ctx) -> detection.accept(msg));
    }

    public static void bindClient(Consumer<State> listener, Consumer<SharedTarget> targetListener) {
        receiver = listener;
        detection = targetListener;
    }

    private static void entityJoined(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level && event.getEntity() instanceof ReconBirdEntity bird
                && level.getServer().overworld() != null) DeviceDirectory.of(level.getServer()).locate(bird);
    }

    private static void update(ServerPlayer player, Request request) {
        long now = player.server.getTickCount();
        Lease old = LEASES.get(player);
        if (request.viewing() && old != null && now - old.lastRequest() < 4) return;
        State state = request.viewing() ? sample(player, selected(player, request.candidate())) : inactive(Status.DISCONNECTED);
        if (old == null || request.initial() || !state.equals(old.state())) PacketDistributor.sendToPlayer(player, state);
        UUID target = NO_DEVICE;
        if (state.status() == Status.ACTIVE && (old == null || now - old.lastRequest() >= 10 || request.initial())
                && player.serverLevel().getEntity(state.device()) instanceof ReconBirdEntity bird) {
            UUID visible = bird.targetTracker().visibleTarget();
            if (visible != null) target = visible;
            if (visible != null || old != null && !NO_DEVICE.equals(old.target()))
                PacketDistributor.sendToPlayer(player, new SharedTarget(state.device(), target));
        }
        LEASES.put(player, new Lease(now, state, target));
    }

    private static UUID selected(ServerPlayer player, UUID candidate) {
        var data = player.getPersistentData();
        return data.hasUUID(SELECTION) ? data.getUUID(SELECTION) : candidate;
    }

    private static State sample(ServerPlayer player, UUID id) {
        if (id.equals(NO_DEVICE)) return inactive(Status.DISCONNECTED);
        if (!player.isAlive() || player.isSpectator() || Equipment.kind(Equipment.worn(player)) == null)
            return inactive(Status.DENIED);
        var directory = DeviceDirectory.of(player.server);
        var dimension = directory.dimension(id);
        UUID owner = directory.owner(id);
        if (dimension == null || !DeviceAccess.allows(player, id, owner, DevicePermission.VIEW))
            return inactive(Status.DENIED);
        if (!player.level().dimension().equals(dimension)) return new State(Status.PAUSED_DIMENSION, id, -1);
        if (!(player.serverLevel().getEntity(id) instanceof ReconBirdEntity bird) || !bird.isAlive() || bird.isRemoved())
            return new State(Status.UNLOADED, id, -1);
        if (!DeviceAccess.allows(player, id, bird.getOwnerId(), DevicePermission.VIEW)) return inactive(Status.DENIED);
        if (player.distanceToSqr(bird) > VIEW_DISTANCE_SQR) return new State(Status.OUT_OF_RANGE, id, -1);
        return new State(Status.ACTIVE, id, bird.getId());
    }

    public static boolean views(ServerPlayer player,UUID device) {
        var lease=LEASES.get(player);
        return lease!=null && player.server.getTickCount()-lease.lastRequest()<=LEASE_TICKS
                && lease.state().status()==Status.ACTIVE && lease.state().device().equals(device);
    }

    private static State inactive(Status status) { return new State(status, NO_DEVICE, -1); }

    private static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Lease lease = LEASES.get(player);
        if (lease == null) return;
        long now = player.server.getTickCount();
        if (now - lease.lastRequest() <= LEASE_TICKS) {
            if (lease.state().status() == Status.ACTIVE && player.tickCount % 5 == 0) {
                var current = sample(player, lease.state().device());
                if (!current.equals(lease.state())) {
                    LEASES.put(player, new Lease(lease.lastRequest(), current, NO_DEVICE));
                    if (!player.hasDisconnected()) PacketDistributor.sendToPlayer(player, current);
                }
            }
            return;
        }
        LEASES.remove(player);
        if (lease.state().status() != Status.DISCONNECTED && !player.hasDisconnected())
            PacketDistributor.sendToPlayer(player, inactive(Status.TIMEOUT));
    }

    private static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) LEASES.remove(player);
    }

    private static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("arglasses").then(Commands.literal("camera")
                .then(Commands.literal("watch").then(Commands.argument("device", UuidArgument.uuid()).executes(context -> {
                    var player = context.getSource().getPlayerOrException();
                    UUID id = UuidArgument.getUuid(context, "device");
                    var directory = DeviceDirectory.of(player.server);
                    if (directory.dimension(id) == null
                            || !DeviceAccess.allows(player, id, directory.owner(id), DevicePermission.VIEW)) return 0;
                    player.getPersistentData().putUUID(SELECTION, id);
                    return 1;
                })))
                .then(Commands.literal("auto").executes(context -> {
                    context.getSource().getPlayerOrException().getPersistentData().remove(SELECTION);
                    return 1;
                }))
                .then(Commands.literal("id").executes(context -> {
                    var player = context.getSource().getPlayerOrException();
                    var bird = player.serverLevel().getEntitiesOfClass(ReconBirdEntity.class,
                            player.getBoundingBox().inflate(12), entity -> player.getUUID().equals(entity.getOwnerId()))
                            .stream().min(Comparator.comparingDouble(player::distanceToSqr)).orElse(null);
                    if (bird == null) return 0;
                    context.getSource().sendSuccess(() -> Component.literal(bird.getUUID().toString()), false);
                    return 1;
                }))
                .then(sharing("share", true))
                .then(sharing("revoke", false))));
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack>
            sharing(String name, boolean allowed) {
        return Commands.literal(name).then(Commands.argument("device", UuidArgument.uuid())
                .then(Commands.argument("viewer", EntityArgument.player()).executes(context -> {
                    var player = context.getSource().getPlayerOrException();
                    UUID id = UuidArgument.getUuid(context, "device");
                    var directory = DeviceDirectory.of(player.server);
                    if (!DeviceAccess.allows(player, id, directory.owner(id), DevicePermission.CONFIGURE)) return 0;
                    return directory.setView(id, EntityArgument.getPlayer(context, "viewer").getUUID(), allowed) ? 1 : 0;
                })));
    }
}
