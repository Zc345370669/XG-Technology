package dev.arglasses.upgrade;

import com.mojang.serialization.Codec;
import java.util.HashMap;
import java.util.Map;

public record ModuleLevels(Map<String, Integer> values) {
    public static final Codec<ModuleLevels> CODEC = Codec.unboundedMap(Codec.STRING, Codec.INT)
            .xmap(ModuleLevels::new, ModuleLevels::values);
    public static final ModuleLevels EMPTY = new ModuleLevels(Map.of());

    public ModuleLevels {
        Map<String, Integer> normalized = new HashMap<>();
        for (UpgradeModule module : UpgradeModule.values()) {
            int level = module.clamp(values.getOrDefault(module.id(), 0));
            if (level > 0) normalized.put(module.id(), level);
        }
        values = Map.copyOf(normalized);
    }

    public int level(UpgradeModule module) { return values.getOrDefault(module.id(), 0); }

    public ModuleLevels with(UpgradeModule module, int level) {
        Map<String, Integer> copy = new HashMap<>(values);
        copy.put(module.id(), level);
        return new ModuleLevels(copy);
    }
}
