package dev.arglasses.upgrade;

import com.mojang.serialization.Codec;
import dev.arglasses.ARGlasses;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.network.Requests.UpgradeReport;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class Upgrades {
    public static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(net.minecraft.core.registries.Registries.DATA_COMPONENT_TYPE, ARGlasses.ID);
    public static final Supplier<DataComponentType<ModuleLevels>> LEVELS = COMPONENTS.registerComponentType("levels",
            builder -> builder.persistent(ModuleLevels.CODEC).networkSynchronized(ByteBufCodecs.fromCodec(ModuleLevels.CODEC)));
    private static final Codec<Map<String, UUID>> RECEIPT_CODEC = Codec.unboundedMap(Codec.STRING, UUIDUtil.CODEC).xmap(Map::copyOf, Map::copyOf);
    private static final Supplier<DataComponentType<Map<String, UUID>>> RECEIPTS = COMPONENTS.registerComponentType("xp_receipts",
            builder -> builder.persistent(RECEIPT_CODEC));

    private Upgrades() {}

    public static ModuleLevels levels(ItemStack stack) { return stack.getOrDefault(LEVELS, ModuleLevels.EMPTY); }

    /** 从装备同步附件读取等级，保留旧版组件键及效果查询接口。 */
    public static int level(Player player, UpgradeModule module) {
        ItemStack worn = Equipment.worn(player);
        return Equipment.kind(worn) == null ? 0 : levels(worn).level(module);
    }

    public static void change(ServerPlayer player, int index, int expectedLevel, boolean increase) {
        ItemStack worn = Equipment.worn(player);
        if (!player.isAlive() || player.isSpectator() || player.containerMenu != player.inventoryMenu
                || !Equipment.canEquip(worn) || index < 0 || index >= UpgradeModule.values().length) {
            report(player, 1, 0, 0);
            return;
        }
        var module = UpgradeModule.values()[index];
        var levels = levels(worn);
        int stored = levels.level(module);
        int current = module.effectiveLevel(stored);
        if (stored != expectedLevel) { report(player, 2, current, 0); return; }
        if (increase && module == UpgradeModule.STORAGE_EXPANSION) { report(player, 7, 0, 0); return; }
        if (increase && current >= module.maxLevel()) { report(player, 3, current, 0); return; }
        if (!increase && current <= module.minimumLevel()) { report(player, 8, current, 0); return; }

        int next = increase ? current + 1 : current - 1;
        var updated = worn.copy();
        var receipts = new HashMap<>(worn.getOrDefault(RECEIPTS.get(), Map.of()));
        if (increase) {
            int cost = module.costForNextLevel(current);
            if (player.experienceLevel < cost) { report(player, 4, cost, 0); return; }
            long before = XpLevels.total(player.experienceLevel, player.experienceProgress);
            player.giveExperienceLevels(-cost);
            long paid = before - XpLevels.total(player.experienceLevel, player.experienceProgress);
            String tier = tier(module, next);
            receipts.put(tier, UpgradeLedger.of(player).issue(player.getUUID(), tier, cost, paid));
            commit(player, updated, levels.with(module, next), receipts);
            report(player, 0, next, cost);
            return;
        }

        // 旧材料等级没有收据。跨维度、死亡或复制栈都无法让已消费收据再次兑付。
        String tier = tier(module, current);
        UUID id = receipts.remove(tier);
        long credited = 0;
        int restored = 0;
        boolean capped = false;
        if (id != null) {
            var ledger = UpgradeLedger.of(player);
            var receipt = ledger.take(id, player.getUUID(), tier);
            if (receipt != null) {
                int previous = player.experienceLevel;
                float fraction = player.experienceProgress;
                long before = XpLevels.total(previous, fraction);
                credited = XpLevels.refund(previous, fraction, receipt.levels(), receipt.points());
                var target = XpLevels.position(before + credited);
                restored = target.level() - previous;
                capped = restored < receipt.levels();
                ledger.returned(restored, credited);
                // 降级时先落盘消费凭证，再设置玩家经验。中断时不会重复兑付。
                player.server.overworld().getDataStorage().save();
                player.setExperienceLevels(target.level());
                player.setExperiencePoints(target.progress());
            }
        }
        commit(player, updated, levels.with(module, next), receipts);
        report(player, credited == 0 ? 6 : capped ? 10 : 9, next,
                capped ? (int)Math.min(Integer.MAX_VALUE, credited) : restored);
    }

    private static String tier(UpgradeModule module, int level) { return module.id() + "/" + level; }

    private static void commit(ServerPlayer player, ItemStack stack, ModuleLevels levels, Map<String, UUID> receipts) {
        stack.set(LEVELS, levels);
        if (receipts.isEmpty()) stack.remove(RECEIPTS.get());
        else stack.set(RECEIPTS.get(), Map.copyOf(receipts));
        player.setData(Equipment.WORN, stack);
        player.inventoryMenu.broadcastChanges();
    }

    private static void report(ServerPlayer player, int status, int value, int xp) {
        PacketDistributor.sendToPlayer(player, new UpgradeReport(status, value, xp));
    }
}
