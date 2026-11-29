package dev.arglasses.migration;

import dev.arglasses.ARGlasses;
import dev.arglasses.reconbird.registry.BirdEntities;
import dev.arglasses.reconbird.registry.BirdItems;
import net.minecraft.resources.ResourceLocation;

/** 旧 ID 在注册表解码时映射，覆盖容器、掉落物及区块实体，不在运行中重写存档文件。 */
public final class LegacyRegistryAliases {
    private LegacyRegistryAliases() {}

    /** 由模组入口在注册表冻结前调用。添加映射前确认旧 ID 的注册表类别。 */
    public static void register() {
        BirdEntities.ENTITIES.addAlias(legacy("recon_bird"), ARGlasses.id("recon_bird"));
        BirdItems.ITEMS.addAlias(legacy("recon_bird"), ARGlasses.id("recon_bird"));
        BirdItems.ITEMS.addAlias(legacy("recon_bird_spawn_egg"), ARGlasses.id("recon_bird_spawn_egg"));
    }

    private static ResourceLocation legacy(String path) {
        return ResourceLocation.fromNamespaceAndPath("arreconbird", path);
    }
}
