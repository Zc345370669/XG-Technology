package dev.arglasses.equipment;

import dev.arglasses.ARGlasses;
import java.util.EnumMap;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.attachment.AttachmentType;
import java.util.Collection;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jetbrains.annotations.Nullable;

/**
 * 原版人物槽 / 全息菜单
 *             |
 *             v
 * 服务端装备事务 --> WORN 附件 --> 玩家同步 --> HUD、原版及 YSM 模型
 * 只有一个正式槽；保留旧附件 ID、编解码器和旧物品键以读取已有存档。
 */
public final class Equipment {
    public static final int GLASSES_SLOT = 0;
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ARGlasses.ID);
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, ARGlasses.ID);
    private static final EnumMap<GlassesKind, Supplier<Item>> GLASSES = new EnumMap<>(GlassesKind.class);
    static {
        for (GlassesKind kind : GlassesKind.values()) {
            GLASSES.put(kind, ITEMS.register(kind.itemId(), () -> new GlassesNames.GlassesItem(new Item.Properties().stacksTo(1))));
        }
    }
    // 旧 ID 只保留解码。配方和创造分类由正式款式列表生成。
    private static final Supplier<Item> LEGACY_RIGHT = ITEMS.register("right_glasses",
            () -> new GlassesNames.GlassesItem(new Item.Properties().stacksTo(1)));
    public static final Supplier<AttachmentType<ItemStack>> WORN = ATTACHMENTS.register("worn", () ->
            AttachmentType.builder(() -> ItemStack.EMPTY).serialize(ItemStack.OPTIONAL_CODEC, stack -> !stack.isEmpty())
                    .copyOnDeath().sync(ItemStack.OPTIONAL_STREAM_CODEC).build());

    // 创造光标尚未确认接收的旧眼镜可跨断线恢复。
    static final Supplier<AttachmentType<ItemStack>> RETURNING = ATTACHMENTS.register("equipment_return", () ->
            AttachmentType.builder(() -> ItemStack.EMPTY).serialize(ItemStack.OPTIONAL_CODEC, stack -> !stack.isEmpty())
                    .copyOnDeath().build());

    private Equipment() {}

    public static ItemStack stack(GlassesKind kind) { return new ItemStack(GLASSES.get(kind).get()); }

    /**
     * 同一个栈整体换 ID。保留数量及完整组件补丁，包括显式移除的组件。
     * 未接触的原版箱子、潜影盒等仍能通过旧 ID 读取。
     */
    public static ItemStack migrateLegacy(ItemStack stack) {
        if (stack.isEmpty() || !stack.is(LEGACY_RIGHT.get())) return stack;
        return stack.transmuteCopy(GLASSES.get(GlassesKind.LEFT).get());
    }

    public static void prepareDrop(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || !(event.getEntity() instanceof ItemEntity drop)) return;
        ItemStack old = drop.getItem();
        ItemStack updated = migrateLegacy(old);
        if (updated != old) drop.setItem(updated);
        GlassesNames.assign(updated, event.getLevel().getRandom());
    }

    public static void preparePlayer(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack old = worn(player);
        ItemStack updated = migrateLegacy(old);
        if (kind(updated) != null && (!updated.has(GlassesNames.SEED.get()) || !updated.has(dev.arglasses.core.device.DeviceIdentity.UUID_COMPONENT.get()))) {
            if (updated == old) updated = old.copy();
            GlassesNames.assign(updated, player.getRandom());
        }
        if (updated != old) player.setData(WORN, updated);

        // 每十刻扫过原版物品栏；菜单光标与附件读取也有各自的事务入口。
        if (player.tickCount % 10 != 1) return;
        var inventory = player.getInventory();
        for (int index = 0; index < inventory.getContainerSize(); index++) {
            ItemStack existing = inventory.getItem(index);
            ItemStack replacement = migrateLegacy(existing);
            if (replacement != existing) inventory.setItem(index, replacement);
        }
    }

    public static ItemStack worn(Player player) { return player.getData(WORN); }

    @Nullable
    public static GlassesKind kind(ItemStack stack) {
        if (stack.isEmpty()) return null;
        if (stack.is(GLASSES.get(GlassesKind.LEFT).get()) || stack.is(LEGACY_RIGHT.get())) return GlassesKind.LEFT;
        return stack.is(GLASSES.get(GlassesKind.DUAL).get()) ? GlassesKind.DUAL : null;
    }

    public static boolean canEquip(ItemStack stack) {
        return stack.getCount() == 1 && kind(stack) != null;
    }

    /** 只接收空值或一副注册眼镜。复制完整组件，防止命名、升级与光标栈共享引用。 */
    public static void setWorn(ServerPlayer player, ItemStack stack) {
        if (!stack.isEmpty() && !canEquip(stack)) return;
        ItemStack copy = migrateLegacy(stack).copy();
        if (!copy.isEmpty()) GlassesNames.assign(copy, player.getRandom());
        player.setData(WORN, copy);
        if(!copy.isEmpty()) {
            dev.arglasses.core.smart.PlayerTech.migrate(player);
            dev.arglasses.core.smart.PlayerTech.sync(player,0);
        }
    }

    public static void appendDeathDrop(ServerPlayer player,Collection<ItemEntity> drops) {
        ItemStack stack = worn(player);
        if (stack.isEmpty() || player.level().getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY)
                || player.isSpectator()) return;
        ItemEntity drop = new ItemEntity(player.level(), player.getX(), player.getY() + 0.25, player.getZ(), migrateLegacy(stack).copy());
        drop.setDefaultPickUpDelay();
        drops.add(drop);
        player.setData(WORN, ItemStack.EMPTY);
    }
}
