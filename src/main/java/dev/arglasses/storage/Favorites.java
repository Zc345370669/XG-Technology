package dev.arglasses.storage;

import com.mojang.serialization.Codec;
import dev.arglasses.ARGlasses;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** 玩家收藏存于服务端。只约束智能操作，手动转移仍使用原版真实物品槽。 */
public final class Favorites {
    private static final int LIMIT=128;
    private static final Codec<Set<ResourceLocation>> CODEC=ResourceLocation.CODEC.listOf(0,LIMIT)
            .xmap(Set::copyOf,List::copyOf);
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS=DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES,ARGlasses.ID);
    private static final Supplier<AttachmentType<Set<ResourceLocation>>> DATA=ATTACHMENTS.register("inventory_favorites",
            () -> AttachmentType.<Set<ResourceLocation>>builder(() -> Set.of()).serialize(CODEC).copyOnDeath().build());
    private static Consumer<Set<ResourceLocation>> receiver=ignored -> {};

    private Favorites() {}
    public static ResourceLocation itemId(ItemStack item) {return BuiltInRegistries.ITEM.getKey(item.getItem());}
    public static void bindClient(Consumer<Set<ResourceLocation>> consumer) {receiver=consumer;}
    public static Set<ResourceLocation> items(ServerPlayer player) {return player.getData(DATA);}
    public static boolean contains(Set<ResourceLocation> favorites,ItemStack item) {
        return !item.isEmpty() && !favorites.isEmpty() && favorites.contains(itemId(item));
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Change.TYPE,Change.CODEC,(request,context)-> {
            if(!(context.player() instanceof ServerPlayer player) || !(player.containerMenu instanceof BackpackMenu menu)
                    || menu.containerId!=request.menu || !menu.stillValid(player) || !menu.getCarried().isEmpty()
                    || request.slot<9 || request.slot==45 || request.slot>=menu.firstGlassesSlot()) return;
            var stack=menu.getSlot(request.slot).getItem();
            if(stack.isEmpty() || !itemId(stack).equals(request.item)) return;
            var current=items(player);
            if(current.contains(request.item)==request.enabled || request.enabled && current.size()>=LIMIT) {
                send(player);
                return;
            }
            var next=new HashSet<>(current);
            if(request.enabled) next.add(request.item); else next.remove(request.item);
            player.setData(DATA,Set.copyOf(next));
            send(player);
        });
        registrar.playToClient(State.TYPE,State.CODEC,(state,context)->receiver.accept(state.items));
    }

    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if(event.getEntity() instanceof ServerPlayer player) send(player);
    }
    public static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if(event.getEntity() instanceof ServerPlayer player) send(player);
    }
    private static void send(ServerPlayer player) {PacketDistributor.sendToPlayer(player,new State(items(player)));}

    public record Change(int menu,int slot,ResourceLocation item,boolean enabled) implements CustomPacketPayload {
        public static final Type<Change> TYPE=new Type<>(ARGlasses.id("inventory_favorite_change"));
        static final StreamCodec<RegistryFriendlyByteBuf,Change> CODEC=StreamCodec.of((buffer,change)-> {
            buffer.writeVarInt(change.menu);buffer.writeVarInt(change.slot);
            buffer.writeResourceLocation(change.item);buffer.writeBoolean(change.enabled);
        },buffer->new Change(buffer.readVarInt(),buffer.readVarInt(),buffer.readResourceLocation(),buffer.readBoolean()));
        @Override public Type<Change> type() {return TYPE;}
    }
    private record State(Set<ResourceLocation> items) implements CustomPacketPayload {
        static final Type<State> TYPE=new Type<>(ARGlasses.id("inventory_favorites_state"));
        static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC=StreamCodec.of((buffer,state)-> {
            buffer.writeVarInt(state.items.size());
            for(var id:state.items) buffer.writeResourceLocation(id);
        },buffer-> {
            int size=buffer.readVarInt();
            if(size<0 || size>LIMIT) throw new io.netty.handler.codec.DecoderException("Invalid favorite item count");
            var result=new HashSet<ResourceLocation>(size);
            for(int i=0;i<size;i++) result.add(buffer.readResourceLocation());
            return new State(Set.copyOf(result));
        });
        @Override public Type<State> type() {return TYPE;}
    }
}
