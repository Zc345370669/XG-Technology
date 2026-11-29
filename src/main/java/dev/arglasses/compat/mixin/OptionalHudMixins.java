package dev.arglasses.compat.mixin;

import java.io.IOException;
import net.neoforged.fml.loading.FMLLoader;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

/** 客户端兼容注入只申请存在的宿主目标，无需加载或初始化第三方类。 */
public final class OptionalHudMixins implements IMixinConfigPlugin {
    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        try {
            if (mixinClassName.endsWith(".SuperbReticleMixins$Mounted")
                    || mixinClassName.endsWith(".SuperbReticleMixins$Hand")
                    || mixinClassName.endsWith(".SuperbVehicleStripMixin")
                    || mixinClassName.endsWith(".SuperbAimAmmoMixin")
                    || mixinClassName.contains(".SuperbHudThemeMixins$")
                    || mixinClassName.contains(".SuperbCockpitMixins$")) {
                if (!version("superbwarfare", "0.8.9.2")) return false;
            }
            if ((mixinClassName.endsWith(".TaczReticleMixin") || mixinClassName.endsWith(".TaczKillMixin")
                    || mixinClassName.endsWith(".TaczProjectileSpawnMixin")
                    || mixinClassName.contains(".TaczOpticMixins$")) && !version("tacz", "1.2.0")) return false;
            // ModLauncher 只提供已通过变换链的字节码。和 Mixin 的目标解析使用同一模式。
            return MixinService.getService().getBytecodeProvider().getClassNode(targetClassName, true) != null;
        } catch (ClassNotFoundException | IOException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private static boolean version(String id, String expected) {
        var file = FMLLoader.getLoadingModList().getModFileById(id);
        return file != null && file.getMods().stream().anyMatch(mod ->
                mod.getModId().equals(id) && mod.getVersion().toString().equals(expected));
    }

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> ownTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
