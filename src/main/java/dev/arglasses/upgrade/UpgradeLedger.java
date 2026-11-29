package dev.arglasses.upgrade;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

/** 所有维度共用一份服务端收据。复制、交换或销毁物品均不能新增可返还凭证。 */
final class UpgradeLedger extends SavedData {
    record Receipt(UUID owner, String tier, int levels, long points) {}
    private static final Factory<UpgradeLedger> FACTORY = new Factory<>(UpgradeLedger::new, UpgradeLedger::load, null);
    private final Map<UUID, Receipt> open = new HashMap<>();
    private long paidLevels, paidPoints, returnedLevels, returnedPoints, redemptions;

    static UpgradeLedger of(ServerPlayer player) {
        return player.server.overworld().getDataStorage().computeIfAbsent(FACTORY, "arglasses_upgrade_xp");
    }

    UUID issue(UUID owner, String tier, int levels, long points) {
        UUID id = UUID.randomUUID();
        open.put(id, new Receipt(owner, tier, levels, points));
        paidLevels += levels;
        paidPoints += points;
        setDirty();
        return id;
    }

    Receipt take(UUID id, UUID owner, String tier) {
        Receipt receipt = open.get(id);
        if (receipt == null || !receipt.owner.equals(owner) || !receipt.tier.equals(tier)) return null;
        open.remove(id);
        setDirty();
        return receipt;
    }

    void returned(int levels, long points) {
        returnedLevels += levels;
        returnedPoints += points;
        redemptions++;
        setDirty();
    }

    static UpgradeLedger load(CompoundTag tag, HolderLookup.Provider registries) {
        var ledger = new UpgradeLedger();
        ledger.paidLevels = tag.getLong("paid_levels");
        ledger.paidPoints = tag.getLong("paid_points");
        ledger.returnedLevels = tag.getLong("returned_levels");
        ledger.returnedPoints = tag.getLong("returned_points");
        ledger.redemptions = tag.getLong("redemptions");
        var receipts = tag.getList("receipts", Tag.TAG_COMPOUND);
        for (int i = 0; i < receipts.size(); i++) {
            var entry = receipts.getCompound(i);
            int levels = entry.getInt("levels");
            long points = entry.getLong("points");
            if (entry.hasUUID("id") && entry.hasUUID("owner") && levels >= 1 && levels <= 6 && points > 0)
                ledger.open.put(entry.getUUID("id"), new Receipt(entry.getUUID("owner"), entry.getString("tier"), levels, points));
        }
        return ledger;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putLong("paid_levels", paidLevels);
        tag.putLong("paid_points", paidPoints);
        tag.putLong("returned_levels", returnedLevels);
        tag.putLong("returned_points", returnedPoints);
        tag.putLong("redemptions", redemptions);
        var receipts = new ListTag();
        open.forEach((id, receipt) -> {
            var entry = new CompoundTag();
            entry.putUUID("id", id);
            entry.putUUID("owner", receipt.owner);
            entry.putString("tier", receipt.tier);
            entry.putInt("levels", receipt.levels);
            entry.putLong("points", receipt.points);
            receipts.add(entry);
        });
        tag.put("receipts", receipts);
        return tag;
    }
}
