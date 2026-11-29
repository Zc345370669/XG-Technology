package dev.arglasses;

import net.minecraft.resources.ResourceLocation;

/** 统一模组命名空间，由注册表、资源和网络消息共用。 */
public final class ARGlasses {
    public static final String ID = "arglasses";
    private ARGlasses() {}

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(ID, path);
    }
}
