package dev.arglasses.warehouse;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

/** 自动物流的显式配置。白名单为空时允许普通材料，黑名单优先于白名单。 */
final class LogisticsPolicy {
    enum Signal { OFF, HIGH, LOW }
    static final int MAX_FILTERS = 64;
    private final Set<ResourceLocation> allow = new LinkedHashSet<>();
    private final Set<ResourceLocation> deny = new LinkedHashSet<>();
    UUID source;
    UUID target;
    UUID controller;
    Signal signal = Signal.OFF;

    boolean accepts(ResourceLocation item) {
        return !deny.contains(item) && (allow.isEmpty() || allow.contains(item));
    }

    boolean filter(ResourceLocation item, boolean whitelist, boolean add) {
        Set<ResourceLocation> list = whitelist ? allow : deny;
        if (!add) return list.remove(item);
        return list.size() < MAX_FILTERS && list.add(item);
    }

    int allowedCount() { return allow.size(); }
    int deniedCount() { return deny.size(); }
    java.util.List<String> filters(boolean whitelist) {
        return (whitelist ? allow : deny).stream().map(ResourceLocation::toString).toList();
    }

    boolean powered(boolean validController, boolean receivesSignal) {
        return signal == Signal.OFF || validController && (signal == Signal.HIGH) == receivesSignal;
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        if (source != null) tag.putUUID("source", source);
        if (target != null) tag.putUUID("target", target);
        if (controller != null) tag.putUUID("controller", controller);
        tag.putString("signal", signal.name());
        tag.put("allow", encode(allow));
        tag.put("deny", encode(deny));
        return tag;
    }

    void load(CompoundTag tag) {
        source = tag.hasUUID("source") ? tag.getUUID("source") : null;
        target = tag.hasUUID("target") ? tag.getUUID("target") : null;
        controller = tag.hasUUID("controller") ? tag.getUUID("controller") : null;
        if (tag.contains("signal", Tag.TAG_STRING)) {
            try { signal = Signal.valueOf(tag.getString("signal")); }
            catch (IllegalArgumentException invalid) { signal = Signal.HIGH; controller = null; }
        }
        decode(tag.getList("allow", Tag.TAG_STRING), allow);
        decode(tag.getList("deny", Tag.TAG_STRING), deny);
    }

    private static ListTag encode(Set<ResourceLocation> filter) {
        var list = new ListTag();
        for (var id : filter) list.add(StringTag.valueOf(id.toString()));
        return list;
    }

    private static void decode(ListTag list, Set<ResourceLocation> into) {
        into.clear();
        for (int i = 0; i < Math.min(list.size(), MAX_FILTERS); i++) {
            var id = ResourceLocation.tryParse(list.getString(i));
            if (id != null && id.toString().length() <= 96) into.add(id);
        }
    }
}
