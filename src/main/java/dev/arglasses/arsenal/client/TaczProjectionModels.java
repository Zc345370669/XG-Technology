package dev.arglasses.arsenal.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import dev.arglasses.arsenal.ArsenalConfig;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/** 读取 TaCZ 已加载的默认枪支陈列。保持模型、纹理和原生骨架，投影只改变绘制姿态及顶点颜色。 */
final class TaczProjectionModels {
    private static final String HOST = "com.tacz.guns.";
    private static final Map<ResourceLocation,Model> MODELS=new HashMap<>();
    private static final Set<ResourceLocation> FAILED=new java.util.HashSet<>();
    private static Api api;
    private static boolean probed;
    private static int errorCount;

    private record Api(Method indexes,Method lookup,Method display,Method model,Method texture,Method create,
                       Method id,Method build,Method render,Method getHand,Method setHand,Method sounds,
                       Method soundId,Method volume,Method pitch) {}
    private record Model(Object display,Object geometry,ItemStack stack,ResourceLocation texture,TaczPresentation presentation,float forwardCorrection) {}

    private TaczProjectionModels() {}

    private static Class<?> host(String name) throws ClassNotFoundException {
        return Class.forName(HOST+name,false,TaczProjectionModels.class.getClassLoader());
    }

    private static Api api() {
        if (!probed) {
            probed=true;
            if (!ModList.get().isLoaded("tacz")) return null;
            try {
                var timeless=host("api.TimelessAPI");
                var index=host("client.resource.index.ClientGunIndex");
                var display=host("client.resource.GunDisplayInstance");
                var model=host("client.model.BedrockGunModel");
                var builder=host("api.item.builder.GunItemBuilder");
                var sound=host("client.resource.pojo.display.SoundData");
                api=new Api(timeless.getMethod("getAllClientGunIndex"),timeless.getMethod("getClientGunIndex",ResourceLocation.class),
                        index.getMethod("getDefaultDisplay"),display.getMethod("getGunModel"),display.getMethod("getModelTexture"),
                        builder.getMethod("create"),builder.getMethod("setId",ResourceLocation.class),
                        builder.getMethod("build",HolderLookup.Provider.class),
                        model.getMethod("render",PoseStack.class,ItemStack.class,ItemDisplayContext.class,RenderType.class,
                                int.class,int.class,float.class,float.class,float.class,float.class,MultiBufferSource.class),
                        model.getMethod("getRenderHand"),model.getMethod("setRenderHand",boolean.class),
                        display.getMethod("getSounds",String.class),sound.getMethod("getSound"),
                        sound.getMethod("resolveVolume",net.minecraft.util.RandomSource.class,float.class),
                        sound.getMethod("resolvePitch",net.minecraft.util.RandomSource.class,float.class));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) { report(failure); }
        }
        return api;
    }

    static void invalidate() {
        MODELS.clear();
        FAILED.clear();
        errorCount=0;
    }

    static void report(Throwable error) {
        if (errorCount++<3) LogUtils.getLogger().warn("Arsenal TaCZ client resource unavailable",error);
    }

    /** 只报告确实能够解析并加载模型与原始纹理的 ID。包重载后重建。 */
    static List<ResourceLocation> available() {
        var access=api();
        if (access==null) return List.of();
        var result=new ArrayList<ResourceLocation>();
        try {
            var indexes=(Set<?>)access.indexes.invoke(null);
            for (var object:indexes) {
                var entry=(Map.Entry<?,?>)object;
                var id=(ResourceLocation)entry.getKey();
                if (model(access,id,entry.getValue())!=null) result.add(id);
                if (result.size()==512) break;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) { report(failure); }
        result.sort(ResourceLocation::compareTo);
        return List.copyOf(result);
    }

    private static Model model(Api access,ResourceLocation id,Object index) {
        if (FAILED.contains(id)) return null;
        var cached=MODELS.get(id);
        if (cached!=null) return cached;
        if (Minecraft.getInstance().level==null) return null;
        try {
            if (index==null) index=((java.util.Optional<?>)access.lookup.invoke(null,id)).orElse(null);
            if (index==null) return null;
            var display=access.display.invoke(index);
            if (display==null) return null;
            var texture=(ResourceLocation)access.texture.invoke(display);
            if (texture==null) return null;
            var geometry=access.model.invoke(display);
            if (geometry==null) return null;
            var builder=access.id.invoke(access.create.invoke(null),id);
            var stack=(ItemStack)access.build.invoke(builder,Minecraft.getInstance().level.registryAccess());
            if (stack.isEmpty()) return null;
            var presentation=TaczPresentation.create(display,geometry);
            if (!presentation.hasMuzzle()) return null;
            var muzzle=presentation.anchor();
            if (muzzle.x*muzzle.x+muzzle.z*muzzle.z<.0025f) return null;
            float correction=(float)-Math.atan2(-muzzle.x,muzzle.z);
            var model=new Model(display,geometry,stack,texture,presentation,correction);
            if (MODELS.size()<512) MODELS.put(id,model);
            return model;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            if (FAILED.size()<512 && FAILED.add(id)) report(failure);
            return null;
        }
    }

    static float extent(ResourceLocation id) {
        var cached=MODELS.get(id);
        return cached==null?.8f:cached.presentation.extent;
    }

    static boolean render(ResourceLocation id,PoseStack pose,MultiBufferSource buffers,float r,float g,float b,float opacity,int overlay,
                          double shotAge,boolean flash) {
        var access=api();
        if (access==null) return false;
        var model=model(access,id,null);
        if (model==null) return false;
        pose.pushPose();
        try {
            // 与 TaCZ 枪械展示轴一致，使用原始模型尺寸，不套用通用武器外形。
            pose.translate(0,0,.65);
            pose.mulPose(Axis.YP.rotation(model.forwardCorrection));
            pose.mulPose(Axis.ZP.rotationDegrees(180));
            var old=access.getHand.invoke(model.geometry);
            access.setHand.invoke(model.geometry,false);
            try {
                model.presentation.animate(shotAge);
                var muzzle=model.presentation.anchor();
                pose.translate(-muzzle.x,-muzzle.y,-muzzle.z);
                access.render.invoke(model.geometry,pose,model.stack,ItemDisplayContext.FIXED,ProjectionMaterial.layer(model.texture),
                        0xF000F0,overlay,r,g,b,opacity,buffers);
                if (flash) model.presentation.muzzle(pose,buffers,shotAge);
            } finally {
                model.presentation.reset(shotAge);
                access.setHand.invoke(model.geometry,old);
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            if (FAILED.size()<512 && FAILED.add(id)) report(failure);
            return false;
        } finally { pose.popPose(); }
    }

    static void sound(ResourceLocation id,net.minecraft.world.phys.Vec3 point) {
        var access=api();
        var volumeScale=ArsenalConfig.VOLUME.get();
        if (access==null || volumeScale<=0) return;
        var model=model(access,id,null);
        if (model==null) return;
        var mc=Minecraft.getInstance();
        if (mc.level==null) return;
        try {
            var sound=access.sounds.invoke(model.display,"shoot_3p");
            if (sound==null) sound=access.sounds.invoke(model.display,"shoot");
            if (sound==null) return;
            var location=(ResourceLocation)access.soundId.invoke(sound);
            var random=mc.level.getRandom();
            float volume=(float)access.volume.invoke(sound,random,volumeScale.floatValue());
            float pitch=(float)access.pitch.invoke(sound,random,1f);
            ProjectionSound.play(mc,location,point,volume,pitch);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) { report(failure); }
    }
}
