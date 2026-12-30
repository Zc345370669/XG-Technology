package dev.arglasses.core.smart;

import dev.arglasses.ARGlasses;
import dev.arglasses.equipment.Equipment;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** 服务端权限使用真实时间；客户端缓存只包含已确认的授权数据和私有死亡记录。 */
public final class MapPrivacy extends SavedData {
    public static final int POSITION=1, DEATH=2, WAYPOINT=4;
    private static final int MAX_RECORDS=12, MAX_LINKS=12;
    private static final long MINUTE=60_000, MAX_SPAN=1440*MINUTE;
    private static final String DEATHS="arglasses_death_records";
    private static final Factory<MapPrivacy> FACTORY=new Factory<>(MapPrivacy::new,MapPrivacy::load,null);
    private record Pair(UUID owner,UUID viewer) {}
    private record Grant(String ownerName,String viewerName,int scope,long end,long invitation,int minutes,Point waypoint) {}
    public record Point(ResourceLocation dimension,BlockPos position,long time,String label) {}
    public record Link(String name,boolean outgoing,int scope,long end,long invitation,Point location,Point death,Point waypoint) {}
    private final Map<Pair,Grant> grants=new LinkedHashMap<>();
    private final Map<UUID,State> delivered=new LinkedHashMap<>();
    private final Map<UUID,Integer> lastRequest=new LinkedHashMap<>();
    private static java.util.function.Consumer<State> receiver=state -> {};

    public static void bindClient(java.util.function.Consumer<State> consumer) {receiver=consumer;}
    private static MapPrivacy get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY,"arglasses_map_privacy");
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE,Request.CODEC,(request,context) -> {
            if(context.player() instanceof ServerPlayer player) get(player.server).request(player,request);
        });
        registrar.playToClient(State.TYPE,State.CODEC,(state,context)->receiver.accept(state));
    }

    public static void tick(ServerTickEvent.Post event) {
        var server=event.getServer();
        if(server.getTickCount()%20!=0) return;
        var state=get(server);
        long now=System.currentTimeMillis();
        if(state.grants.entrySet().removeIf(e -> Math.max(e.getValue().end,e.getValue().invitation)<=now)) state.setDirty();
        var players=server.getPlayerList();
        state.delivered.keySet().removeIf(id -> players.getPlayer(id)==null);
        state.lastRequest.keySet().removeIf(id -> players.getPlayer(id)==null);
        for(var player:players.getPlayers()) state.deliver(player,now);
    }

    public static void death(LivingDeathEvent event) {
        if(event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) return;
        var previous=player.getPersistentData().getList(DEATHS,Tag.TAG_COMPOUND);
        var reason=event.getSource().getLocalizedDeathMessage(player).getString();
        var next=new ListTag();
        next.add(serialize(new Point(player.level().dimension().location(),player.blockPosition(),
                System.currentTimeMillis(),clip(reason,192))));
        for(int i=0;i<Math.min(MAX_RECORDS-1,previous.size());i++) next.add(previous.getCompound(i).copy());
        player.getPersistentData().put(DEATHS,next);
    }

    public static void cloneData(net.neoforged.neoforge.event.entity.player.PlayerEvent.Clone event) {
        var previous=event.getOriginal().getPersistentData().getList(DEATHS,Tag.TAG_COMPOUND);
        if(!previous.isEmpty()) event.getEntity().getPersistentData().put(DEATHS,previous.copy());
    }

    private void request(ServerPlayer player,Request request) {
        long now=System.currentTimeMillis();
        int tick=player.server.getTickCount();
        Integer last=lastRequest.get(player.getUUID());
        if(last!=null && tick-last<6) return;
        lastRequest.put(player.getUUID(),tick);
        if(request.action==0) {delivered.remove(player.getUUID());deliver(player,now);return;}
        if(request.action!=3 && (!player.isAlive() || player.isSpectator() || !Equipment.canEquip(Equipment.worn(player)))) return;
        if(request.action==5) {
            var items=player.getPersistentData().getList(DEATHS,Tag.TAG_COMPOUND);
            items.removeIf(tag -> tag instanceof CompoundTag point && point.getLong("time")==request.record);
            player.getPersistentData().put(DEATHS,items);
            deliver(player,now);
            return;
        }
        var other=player.server.getPlayerList().getPlayerByName(request.player);
        var oldKey=grants.entrySet().stream().filter(entry-> {
            var grant=entry.getValue();
            var pair=entry.getKey();
            return request.action==2?pair.viewer.equals(player.getUUID()) && grant.ownerName.equalsIgnoreCase(request.player):
                    pair.owner.equals(player.getUUID()) && grant.viewerName.equalsIgnoreCase(request.player);
        }).map(Map.Entry::getKey).findFirst().orElse(null);
        if(request.action==1 && other!=null && other!=player && request.scope>0 && (request.scope&~7)==0
                && request.minutes>=1 && request.minutes<=1440) {
            Point waypoint=(request.scope&WAYPOINT)==0?null:checkWaypoint(player,request.waypoint,now);
            if((request.scope&WAYPOINT)!=0 && waypoint==null) {
                player.displayClientMessage(Component.translatable("privacy.arglasses.pin_unavailable"),true);
                return;
            }
            var pair=new Pair(player.getUUID(),other.getUUID());
            if(oldKey!=null || grants.containsKey(pair) || count(pair.owner)>=MAX_LINKS || count(pair.viewer)>=MAX_LINKS) return;
            grants.put(pair,new Grant(player.getGameProfile().getName(),other.getGameProfile().getName(),
                    request.scope,0,now+2*MINUTE,request.minutes,waypoint));
        } else if(request.action==2 && oldKey!=null) {
            var grant=grants.get(oldKey);
            if(grant.invitation<=now) return;
            grants.put(oldKey,new Grant(grant.ownerName,grant.viewerName,grant.scope,
                    Math.min(now+MAX_SPAN,Math.max(now,grant.end)+grant.minutes*MINUTE),0,0,grant.waypoint));
        } else if(request.action==3) {
            boolean removed=grants.entrySet().removeIf(entry -> {
                var pair=entry.getKey();var grant=entry.getValue();
                return pair.owner.equals(player.getUUID()) && grant.viewerName.equalsIgnoreCase(request.player)
                        || pair.viewer.equals(player.getUUID()) && grant.ownerName.equalsIgnoreCase(request.player);
            });
            if(!removed) return;
        } else if(request.action==4 && oldKey!=null && request.minutes>=1 && request.minutes<=1440) {
            var grant=grants.get(oldKey);
            if(grant.end<=now) return;
            grants.put(oldKey,new Grant(grant.ownerName,grant.viewerName,grant.scope,grant.end,now+2*MINUTE,request.minutes,grant.waypoint));
        } else return;
        setDirty();
        for(var online:player.server.getPlayerList().getPlayers()) deliver(online,now);
    }

    private static Point checkWaypoint(ServerPlayer player,BlockPos position,long now) {
        if(position==null || !player.level().hasChunkAt(position) || !player.level().getWorldBorder().isWithinBounds(position)
                || player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(position))>64*64
                || player.level().isOutsideBuildHeight(position)) return null;
        var destination=net.minecraft.world.phys.Vec3.atBottomCenterOf(position).add(0,1.05,0);
        var hit=player.level().clip(new net.minecraft.world.level.ClipContext(player.getEyePosition(),destination,
                net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,player));
        if(hit.getType()!=net.minecraft.world.phys.HitResult.Type.MISS && hit.getBlockPos().distManhattan(position)>1) return null;
        return new Point(player.level().dimension().location(),position,now,player.getGameProfile().getName());
    }

    private long count(UUID id) {return grants.keySet().stream().filter(pair->pair.owner.equals(id)||pair.viewer.equals(id)).count();}
    private void deliver(ServerPlayer viewer,long now) {
        if(!net.neoforged.neoforge.network.registration.NetworkRegistry.hasChannel(viewer.connection,State.TYPE.id())) return;
        var id=viewer.getUUID();
        var links=new ArrayList<Link>();
        for(var entry:grants.entrySet()) {
            var pair=entry.getKey();
            var grant=entry.getValue();
            boolean outgoing=pair.owner.equals(id);
            if(!outgoing && !pair.viewer.equals(id) || Math.max(grant.end,grant.invitation)<=now) continue;
            var source=viewer.server.getPlayerList().getPlayer(pair.owner);
            Point position=null,death=null;
            if(!outgoing && grant.end>now && source!=null) {
                if((grant.scope&POSITION)!=0 && source.isAlive() && !source.isSpectator())
                    position=new Point(source.level().dimension().location(),source.blockPosition(),0,grant.ownerName);
                if((grant.scope&DEATH)!=0) {
                    var points=records(source);
                    if(!points.isEmpty()) death=points.getFirst();
                }
            }
            links.add(new Link(outgoing?grant.viewerName:grant.ownerName,outgoing,grant.scope,grant.end,grant.invitation,position,death,!outgoing && grant.end>now?grant.waypoint:null));
        }
        var state=new State(now,records(viewer),List.copyOf(links));
        var previous=delivered.get(id);
        if(previous==null || !previous.links.equals(state.links) || !previous.deaths.equals(state.deaths)
                || !links.isEmpty() && now-previous.clock>=5000) {
            delivered.put(id,state);
            PacketDistributor.sendToPlayer(viewer,state);
        }
    }

    private static List<Point> records(ServerPlayer player) {
        var result=new ArrayList<Point>();
        var tags=player.getPersistentData().getList(DEATHS,Tag.TAG_COMPOUND);
        for(int i=0;i<Math.min(MAX_RECORDS,tags.size());i++) {
            var point=parse(tags.getCompound(i));
            if(point!=null) result.add(point);
        }
        return List.copyOf(result);
    }

    private static CompoundTag serialize(Point point) {
        var tag=new CompoundTag();
        tag.putString("dim",point.dimension.toString());tag.putLong("pos",point.position.asLong());
        tag.putLong("time",point.time);tag.putString("label",point.label);
        return tag;
    }
    private static Point parse(CompoundTag tag) {
        var dimension=ResourceLocation.tryParse(tag.getString("dim"));
        return dimension==null?null:new Point(dimension,BlockPos.of(tag.getLong("pos")),tag.getLong("time"),clip(tag.getString("label"),192));
    }
    private static String clip(String text,int length) {return text.substring(0,Math.min(length,text.length()));}

    private static MapPrivacy load(CompoundTag source,HolderLookup.Provider lookup) {
        var data=new MapPrivacy();
        var list=source.getList("grants",Tag.TAG_COMPOUND);
        long now=System.currentTimeMillis();
        for(int i=0;i<list.size();i++) {
            var tag=list.getCompound(i);
            if(!tag.hasUUID("owner")||!tag.hasUUID("viewer")) continue;
            int scope=tag.getInt("scope");
            long end=Math.min(now+MAX_SPAN,tag.getLong("end")), invitation=Math.min(now+2*MINUTE,tag.getLong("invite"));
            if(scope<=0 || (scope&~7)!=0 || Math.max(end,invitation)<=now) continue;
            data.grants.put(new Pair(tag.getUUID("owner"),tag.getUUID("viewer")),
                    new Grant(clip(tag.getString("owner_name"),16),clip(tag.getString("viewer_name"),16),
                            scope,end,invitation,Math.clamp(tag.getInt("minutes"),0,1440),tag.contains("waypoint",Tag.TAG_COMPOUND)?parse(tag.getCompound("waypoint")):null));
        }
        return data;
    }

    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider lookup) {
        var list=new ListTag();
        grants.forEach((pair,grant)-> {
            var row=new CompoundTag();
            row.putUUID("owner",pair.owner);row.putUUID("viewer",pair.viewer);
            row.putString("owner_name",grant.ownerName);row.putString("viewer_name",grant.viewerName);
            row.putInt("scope",grant.scope);row.putLong("end",grant.end);row.putLong("invite",grant.invitation);row.putInt("minutes",grant.minutes);
            if(grant.waypoint!=null) row.put("waypoint",serialize(grant.waypoint));
            list.add(row);
        });
        tag.put("grants",list);
        return tag;
    }

    public record Request(int action,String player,int scope,int minutes,long record,BlockPos waypoint) implements CustomPacketPayload {
        public static final Type<Request> TYPE=new Type<>(ARGlasses.id("map_privacy_request"));
        static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.of((out,value)-> {
            out.writeByte(value.action);out.writeUtf(value.player,16);out.writeByte(value.scope);
            out.writeVarInt(value.minutes);out.writeLong(value.record);out.writeNullable(value.waypoint,(buffer,pos)->buffer.writeBlockPos(pos));
        },in->new Request(in.readUnsignedByte(),in.readUtf(16),in.readUnsignedByte(),in.readVarInt(),in.readLong(),in.readNullable(buffer->buffer.readBlockPos())));
        @Override public Type<Request> type() {return TYPE;}
    }
    public record State(long clock,List<Point> deaths,List<Link> links) implements CustomPacketPayload {
        public static final Type<State> TYPE=new Type<>(ARGlasses.id("map_privacy_state"));
        public static final State EMPTY=new State(0,List.of(),List.of());
        static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC=StreamCodec.of((buf,state)-> {
            buf.writeLong(state.clock);buf.writeByte(state.deaths.size());
            for(var point:state.deaths) writePoint(buf,point);
            buf.writeByte(state.links.size());
            for(var link:state.links) {
                buf.writeUtf(link.name,16);buf.writeBoolean(link.outgoing);buf.writeByte(link.scope);
                buf.writeLong(link.end);buf.writeLong(link.invitation);
                buf.writeNullable(link.location,State::writePoint);buf.writeNullable(link.death,State::writePoint);buf.writeNullable(link.waypoint,State::writePoint);
            }
        },buf-> {
            long clock=buf.readLong();
            int count=buf.readUnsignedByte();
            if(count>MAX_RECORDS) throw new IllegalArgumentException("unstable death record count");
            var points=new ArrayList<Point>(count);
            for(int i=0;i<count;i++) points.add(readPoint(buf));
            count=buf.readUnsignedByte();
            if(count>MAX_LINKS) throw new IllegalArgumentException("unstable map grant count");
            var links=new ArrayList<Link>(count);
            for(int i=0;i<count;i++) links.add(new Link(buf.readUtf(16),buf.readBoolean(),buf.readUnsignedByte(),buf.readLong(),
                    buf.readLong(),buf.readNullable(State::readPoint),buf.readNullable(State::readPoint),buf.readNullable(State::readPoint)));
            return new State(clock,List.copyOf(points),List.copyOf(links));
        });
        static void writePoint(net.minecraft.network.FriendlyByteBuf buf,Point point) {
            buf.writeResourceLocation(point.dimension);buf.writeBlockPos(point.position);buf.writeLong(point.time);buf.writeUtf(point.label,192);
        }
        static Point readPoint(net.minecraft.network.FriendlyByteBuf buf) {
            return new Point(buf.readResourceLocation(),buf.readBlockPos(),buf.readLong(),buf.readUtf(192));
        }
        @Override public Type<State> type() {return TYPE;}
    }
}
