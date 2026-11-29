package dev.arglasses.api;

import com.mojang.logging.LogUtils;
import dev.arglasses.client.camera.ReconPlacement.Zone;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

/** 外部 HUD 用当前 GUI 像素报告保留区域。优先级至少为 3 时可立即触发避让。 */
public final class HudReservations {
    @FunctionalInterface public interface Provider {
        void collect(Minecraft client, int width, int height, Consumer<Zone> reservations);
    }

    private static final class Entry {
        final ResourceLocation id;
        final Provider provider;
        boolean failed;
        Entry(ResourceLocation id, Provider provider) { this.id = id; this.provider = provider; }
    }

    private static final List<Entry> PROVIDERS = new ArrayList<>();

    private HudReservations() {}

    public static synchronized AutoCloseable register(ResourceLocation id, Provider provider) {
        Objects.requireNonNull(id);
        var entry = new Entry(id, Objects.requireNonNull(provider));
        PROVIDERS.add(entry);
        return () -> { synchronized (HudReservations.class) { PROVIDERS.remove(entry); } };
    }

    public static synchronized void collect(Minecraft client, int width, int height, List<Zone> zones) {
        for (var entry : PROVIDERS) {
            if (entry.failed) continue;
            int start = zones.size();
            try {
                entry.provider.collect(client, width, height, zone -> {
                    if (zones.size() - start < 32) zones.add(Objects.requireNonNull(zone));
                });
            } catch (RuntimeException | LinkageError error) {
                zones.subList(start, zones.size()).clear();
                entry.failed = true;
                LogUtils.getLogger().warn("ARGlasses disabled HUD bounds provider {}", entry.id, error);
            }
        }
    }

    public static synchronized List<String> diagnostics() {
        return PROVIDERS.stream().map(entry -> entry.id + (entry.failed ? " · isolated" : " · active")).toList();
    }
}
