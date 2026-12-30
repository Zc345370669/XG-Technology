package dev.arglasses.warehouse;

import dev.arglasses.ARGlasses;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 仓储网络协议。客户端只发送意图，服务端重新验证眼镜、维度、距离、
 * 区块加载、权限和真实容器内容后才执行事务。
 */
public final class WarehouseNetwork {
    static final int MAX_ITEM_SOURCES = 16;

    public enum Action {
        OPEN, CREATE, DELETE, RENAME, SCAN, BIND, BIND_NEAR, UNBIND,
        WITHDRAW, DEPOSIT, DEPOSIT_ALL, TRANSFER, LOCATE, SHARE, AUTOMATION, SET_REFILL, REMOVE_REFILL, BATCH
    }

    public enum Link {
        NORMAL, NEAR_BOUNDARY, OUT_OF_RANGE, UNLOADED, FULL, NO_PERMISSION, BROKEN, READ_ONLY, IDENTITY_CHANGED
    }

    public record Source(String container, String network, int count, int distance, Link link) {}

    public record ItemInfo(ItemStack stack, int count, List<Source> sources) {}

    public record NetworkInfo(String id, String name, String category, String access,
                              int containers, int online, int items) {}

    public record ContainerInfo(String id, String network, String name, String category,
                                int priority, int distance, Link link, int slots, int used, long pos) {}

    public record Candidate(long pos, String name, int distance, boolean bound) {}

    public record MemberInfo(String id, String label, String access, boolean online) {}

    public record MemberView(List<MemberInfo> members, int totalMembers, int dailyLimit, int remaining, boolean canEditLimit) {}

    public record Automation(boolean deposit, boolean refill, boolean sort, boolean combatPause, boolean signalReady,
                             String signal, String source, String target, int allow, int deny, int budget,
                             List<WarehouseSettings.Rule> rules) {}

    public record Snapshot(int revision, String selected, List<NetworkInfo> networks, List<ContainerInfo> containers,
                           List<ItemInfo> items, List<Candidate> candidates, int containersTotal, int containersOnline,
                           int slots, int used, List<Component> history, Component message, Automation automation, MemberView memberView) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = new Type<>(ARGlasses.id("warehouse_snapshot"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> CODEC = StreamCodec.of(
                WarehouseNetwork::writeSnapshot, WarehouseNetwork::readSnapshot);
        @Override public Type<Snapshot> type() { return TYPE; }
    }

    public record Request(Action action, String network, long container, ItemStack stack, int count, String text,
                          long sequence, int menu)
            implements CustomPacketPayload {
        public Request(Action action,String network,long container,ItemStack stack,int count,String text) {
            this(action,network,container,stack,count,text,0,-1);
        }
        public Request envelope(long sequence,int menu) {
            return new Request(action,network,container,stack,count,text,sequence,menu);
        }
        public static final Type<Request> TYPE = new Type<>(ARGlasses.id("warehouse_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of(
                (buf, request) -> {
                    buf.writeEnum(request.action());
                    buf.writeUtf(request.network() == null ? "" : request.network(), 64);
                    buf.writeLong(request.container());
                    ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, request.stack() == null ? ItemStack.EMPTY : request.stack());
                    buf.writeVarInt(request.count());
                    buf.writeUtf(request.text() == null ? "" : request.text(), textLimit(request.action()));
                    buf.writeVarLong(request.sequence());
                    buf.writeVarInt(request.menu());
                }, buf -> {
                    var action = buf.readEnum(Action.class);
                    return new Request(action, buf.readUtf(64), buf.readLong(), ItemStack.OPTIONAL_STREAM_CODEC.decode(buf),
                            buf.readVarInt(), buf.readUtf(textLimit(action)), buf.readVarLong(), buf.readVarInt());
                });
        private static int textLimit(Action action) { return action == Action.BATCH ? 512 : 120; }
        @Override public Type<Request> type() { return TYPE; }
    }

    private static final java.util.WeakHashMap<net.minecraft.server.network.ServerGamePacketListenerImpl, Session> SESSIONS
            = new java.util.WeakHashMap<>();
    private static final class Session {
        long sequence;
        int tick = -1, calls, expiry, menu = -1;
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension;
    }

    /** 会话作用域跟随连接、维度和实际菜单；请求序号从不被视图刷新重置。 */
    private static boolean authorize(ServerPlayer player,Request request) {
        if (!WarehouseService.operational(player) || request.menu()!=player.containerMenu.containerId
                || request.sequence()<=0) return false;
        var session=SESSIONS.computeIfAbsent(player.connection, key -> new Session());
        int tick=player.server.getTickCount();
        if (session.tick!=tick) { session.tick=tick; session.calls=0; }
        if (request.sequence()<=session.sequence || session.calls>=5) return false;
        session.sequence=request.sequence();
        session.calls++;
        if (request.action()==Action.OPEN) {
            session.dimension=player.level().dimension();
            session.menu=request.menu();
        } else if (session.dimension!=player.level().dimension() || session.menu!=request.menu() || tick>session.expiry) {
            return false;
        }
        session.expiry=tick+600;
        return true;
    }

    private static Consumer<Snapshot> receiver = ignored -> {};
    private WarehouseNetwork() {}

    public static void bindClient(Consumer<Snapshot> handler) { receiver = handler == null ? ignored -> {} : handler; }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE, Request.CODEC, (request, context) -> {
            if (context.player() instanceof ServerPlayer player && authorize(player, request)) WarehouseService.handle(player, request);
        });
        registrar.playToClient(Snapshot.TYPE, Snapshot.CODEC, (snapshot, context) -> receiver.accept(snapshot));
    }

    private static void writeSnapshot(RegistryFriendlyByteBuf buf, Snapshot snapshot) {
        buf.writeVarInt(snapshot.revision());
        buf.writeUtf(snapshot.selected() == null ? "" : snapshot.selected(), 64);
        buf.writeVarInt(snapshot.networks().size());
        for (var network : snapshot.networks()) {
            buf.writeUtf(network.id(), 64);
            buf.writeUtf(network.name(), 64);
            buf.writeUtf(network.category(), 32);
            buf.writeUtf(network.access(), 16);
            buf.writeVarInt(network.containers());
            buf.writeVarInt(network.online());
            buf.writeVarInt(network.items());
        }
        buf.writeVarInt(snapshot.containers().size());
        for (var container : snapshot.containers()) {
            buf.writeUtf(container.id(), 64);
            buf.writeUtf(container.network(), 64);
            buf.writeUtf(container.name(), 64);
            buf.writeUtf(container.category(), 32);
            buf.writeVarInt(container.priority());
            buf.writeVarInt(container.distance());
            buf.writeEnum(container.link());
            buf.writeVarInt(container.slots());
            buf.writeVarInt(container.used());
            buf.writeLong(container.pos());
        }
        buf.writeVarInt(snapshot.items().size());
        for (var item : snapshot.items()) {
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, item.stack());
            buf.writeVarInt(item.count());
            buf.writeVarInt(item.sources().size());
            for (var source : item.sources()) {
                buf.writeUtf(source.container(), 64);
                buf.writeUtf(source.network(), 64);
                buf.writeVarInt(source.count());
                buf.writeVarInt(source.distance());
                buf.writeEnum(source.link());
            }
        }
        buf.writeVarInt(snapshot.candidates().size());
        for (var candidate : snapshot.candidates()) {
            buf.writeLong(candidate.pos());
            buf.writeUtf(candidate.name(), 64);
            buf.writeVarInt(candidate.distance());
            buf.writeBoolean(candidate.bound());
        }
        buf.writeVarInt(snapshot.containersTotal());
        buf.writeVarInt(snapshot.containersOnline());
        buf.writeVarInt(snapshot.slots());
        buf.writeVarInt(snapshot.used());
        buf.writeVarInt(snapshot.history().size());
        for (Component entry : snapshot.history()) ComponentSerialization.STREAM_CODEC.encode(buf,entry);
        ComponentSerialization.STREAM_CODEC.encode(buf,snapshot.message());
        var auto = snapshot.automation();
        buf.writeBoolean(auto.deposit()); buf.writeBoolean(auto.refill());
        buf.writeBoolean(auto.sort()); buf.writeBoolean(auto.combatPause()); buf.writeBoolean(auto.signalReady());
        buf.writeUtf(auto.signal(), 8); buf.writeUtf(auto.source(), 64); buf.writeUtf(auto.target(), 64);
        buf.writeVarInt(auto.allow()); buf.writeVarInt(auto.deny()); buf.writeVarInt(auto.budget());
        buf.writeVarInt(auto.rules().size());
        for (var rule : auto.rules()) {
            buf.writeUtf(rule.item(), 96);
            buf.writeVarInt(rule.minimum()); buf.writeVarInt(rule.target());
            buf.writeUtf(rule.network(), 64);
        }
        var view = snapshot.memberView();
        buf.writeVarInt(view.totalMembers());
        buf.writeVarInt(view.dailyLimit());
        buf.writeVarInt(view.remaining());
        buf.writeBoolean(view.canEditLimit());
        buf.writeVarInt(view.members().size());
        for (var member : view.members()) {
            buf.writeUtf(member.id(), 36);
            buf.writeUtf(member.label(), 36);
            buf.writeUtf(member.access(), 16);
            buf.writeBoolean(member.online());
        }
    }

    private static Snapshot readSnapshot(RegistryFriendlyByteBuf buf) {
        int revision = buf.readVarInt();
        String selected = buf.readUtf(64);
        int networkCount = count(buf, 256);
        var networks = new ArrayList<NetworkInfo>(networkCount);
        for (int i = 0; i < networkCount; i++) {
            networks.add(new NetworkInfo(buf.readUtf(64), buf.readUtf(64), buf.readUtf(32), buf.readUtf(16),
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt()));
        }
        int containerCount = count(buf, 4096);
        var containers = new ArrayList<ContainerInfo>(containerCount);
        for (int i = 0; i < containerCount; i++) {
            containers.add(new ContainerInfo(buf.readUtf(64), buf.readUtf(64), buf.readUtf(64), buf.readUtf(32),
                    buf.readVarInt(), buf.readVarInt(), buf.readEnum(Link.class), buf.readVarInt(), buf.readVarInt(), buf.readLong()));
        }
        int itemCount = count(buf, 2048);
        var items = new ArrayList<ItemInfo>(itemCount);
        for (int i = 0; i < itemCount; i++) {
            var stack = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
            int total = buf.readVarInt();
            int sourceCount = count(buf, MAX_ITEM_SOURCES);
            var sources = new ArrayList<Source>(sourceCount);
            for (int s = 0; s < sourceCount; s++) {
                sources.add(new Source(buf.readUtf(64), buf.readUtf(64), buf.readVarInt(), buf.readVarInt(),
                        buf.readEnum(Link.class)));
            }
            items.add(new ItemInfo(stack, total, List.copyOf(sources)));
        }
        int candidateCount = count(buf, 128);
        var candidates = new ArrayList<Candidate>(candidateCount);
        for (int i = 0; i < candidateCount; i++) {
            candidates.add(new Candidate(buf.readLong(), buf.readUtf(64), buf.readVarInt(), buf.readBoolean()));
        }
        int containersTotal = buf.readVarInt(), containersOnline = buf.readVarInt();
        int slots = buf.readVarInt(), used = buf.readVarInt();
        int historySize = count(buf, 32);
        var history = new ArrayList<Component>(historySize);
        for (int i = 0; i < historySize; i++) history.add(ComponentSerialization.STREAM_CODEC.decode(buf));
        var message = ComponentSerialization.STREAM_CODEC.decode(buf);
        boolean deposit = buf.readBoolean(), refill = buf.readBoolean();
        boolean sort = buf.readBoolean(), combatPause = buf.readBoolean(), signalReady = buf.readBoolean();
        String signal = buf.readUtf(8), source = buf.readUtf(64), target = buf.readUtf(64);
        int allow = count(buf, 64), deny = count(buf, 64), budget = count(buf, 27);
        int ruleCount = count(buf,64);
        var rules = new ArrayList<WarehouseSettings.Rule>(ruleCount);
        for (int i = 0; i < ruleCount; ++i)
            rules.add(new WarehouseSettings.Rule(buf.readUtf(96),buf.readVarInt(),buf.readVarInt(),buf.readUtf(64)));
        int membersTotal = count(buf, 65_536);
        int dailyLimit = count(buf, WarehouseAllowance.MAX_LIMIT);
        int remaining = buf.readVarInt();
        boolean editLimit = buf.readBoolean();
        int membersCount = count(buf, WarehouseStore.MAX_MEMBERS);
        var members = new ArrayList<MemberInfo>(membersCount);
        for (int i = 0; i < membersCount; i++)
            members.add(new MemberInfo(buf.readUtf(36), buf.readUtf(36), buf.readUtf(16), buf.readBoolean()));
        return new Snapshot(revision, selected, List.copyOf(networks), List.copyOf(containers), List.copyOf(items),
                List.copyOf(candidates), containersTotal, containersOnline, slots, used, List.copyOf(history),
                message, new Automation(deposit, refill, sort, combatPause, signalReady, signal, source, target, allow, deny, budget, List.copyOf(rules)),
                new MemberView(List.copyOf(members), membersTotal, dailyLimit, remaining, editLimit));
    }

    private static int count(RegistryFriendlyByteBuf buf, int limit) {
        int value = buf.readVarInt();
        if (value < 0 || value > limit) throw new io.netty.handler.codec.DecoderException("Invalid warehouse size");
        return value;
    }
}
