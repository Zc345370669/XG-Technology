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
    private record Profile(String host,String target,String methods,String digest) {}
    private static final java.util.Map<String,List<Profile>> PROFILES = profiles();
    private static java.util.Map<String,List<Profile>> profiles() {
        var result = new java.util.HashMap<String,List<Profile>>();
        try (var stream=OptionalHudMixins.class.getResourceAsStream("/arglasses-host-hooks.txt")) {
            if (stream==null) return result;
            for (String row : new String(stream.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).lines().toList()) {
                var fields=row.split(" ");
                if (fields.length==5) result.computeIfAbsent(fields[0], k->new java.util.ArrayList<>())
                        .add(new Profile(fields[1],fields[2],fields[3],fields[4]));
            }
        } catch (IOException e) { com.mojang.logging.LogUtils.getLogger().warn("Cannot read optional HUD profiles",e); }
        return result;
    }

    @Override public boolean shouldApplyMixin(String target,String mixin) {
        String key=mixin.substring(mixin.lastIndexOf('.')+1);
        // GuiGraphics 是固定游戏版本的目标。此钩子只有在宿主主题层可用时才有意义。
        boolean graphics=key.equals("SuperbHudThemeMixins$Graphics");
        var options=PROFILES.getOrDefault(graphics ? "SuperbHudThemeMixins$Overlay" : key,List.of());
        if (options.isEmpty()) return false;
        var profile=options.getFirst();
        var file=FMLLoader.getLoadingModList().getModFileById(profile.host());
        if (file==null || (!graphics && !target.equals(profile.target()))) return false;
        try {
            var path=file.getFile().findResource(profile.target().replace('.','/')+".class");
            String shape=dev.arglasses.compat.HookShape.signature(java.nio.file.Files.readAllBytes(path),profile.methods());
            boolean matched=options.stream().anyMatch(candidate -> candidate.digest().equals(shape));
            com.mojang.logging.LogUtils.getLogger().info("AR hook {} {} {} {}",profile.host(),
                    file.getMods().getFirst().getVersion(),key,matched ? "shape matched" : "host fallback: method shape changed");
            return matched;
        } catch (IOException | RuntimeException | LinkageError error) {
            com.mojang.logging.LogUtils.getLogger().warn("Optional hook {} unavailable: {}",key,error.toString());
            return false;
        }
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
