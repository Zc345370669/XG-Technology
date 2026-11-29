package dev.arglasses.scan;

import dev.arglasses.display.WeaponReadout;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.Item;
import net.neoforged.fml.ModList;

/** 可选适配器只报告实际 ADS 与渲染通道。独立镜内相机必须由宿主提供绘制窗口。 */
public final class OpticScan {
    public record View(float zoom, boolean separatePass) {}
    @FunctionalInterface public interface Adapter { View read(LocalPlayer player); }
    private static final Map<Item,Adapter> ADAPTERS = new ConcurrentHashMap<>();

    private OpticScan() {}

    public static AutoCloseable register(Item item, Adapter adapter) {
        if (ADAPTERS.putIfAbsent(item, adapter) != null) throw new IllegalStateException("Optic adapter already registered");
        return () -> ADAPTERS.remove(item, adapter);
    }

    public static boolean pipInstalled() { return ModList.get().isLoaded("scope_lens_zoom"); }

    public static View read(Minecraft client) {
        if (client.player==null || !client.options.getCameraType().isFirstPerson()) return null;
        var host = ADAPTERS.get(client.player.getMainHandItem().getItem());
        try {
            View current;
            if (host != null) current = host.read(client.player);
            else {
                var tacz = WeaponReadout.optic(client.player);
                current = tacz==null ? null : new View(tacz.zoom(),pipInstalled());
            }
            return current != null && Float.isFinite(current.zoom) && current.zoom > 0 ? current : null;
        } catch (RuntimeException | LinkageError unavailable) {
            return new View(1,true);
        }
    }
}
