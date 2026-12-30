package dev.arglasses.craft;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.arglasses.ARGlasses;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.function.Supplier;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** 玩家数据独立于科技经验和眼镜物品，使用不可变快照处理重生与复制。 */
public final class HoloCraftProgress {
    public static final int FAVORITE_LIMIT = 64, RECENT_LIMIT = 16;
    public record Progress(int version, boolean unlocked, boolean pending, List<ResourceLocation> favorites,
                           List<ResourceLocation> recent) {
        public static final Progress EMPTY = new Progress(1, false, false, List.of(), List.of());
        static final Codec<Progress> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.optionalFieldOf("version", 1).forGetter(Progress::version),
                Codec.BOOL.optionalFieldOf("unlocked", false).forGetter(Progress::unlocked),
                Codec.BOOL.optionalFieldOf("pending", false).forGetter(Progress::pending),
                ResourceLocation.CODEC.listOf(0, FAVORITE_LIMIT).optionalFieldOf("favorites", List.of()).forGetter(Progress::favorites),
                ResourceLocation.CODEC.listOf(0, RECENT_LIMIT).optionalFieldOf("recent", List.of()).forGetter(Progress::recent)
        ).apply(i, Progress::new));
    }

    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, ARGlasses.ID);
    private static final Supplier<AttachmentType<Progress>> DATA = ATTACHMENTS.register("holocraft",
            () -> AttachmentType.builder(() -> Progress.EMPTY).serialize(Progress.CODEC).copyOnDeath().build());

    private HoloCraftProgress() {}

    public static Progress get(ServerPlayer player) { return player.getData(DATA); }
    public static boolean expanded(ServerPlayer player) { return HoloCraftConfig.ENABLED.get(); }

    public static void crafted(PlayerEvent.ItemCraftedEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getCrafting().is(Items.CRAFTING_TABLE)
                && HoloCraftConfig.UNLOCK.get()) unlock(player);
    }

    public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && HoloCraftConfig.UNLOCK.get() && !get(player).unlocked()
                && player.getStats().getValue(Stats.ITEM_CRAFTED.get(Items.CRAFTING_TABLE)) > 0) unlock(player);
    }

    private static boolean unlock(ServerPlayer player) {
        var state = get(player);
        if (state.unlocked()) return false;
        player.setData(DATA, new Progress(state.version(), true, true, state.favorites(), state.recent()));
        return true;
    }

    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("xgholocraft").requires(source -> source.hasPermission(2))
                .then(Commands.literal("unlock").then(Commands.argument("players", EntityArgument.players())
                        .executes(context -> {
                            int count = 0;
                            for (ServerPlayer player : EntityArgument.getPlayers(context, "players")) if (unlock(player)) count++;
                            int updated = count;
                            context.getSource().sendSuccess(() -> Component.translatable("holocraft.arglasses.admin", updated), true);
                            return count;
                        }))));
    }

    public static void acknowledge(ServerPlayer player) {
        update(player, state -> state.pending() ? new Progress(state.version(), state.unlocked(), false, state.favorites(), state.recent()) : state);
    }

    public static void favorite(ServerPlayer player, ResourceLocation id, boolean enabled) {
        if (!HoloCraftConfig.FAVORITES.get()) return;
        update(player, state -> {
            if (state.favorites().contains(id) == enabled || (enabled && state.favorites().size() == FAVORITE_LIMIT)) return state;
            var next = new ArrayList<>(state.favorites());
            if (enabled) next.add(id); else next.remove(id);
            return new Progress(state.version(), state.unlocked(), state.pending(), List.copyOf(next), state.recent());
        });
    }

    public static void craftedRecipe(ServerPlayer player, ResourceLocation id) {
        if (!HoloCraftConfig.HISTORY.get()) return;
        update(player, state -> {
            if (!state.recent().isEmpty() && state.recent().getFirst().equals(id)) return state;
            var recent = new ArrayList<>(state.recent());
            recent.remove(id);
            recent.addFirst(id);
            if (recent.size() > RECENT_LIMIT) recent.removeLast();
            return new Progress(state.version(), state.unlocked(), state.pending(), state.favorites(), List.copyOf(recent));
        });
    }

    private static void update(ServerPlayer player, UnaryOperator<Progress> change) {
        var state = get(player);
        var next = change.apply(state);
        if (state != next) player.setData(DATA, next);
    }
}
