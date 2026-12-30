package dev.arglasses.arsenal.client;

import com.mojang.blaze3d.vertex.PoseStack;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;

/** 直接读 TaCZ 资源管理器里的射击骨骼片段与枪口贴图。不会运行会读写玩家状态的 Lua 动画状态机。 */
final class TaczPresentation {
    private static final TaczPresentation EMPTY=new TaczPresentation(null,null,null,null,null,null,.8f);
    private static Api api;
    private static boolean probed;

    private record Api(Object assets,Method displayId,Method display,Method animationId,Method clipFile,
                       Method animations,java.lang.reflect.Field name,Method listeners,Method update,Method clean,
                       Method bones,Method cubes,Method origin,Method size,Method muzzlePath,Method transform,
                       Method muzzle,Method muzzleTexture,Method muzzleScale) {
        static Api load() throws ReflectiveOperationException {
            var manager=host("client.resource.ClientAssetsManager");
            var instance=manager.getField("INSTANCE").get(null);
            var gunDisplay=host("client.resource.GunDisplayInstance");
            var clip=host("api.client.animation.ObjectAnimation");
            var file=host("client.resource.pojo.animation.bedrock.BedrockAnimationFile");
            var model=host("client.model.BedrockGunModel");
            var cubes=host("client.resource.pojo.model.CubesItem");
            var flash=host("client.resource.pojo.display.gun.MuzzleFlash");
            return new Api(instance,gunDisplay.getMethod("getDisplayId"),manager.getMethod("getGunDisplay",ResourceLocation.class),
                    host("client.resource.pojo.display.gun.GunDisplay").getMethod("getAnimationLocation"),
                    manager.getMethod("getBedrockAnimations",ResourceLocation.class),
                    host("api.client.animation.Animations").getMethod("createAnimationFromBedrock",file),clip.getField("name"),
                    clip.getMethod("applyAnimationListeners",host("api.client.animation.AnimationListenerSupplier")),
                    clip.getMethod("update",boolean.class,float.class),model.getMethod("cleanAnimationTransform"),
                    model.getMethod("getIndexBones"),host("client.resource.pojo.model.BonesItem").getMethod("getCubes"),
                    cubes.getMethod("getOrigin"),cubes.getMethod("getSize"),
                    model.getMethod("getMuzzleFlashPosPath"),host("client.model.bedrock.BedrockPart")
                            .getMethod("translateAndRotateAndScale",PoseStack.class),
                    gunDisplay.getMethod("getMuzzleFlash"),flash.getMethod("getTexture"),
                    flash.getMethod("getScale"));
        }
    }

    private final Object geometry;
    private final Object recoil;
    private final Api access;
    private final List<?> muzzle;
    private final RenderType muzzleType;
    private final Float muzzleScale;
    final float extent;

    private TaczPresentation(Object geometry,Object recoil,Api access,List<?> muzzle,
                             RenderType muzzleType,Float muzzleScale,float extent) {
        this.geometry=geometry;this.recoil=recoil;this.access=access;this.muzzle=muzzle;
        this.muzzleType=muzzleType;this.muzzleScale=muzzleScale;this.extent=extent;
    }

    static TaczPresentation create(Object display,Object model) {
        try {
            if (!probed) {
                probed=true;
                api=Api.load();
            }
            if (api==null) return EMPTY;
            var muzzle=api.muzzle.invoke(display);
            var path=(List<?>)api.muzzlePath.invoke(model);
            ResourceLocation texture=muzzle==null?null:(ResourceLocation)api.muzzleTexture.invoke(muzzle);
            var render=texture==null || path==null || path.isEmpty() ? null : RenderType.entityTranslucentEmissive(texture);
            float scale=render==null ? 0 : (float)api.muzzleScale.invoke(muzzle);
            var raw=api.display.invoke(api.assets,api.displayId.invoke(display));
            var recoil=raw==null?null:recoil(api,raw,model);
            return new TaczPresentation(model,recoil,api,path,render,scale,extent(api,model));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            TaczProjectionModels.report(failure);
            return EMPTY;
        }
    }

    private static Object recoil(Api access,Object display,Object model) throws ReflectiveOperationException {
        var key=access.animationId.invoke(display);
        if (key==null) return null;
        var file=access.clipFile.invoke(access.assets,key);
        if (file==null) return null;
        for (var clip:(List<?>)access.animations.invoke(null,file)) {
            if ("shoot".equals(access.name.get(clip))) {
                access.listeners.invoke(clip,model);
                return clip;
            }
        }
        return null;
    }

    private static float extent(Api access,Object model) throws ReflectiveOperationException {
        double minimum=Double.POSITIVE_INFINITY,maximum=Double.NEGATIVE_INFINITY;
        for (var bone:((Map<?,?>)access.bones.invoke(model)).values()) {
            var cubes=(List<?>)access.cubes.invoke(bone);
            if (cubes==null) continue;
            for (var cube:cubes) {
                var origin=(List<?>)access.origin.invoke(cube);
                var size=(List<?>)access.size.invoke(cube);
                if (origin==null || size==null || origin.size()<3 || size.size()<3) continue;
                double z=((Number)origin.get(2)).doubleValue();
                minimum=Math.min(minimum,z);
                maximum=Math.max(maximum,z+((Number)size.get(2)).doubleValue());
            }
        }
        return Double.isFinite(maximum-minimum) ? (float)Math.clamp((maximum-minimum)/16,.45,3.4) : .8f;
    }

    boolean hasMuzzle() { return muzzle!=null && !muzzle.isEmpty(); }

    /** TaCZ supplies the bone chain. Read the same transform used by the flash. */
    org.joml.Vector3f anchor() throws ReflectiveOperationException {
        var local=new PoseStack();
        for (var part:muzzle) access.transform.invoke(part,local);
        return local.last().pose().getTranslation(new org.joml.Vector3f());
    }

    void animate(double shotAge) throws ReflectiveOperationException {
        if (recoil!=null && shotAge<12) access.update.invoke(recoil,false,(float)(Math.max(0,shotAge)*50_000_000));
    }

    void reset(double shotAge) throws ReflectiveOperationException {
        if (recoil!=null && shotAge<12) access.clean.invoke(geometry);
    }

    void muzzle(PoseStack pose,MultiBufferSource buffers,double shotAge) throws ReflectiveOperationException {
        if (muzzleType==null || shotAge<0 || shotAge>=1.9 || muzzleScale<=0) return;
        pose.pushPose();
        try {
            for (var part:muzzle) access.transform.invoke(part,pose);
            float radius=Math.clamp(muzzleScale*.24f,.05f,.38f);
            int alpha=(int)(224*(1-shotAge/1.9));
            var out=buffers.getBuffer(muzzleType);
            var entry=pose.last();
            for (int plane=0;plane<2;plane++) {
                if (plane==1) pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(90));
                out.addVertex(entry,-radius,-radius,0).setColor(210,245,255,alpha).setUv(0,1)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xf000f0).setNormal(entry,0,0,1);
                out.addVertex(entry,radius,-radius,0).setColor(210,245,255,alpha).setUv(1,1)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xf000f0).setNormal(entry,0,0,1);
                out.addVertex(entry,radius,radius,0).setColor(210,245,255,alpha).setUv(1,0)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xf000f0).setNormal(entry,0,0,1);
                out.addVertex(entry,-radius,radius,0).setColor(210,245,255,alpha).setUv(0,0)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xf000f0).setNormal(entry,0,0,1);
            }
        } finally { pose.popPose(); }
    }

    private static Class<?> host(String name) throws ClassNotFoundException {
        return Class.forName("com.tacz.guns."+name,false,TaczPresentation.class.getClassLoader());
    }
}
