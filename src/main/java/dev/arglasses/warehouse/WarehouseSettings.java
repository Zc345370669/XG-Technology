package dev.arglasses.warehouse;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 每个玩家的 XG Storage 自动化设置。
 *
 * <p>默认只开启“重要物品保护/容量预警”等非破坏性提示；自动入库、自动补货和
 * 自动整理默认关闭。规则由玩家主动通过命令或后续图形页配置，服务端每 20 刻
 * 读取一次，不做每刻全容器扫描。</p>
 */
public final class WarehouseSettings extends SavedData {
    private static final int VERSION = 2;
    private static final Factory<WarehouseSettings> FACTORY =
            new Factory<>(WarehouseSettings::new, WarehouseSettings::load, null);

    public record Rule(String item, int minimum, int target, String network) {}

    public static final class Player {
        boolean autoDeposit, autoRefill, autoSort;
        final LogisticsPolicy logistics = new LogisticsPolicy();
        boolean protectFavorites = true, combatPause = true, capacityWarning = true;
        final LinkedHashMap<String, Rule> rules = new LinkedHashMap<>();
        Rule rule(String item) { return rules.get(item); }

        public boolean autoDeposit() { return autoDeposit; }
        public boolean autoRefill() { return autoRefill; }
        public boolean autoSort() { return autoSort; }
        public boolean protectFavorites() { return protectFavorites; }
        public boolean combatPause() { return combatPause; }
        public boolean capacityWarning() { return capacityWarning; }
        public List<Rule> rules() { return List.copyOf(rules.values()); }
    }

    private CompoundTag futureData;
    boolean readOnly() { return futureData != null; }

    private final LinkedHashMap<UUID, Player> players = new LinkedHashMap<>();

    public static WarehouseSettings of(ServerPlayer player) {
        return player.server.overworld().getDataStorage().computeIfAbsent(FACTORY, "xg_storage_settings");
    }

    public Player player(UUID id) {
        return players.computeIfAbsent(id, ignored -> new Player());
    }

    public void autoDeposit(UUID id, boolean enabled) {
        if (readOnly()) return;
        player(id).autoDeposit = enabled;
        setDirty();
    }

    public void autoRefill(UUID id, boolean enabled) {
        if (readOnly()) return;
        player(id).autoRefill = enabled;
        setDirty();
    }

    public void rule(UUID id, String item, int minimum, int target, String network) {
        if (readOnly()) return;
        int low = Math.clamp(minimum, 1, 4096);
        int high = Math.clamp(target, low, 4096);
        player(id).rules.put(item, new Rule(item, low, high,
                WarehouseStore.clean(network, 64, "")));
        setDirty();
    }

    public boolean removeRule(UUID id, String item) {
        if (readOnly()) return false;
        boolean removed = player(id).rules.remove(item) != null;
        if (removed) setDirty();
        return removed;
    }

    public static WarehouseSettings load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new WarehouseSettings();
        int version = tag.getInt("version");
        if (version > VERSION) { data.futureData = tag.copy(); return data; }
        var list = tag.getList("players", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            var entry = list.getCompound(i);
            if (!entry.hasUUID("id")) continue;
            var player = new Player();
            player.autoDeposit = entry.getBoolean("auto_deposit");
            player.autoRefill = entry.getBoolean("auto_refill");
            // v1 的 auto_sort 从未真正生效，迁移时等待明确开启。
            player.autoSort = version >= 2 && entry.getBoolean("auto_sort");
            player.logistics.load(entry.getCompound("logistics"));
            player.protectFavorites = !entry.contains("protect_favorites") || entry.getBoolean("protect_favorites");
            player.combatPause = !entry.contains("combat_pause") || entry.getBoolean("combat_pause");
            player.capacityWarning = !entry.contains("capacity_warning") || entry.getBoolean("capacity_warning");
            var rules = entry.getList("rules", Tag.TAG_COMPOUND);
            for (int r = 0; r < rules.size(); r++) {
                var rule = rules.getCompound(r);
                String item = rule.getString("item");
                if (item.isBlank()) continue;
                int minimum = Math.clamp(rule.getInt("minimum"), 1, 4096);
                int target = Math.clamp(rule.getInt("target"), minimum, 4096);
                player.rules.put(item, new Rule(item, minimum, target, rule.getString("network")));
            }
            data.players.put(entry.getUUID("id"), player);
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        if (futureData != null) return futureData.copy();
        tag.putInt("version", VERSION);
        var list = new ListTag();
        players.forEach((id, player) -> {
            var entry = new CompoundTag();
            entry.putUUID("id", id);
            entry.putBoolean("auto_deposit", player.autoDeposit);
            entry.putBoolean("auto_refill", player.autoRefill);
            entry.putBoolean("auto_sort", player.autoSort);
            entry.put("logistics", player.logistics.save());
            entry.putBoolean("protect_favorites", player.protectFavorites);
            entry.putBoolean("combat_pause", player.combatPause);
            entry.putBoolean("capacity_warning", player.capacityWarning);
            var rules = new ListTag();
            for (var rule : player.rules.values()) {
                var record = new CompoundTag();
                record.putString("item", rule.item());
                record.putInt("minimum", rule.minimum());
                record.putInt("target", rule.target());
                record.putString("network", rule.network());
                rules.add(record);
            }
            entry.put("rules", rules);
            list.add(entry);
        });
        tag.put("players", list);
        return tag;
    }

    /** 测试/诊断用只读视图。 */
    public static List<String> describe(Player player) {
        var result = new ArrayList<String>();
        result.add("autoDeposit=" + player.autoDeposit);
        result.add("autoRefill=" + player.autoRefill);
        for (var rule : player.rules.values())
            result.add(rule.item() + " " + rule.minimum() + "->" + rule.target());
        return result;
    }

    static String normalize(String item) {
        var id = net.minecraft.resources.ResourceLocation.tryParse(item);
        return id == null ? "" : id.toString().toLowerCase(Locale.ROOT);
    }
}
