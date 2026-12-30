package dev.arglasses.craft;

import dev.arglasses.ARGlasses;
import dev.arglasses.storage.BackpackMenu;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameRules;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** 客户端只发送意图。配方、格子、物品和结果全部从当前玩家菜单重新取得。 */
public final class HoloCraftNetwork {
    public enum Action { INSPECT, FILL, BATCH, CLEAR, FAVORITE, ACK, LOCK_SLOT }
    public static final ResourceLocation NONE = ARGlasses.id("no_recipe");
    private static Consumer<Reply> receiver = ignored -> {};

    private HoloCraftNetwork() {}

    public static void bindClient(Consumer<Reply> handler) { receiver = handler; }

    public record Request(int menu, long session, int seq, Action action, ResourceLocation recipe, int amount, String network)
            implements CustomPacketPayload {
        public Request(int menu,long session,int seq,Action action,ResourceLocation recipe,int amount) {
            this(menu,session,seq,action,recipe,amount,"");
        }
        public static final Type<Request> TYPE = new Type<>(ARGlasses.id("holocraft_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of((buf, req) -> {
            buf.writeVarInt(req.menu);
            buf.writeLong(req.session);
            buf.writeVarInt(req.seq);
            buf.writeEnum(req.action);
            buf.writeResourceLocation(req.recipe);
            buf.writeVarInt(req.amount);
            buf.writeUtf(req.network,36);
        }, buf -> new Request(buf.readVarInt(), buf.readLong(), buf.readVarInt(), buf.readEnum(Action.class),
                buf.readResourceLocation(), buf.readVarInt(),buf.readUtf(36)));
        @Override public Type<Request> type() { return TYPE; }
    }

    public record Reply(int menu, long session, Action action, ResourceLocation recipe, CraftInventory.Availability availability,
                        int crafted, List<ResourceLocation> favorites, List<ResourceLocation> recent, java.util.Set<Integer> locks) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ARGlasses.id("holocraft_reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> CODEC = StreamCodec.of((buf, reply) -> {
            buf.writeVarInt(reply.menu);
            buf.writeLong(reply.session);
            buf.writeEnum(reply.action);
            buf.writeResourceLocation(reply.recipe);
            var a = reply.availability;
            buf.writeEnum(a.status());
            buf.writeVarInt(a.possible());
            buf.writeVarInt(a.missing());
            buf.writeVarInt(a.main());
            buf.writeVarInt(a.extra());
            buf.writeVarInt(a.grid());
            buf.writeVarInt(a.warehouse());
            buf.writeVarInt(reply.crafted);
            writeList(buf, reply.favorites);
            writeList(buf, reply.recent);
            buf.writeVarInt(reply.locks.size());
            for (int slot : reply.locks) buf.writeVarInt(slot);
        }, buf -> new Reply(buf.readVarInt(), buf.readLong(), buf.readEnum(Action.class), buf.readResourceLocation(),
                new CraftInventory.Availability(buf.readEnum(CraftInventory.Status.class), buf.readVarInt(), buf.readVarInt(),
                        buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt()), buf.readVarInt(),
                readList(buf, HoloCraftProgress.FAVORITE_LIMIT), readList(buf, HoloCraftProgress.RECENT_LIMIT), readLocks(buf)));
        @Override public Type<Reply> type() { return TYPE; }
    }

    private static void writeList(RegistryFriendlyByteBuf buf, List<ResourceLocation> values) {
        buf.writeVarInt(values.size());
        for (ResourceLocation id : values) buf.writeResourceLocation(id);
    }

    private static List<ResourceLocation> readList(RegistryFriendlyByteBuf buf, int limit) {
        int size = buf.readVarInt();
        if (size < 0 || size > limit) throw new io.netty.handler.codec.DecoderException("Invalid HoloCraft list size");
        var values = new ArrayList<ResourceLocation>(size);
        for (int i = 0; i < size; i++) values.add(buf.readResourceLocation());
        return List.copyOf(values);
    }

    private static java.util.Set<Integer> readLocks(RegistryFriendlyByteBuf buf) {
        int size = buf.readVarInt();
        if (size < 0 || size > CraftLocks.LIMIT) throw new io.netty.handler.codec.DecoderException("Invalid HoloCraft lock size");
        var locks = new java.util.HashSet<Integer>(size);
        for (int i = 0; i < size; i++) locks.add(buf.readVarInt());
        return java.util.Set.copyOf(locks);
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE, Request.CODEC, (request, context) -> {
            if (context.player() instanceof ServerPlayer player && player.containerMenu instanceof BackpackMenu menu
                    && menu.accept(player, request.menu, request.session, request.seq)) run(player, menu, request);
        });
        registrar.playToClient(Reply.TYPE, Reply.CODEC, (reply, context) -> receiver.accept(reply));
    }

    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(player.containerMenu instanceof BackpackMenu menu)
                || !menu.readyForUpgrade(player)) return;
        player.closeContainer();
        BackpackMenu.open(player);
    }

    public static void placeNative(ServerPlayer player, BackpackMenu menu, ResourceLocation id, boolean maximum) {
        if (menu.allowAction(player)) run(player, menu, new Request(menu.containerId, menu.session(), 0, Action.FILL, id, maximum ? 64 : 1));
    }

    private static RecipeHolder<CraftingRecipe> resolve(ServerPlayer player, BackpackMenu menu, ResourceLocation id) {
        var recipes = player.serverLevel().getRecipeManager();
        var raw = recipes.byKey(id).orElse(null);
        if (raw == null || !(raw.value() instanceof CraftingRecipe recipe) || recipe.getType() != RecipeType.CRAFTING
                || !recipe.canCraftInDimensions(menu.getGridWidth(), menu.getGridHeight())
                || player.level().getGameRules().getBoolean(GameRules.RULE_LIMITED_CRAFTING)
                && !recipe.isSpecial() && !player.getRecipeBook().contains(raw)) return null;
        return new RecipeHolder<>(raw.id(), recipe);
    }

    private static void run(ServerPlayer player, BackpackMenu menu, Request req) {
        if (!HoloCraftConfig.ENABLED.get()) return;
        if (req.action == Action.ACK) {
            if (menu.getGridWidth() == 3 && menu.unlockAnimation()) HoloCraftProgress.acknowledge(player);
            return;
        }
        if (req.action == Action.LOCK_SLOT) {
            if (menu.getCarried().isEmpty()) {
                CraftLocks.set(player, menu, req.amount);
                sync(player, menu);
            }
            return;
        }
        if (req.action == Action.CLEAR) {
            if (menu.getCarried().isEmpty()) {
                var status = CraftInventory.clear(menu) ? CraftInventory.Status.READY : CraftInventory.Status.SPACE;
                reply(player, menu, req.action, NONE, empty(status), 0);
            }
            return;
        }
        var holder = resolve(player, menu, req.recipe);
        if (holder == null) return;
        if (req.action == Action.FAVORITE) {
            if (req.amount == 0 || req.amount == 1) HoloCraftProgress.favorite(player, req.recipe, req.amount == 1);
            reply(player, menu, req.action, req.recipe, empty(CraftInventory.Status.READY), 0);
            return;
        }
        if (req.action != Action.INSPECT && !menu.getCarried().isEmpty()) return;
        if (req.action == Action.BATCH) {
            if (req.amount < 1 || req.amount > menu.batchLimit() || !HoloCraftConfig.BATCH.get() || !menu.allowBatch(player)) return;
            batch(player, menu, holder, req.amount, req.network);
            return;
        }
        if (req.amount < 1 || req.amount > 64) return;
        var availability = CraftInventory.inspect(player, menu, holder.value(), req.amount, req.action == Action.FILL, req.network);
        reply(player, menu, req.action, req.recipe, availability, 0);
    }

    private static void batch(ServerPlayer player, BackpackMenu menu, RecipeHolder<CraftingRecipe> recipe, int requests, String network) {
        // 每次重新匹配和计算真实产物。每个请求有固定次数和时间预算。
        int crafted = 0;
        var stop = CraftInventory.Status.READY;
        long limit = System.nanoTime() + 4_000_000;
        for (int i = 0; i < Math.min(requests, HoloCraftConfig.BATCH_LIMIT.get()); i++) {
            if (i != 0 && System.nanoTime() >= limit) break;
            if (!menu.recipeMatches(recipe)) {
                var fill = CraftInventory.inspect(player, menu, recipe.value(), 1, true, network);
                if (fill.status() != CraftInventory.Status.READY) {
                    stop = fill.status();
                    break;
                }
            }
            var output = menu.takeToInventory(player, recipe);
            if (output.isEmpty()) {
                stop = CraftInventory.Status.SPACE;
                break;
            }
            crafted += output.getCount();
        }
        var availability = CraftInventory.inspect(player, menu, recipe.value(), 1, false, network);
        if (stop != CraftInventory.Status.READY) availability = new CraftInventory.Availability(stop,
                availability.possible(), availability.missing(), availability.main(), availability.extra(), availability.grid(), availability.warehouse());
        reply(player, menu, Action.BATCH, recipe.id(), availability, crafted);
    }

    private static CraftInventory.Availability empty(CraftInventory.Status status) {
        return new CraftInventory.Availability(status, 0, 0, 0, 0, 0);
    }

    public static void syncProgressIfChanged(ServerPlayer player, BackpackMenu menu) {
        if (menu.markProgress(HoloCraftProgress.get(player))) sync(player, menu);
    }

    public static void sync(ServerPlayer player, BackpackMenu menu) {
        reply(player, menu, Action.ACK, NONE, empty(CraftInventory.Status.READY), 0);
    }

    private static void reply(ServerPlayer player, BackpackMenu menu, Action action, ResourceLocation recipe,
                              CraftInventory.Availability availability, int crafted) {
        var state = HoloCraftProgress.get(player);
        menu.markProgress(state);
        PacketDistributor.sendToPlayer(player, new Reply(menu.containerId, menu.session(), action, recipe, availability,
                crafted, state.favorites(), state.recent(), CraftLocks.get(player)));
    }
}
