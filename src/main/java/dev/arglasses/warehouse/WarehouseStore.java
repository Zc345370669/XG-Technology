package dev.arglasses.warehouse;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * XG Storage 的持久化元数据。
 *
 * <p>这里只保存网络、权限、绑定和审计记录；物品本体始终留在世界容器中。
 * 绑定用维度、坐标和区块实体的持久化标识定位。区块卸载时等待重载，
 * 容器被替换时必须重新授权。</p>
 */
public final class WarehouseStore extends SavedData {
    public static final int DATA_VERSION = 3;
    static final int MAX_MEMBERS = 512;
    private static final Factory<WarehouseStore> FACTORY =
            new Factory<>(WarehouseStore::new, WarehouseStore::load, null);

    public enum Access {
        OWNER(4), ADMIN(3), MEMBER(2), INSERT(1), READ(0);
        public final int power;
        Access(int power) { this.power = power; }
        public boolean read() { return power >= 0; }
        public boolean insert() { return power >= 1; }
        public boolean extract() { return power >= 2; }
        public boolean manage() { return power >= 3; }
    }

    public static final class Network {
        private final UUID id;
        private String name;
        private final UUID owner;
        private String category;
        private final long created;
        private final WarehouseAllowance allowance = new WarehouseAllowance();
        private final LinkedHashMap<UUID, Access> members = new LinkedHashMap<>();

        public Network(UUID id, String name, UUID owner, String category, long created) {
            this.id = id;
            this.name = name;
            this.owner = owner;
            this.category = category;
            this.created = created;
            members.put(owner, Access.OWNER);
        }

        public UUID id() { return id; }
        public String name() { return name; }
        public UUID owner() { return owner; }
        public String category() { return category; }
        public long created() { return created; }
        public Map<UUID, Access> members() { return Map.copyOf(members); }
        public Access access(UUID player) { return members.getOrDefault(player, null); }
    }

    public record Binding(UUID id, UUID network, ResourceKey<Level> dimension, BlockPos pos,
                          String name, String category, int priority, boolean insert, boolean extract, String identity) {
        public String key() { return dimension.location() + "@" + pos.asLong(); }
    }

    public record Audit(long time, UUID player, String action, String item, int count,
                        String network, String result) {}

    private final LinkedHashMap<UUID, Network> networks = new LinkedHashMap<>();
    private final LinkedHashMap<UUID, Binding> bindings = new LinkedHashMap<>();
    private final ArrayList<Audit> audit = new ArrayList<>();
    private CompoundTag futureData;
    boolean readOnly() { return futureData != null; }

    public static WarehouseStore of(ServerPlayer player) {
        return player.server.overworld().getDataStorage().computeIfAbsent(FACTORY, "xg_storage_networks");
    }

    public static WarehouseStore load(CompoundTag tag, HolderLookup.Provider registries) {
        var store = new WarehouseStore();
        int version = tag.getInt("version");
        if (version > DATA_VERSION) { store.futureData = tag.copy(); return store; }
        var networkList = tag.getList("networks", Tag.TAG_COMPOUND);
        for (int i = 0; i < networkList.size(); i++) {
            var entry = networkList.getCompound(i);
            if (!entry.hasUUID("id") || !entry.hasUUID("owner")) continue;
            var network = new Network(entry.getUUID("id"), clean(entry.getString("name"), 48, "storage.arglasses.default_name"),
                    entry.getUUID("owner"), clean(entry.getString("category"), 32, "storage.arglasses.general"), entry.getLong("created"));
            var members = entry.getList("members", Tag.TAG_COMPOUND);
            for (int m = 0; m < members.size(); m++) {
                var member = members.getCompound(m);
                if (!member.hasUUID("id")) continue;
                try {
                    network.members.put(member.getUUID("id"),
                            Access.valueOf(member.getString("access").toUpperCase(Locale.ROOT)));
                } catch (IllegalArgumentException ignored) {
                    // 未知权限不授予任何能力。
                }
            }
            network.members.put(network.owner, Access.OWNER);
            network.members.entrySet().removeIf(e -> e.getValue() == Access.OWNER && !e.getKey().equals(network.owner));
            network.allowance.load(entry.getCompound("allowance"));
            store.networks.put(network.id, network);
        }
        var bindingList = tag.getList("bindings", Tag.TAG_COMPOUND);
        for (int i = 0; i < bindingList.size(); i++) {
            var entry = bindingList.getCompound(i);
            if (!entry.hasUUID("id") || !entry.hasUUID("network")) continue;
            var dimension = ResourceLocation.tryParse(entry.getString("dimension"));
            if (dimension == null) continue;
            var binding = new Binding(entry.getUUID("id"), entry.getUUID("network"),
                    ResourceKey.create(Registries.DIMENSION, dimension), BlockPos.of(entry.getLong("pos")),
                    clean(entry.getString("name"), 64, "storage.arglasses.container"), clean(entry.getString("category"), 32, "storage.arglasses.general"),
                    Math.clamp(entry.getInt("priority"), 0, 100), entry.getBoolean("insert"), entry.getBoolean("extract"), entry.getString("identity"));
            if (store.networks.containsKey(binding.network())) store.bindings.put(binding.id(), binding);
        }
        var history = tag.getList("audit", Tag.TAG_COMPOUND);
        for (int i = 0; i < history.size(); i++) {
            var entry = history.getCompound(i);
            if (!entry.hasUUID("player")) continue;
            store.audit.add(new Audit(entry.getLong("time"), entry.getUUID("player"), entry.getString("action"),
                    entry.getString("item"), entry.getInt("count"), entry.getString("network"), entry.getString("result")));
        }
        return store;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        if (futureData != null) return futureData.copy();
        tag.putInt("version", DATA_VERSION);
        var networkList = new ListTag();
        for (var network : networks.values()) {
            var entry = new CompoundTag();
            entry.putUUID("id", network.id);
            entry.putString("name", network.name);
            entry.putUUID("owner", network.owner);
            entry.putString("category", network.category);
            entry.putLong("created", network.created);
            var members = new ListTag();
            network.members.forEach((id, access) -> {
                var member = new CompoundTag();
                member.putUUID("id", id);
                member.putString("access", access.name());
                members.add(member);
            });
            entry.put("members", members);
            entry.put("allowance", network.allowance.save());
            networkList.add(entry);
        }
        tag.put("networks", networkList);
        var bindingList = new ListTag();
        for (var binding : bindings.values()) {
            var entry = new CompoundTag();
            entry.putUUID("id", binding.id());
            entry.putUUID("network", binding.network());
            entry.putString("dimension", binding.dimension().location().toString());
            entry.putLong("pos", binding.pos().asLong());
            entry.putString("name", binding.name());
            entry.putString("category", binding.category());
            entry.putInt("priority", binding.priority());
            entry.putBoolean("insert", binding.insert());
            entry.putBoolean("extract", binding.extract());
            entry.putString("identity", binding.identity());
            bindingList.add(entry);
        }
        tag.put("bindings", bindingList);
        var history = new ListTag();
        for (var record : audit) {
            var entry = new CompoundTag();
            entry.putLong("time", record.time());
            entry.putUUID("player", record.player());
            entry.putString("action", record.action());
            entry.putString("item", record.item());
            entry.putInt("count", record.count());
            entry.putString("network", record.network());
            entry.putString("result", record.result());
            history.add(entry);
        }
        tag.put("audit", history);
        return tag;
    }

    public List<Network> networks(UUID player) {
        return networks.values().stream().filter(network -> network.access(player) != null)
                .sorted(Comparator.comparing(Network::created)).toList();
    }

    public Network network(UUID id) { return networks.get(id); }

    /** 按 UUID 或名称查找玩家可见网络，名称匹配不区分大小写。 */
    public Network find(UUID player, String key) {
        if (key == null || key.isBlank()) return null;
        UUID id = null;
        try { id = UUID.fromString(key); } catch (IllegalArgumentException ignored) { }
        if (id != null) {
            var byId = networks.get(id);
            if (byId != null && byId.access(player) != null) return byId;
        }
        for (var network : networks(player)) {
            if (network.name().equalsIgnoreCase(key.strip())) return network;
        }
        return null;
    }

    public Network create(ServerPlayer player, String requestedName, String category) {
        if (readOnly() || networks.size() >= WarehouseConfig.MAX_NETWORKS.get()) return null;
        String name = clean(requestedName, 32, "storage.arglasses.new_name");
        var network = new Network(UUID.randomUUID(), name, player.getUUID(),
                clean(category, 32, "storage.arglasses.general"), System.currentTimeMillis());
        networks.put(network.id, network);
        setDirty();
        return network;
    }

    /** 至少保留一个玩家可管理的网络，避免删除后失去入口。 */
    public boolean delete(ServerPlayer player, UUID id) {
        var network = networks.get(id);
        if (network == null || network.access(player.getUUID()) != Access.OWNER) return false;
        if (networks.values().stream().filter(other -> other.owner.equals(player.getUUID())).count() <= 1) return false;
        networks.remove(id);
        bindings.values().removeIf(binding -> binding.network().equals(id));
        setDirty();
        return true;
    }

    public boolean rename(ServerPlayer player, UUID id, String name) {
        var network = networks.get(id);
        if (network == null || !canManage(network, player.getUUID())) return false;
        network.name = clean(name, 32, network.name);
        setDirty();
        return true;
    }

    public boolean share(ServerPlayer player, UUID id, UUID target, Access access) {
        var network = networks.get(id);
        if (network == null || target == null || target.equals(network.owner)) return false;
        var actor = network.access(player.getUUID());
        if (actor == null || !actor.manage() || actor != Access.OWNER
                && (access == Access.ADMIN || access == Access.OWNER || network.access(target) == Access.ADMIN)) return false;
        if (access == Access.OWNER || access != null && network.members.size() >= MAX_MEMBERS
                && network.access(target) == null) return false;
        if (access == null) network.members.remove(target);
        else network.members.put(target, access);
        setDirty();
        return true;
    }

    /** 调整共享网络的普通成员日限额，0 表示无限。更改额度不会清除已领取数量。 */
    boolean setDailyLimit(Network network, UUID owner, int limit) {
        if (readOnly() || network == null || !network.owner.equals(owner) || limit < 0 || limit > WarehouseAllowance.MAX_LIMIT)
            return false;
        network.allowance.limit(limit);
        setDirty();
        return true;
    }

    int dailyLimit(Network network) { return network == null ? 0 : network.allowance.limit(); }

    int withdrawalRemaining(Network network, UUID player, long day) {
        if (!canExtract(network, player)) return 0;
        return network.access(player) == Access.MEMBER ? network.allowance.remaining(player, day) : Integer.MAX_VALUE;
    }

    void recordWithdrawal(Network network, UUID player, long day, int amount) {
        if (amount > 0 && network.access(player) == Access.MEMBER && network.allowance.limit() > 0) {
            network.allowance.consumed(player, amount, day);
            setDirty();
        }
    }

    public boolean canRead(Network network, UUID player) {
        return network != null && network.access(player) != null;
    }

    public boolean canManage(Network network, UUID player) {
        var access = network == null ? null : network.access(player);
        return access != null && access.manage();
    }

    public boolean canInsert(Network network, UUID player) {
        var access = network == null ? null : network.access(player);
        return access != null && access.insert();
    }

    public boolean canExtract(Network network, UUID player) {
        var access = network == null ? null : network.access(player);
        return access != null && access.extract();
    }

    public Network defaultNetwork(ServerPlayer player) {
        var visible = networks(player.getUUID());
        return visible.stream().filter(network -> network.owner.equals(player.getUUID())).findFirst()
                .orElseGet(() -> create(player, "storage.arglasses.default_name", "storage.arglasses.personal"));
    }

    public List<Binding> bindings(ServerPlayer player, UUID networkId) {
        return bindings.values().stream()
                .filter(binding -> binding.dimension().equals(player.level().dimension()))
                .filter(binding -> networkId == null || binding.network().equals(networkId))
                .filter(binding -> {
                    var network = networks.get(binding.network());
                    return network != null && network.access(player.getUUID()) != null;
                })
                .sorted(Comparator.comparingInt(Binding::priority).reversed())
                .toList();
    }

    public Binding binding(UUID id) { return bindings.get(id); }

    Binding bindingAt(ResourceKey<Level> dimension,BlockPos pos) {
        return bindings.values().stream().filter(binding -> binding.dimension().equals(dimension)
                && binding.pos().equals(pos)).findFirst().orElse(null);
    }

    /** 同一实际方块只能属于一个网络，避免双箱或重复点击重复计入。 */
    public Binding bind(ServerPlayer player, Network network, ResourceKey<Level> dimension, BlockPos pos, BlockPos partner,
                        String name, String category, int priority, boolean insert, boolean extract, String identity) {
        if (readOnly() || network == null || !canManage(network, player.getUUID()) || identity.isBlank()) return null;
        var previous = bindingAt(dimension, pos);
        var other = partner == null ? null : bindingAt(dimension, partner);
        // 旧版可能记录的是另一半。只允许复用一个已存在且属于本网络的旧绑定。
        if (previous != null && other != null) return null;
        if (previous == null) previous = other;
        if (previous != null) {
            if (!previous.network().equals(network.id()) || !previous.identity().isBlank()) return null;
            var migrated = new Binding(previous.id(),previous.network(),dimension,pos.immutable(),name,category,
                    previous.priority(),previous.insert(),previous.extract(),identity);
            bindings.put(migrated.id(),migrated);
            setDirty();
            return migrated;
        }
        if (bindings.size() >= WarehouseConfig.MAX_CONTAINERS.get()) return null;
        var binding = new Binding(UUID.randomUUID(), network.id, dimension, pos.immutable(),
                clean(name, 64, "storage.arglasses.container"), clean(category, 24, "storage.arglasses.general"), Math.clamp(priority, 0, 100), insert, extract, identity);
        bindings.put(binding.id(), binding);
        setDirty();
        return binding;
    }

    /** 保留容器 UUID 与硬件身份，只替换已被双方授权的网络归属。 */
    boolean moveBinding(ServerPlayer player, Binding binding, Network target) {
        var actor = player.getUUID();
        if (readOnly() || binding == null || !binding.equals(bindings.get(binding.id()))
                || !canManage(networks.get(binding.network()), actor) || !canManage(target, actor)) return false;
        if (binding.network().equals(target.id())) return true;
        var moved = new Binding(binding.id(), target.id(), binding.dimension(), binding.pos(), binding.name(),
                binding.category(), binding.priority(), binding.insert(), binding.extract(), binding.identity());
        bindings.put(moved.id(), moved);
        audit(player, "storage.arglasses.action.move", moved.name(), 1, target.name(), "storage.arglasses.action.success");
        return true;
    }

    public boolean unbind(ServerPlayer player, UUID id) {
        var binding = bindings.get(id);
        if (binding == null) return false;
        var network = networks.get(binding.network());
        if (!canManage(network, player.getUUID())) return false;
        bindings.remove(id);
        setDirty();
        return true;
    }

    public void audit(ServerPlayer player, String action, String item, int count, String network, String result) {
        audit.add(new Audit(System.currentTimeMillis(), player.getUUID(), clean(action, 64, "storage.arglasses.history"),
                clean(item, 96, ""), Math.max(1, count), clean(network, 64, ""), clean(result, 64, "")));
        int limit = WarehouseConfig.MAX_AUDIT.get();
        while (audit.size() > limit) audit.removeFirst();
        setDirty();
    }

    public List<Audit> audit() { return List.copyOf(audit); }


    static String clean(String value, int limit, String fallback) {
        if (value == null) return fallback;
        String text = value.strip().replaceAll("[\\p{Cntrl}]", "");
        if (text.isEmpty()) return fallback;
        return text.length() <= limit ? text : text.substring(0, limit);
    }

    /** 供测试与迁移工具检查空存档初始形态。 */
    public static WarehouseStore empty() { return new WarehouseStore(); }
}
