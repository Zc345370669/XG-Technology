package dev.arglasses.arsenal.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import dev.arglasses.ARGlasses;
import dev.arglasses.arsenal.ArsenalConfig;
import net.minecraft.client.renderer.texture.OverlayTexture;
import java.io.IOException;
import java.util.HashMap;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;

/** Shared holographic material for the host's UV-mapped geometry. */
abstract class ProjectionMaterial extends RenderType {
    private static final HashMap<ResourceLocation,RenderType> LAYERS=new HashMap<>();
    private static ShaderInstance shader;
    private static final HashMap<ResourceLocation,RenderType> TRIANGLES=new HashMap<>();

    // The second Bedrock pass emits three vertices per face. Quad sorting would join adjacent instances.
    static RenderType triangles(ResourceLocation texture) {
        return TRIANGLES.computeIfAbsent(texture,key->create("arsenal_triangles",DefaultVertexFormat.NEW_ENTITY,
                VertexFormat.Mode.TRIANGLES,1536,false,false,CompositeState.builder()
                        .setShaderState(shader==null?RENDERTYPE_ENTITY_TRANSLUCENT_EMISSIVE_SHADER:new ShaderStateShard(ProjectionMaterial::configuredShader))
                        .setTextureState(new TextureStateShard(key,false,false))
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY).setCullState(NO_CULL)
                        .setWriteMaskState(COLOR_WRITE).createCompositeState(false)));
    }

    private ProjectionMaterial() {
        super("arsenal_unused",DefaultVertexFormat.NEW_ENTITY,VertexFormat.Mode.QUADS,256,false,false,()->{},()->{});
    }

    static boolean owns(RenderType type){
        return shader!=null&&(LAYERS.containsValue(type)||TRIANGLES.containsValue(type));
    }

    static void register(RegisterShadersEvent event) {
        shader=null;
        LAYERS.clear();TRIANGLES.clear();
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(),ARGlasses.id("arsenal_material"),
                    DefaultVertexFormat.NEW_ENTITY),loaded->shader=loaded);
        } catch (IOException | RuntimeException failure) {
            LogUtils.getLogger().warn("Arsenal material shader unavailable",failure);
        }
    }

    static int parameters(int seed, double glitch) {
        return parameters(seed,glitch,0);
    }
    /** 将该实例的电弧包络写入覆盖坐标高位，无需为每个模型切换着色器。 */
    static int parameters(int seed,double glitch,double arc) {
        if (shader == null) return OverlayTexture.NO_OVERLAY;
        return OverlayTexture.pack(Math.floorMod(seed, 4096), ((int)Math.round(Math.clamp(arc,0,1)*127)<<8) | (int)Math.round(Math.clamp(glitch, 0, 1) * 255));
    }

    private static ShaderInstance configuredShader() {
        shader.safeGetUniform("MaterialOptions").set(ArsenalConfig.TEXTURE_RETENTION.get().floatValue(),
                ArsenalConfig.GLOW.get().floatValue(), ArsenalConfig.SCAN_DENSITY.get().floatValue());
        return shader;
    }

    static RenderType layer(ResourceLocation texture) {
        if (shader==null) return entityTranslucentEmissive(texture);
        return LAYERS.computeIfAbsent(texture,key->create("arsenal_material",DefaultVertexFormat.NEW_ENTITY,
                VertexFormat.Mode.QUADS,1536,false,true,CompositeState.builder()
                        .setShaderState(new ShaderStateShard(ProjectionMaterial::configuredShader))
                        .setTextureState(new TextureStateShard(key,false,false))
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false)));
    }
}
