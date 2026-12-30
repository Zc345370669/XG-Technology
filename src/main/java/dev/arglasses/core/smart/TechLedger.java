package dev.arglasses.core.smart;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.Map;

/** 科技账本在一次服务端操作中整体替换。余额由总点数与已分配等级推导。 */
record TechLedger(int highest, int total, int legacySlots, long revision,
                  Map<String, Integer> survival, Map<String, Integer> creative) {
    static final TechLedger EMPTY = new TechLedger(0, 0, 0, 0, Map.of(), Map.of());
    private static final Codec<Map<String, Integer>> LEVELS = Codec.unboundedMap(Codec.STRING, Codec.intRange(0, 5));
    static final Codec<TechLedger> CODEC = RecordCodecBuilder.create(b -> b.group(
            Codec.intRange(0, Integer.MAX_VALUE).fieldOf("highest_xp").forGetter(TechLedger::highest),
            Codec.intRange(0, Integer.MAX_VALUE).fieldOf("total_tp").forGetter(TechLedger::total),
            Codec.intRange(0, 108).fieldOf("legacy_extra_slots").forGetter(TechLedger::legacySlots),
            Codec.LONG.fieldOf("revision").forGetter(TechLedger::revision),
            LEVELS.fieldOf("survival").forGetter(TechLedger::survival),
            LEVELS.fieldOf("creative").forGetter(TechLedger::creative)
    ).apply(b, TechLedger::new));

    TechLedger {
        survival = Map.copyOf(survival);
        creative = Map.copyOf(creative);
        total = Math.max(total, allocated(survival));
    }

    static int allocated(Map<String, Integer> levels) {
        int assigned = 0;
        for (var module : PlayerTech.Module.values()) assigned += levels.getOrDefault(module.id(), 0);
        return assigned;
    }

    int available() { return total - allocated(survival); }

    TechLedger observe(int xp, boolean earn) {
        if (xp <= highest) return this;
        int added = earn ? xp - highest : 0;
        int earned = (int)Math.min(Integer.MAX_VALUE, (long)total + added);
        return new TechLedger(xp, earned, legacySlots, revision + 1, survival, creative);
    }

    TechLedger withLevels(boolean sandbox, Map<String, Integer> levels) {
        return new TechLedger(highest, total, legacySlots, revision + 1,
                sandbox ? survival : levels, sandbox ? levels : creative);
    }

    static Map<String, Integer> set(Map<String, Integer> values, PlayerTech.Module module, int level) {
        var updated = new HashMap<>(values);
        if (level == 0) updated.remove(module.id());
        else updated.put(module.id(), level);
        return updated;
    }
}
