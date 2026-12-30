package dev.arglasses.storage;

import dev.arglasses.ARGlasses;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.resources.ResourceKey;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** 订阅 -> 服务端扩展仓 -> 本人只读快照。读取并不打开容器，也不提供写入命令。 */
public final class BackpackWatch {
    private static final Map<ServerPlayer, Watch> WATCH = new WeakHashMap<>();
    private static final class Watch {
        final ResourceKey<Level> level;
        final int token;
        ItemStack[] last;
        long revision=-1;
        int writable=-1;
        boolean expanded;
        Watch(ResourceKey<Level> level,int token) {this.level=level;this.token=token;}
    }
    private BackpackWatch() {}

    public record Snapshot(int token, boolean expanded, ItemStack[] items) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = new Type<>(ARGlasses.id("backpack_snapshot"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Snapshot> CODEC = StreamCodec.of(
                (buf, data) -> {
                    buf.writeVarInt(data.token);
                    buf.writeBoolean(data.expanded);
                    buf.writeVarInt(data.items.length);
                    for (var stack : data.items) ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, stack);
                }, buf -> {
                    int token = buf.readVarInt();
                    boolean expanded = buf.readBoolean();
                    int size=buf.readVarInt();
                    if(size<0||size>StorageCapacity.MENU_LIMIT) throw new io.netty.handler.codec.DecoderException("Invalid backpack size");
                    var stacks=new ItemStack[size];
                    for (int i = 0; i < stacks.length; i++) stacks[i] = ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
                    return new Snapshot(token, expanded, stacks);
                });
        @Override public Type<Snapshot> type() { return TYPE; }
    }

    public static void subscribe(ServerPlayer player, int token, boolean enabled) {
        var prior = WATCH.get(player);
        if (!enabled) {
            if (prior != null && prior.token == token) WATCH.remove(player);
            return;
        }
        if (!eligible(player) || token <= 0 || (prior != null && prior.token == token)) return;
        var watch = new Watch(player.level().dimension(),token);
        WATCH.put(player, watch);
        publish(player, watch);
    }

    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var watch = WATCH.get(player);
        if (watch == null) return;
        if (!eligible(player) || !watch.level.equals(player.level().dimension())) {
            WATCH.remove(player);
        } else publish(player, watch);
    }

    private static boolean eligible(ServerPlayer player) {
        return Storage.canOpen(player);
    }

    private static void publish(ServerPlayer player, Watch watch) {
        long revision=Storage.revision(player);
        int writable=Storage.accessible(player);
        boolean expanded = dev.arglasses.craft.HoloCraftProgress.expanded(player);
        if(watch.last!=null && watch.revision==revision && watch.writable==writable && watch.expanded==expanded) return;
        watch.revision=revision;
        watch.writable=writable;
        var source = Storage.contents(player);
        int size=Storage.visibleSlots(player);
        boolean resize = watch.last == null || watch.last.length != size;
        boolean changed = resize || expanded != watch.expanded;
        watch.expanded = expanded;
        if (resize) watch.last = new ItemStack[size];
        for (int i = 0; i < watch.last.length; i++) {
            var stack = source.getStackInSlot(i);
            if (watch.last[i] != null && ItemStack.matches(watch.last[i], stack)) continue;
            watch.last[i] = stack.copy();
            changed = true;
        }
        // 仅扩展仓有单独网络通知。主包、装备及快捷栏仍由 Minecraft 和眼镜附件同步。
        if (changed) PacketDistributor.sendToPlayer(player, new Snapshot(watch.token, expanded, watch.last.clone()));
    }
}
