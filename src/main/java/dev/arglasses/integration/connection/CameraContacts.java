package dev.arglasses.integration.connection;

import dev.arglasses.ARGlasses;
import dev.arglasses.compat.entity.EntityRelations;
import dev.arglasses.compat.entity.EntityRelations.Relation;
import dev.arglasses.compat.structure.DynamicStructures;
import dev.arglasses.core.permission.DeviceAccess;
import dev.arglasses.core.permission.DevicePermission;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** 仅回答合法摄像会话中明确请求、已跟踪及无遮挡的实体关系。 */
public final class CameraContacts {
    private static final int LIMIT=24, RANGE=64;
    private static final WeakHashMap<ServerPlayer,Long> QUERIES=new WeakHashMap<>();
    private static Consumer<Result> receiver=ignored -> {};
    private CameraContacts() {}

    public record Query(UUID bird,List<UUID> entities) implements CustomPacketPayload {
        public static final Type<Query> TYPE=new Type<>(ARGlasses.id("camera_contacts"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Query> CODEC=StreamCodec.of((buf,msg) -> {
            buf.writeUUID(msg.bird);
            buf.writeCollection(msg.entities,(b,id) -> b.writeUUID(id));
        },buf -> {
            UUID bird=buf.readUUID();
            int size=size(buf);
            var entities=new ArrayList<UUID>(size);
            for (int i=0;i<size;i++) entities.add(buf.readUUID());
            return new Query(bird,List.copyOf(entities));
        });
        @Override public Type<Query> type() { return TYPE; }
    }

    public record Contact(UUID entity,Relation relation) {}
    public record Result(UUID bird,List<Contact> relations) implements CustomPacketPayload {
        public static final Type<Result> TYPE=new Type<>(ARGlasses.id("camera_contact_relations"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Result> CODEC=StreamCodec.of((buf,msg) -> {
            buf.writeUUID(msg.bird);
            buf.writeCollection(msg.relations,(b,c) -> { b.writeUUID(c.entity); b.writeEnum(c.relation); });
        },buf -> {
            UUID bird=buf.readUUID();
            int size=size(buf);
            var contacts=new ArrayList<Contact>(size);
            for (int i=0;i<size;i++) contacts.add(new Contact(buf.readUUID(),buf.readEnum(Relation.class)));
            return new Result(bird,List.copyOf(contacts));
        });
        @Override public Type<Result> type() { return TYPE; }
    }

    private static int size(RegistryFriendlyByteBuf buf) {
        int n=buf.readVarInt();
        if(n<0 || n>LIMIT) throw new io.netty.handler.codec.DecoderException("Invalid camera contacts length");
        return n;
    }

    public static void bindClient(Consumer<Result> listener) { receiver=listener; }

    public static void register(PayloadRegistrar registrar) {
        var optional=registrar.optional();
        optional.playToServer(Query.TYPE,Query.CODEC,(msg,ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) answer(player,msg);
        });
        optional.playToClient(Result.TYPE,Result.CODEC,(msg,ctx) -> receiver.accept(msg));
    }

    private static void answer(ServerPlayer player,Query query) {
        long tick=player.server.getTickCount();
        if(tick-QUERIES.getOrDefault(player,-10L)<5) return;
        QUERIES.put(player,tick);
        var level=player.serverLevel();
        if (!player.isAlive() || player.isSpectator() || Equipment.kind(Equipment.worn(player))==null
                || !(level.getEntity(query.bird()) instanceof ReconBirdEntity bird) || !bird.isAlive()
                || player.distanceToSqr(bird)>dev.arglasses.core.smart.PlayerTech.communicationsSquared(player)
                || !DeviceAccess.allows(player,bird.getUUID(),bird.getOwnerId(),DevicePermission.VIEW)
                || !(bird.observation().isViewing(player,bird) || CameraSessions.views(player,bird.getUUID()))
                || !NetworkRegistry.hasChannel(player.connection,Result.TYPE.id())) return;
        Vec3 eye=bird.getEyePosition();
        var relations=new ArrayList<Contact>();
        for (UUID id:new java.util.LinkedHashSet<>(query.entities())) {
            if (!(level.getEntity(id) instanceof LivingEntity target) || target==bird || target==player
                    || !target.isAlive() || target.isSpectator() || target.isInvisibleTo(player)
                    || !level.getChunkSource().chunkMap.getPlayers(target.chunkPosition(),false).contains(player)) continue;
            Vec3 head=target.getEyePosition();
            if (head.distanceToSqr(eye)>RANGE*RANGE || !visible(bird,eye,head)) continue;
            relations.add(new Contact(id,EntityRelations.identify(target,player,bird.getOwnerId(),bird)));
        }
        if (!relations.isEmpty()) PacketDistributor.sendToPlayer(player,new Result(query.bird(),List.copyOf(relations)));
    }

    public static boolean visible(ReconBirdEntity bird,Vec3 eye,Vec3 head) {
        var level=bird.level();
        if (!level.hasChunkAt(BlockPos.containing(head)) || !level.hasChunkAt(BlockPos.containing(eye))) return false;
        return level.clip(new ClipContext(eye,head,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,bird))
                .getType()==HitResult.Type.MISS && !DynamicStructures.occludes(bird,eye,head);
    }
}
