package dev.arglasses.warehouse;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** 每个仓储网络的普通成员领取限额。仅在服务端已提交扣取后记账，UTC 日期跨服重启延续。 */
final class WarehouseAllowance {
    static final int MAX_LIMIT = 100_000;
    private static final int MAX_DAILY_BORROWERS = 2048;
    private static final long MILLIS_PER_DAY = 86_400_000;
    private final Map<UUID, Integer> taken = new HashMap<>();
    private long day = -1;
    private int limit;

    static long currentDay() { return Math.floorDiv(System.currentTimeMillis(), MILLIS_PER_DAY); }
    int limit() { return limit; }
    void limit(int value) { limit = Math.clamp(value, 0, MAX_LIMIT); }

    int remaining(UUID player, long today) {
        if (limit == 0) return Integer.MAX_VALUE;
        // 主机时间倒退时仍使用最后一次记录日，避免重复发放。
        if (today > day) return limit;
        if (taken.size() >= MAX_DAILY_BORROWERS && !taken.containsKey(player)) return 0;
        return Math.max(0, limit - taken.getOrDefault(player, 0));
    }

    void consumed(UUID player, int amount, long today) {
        if (limit == 0 || amount <= 0) return;
        if (today > day) {
            day = today;
            taken.clear();
        }
        taken.merge(player, amount, (previous, add) -> Math.min(MAX_LIMIT, previous + add));
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putInt("limit", limit);
        tag.putLong("day", day);
        var entries = new ListTag();
        taken.forEach((id, count) -> {
            var entry = new CompoundTag();
            entry.putUUID("id", id);
            entry.putInt("count", count);
            entries.add(entry);
        });
        tag.put("taken", entries);
        return tag;
    }

    void load(CompoundTag tag) {
        limit(tag.getInt("limit"));
        day = tag.contains("day", Tag.TAG_LONG) ? tag.getLong("day") : -1;
        taken.clear();
        var entries = tag.getList("taken", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(entries.size(), MAX_DAILY_BORROWERS); i++) {
            var entry = entries.getCompound(i);
            if (entry.hasUUID("id") && entry.getInt("count") > 0)
                taken.put(entry.getUUID("id"), Math.min(MAX_LIMIT, entry.getInt("count")));
        }
    }
}
