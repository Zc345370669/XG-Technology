package dev.arglasses.client.camera;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.arglasses.client.mixin.OffscreenBuffers;
import dev.arglasses.client.mixin.ReconCameraAccess;
import dev.arglasses.core.config.FusionConfig;
import dev.arglasses.core.scheduler.PerformanceCoordinator;
import dev.arglasses.core.scheduler.MapPerformance;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.slf4j.LoggerFactory;

/**
 * 机械鸟附加渲染器。共享客户端世界，独立维护相机、区块网格和纹理。
 * 只在原主视角开始前捕获，绝不切换 Minecraft 玩家相机实体或接管输入。
 */
public final class ReconCameraRenderer {
    private static final BirdLens CAMERA = new BirdLens();
    // 仅渲染线程同步使用，避免每次离屏提交重复分配相机矩阵。
    private static final Matrix4f MAIN_PROJECTION = new Matrix4f(), MAIN_MODEL_VIEW = new Matrix4f();
    private static final Matrix4f LENS_PROJECTION = new Matrix4f(), LENS_VIEW = new Matrix4f(), MARKER_PROJECTION = new Matrix4f();
    private static final Quaternionf INVERSE_ROTATION = new Quaternionf();
    private static final PerformanceCoordinator BUDGET = new PerformanceCoordinator();
    private static final HeadDetection DETECTION = HeadDetection.SHARED;
    private static LevelRenderer renderer;
    private static ClientLevel level;
    private static final TextureTarget[] TARGETS=new TextureTarget[2];
    private static TextureTarget target;
    private static Frame frame;
    private static boolean capturing;
    private static boolean failed;
    private static final boolean DEBUG_TARGET = Boolean.getBoolean("arglasses.camera.debugTarget");
    private static boolean dumped;
    private static net.minecraft.world.entity.Entity loggedMount;
    private static boolean loggedPose;

    public record Frame(UUID bird, int texture, int width, int height, List<HeadDetection.Marker> markers,
                        net.minecraft.core.BlockPos centerAim) {}

    private static final class BirdLens extends Camera {}

    /** 只用于机械鸟镜头，避免玩家/载具的视口事件给独立镜头叠加姿态。 */
    public static void position(Camera camera, net.minecraft.world.level.BlockGetter world, ReconBirdEntity bird, float partial) {
        ReconCameraAccess fields = (ReconCameraAccess)(Object)camera;
        fields.arglasses$setInitialized(true);
        fields.arglasses$setLevel(world);
        fields.arglasses$setEntity(bird);
        fields.arglasses$setDetached(false);
        fields.arglasses$setPartialTickTime(partial);
        var view = BirdLensRig.sample(bird, partial);
        if(camera!=CAMERA){
            view=BirdLensRig.fullscreen(bird,partial,view);
            fields.arglasses$setDetached(BirdLensRig.detached(bird));
        }
        fields.arglasses$rotation(view.yaw(), view.pitch(), view.roll());
        fields.arglasses$position(view.position());
    }

    private ReconCameraRenderer() {}
    public static RenderTarget captureTarget() { return capturing ? target : null; }
    public static Camera captureCamera() { return capturing ? CAMERA : null; }
    public static boolean capturing() { return capturing; }
    public static Frame frame() { return frame; }
    public static boolean hasResources() {return renderer!=null || target!=null;}

    public static boolean unsupported() {
        return Minecraft.useShaderTransparency() || ModList.get().isLoaded("iris") || ModList.get().isLoaded("oculus");
    }

    public static boolean failed() { return failed; }

    /** 主渲染器收到的方块和光照更新也让离屏缓存失效。不会加载新区块。 */
    public static void sectionDirty(LevelRenderer source, int x, int y, int z) {
        if (renderer != null && source == Minecraft.getInstance().levelRenderer
                && level == Minecraft.getInstance().level) renderer.setSectionDirty(x, y, z);
    }

    public static void capture(Minecraft mc, DeltaTracker delta, ReconBirdEntity bird, UUID locked,boolean mapOpen) {
        if (level != mc.level) {
            reset();
            level = mc.level;
        }
        if (failed || unsupported() || capturing || bird.level() != mc.level) {
            frame = null;
            return;
        }
        var quality = FusionConfig.CAMERA_QUALITY.get();
        long start=System.nanoTime();
        int cadence=MapPerformance.cameraFps(quality.fps,mapOpen);
        int fps=mc.getFps();
        if(!mapOpen && fps>0 && fps<30 && !dev.arglasses.arsenal.client.ArsenalClient.missions().isEmpty())
            cadence=Math.min(cadence,Math.clamp(fps/2,5,14));
        if (!BUDGET.frameDue(start,cadence)) return;
        float partial = delta.getGameTimeDeltaPartialTick(true);
        position(CAMERA, mc.level, bird, partial);
        Vec3 point = CAMERA.getPosition();
        if (!level.getChunkSource().hasChunk(SectionPos.blockToSectionCoord(point.x),
                SectionPos.blockToSectionCoord(point.z))) {
            frame = null;
            return;
        }
        RenderTarget primary = mc.getMainRenderTarget();
        var game = mc.gameRenderer;
        var oldProjection = MAIN_PROJECTION.set(RenderSystem.getProjectionMatrix());
        var sorting = RenderSystem.getVertexSorting();
        var modelView = MAIN_MODEL_VIEW.set(RenderSystem.getModelViewMatrix());
        float[] tint = RenderSystem.getShaderColor().clone();
        var originalHit = mc.hitResult;
        var originalCrosshair = mc.crosshairPickEntity;
        try {
            // 保留 16:9 摄像画幅，按实际窗口宽度和所选质量缩放目标。
            int width = Math.clamp(16*(int)Math.round(primary.width*quality.scale*MapPerformance.cameraResolution(mapOpen)/16),160,1920);
            int height = Math.round(width * (9f / 16));
            int slot=mapOpen?1:0;
            target=TARGETS[slot];
            if (target==null) TARGETS[slot]=target=new TextureTarget(width,height,true,Minecraft.ON_OSX);
            else if (target.width!=width || target.height!=height) target.resize(width,height,Minecraft.ON_OSX);
            if (renderer == null) {
                renderer = new LevelRenderer(mc, mc.getEntityRenderDispatcher(), mc.getBlockEntityRenderDispatcher(),
                        mc.renderBuffers());
                renderer.setLevel(level);
            }
            if (Boolean.getBoolean("arglasses.camera.debugPose")
                    && (!loggedPose || loggedMount != mc.player.getVehicle())) {
                loggedPose = true;
                loggedMount = mc.player.getVehicle();
                var main = game.getMainCamera();
                LoggerFactory.getLogger(ReconCameraRenderer.class).info(
                        "Recon lens eye={} yaw={} pitch={} birdYaw={} birdPitch={} previousMainYaw={} mount={}",
                        CAMERA.getPosition(), CAMERA.getYRot(), CAMERA.getXRot(), bird.getViewYRot(partial), bird.getViewXRot(partial),
                        main.getYRot(), loggedMount == null ? "none" : loggedMount.getType());
            }
            Matrix4f projection = LENS_PROJECTION.identity().perspective((float)Math.toRadians(BirdLensRig.verticalFov(width / (double)height)), width / (float)height,
                    .05f, Math.max(128, mc.options.getEffectiveRenderDistance() * 64));
            Matrix4f view = LENS_VIEW.rotation(CAMERA.rotation().conjugate(INVERSE_ROTATION));
            renderer.prepareCullFrustum(point, view, projection);
            capturing = true;
            mc.hitResult = null;
            mc.crosshairPickEntity = null;
            target.bindWrite(true);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.enableDepthTest();
            RenderSystem.depthMask(true);
            game.resetProjectionMatrix(projection);
            level.getProfiler().push("arglasses_recon_camera");
            try {
                renderer.renderLevel(delta, false, CAMERA, game, game.lightTexture(), view, projection);
            } finally {
                level.getProfiler().pop();
            }
            if (DEBUG_TARGET && !dumped && renderer.countRenderedSections() > 0) {
                dumped = true;
                dumpFrame(mc);
            }
            var markers = DETECTION.project(CameraContext.BIRD_WINDOW, bird, CAMERA,
                    MARKER_PROJECTION.set(projection).mul(view), partial, locked);
            var eye=CAMERA.getPosition();
            var aim=level.clip(new net.minecraft.world.level.ClipContext(eye,eye.add(new net.minecraft.world.phys.Vec3(
                    CAMERA.getLookVector()).scale(dev.arglasses.arsenal.ArsenalConfig.BIRD_RANGE.get()-.5)),
                    net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.ANY,bird));
            frame = new Frame(bird.getUUID(), target.getColorTextureId(), width, height, markers,
                    aim.getType()==net.minecraft.world.phys.HitResult.Type.BLOCK?aim.getBlockPos():null);
        } catch (RuntimeException | LinkageError failure) {
            failed = true;
            frame = null;
            LoggerFactory.getLogger(ReconCameraRenderer.class).warn("机械鸟离屏渲染失败，暂停附加摄像头", failure);
        } finally {
            capturing = false;
            mc.hitResult = originalHit;
            mc.crosshairPickEntity = originalCrosshair;
            primary.bindWrite(true);
            RenderSystem.getModelViewStack().set(modelView);
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(oldProjection, sorting);
            RenderSystem.setShaderColor(tint[0], tint[1], tint[2], tint[3]);
            RenderSystem.depthMask(true);
            if (failed) releaseResources(mc);
            long end=System.nanoTime();
            MapPerformance.camera(start,end);
            BUDGET.account(start,end,MapPerformance.cameraShare(mapOpen));
        }
    }

    private static void dumpFrame(Minecraft mc) {
        try (var image = net.minecraft.client.Screenshot.takeScreenshot(target)) {
            image.writeToFile(mc.gameDirectory.toPath().resolve("recon-camera-debug.png"));
            LoggerFactory.getLogger(ReconCameraRenderer.class).info("Camera render sections: {}", renderer.countRenderedSections());
        } catch (java.io.IOException failure) {
            LoggerFactory.getLogger(ReconCameraRenderer.class).warn("无法保存摄像诊断帧", failure);
        }
    }

    /** 断线、世界更换、面板隐藏或最小化时释放显存和离屏区块队列。 */
    public static void reset() {
        releaseResources(Minecraft.getInstance());
        frame = null;
        level = null;
        failed = false;
        loggedPose = false;
        loggedMount = null;
        BUDGET.reset();
    }

    private static void close(com.mojang.blaze3d.vertex.VertexBuffer buffer) {
        if (buffer != null) buffer.close();
    }

    private static void releaseResources(Minecraft mc) {
        if (renderer != null) {
            renderer.setLevel(null);
            renderer.close();
            var buffers = (OffscreenBuffers)(Object) renderer;
            close(buffers.arglassesStars());
            close(buffers.arglassesSky());
            close(buffers.arglassesDarkSky());
            close(buffers.arglassesClouds());
            renderer = null;
            mc.getEntityRenderDispatcher().setLevel(mc.level);
        }
        for(int i=0;i<TARGETS.length;i++) {
            if(TARGETS[i]!=null) TARGETS[i].destroyBuffers();
            TARGETS[i]=null;
        }
        target=null;
    }
}
