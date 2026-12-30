package dev.arglasses.arsenal;

import dev.arglasses.ARGlasses;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** 只传有界任务描述。客户端的选择、半径和编组偏好必须由服务端重新核实。 */
public final class ArsenalNetwork {
    public enum Action { START, CANCEL }
    public enum Source { WORLD, MAP, BIRD }
    public enum Reply { SNAPSHOT, REMOVED, STARTED, CANCELLED, COMPLETE, UNAVAILABLE, COOLDOWN, RESOURCE, REGION, BUSY, EQUIPMENT, UNLOADED }
    public record Request(Action action, Source source, BlockPos point, int radius, ArsenalPlan.Formation formation, int bird, List<ResourceLocation> visibleModels)
            implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ARGlasses.id("arsenal_request_v6"));
        static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC = StreamCodec.of((buf,p)->{
            buf.writeEnum(p.action);buf.writeEnum(p.source);buf.writeBlockPos(p.point);
            buf.writeVarInt(p.radius);buf.writeEnum(p.formation);buf.writeVarInt(p.bird);
            buf.writeCollection(p.visibleModels, (out,id)->out.writeResourceLocation(id));
        },buf->new Request(buf.readEnum(Action.class),buf.readEnum(Source.class),buf.readBlockPos(),
                buf.readVarInt(),buf.readEnum(ArsenalPlan.Formation.class),buf.readVarInt(),buf.readCollection(net.minecraft.network.FriendlyByteBuf.limitValue(ArrayList::new,512),
                        input->input.readResourceLocation())));
        @Override public Type<Request> type() { return TYPE; }
    }

    public record State(Reply reply, UUID id, UUID owner, net.minecraft.resources.ResourceLocation dimension, BlockPos center, int radius, int age, int stopAt, List<ArsenalPlan.Unit> units)
            implements CustomPacketPayload {
        private static final UUID EMPTY = new UUID(0L,0L);
        public static final Type<State> TYPE = new Type<>(ARGlasses.id("arsenal_state_v6"));
        static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC = StreamCodec.of((buf,p)->{
            buf.writeEnum(p.reply);buf.writeUUID(p.id);buf.writeUUID(p.owner);buf.writeResourceLocation(p.dimension);buf.writeBlockPos(p.center);
            buf.writeVarInt(p.radius);buf.writeVarInt(p.age);buf.writeVarInt(p.stopAt);
            buf.writeByte(p.units.size());
            for (var u:p.units) {
                buf.writeEnum(u.type());buf.writeResourceLocation(u.content());buf.writeFloat(u.angle());buf.writeFloat(u.orbit());buf.writeFloat(u.altitude());
                buf.writeVarInt(u.start());buf.writeVarInt(u.duration());buf.writeInt(u.seed());
                var route = u.route();
                buf.writeBoolean(route != ArsenalPlan.Route.EMPTY);
                if (route != ArsenalPlan.Route.EMPTY) {
                    buf.writeVec3(route.anchor());
                    buf.writeByte(route.grades().size());
                    for (float grade : route.grades()) buf.writeFloat(grade);
                    buf.writeFloat(route.bank());
                }
            }
        },buf->{
            var reply=buf.readEnum(Reply.class);var id=buf.readUUID();var owner=buf.readUUID();var dimension=buf.readResourceLocation();var point=buf.readBlockPos();
            int radius=buf.readVarInt(),age=buf.readVarInt(),stop=buf.readVarInt(),count=buf.readUnsignedByte();
            if (count>ArsenalPlan.MAX_UNITS) throw new IllegalArgumentException("Excessive projection count");
            var units=new ArrayList<ArsenalPlan.Unit>(count);
            for (int i = 0; i < count; i++) {
                var unit = new ArsenalPlan.Unit(buf.readEnum(ArsenalPlan.Type.class), buf.readResourceLocation(),
                        buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readVarInt(), buf.readVarInt(), buf.readInt());
                if (buf.readBoolean()) {
                    Vec3 anchor = buf.readVec3();
                    int grades = buf.readUnsignedByte();
                    if (grades != (unit.type() == ArsenalPlan.Type.GROUND ? 1 : 0)
                            || !Double.isFinite(anchor.lengthSqr()) || anchor.lengthSqr() > 768 * 768)
                        throw new IllegalArgumentException("Invalid projection route");
                    var elevations = new ArrayList<Float>(grades);
                    for (int j = 0; j < grades; j++) {
                        float elevation = buf.readFloat();
                        if (!Float.isFinite(elevation) || Math.abs(elevation) > 10)
                            throw new IllegalArgumentException("Invalid projection grade");
                        elevations.add(elevation);
                    }
                    float bank = buf.readFloat();
                    if (!Float.isFinite(bank) || Math.abs(bank) > .8)
                        throw new IllegalArgumentException("Invalid projection bank");
                    unit = unit.place(unit.angle(), unit.orbit(), unit.altitude(), unit.start(), unit.duration(),
                            new ArsenalPlan.Route(anchor, elevations, bank));
                }
                units.add(unit);
            }
            return new State(reply,id,owner,dimension,point,radius,age,stop,List.copyOf(units));
        });
        static State reply(Reply type, int detail) {
            return new State(type,EMPTY,EMPTY,ARGlasses.id("none"),BlockPos.ZERO,0,detail,-1,List.of());
        }
        @Override public Type<State> type() { return TYPE; }
    }

    /** 只在原生弹丸实际加入世界后发送一次开火表现，位置不受客户端选择控制。 */
    public record Fire(UUID mission, int unit, Vec3 origin, Vec3 direction) implements CustomPacketPayload {
        public static final Type<Fire> TYPE = new Type<>(ARGlasses.id("arsenal_native_fire"));
        static final StreamCodec<RegistryFriendlyByteBuf,Fire> CODEC = StreamCodec.of((buf,p)->{
            buf.writeUUID(p.mission);buf.writeByte(p.unit);buf.writeVec3(p.origin);buf.writeVec3(p.direction);
        },buf->new Fire(buf.readUUID(),buf.readUnsignedByte(),buf.readVec3(),buf.readVec3()));
        @Override public Type<Fire> type() { return TYPE; }
    }

    /** Aiming direction sent before changing targets so the visual weapon can turn before firing. */
    public record Aim(UUID mission,int unit,Vec3 direction) implements CustomPacketPayload {
        public static final Type<Aim> TYPE=new Type<>(ARGlasses.id("arsenal_aim"));
        static final StreamCodec<RegistryFriendlyByteBuf,Aim> CODEC=StreamCodec.of((buf,p)->{
            buf.writeUUID(p.mission);buf.writeByte(p.unit);buf.writeVec3(p.direction);
        },buf->new Aim(buf.readUUID(),buf.readUnsignedByte(),buf.readVec3()));
        @Override public Type<Aim> type() { return TYPE; }
    }

    private static Consumer<Aim> clientAim=ignored->{};
    public static void bindClientAim(Consumer<Aim> consumer) { clientAim=consumer; }

    private static Consumer<Fire> clientFire = ignored -> {};
    public static void bindClientFire(Consumer<Fire> consumer) { clientFire=consumer; }

    private static Consumer<State> client = ignored -> {};
    public static void bindClient(Consumer<State> consumer) { client=consumer; }

    public static void register(PayloadRegistrar registrar) {
        var optional=registrar.optional();
        optional.playToServer(Request.TYPE,Request.CODEC,(packet,context)->{
            if (context.player() instanceof ServerPlayer player) ArsenalMissions.request(player,packet);
        });
        optional.playToClient(State.TYPE,State.CODEC,(packet,context)->client.accept(packet));
        optional.playToClient(Aim.TYPE,Aim.CODEC,(packet,context)->clientAim.accept(packet));
        optional.playToClient(Fire.TYPE,Fire.CODEC,(packet,context)->clientFire.accept(packet));
    }

    private ArsenalNetwork() {}
}
