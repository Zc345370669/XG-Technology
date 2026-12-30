package dev.arglasses.client.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.arglasses.client.camera.BirdLensRig;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import dev.arglasses.client.camera.ReconCameraRenderer;
import dev.arglasses.client.camera.ReconWindow;
import dev.arglasses.reconbird.client.BirdCameraView;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 只在摄像头离屏作用域内重定向帧缓冲和渲染相机。 */
public final class ReconCaptureHooks {
    private ReconCaptureHooks() {}

    @Mixin(Minecraft.class)
    public static class Target {
        @Inject(method = "getMainRenderTarget", at = @At("HEAD"), cancellable = true)
        private void arglassesCameraTarget(CallbackInfoReturnable<RenderTarget> callback) {
            RenderTarget target = ReconCameraRenderer.captureTarget();
            if (target != null) callback.setReturnValue(target);
        }
    }

    @Mixin(GameRenderer.class)
    public static class Scene {
        @Inject(method = "getMainCamera", at = @At("HEAD"), cancellable = true)
        private void arglassesCaptureCamera(CallbackInfoReturnable<Camera> callback) {
            Camera camera = ReconCameraRenderer.captureCamera();
            if (camera != null) callback.setReturnValue(camera);
        }

        @Inject(method = "renderLevel", at = @At("HEAD"))
        private void arglassesRenderWindowBeforePlayer(DeltaTracker delta, CallbackInfo callback) {
            ReconWindow.capture(Minecraft.getInstance(), delta);
        }

        @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
                target = "Lnet/minecraft/client/Camera;setup(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/entity/Entity;ZZF)V"))
        private void arglassesUseEye(Camera camera, BlockGetter world, Entity entity, boolean detached,
                                     boolean mirrored, float partial, Operation<Void> host) {
            if (entity instanceof ReconBirdEntity bird && BirdCameraView.hasBirdCamera(Minecraft.getInstance()))
                ReconCameraRenderer.position(camera, world, bird, partial);
            else host.call(camera, world, entity, detached, mirrored, partial);
        }

        @Inject(method = "getFov", at = @At("HEAD"), cancellable = true)
        private void arglassesLensFov(Camera camera, float partial, boolean effects, CallbackInfoReturnable<Double> callback) {
            var client = Minecraft.getInstance();
            if (!BirdCameraView.hasBirdCamera(client) || !(camera.getEntity() instanceof ReconBirdEntity)) return;
            var window = client.getWindow();
            callback.setReturnValue(BirdLensRig.fullscreenFov(client,window.getWidth() / (double)Math.max(1, window.getHeight())));
        }

        @Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
        private void arglassesNoDuplicateHurt(com.mojang.blaze3d.vertex.PoseStack pose, float partial, CallbackInfo callback) {
            if (BirdCameraView.hasBirdCamera(Minecraft.getInstance())) callback.cancel();
        }

        @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
                target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/GameRenderer;Lnet/minecraft/client/renderer/LightTexture;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V"))
        private void arglassesSampleFullScreen(LevelRenderer renderer, DeltaTracker delta, boolean outline, Camera camera,
                                              GameRenderer game, LightTexture light, Matrix4f view, Matrix4f projection,
                                              Operation<Void> host) {
            BirdCameraView.sampleHeadMarkers(Minecraft.getInstance(), delta, camera, view, projection);
            host.call(renderer, delta, outline, camera, game, light, view, projection);
        }
    }

    @Mixin(net.minecraft.client.MouseHandler.class)
    public static class Mouse {
        @WrapOperation(method = "turnPlayer", at = @At(value = "INVOKE",
                target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
        private void arglassesBirdLook(net.minecraft.client.player.LocalPlayer player, double dx, double dy, Operation<Void> host) {
            if (!BirdCameraView.look(dx, dy)) host.call(player, dx, dy);
        }
    }

    @Mixin(LevelRenderer.class)
    public static class Chunks {
        @Inject(method = "setSectionDirty(IIIZ)V", at = @At("RETURN"))
        private void arglassesUpdateCameraChunks(int x, int y, int z, boolean important, CallbackInfo callback) {
            ReconCameraRenderer.sectionDirty((LevelRenderer)(Object)this, x, y, z);
        }
    }
}
