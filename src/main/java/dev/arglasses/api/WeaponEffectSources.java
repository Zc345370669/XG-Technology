package dev.arglasses.api;

import com.mojang.logging.LogUtils;
import dev.arglasses.weapon.WeaponCapabilities.Sample;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

/** 客户端只读扩展。来源身份与所声明的运行能力独立，挂载武器优先交给当前座位的数据源。 */
public final class WeaponEffectSources {
    public record Context(Minecraft client, ItemStack held, Entity mount) {}
    @FunctionalInterface public interface Source { Sample read(Context context); }
    public record Resolved(Sample sample, ResourceLocation heatSource, ResourceLocation chargeSource) {}
    private static final List<Entry> SOURCES = new ArrayList<>();

    private static final class Entry {
        final ResourceLocation id;
        final Source source;
        boolean faulted;
        Entry(ResourceLocation id, Source source) { this.id = id; this.source = source; }
    }

    private WeaponEffectSources() {}

    /** 在客户端初始化阶段注册。每个通道选用第一个可信来源，返回空值可交给后续来源。 */
    public static synchronized AutoCloseable register(ResourceLocation id, Source source) {
        Objects.requireNonNull(id);
        if (SOURCES.stream().anyMatch(entry -> entry.id.equals(id))) throw new IllegalArgumentException(id.toString());
        var entry = new Entry(id, Objects.requireNonNull(source));
        SOURCES.add(entry);
        return () -> { synchronized (WeaponEffectSources.class) { SOURCES.remove(entry); } };
    }

    public static synchronized Resolved resolve(Context context, Resolved nativeReading) {
        var heat = nativeReading.sample().heat();
        var charge = nativeReading.sample().charge();
        var heatSource = nativeReading.heatSource();
        var chargeSource = nativeReading.chargeSource();
        for (var entry : SOURCES) {
            if (entry.faulted || heat != null && charge != null) continue;
            try {
                var sample = entry.source.read(context);
                if (sample == null) continue;
                if (heat == null && sample.heat() != null) {
                    heat = sample.heat();
                    heatSource = entry.id;
                }
                if (charge == null && sample.charge() != null) {
                    charge = sample.charge();
                    chargeSource = entry.id;
                }
            } catch (RuntimeException | LinkageError error) {
                entry.faulted = true;
                LogUtils.getLogger().warn("ARGlasses disabled weapon effect source {}", entry.id, error);
            }
        }
        return new Resolved(new Sample(heat, charge), heatSource, chargeSource);
    }

    public static synchronized List<String> diagnostics() {
        return SOURCES.stream().map(entry -> entry.id + (entry.faulted ? " · isolated" : " · active")).toList();
    }
}
