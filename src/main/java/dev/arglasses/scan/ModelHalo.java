package dev.arglasses.scan;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import java.util.ArrayList;
import java.util.HashSet;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.arglasses.ARGlasses;
import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.ui.LayoutSettings.Transform;
import net.minecraft.client.GraphicsStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.io.IOException;

/** 将当前实体骨架的真实顶点绘入私有遮罩，再合成外部边缘。 */
public final class ModelHalo {
    private static final ByteBufferBuilder MESH = new ByteBufferBuilder(32768);
    private static BufferBuilder mesh;
    private static final MaskVertex VERTEX = new MaskVertex();
    private static final MaskVertex DISCARD = new MaskVertex();
    private static final MultiBufferSource SILHOUETTE = type -> type.outline().isPresent() ? VERTEX : DISCARD;
    private static ShaderInstance shader;
    private static final Pass WORLD = new Pass("world");
    private static final Pass LENS = new Pass("lens");
    private static final ArrayList<Targets.Observation> CANDIDATES = new ArrayList<>(16);
    private static final HashSet<Class<?>> UNSUPPORTED = new HashSet<>();
    private static Targets.Observation scopedFocus;
    private static float focusAmount;
    private static long focusUpdated;
    private static final class Pass {
        TextureTarget mask;
        boolean failed;
        final OutlineMetrics metrics;
        Pass(String name) { metrics=new OutlineMetrics(name); }
    }
    private static float animatedIntensity;

    private ModelHalo() {}

    public static void register(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(), ARGlasses.id("scan_composite"),
                DefaultVertexFormat.POSITION_TEX), loaded -> {
            shader = loaded;
            release();
            WORLD.failed = LENS.failed = false;
            UNSUPPORTED.clear();
            Targets.clear();
        });
    }

    /** 场景退出或换镜后丢弃两个独立遮罩，避免保留旧的 GPU 纹理。 */
    public static void release() {
        release(WORLD);
        release(LENS);
        CANDIDATES.clear();
        scopedFocus=null;
        focusAmount=0;
        focusUpdated=0;
    }

    private static void release(Pass pass) {
        if (pass.mask!=null) pass.mask.destroyBuffers();
        pass.mask=null;
        pass.metrics.reset();
    }

    public static void draw(RenderLevelStageEvent event, Minecraft mc, ProjectionSettings config, Transform style,
                            Targets.Observation opticFocus, boolean lens) {
        var pass=lens?LENS:WORLD;
        if (config.scanIntensity == 0 || style.opacity() == 0 || Targets.marks().isEmpty()
                || pass.failed || shader == null || mc.options.graphicsMode().get() == GraphicsStatus.FABULOUS
                || RenderHosts.MODEL_REPLACED) return;

        var output=mc.getMainRenderTarget();
        int draw=GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int read=GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        // 只有已绑定的宿主绘制目标才可使用其深度。未知缓冲区原样交回宿主。
        if (draw!=output.frameBufferId || output.width<=0 || output.height<=0) return;
        float partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);
        animatedIntensity=style.animated()?config.scanOutlineMotion:0;
        int budget=OutlineBudget.limit(config.outlineLimit,Targets.intelLimit());
        updateFocus(opticFocus,config.opticFocus,style.animated());
        var priority=scopedFocus;
        for(var target:Targets.marks()) {
            if (!Targets.outlineSelected(target)) continue;
            if (Targets.age(target,partial)<config.scanOutlineLife
                    && drawable(event,mc,target,config.scanThroughWalls) && supported(mc,target.entity))
                CANDIDATES.add(target);
        }
        CANDIDATES.sort((a,b)->OutlineBudget.compare(a==priority,a.distance(),a.entity.getId(),
                b==priority,b.distance(),b.entity.getId()));
        if (CANDIDATES.isEmpty()) return;
        int count=0;
        long begun=config.outlineMetrics?System.nanoTime():0;
        var saved=new RenderState();
        try {
            for(var target:CANDIDATES) {
                if(count>=budget) break;
                double age=Targets.age(target,partial), life=config.scanOutlineLife;
                float strength=ScanVisuals.smooth(age/3)*(1-ScanVisuals.smooth((age-life*.76)/(life*.24)));
                float flash=style.animated() && age<3 ? (1-ScanVisuals.smooth(age/3)) : 0;
                strength=Math.max(strength,.95f*flash);
                int color=color(target,config,style,strength,target==priority?focusAmount:0);
                if((color>>>24)==0) continue;
                if(mesh==null) begin(pass,output,config);
                if(render(event,mc,target.entity,color)) count++;
            }
            if(mesh!=null && paintMask()) {
                output.bindWrite(false);
                saved.viewport();
                float ratio = pass.mask.height/(float)output.height;
                float halo = config.scanHalo && !(config.scanHaloShaderSafe && RenderHosts.shadersActive())
                        ? config.scanHaloStrength : 0;
                composite(pass.mask,config.scanOutlineWidth*ratio,halo,config.scanHaloWidth*ratio,config.scanHaloSoftness);
                if(config.outlineMetrics && count>0) pass.metrics.sample(mc,begun,count,pass.mask.width,pass.mask.height);
            }
        } catch (RuntimeException | LinkageError exception) {
            pass.failed=true;
            com.mojang.logging.LogUtils.getLogger().warn("AR 轮廓通道已回退，保留游戏原生画面",exception);
        } finally {
            CANDIDATES.clear();
            VERTEX.out=null;
            if(mesh!=null) {
                var abandoned=mesh.build();
                if(abandoned!=null) abandoned.close();
                mesh=null;
            }
            saved.restore(draw,read);
        }
    }

    private static void updateFocus(Targets.Observation next, boolean enabled, boolean animated) {
        long now=net.minecraft.Util.getMillis();
        if (!enabled) { scopedFocus=null;focusAmount=0;focusUpdated=now;return; }
        if(next!=null && scopedFocus!=next) { scopedFocus=next;focusAmount=0; }
        float blend=animated ? Math.clamp((now-focusUpdated)/110f,.02f,1) : 1;
        focusUpdated=now;
        focusAmount+=((next!=null?1:0)-focusAmount)*blend;
        if (next==null && focusAmount<.025f) scopedFocus=null;
    }

    /** 私有遮罩只改变有限 GL 状态。恢复入口的读写目标及视口，兼容宿主后续的合成。 */
    private static final class RenderState {
        private final int[] viewport=new int[4];
        private final boolean depth=GL11.glIsEnabled(GL11.GL_DEPTH_TEST), depthWrite=GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        private final boolean blend=GL11.glIsEnabled(GL11.GL_BLEND), cull=GL11.glIsEnabled(GL11.GL_CULL_FACE);
        private final int src=GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB), dst=GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        private final int srcAlpha=GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA), dstAlpha=GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        private final ShaderInstance previous=RenderSystem.getShader();
        RenderState() { GL11.glGetIntegerv(GL11.GL_VIEWPORT,viewport); }
        void viewport() { RenderSystem.viewport(viewport[0],viewport[1],viewport[2],viewport[3]); }
        void restore(int draw,int read) {
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER,draw);
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER,read);
            viewport();
            if (depth) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            RenderSystem.depthMask(depthWrite);
            GlStateManager._blendFuncSeparate(src,dst,srcAlpha,dstAlpha);
            RenderSystem.setShader(()->previous);
        }
    }

    private static boolean drawable(RenderLevelStageEvent event, Minecraft mc, Targets.Observation target, boolean throughWalls) {
        return Targets.valid(mc, target.entity) && (throughWalls || target.visible()) && target.distance() <= 80
                && event.getFrustum().isVisible(target.entity.getBoundingBox().inflate(.3));
    }

    private static int color(Targets.Observation target, ProjectionSettings config, Transform style, float strength, float focus) {
        double time = dev.arglasses.projection.HologramPalette.animationMillis() * .0035 + target.entity.getId();
        float breathe = style.animated() && config.scanHaloBreath ? .95f + .05f * (float)Math.sin(time) : 1;
        float distance = 1 - .40f * Math.clamp((float)target.distance() / 80,0,1);
        return style.argb(config.scanIntensity * dev.arglasses.projection.HologramPalette.glow() * strength * distance * breathe * (1+.53f*focus), config.scanColor(target.kind));
    }

    private static boolean supported(Minecraft mc, Entity entity) {
        // 无法安全重绘的模型只保留信息面板。
        return (entity instanceof Mob || entity instanceof net.minecraft.world.entity.player.Player
                && !dev.arglasses.compat.YsmBridge.installed())
                && !UNSUPPORTED.contains(entity.getClass())
                && mc.getEntityRenderDispatcher().getRenderer(entity) instanceof net.minecraft.client.renderer.entity.LivingEntityRenderer<?,?>;
    }

    private static void begin(Pass pass, RenderTarget output, ProjectionSettings cfg) {
        // 只有透视遮罩可以下采样。普通模式复制深度，需要与宿主目标的像素尺寸一致。
        int divisor=cfg.scanThroughWalls && cfg.quality==ProjectionSettings.Quality.LOW ? 2 : 1;
        int width=OutlineBudget.samplePixels(output.width,divisor), height=OutlineBudget.samplePixels(output.height,divisor);
        if (pass.mask==null) {
            pass.mask=new TextureTarget(width,height,true,Minecraft.ON_OSX);
            pass.mask.setClearColor(0,0,0,0);
        } else if(pass.mask.width!=width || pass.mask.height!=height) {
            pass.mask.resize(width,height,Minecraft.ON_OSX);
        }
        pass.mask.clear(Minecraft.ON_OSX);
        if(!cfg.scanThroughWalls) pass.mask.copyDepthFrom(output);
        pass.mask.bindWrite(true);
        mesh=new BufferBuilder(MESH,VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR);
    }

    private static boolean render(RenderLevelStageEvent event, Minecraft mc, Entity entity, int color) {
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var at = entity.getPosition(partial).subtract(event.getCamera().getPosition());
        var dispatcher = mc.getEntityRenderDispatcher();
        VERTEX.out = mesh;
        VERTEX.color = color;
        VERTEX.wave = (dev.arglasses.projection.HologramPalette.animationMillis() % 5200) * .006f;
        var pose = event.getPoseStack();
        pose.pushPose();
        try {
            dispatcher.render(entity, at.x, at.y, at.z, entity.getYRot(), partial, pose, SILHOUETTE,
                    net.minecraft.client.renderer.LightTexture.FULL_BRIGHT);
            return true;
        } catch (RuntimeException | LinkageError unsupported) {
            if(UNSUPPORTED.size()<64 && UNSUPPORTED.add(entity.getClass())) {
                com.mojang.logging.LogUtils.getLogger().debug("AR 跳过不兼容的实体渲染器 "+entity.getType(),unsupported);
            }
            return false;
        } finally {
            pose.popPose();
        }
    }

    private static boolean paintMask() {
        var vertices = mesh.build();
        mesh = null;
        if (vertices == null) return false;
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        try {
            BufferUploader.drawWithShader(vertices);
        } finally {
            RenderSystem.enableCull();
        }
        return true;
    }

    private static void composite(TextureTarget mask, float width, float strength, float haloWidth, float softness) {
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            shader.setSampler("MaskSampler", mask.getColorTextureId());
            shader.safeGetUniform("TexelSize").set(1f / mask.width, 1f / mask.height);
            shader.safeGetUniform("LineScale").set(width);
            shader.safeGetUniform("HaloStrength").set(strength);
            shader.safeGetUniform("HaloWidth").set(haloWidth);
            shader.safeGetUniform("HaloSoftness").set(softness);
            RenderSystem.setShader(() -> shader);
            BufferBuilder vertices = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            vertices.addVertex(-1, -1, 0).setUv(0, 0);
            vertices.addVertex(1, -1, 0).setUv(1, 0);
            vertices.addVertex(1, 1, 0).setUv(1, 1);
            vertices.addVertex(-1, 1, 0).setUv(0, 1);
            BufferUploader.drawWithShader(vertices.buildOrThrow());
        } finally {
            RenderSystem.disableBlend();
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
        }
    }

    private static final class RenderHosts {
        static final boolean MODEL_REPLACED = ModList.get().isLoaded("entity_model_features");
        private static final boolean SHADER_HOST = ModList.get().isLoaded("iris") || ModList.get().isLoaded("oculus");
        private static final java.lang.reflect.Method ACTIVE = activeMethod();
        private static long checkedAt;
        private static boolean shaderActive;

        // 只探测公开 API。无法判断宿主状态时采取低亮度的核心轮廓路径。
        static boolean shadersActive() {
            if (!SHADER_HOST) return false;
            if (ACTIVE == null) return true;
            long now=net.minecraft.Util.getMillis();
            if (now >= checkedAt + 500) {
                checkedAt=now;
                try {
                    shaderActive=Boolean.TRUE.equals(ACTIVE.invoke(ACTIVE.getDeclaringClass().getMethod("getInstance").invoke(null)));
                } catch (ReflectiveOperationException | LinkageError ignored) {
                    shaderActive=true;
                }
            }
            return shaderActive;
        }

        private static java.lang.reflect.Method activeMethod() {
            if (!SHADER_HOST) return null;
            for (String name : new String[]{"net.irisshaders.iris.api.v0.IrisApi", "net.coderbot.iris.api.v0.IrisApi"}) {
                try {
                    return Class.forName(name).getMethod("isShaderPackInUse");
                } catch (ReflectiveOperationException | LinkageError ignored) {
                    // 没有公开接口时保留兼容保护。
                }
            }
            return null;
        }
    }

    private static final class MaskVertex implements VertexConsumer {
        VertexConsumer out;
        int color;
        float wave;
        @Override public VertexConsumer addVertex(float x, float y, float z) {
            if (out != null) {
                float flow=1-animatedIntensity*(.18f-.18f*(float)Math.sin(y*8-z*1.2+wave));
                int alpha=(int)((color>>>24)*flow);
                out.addVertex(x,y,z).setColor((alpha<<24)|(color&0xffffff));
            }
            return this;
        }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer setUv(float u, float v) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
    }
}
