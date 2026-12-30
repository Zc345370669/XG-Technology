package dev.arglasses.equipment;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

/** A single registry identity, with a fallback for an already registered PhoneCore tab. */
public final class TechnologyTab {
    public static final ResourceKey<CreativeModeTab> SHARED = ResourceKey.create(Registries.CREATIVE_MODE_TAB,
            ResourceLocation.fromNamespaceAndPath("xiagao", "technology"));
    private static ResourceKey<CreativeModeTab> active = SHARED;

    private TechnologyTab() {}

    public static void register(RegisterEvent event) {
        if (!event.getRegistryKey().equals(Registries.CREATIVE_MODE_TAB)) return;
        var registry = BuiltInRegistries.CREATIVE_MODE_TAB;
        if (registry.containsKey(SHARED.location())) return;
        for (var entry : registry.entrySet()) {
            if (entry.getKey().location().getNamespace().equals("phonecore") && sharedTitle(entry.getValue().getDisplayName())) {
                active = entry.getKey();
                return;
            }
        }
        event.register(Registries.CREATIVE_MODE_TAB, SHARED.location(), () -> CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.xiagao.technology"))
                .icon(() -> Equipment.stack(GlassesKind.values()[0])).build());
    }

    public static boolean isTechnology(CreativeModeTab tab) {
        return BuiltInRegistries.CREATIVE_MODE_TAB.get(active.location()) == tab;
    }

    private static boolean sharedTitle(Component title) {
        if (title.getString().equals("瞎搞科技")) return true;
        return title.getContents() instanceof TranslatableContents translated && translated.getKey().equals("itemGroup.xiagao.technology");
    }

    /** 展示设备和沙盘，旧刷怪蛋仍可从存档和命令读取。 */
    public static void contents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(active)) {
            event.accept(dev.arglasses.sandbox.Desk.ITEM.get());
            for (GlassesKind kind : GlassesKind.values()) event.accept(Equipment.stack(kind));
            event.accept(dev.arglasses.reconbird.registry.BirdItems.RECON_BIRD.get());
        }
    }
}
