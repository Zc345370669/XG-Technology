package dev.arglasses.compat;

import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.projection.ProjectionSettings.Feature;
import dev.arglasses.projection.ProjectionSettings.Ownership;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.fml.ModList;

/** 可选兼容归属。临时挂起优先于用户归属，避免抢占 PhoneCore 的镜头和输入。 */
public final class Compatibility {
    public enum Decision { PASS, HOST, SUSPEND }

    @FunctionalInterface
    public interface Adapter {
        Decision ownership(Feature feature, Minecraft client);
    }

    private static final CopyOnWriteArrayList<Adapter> ADAPTERS = new CopyOnWriteArrayList<>();

    static {
        register((feature, client) -> {
            if (feature == Feature.INVENTORY && client.screen != null
                    && client.screen.getClass() != net.minecraft.client.gui.screens.inventory.InventoryScreen.class) {
                return Decision.SUSPEND;
            }
            if (feature==Feature.CROSSHAIR) return aimOwnership(client);
            if (feature == Feature.MOB_BARS && Hosts.CUSTOM_HUD) return Decision.HOST;
            if ((feature == Feature.INVENTORY || feature == Feature.HOTBAR || feature == Feature.SCANNER
                    || feature == Feature.PULSE || feature == Feature.LOCK || feature == Feature.OUTLINE)
                    && PhoneCore.active(client)) return Decision.SUSPEND;
            if (feature == Feature.INVENTORY && Hosts.INVENTORY_OVERLAY) return Decision.HOST;
            return Decision.PASS;
        });
    }

    private Compatibility() {}

    /** Register a client-side adapter. SUSPEND is used for temporary UI or input ownership. */
    public static AutoCloseable register(Adapter adapter) {
        ADAPTERS.add(Objects.requireNonNull(adapter));
        return () -> ADAPTERS.remove(adapter);
    }

    public static boolean owns(ProjectionSettings settings, Feature feature, Minecraft client) {
        if (!settings.enabled.contains(feature)) return false;
        Ownership preference = settings.ownership.getOrDefault(feature, Ownership.AUTO);
        if (preference == Ownership.HOST) return false;
        for (Adapter adapter : ADAPTERS) {
            Decision decision = adapter.ownership(feature, client);
            if (decision == Decision.SUSPEND || (decision == Decision.HOST && preference == Ownership.AUTO)) return false;
        }
        return true;
    }

    public static Decision aimOwnership(Minecraft client) {
        if (client.player==null) return Decision.SUSPEND;
        if (phoneActive(client) || client.player.isScoping()) return Decision.SUSPEND;
        var player=client.player;
        String item=BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()).getNamespace();
        String used=BuiltInRegistries.ITEM.getKey(player.getUseItem().getItem()).getNamespace();
        // 未确认控制权或武器光学位置时保留宿主。非原版弹道只能由显式提供者接入。
        if(Hosts.CUSTOM_HUD || protectedHost(item) || protectedHost(used) || player.getVehicle()!=null)
            return Decision.HOST;
        return Decision.PASS;
    }

    private static boolean protectedHost(String id) {
        return switch(id){
            case "tacz","superbwarfare","doggiesnewvehicle","createbigcannons","dnv","aeronautics" -> true;
            default -> false;
        };
    }

    public static boolean hostMobBars(ProjectionSettings settings) {
        return Hosts.CUSTOM_HUD && settings.ownership.getOrDefault(Feature.MOB_BARS, Ownership.AUTO) != Ownership.AR;
    }

    public static boolean phoneActive(Minecraft client) { return PhoneCore.active(client); }

    private static final class PhoneCore {
        private static final java.lang.reflect.Method PROGRESS = resolve();
        private static net.minecraft.client.multiplayer.ClientLevel observedLevel;
        private static net.minecraft.client.player.LocalPlayer observedPlayer;
        private static int observedTick = Integer.MIN_VALUE;
        private static boolean projected, reported;

        static boolean active(Minecraft client) {
            if (!Hosts.PHONE_CORE) return false;
            if (client.player == null || client.level == null) {
                observedLevel = null;
                observedPlayer = null;
                observedTick = Integer.MIN_VALUE;
                projected = false;
                return false;
            }
            if (client.screen != null && client.screen.getClass().getName().startsWith("com.phonecore.")) return true;
            if (PROGRESS == null) return false;
            if (observedLevel != client.level || observedPlayer != client.player || observedTick != client.player.tickCount) {
                observedPlayer = client.player;
                observedLevel = client.level;
                observedTick = client.player.tickCount;
                try {
                    projected = (float) PROGRESS.invoke(null) > .02f;
                } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    projected = false;
                    if (!reported) {
                        reported = true;
                        com.mojang.logging.LogUtils.getLogger().warn("ARGlasses: PhoneCore overlay progress API unavailable", unavailable);
                    }
                }
            }
            return projected;
        }

        private static java.lang.reflect.Method resolve() {
            if (!Hosts.PHONE_CORE) return null;
            try {
                var readiness = Class.forName("com.phonecore.PhoneClient", false, Compatibility.class.getClassLoader())
                        .getDeclaredMethod("panelProgress");
                return readiness.getReturnType() == float.class && readiness.trySetAccessible() ? readiness : null;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
    }

    private static final class Hosts {
        static final boolean PHONE_CORE = ModList.get().isLoaded("phonecore");
        static final boolean CUSTOM_HUD = ModList.get().isLoaded("customhud");
        static final boolean INVENTORY_OVERLAY = java.util.stream.Stream.of("inventorytabs", "inventoryprofilesnext",
                "curios", "jei", "emi", "roughlyenoughitems", "rei").anyMatch(ModList.get()::isLoaded);
    }
}
