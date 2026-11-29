package dev.arglasses.core.persistence;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/** 跨维度设备目录，保留最近部署的维度和观看授权。只在服务器主线程访问。 */
public final class DeviceDirectory extends SavedData {
    private static final Factory<DeviceDirectory> FACTORY =
            new Factory<>(DeviceDirectory::new, DeviceDirectory::load, null);
    private static final int VERSION = 1;
    private record Entry(ResourceKey<Level> dimension, UUID owner, boolean deployed) {}

    private final Map<UUID, Entry> devices = new HashMap<>();
    private final Map<UUID, Set<UUID>> viewers = new HashMap<>();
    private boolean readOnly;
    private CompoundTag futureData;

    /** 所有维度共享主世界中的目录。存档维度索引仅用于定位已加载实体。 */
    public static DeviceDirectory of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "arglasses_devices");
    }

    public void locate(ReconBirdEntity bird) {
        if (readOnly) return;
        var entry = new Entry(bird.level().dimension(), bird.getOwnerId(), true);
        var old = devices.put(bird.getUUID(), entry);
        if (entry.equals(old)) return;
        // 旧未认领实体被首次认领时，清除任何先前授权。
        if (old != null && !java.util.Objects.equals(old.owner(), entry.owner())) viewers.remove(bird.getUUID());
        setDirty();
    }

    public ResourceKey<Level> dimension(UUID id) {
        Entry entry = devices.get(id);
        return entry == null ? null : entry.dimension();
    }

    public boolean isDeployed(UUID id) {
        Entry entry = devices.get(id);
        return readOnly || entry != null && entry.deployed();
    }

    /** 成功回收后才释放部署标记，保留授权和设备身份。 */
    public void recovered(UUID id) {
        if (readOnly) return;
        Entry entry = devices.get(id);
        if (entry == null || !entry.deployed()) return;
        devices.put(id, new Entry(entry.dimension(), entry.owner(), false));
        setDirty();
    }

    public UUID owner(UUID id) {
        Entry entry = devices.get(id);
        return entry == null ? null : entry.owner();
    }

    public boolean mayView(UUID device, UUID viewer) {
        return viewers.getOrDefault(device, Set.of()).contains(viewer);
    }

    /** 调用方须先验证是设备所有者或管理员。限制单设备的持久授权条目总数。 */
    public boolean setView(UUID device, UUID viewer, boolean allowed) {
        if (readOnly || !devices.containsKey(device)) return false;
        var grants = viewers.computeIfAbsent(device, ignored -> new HashSet<>());
        if (allowed && grants.size() >= 64 && !grants.contains(viewer)) return false;
        boolean changed = allowed ? grants.add(viewer) : grants.remove(viewer);
        if (grants.isEmpty()) viewers.remove(device);
        if (changed) setDirty();
        return true;
    }

    private static DeviceDirectory load(CompoundTag data, HolderLookup.Provider registries) {
        var directory = new DeviceDirectory();
        if (data.getInt("version") > VERSION) {
            directory.readOnly = true;
            directory.futureData = data.copy();
            org.slf4j.LoggerFactory.getLogger(DeviceDirectory.class).warn("设备目录版本超出支持范围，保持原数据并暂停读写");
            return directory;
        }
        var list = data.getList("devices", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag tag = list.getCompound(i);
            var dimension = ResourceLocation.tryParse(tag.getString("dimension"));
            if (dimension == null || !tag.hasUUID("id")) continue;
            UUID id = tag.getUUID("id");
            directory.devices.put(id, new Entry(ResourceKey.create(Registries.DIMENSION, dimension),
                    tag.hasUUID("owner") ? tag.getUUID("owner") : null, tag.getBoolean("deployed")));
            var grants = tag.getList("viewers", Tag.TAG_COMPOUND);
            for (int j = 0; j < Math.min(64, grants.size()); j++) {
                CompoundTag grant = grants.getCompound(j);
                if (grant.hasUUID("player")) directory.setView(id, grant.getUUID("player"), true);
            }
        }
        directory.setDirty(false);
        return directory;
    }

    @Override public CompoundTag save(CompoundTag data, HolderLookup.Provider registries) {
        if (readOnly) return futureData.copy();
        data.putInt("version", VERSION);
        var list = new ListTag();
        devices.forEach((id, entry) -> {
            var tag = new CompoundTag();
            tag.putUUID("id", id);
            tag.putString("dimension", entry.dimension().location().toString());
            tag.putBoolean("deployed", entry.deployed());
            if (entry.owner() != null) tag.putUUID("owner", entry.owner());
            var grants = new ListTag();
            for (UUID viewer : viewers.getOrDefault(id, Set.of())) {
                var grant = new CompoundTag();
                grant.putUUID("player", viewer);
                grants.add(grant);
            }
            tag.put("viewers", grants);
            list.add(tag);
        });
        data.put("devices", list);
        return data;
    }
}
