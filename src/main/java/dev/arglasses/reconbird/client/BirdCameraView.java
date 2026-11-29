package dev.arglasses.reconbird.client;

import dev.arglasses.reconbird.ARReconBird;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.control.BirdTelemetry;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.Util;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderArmEvent;
import net.neoforged.neoforge.client.event.RenderBlockScreenEffectEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;
import dev.arglasses.reconbird.network.RemoteControlPayload;
import dev.arglasses.reconbird.network.TargetFollowPayload;
import dev.arglasses.reconbird.network.WheelCommandPayload;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.Locale;

/**
 * 客户端机械眼观察器，默认用 O 进入或退出自己的机械鸟视角。
 * 鼠标输入只写入本地镜头。飞行按键另经原有权限和序列号验证。
 * 退出时恢复玩家先前的摄像实体和透视，观察只使用当前客户端加载的区块。
 */
public final class BirdCameraView {
    private static final KeyMapping TOGGLE = new KeyMapping("key.arreconbird.camera_toggle",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_O, "key.categories.arreconbird");
    private static final KeyMapping FOLLOW_TARGET = new KeyMapping("key.arreconbird.auto_follow_target",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_I, "key.categories.arreconbird");
    private static final KeyMapping FREE_LOOK = new KeyMapping("key.arglasses.bird_free_look",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Y, "key.categories.arreconbird");
    private static final KeyMapping CENTER_LOOK = new KeyMapping("key.arglasses.bird_center_look",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_HOME, "key.categories.arreconbird");
    private static boolean autoFollowTarget;
    private static int lastTargetRequest;
    private static LocalPlayer previousPlayer;
    private static net.minecraft.client.multiplayer.ClientLevel previousLevel;
    private static float hudInertiaX, hudInertiaY, hudSecondaryX, hudSecondaryY;
    private static float lastBirdYaw, lastBirdPitch;

    private static final KeyMapping LOCK = new KeyMapping("key.arreconbird.target_lock", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_L, "key.categories.arreconbird");
    private static UUID lockedTarget;
    private static Vec3 lastTargetPosition;
    private static int lostTicks;
    private static final int LOST_GRACE_TICKS = 60;
    private static final double TARGET_RANGE = 32.0;
    private static UUID activeBird;
    private static UUID worldOwner;
    private static net.minecraft.client.multiplayer.ClientLevel viewWorld;
    private static int observedEntityId;
    private static int observationHeartbeat;
    private static CameraType previousPerspective;
    private static Entity previousCameraEntity;
    private static final dev.arglasses.client.camera.HeadDetection DETECTION = dev.arglasses.client.camera.HeadDetection.SHARED;
    private static List<dev.arglasses.client.camera.HeadDetection.Marker> headMarkers = List.of();
    private static ReconBirdEntity cameraBird;
    private static final ResourceLocation TACZ_GUN_HUD = ResourceLocation.fromNamespaceAndPath("tacz", "tac_gun_hud_overlay");
    private static final ResourceLocation TACZ_HEAT_HUD = ResourceLocation.fromNamespaceAndPath("tacz", "tac_heat_bar");
    private static int lastSentTick;
    private static boolean remoteInputSent;
    private static float remoteYaw, remotePitch;
    private static final double MAX_VIEW_DISTANCE = 128.0;

    private BirdCameraView() {}

    @EventBusSubscriber(modid = ARReconBird.MOD_ID, value = Dist.CLIENT)
    public static final class KeyRegistration {
        @SubscribeEvent public static void register(RegisterKeyMappingsEvent event) {
            event.register(TOGGLE);
            event.register(LOCK);
            event.register(FOLLOW_TARGET);
            event.register(FREE_LOOK);
            event.register(CENTER_LOOK);
        }
    }

    @EventBusSubscriber(modid = ARReconBird.MOD_ID, value = Dist.CLIENT)
    public static final class ClientEvents {
        /** 遥控时隔离玩家本体移动；原始按键仍可供机械鸟遥控读取。 */
        @SubscribeEvent public static void isolateMovement(MovementInputUpdateEvent event) {
            Minecraft mc = Minecraft.getInstance();
            if (!hasBirdCamera(mc) || event.getEntity() != mc.player) return;
            event.getInput().forwardImpulse = 0.0F;
            event.getInput().leftImpulse = 0.0F;
            event.getInput().jumping = false;
            event.getInput().shiftKeyDown = false;
        }

        @SubscribeEvent public static void prioritizeTargetLock(ClientTickEvent.Pre event) {
            Minecraft mc = Minecraft.getInstance();
            if (hasBirdCamera(mc)) {
                while (mc.options.keyTogglePerspective.consumeClick()) { /* fixed lens */ }
                if (mc.options.getCameraType() != CameraType.FIRST_PERSON)
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
            }
            if (hasBirdCamera(mc) && mc.screen == null
                    && LOCK.getKey().equals(mc.options.keyAdvancements.getKey())) {
                while (mc.options.keyAdvancements.consumeClick()) { /* reserve this press for target lock */ }
            }
        }

        @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
            Minecraft mc = Minecraft.getInstance();
            resetConnection(mc);
        }

        @SubscribeEvent public static void login(ClientPlayerNetworkEvent.LoggingIn event) {
            resetConnection(Minecraft.getInstance());
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void hideHands(RenderHandEvent event) {
            if (hasBirdCamera(Minecraft.getInstance())) event.setCanceled(true);
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void hideArms(RenderArmEvent event) {
            if (hasBirdCamera(Minecraft.getInstance())) event.setCanceled(true);
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void hidePlayerOverlays(RenderBlockScreenEffectEvent event) {
            if (hasBirdCamera(Minecraft.getInstance())) event.setCanceled(true);
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void hidePlayerLayers(RenderGuiLayerEvent.Pre event) {
            if (!hasBirdCamera(Minecraft.getInstance())) return;
            var layer = event.getName();
            if (VanillaGuiLayers.CROSSHAIR.equals(layer) || VanillaGuiLayers.SELECTED_ITEM_NAME.equals(layer)
                    || VanillaGuiLayers.CAMERA_OVERLAYS.equals(layer)
                    || TACZ_GUN_HUD.equals(layer) || TACZ_HEAT_HUD.equals(layer)) event.setCanceled(true);
        }

        /** 仅在有效的机械鸟观察会话中叠加遥控 HUD，不替换原版 HUD。 */
        @SubscribeEvent public static void renderReconHud(RenderGuiEvent.Post event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen != null || mc.player == null || mc.level == null) return;
            GuiGraphics gui = event.getGuiGraphics();
            int width = gui.guiWidth(), height = gui.guiHeight();
            if (!hasBirdCamera(mc)) return;
            ReconBirdEntity bird = cameraBird;
            // Per-layer camera-driven parallax; these are screen-space projections,
            // not world-space depth-tested geometry.
            float yawDelta = Mth.wrapDegrees(bird.getYRot() - lastBirdYaw);
            float pitchDelta = bird.getXRot() - lastBirdPitch;
            hudInertiaX = Mth.lerp(0.12F, hudInertiaX, Mth.clamp(-yawDelta * 1.8F, -14F, 14F));
            hudInertiaY = Mth.lerp(0.12F, hudInertiaY, Mth.clamp(-pitchDelta * 1.5F, -10F, 10F));
            lastBirdYaw = bird.getYRot();
            lastBirdPitch = bird.getXRot();
            hudSecondaryX = Mth.lerp(0.075F, hudSecondaryX, hudInertiaX * 0.55F);
            hudSecondaryY = Mth.lerp(0.075F, hudSecondaryY, hudInertiaY * 0.55F);
            gui.pose().pushPose();
            gui.pose().translate(hudInertiaX, hudInertiaY, 0);
            int left = 12;
            int top = ModList.get().isLoaded("customhud") ? 68 : 14;
            int fg = 0xFFE0F8FA;
            int muted = 0xFF7CD5DF;
            Vec3 speed = bird.getDeltaMovement();
            double horizontal = Math.sqrt(speed.x * speed.x + speed.z * speed.z) * 20.0;
            double vertical = speed.y * 20.0;
            double distance = Math.sqrt(mc.player.distanceToSqr(bird));
            // 显示世界 Y 与相对玩家高度，避免把未知地形高度误称为离地高度。
            double relative = bird.getY() - mc.player.getY();
            // Open holographic data lines: no opaque rectangular panel.
            gui.fill(left - 6, top - 7, left + 145, top - 6, 0x9900E5FF);
            gui.fill(left - 6, top - 7, left - 5, top + 98, 0x6600E5FF);
            gui.drawString(mc.font, "RECON BIRD | LIVE VIEW", left, top, muted, false);
            gui.drawString(mc.font, String.format(java.util.Locale.ROOT, "Y %.1f  REL %+.1f m", bird.getY(), relative), left, top + 14, fg, false);
            gui.drawString(mc.font, String.format(java.util.Locale.ROOT, "SPD %.1f  V/S %+.1f m/s", horizontal, vertical), left, top + 27, fg, false);
            gui.drawString(mc.font, String.format(java.util.Locale.ROOT, "HDG %03d  PITCH %+.0f", Mth.floor(Mth.wrapDegrees(bird.getYRot()) + 360) % 360, bird.getXRot()), left, top + 40, fg, false);
            gui.drawString(mc.font, String.format(java.util.Locale.ROOT, "LINK %.0f / %.0f m", distance, MAX_VIEW_DISTANCE), left, top + 53, fg, false);
            gui.drawString(mc.font, Component.translatable("hud.arreconbird.remote_controls", TOGGLE.getTranslatedKeyMessage()), left, top + 66, muted, false);
            if (lockedTarget != null) {
                Entity tracked = findTarget(mc, lockedTarget);
                boolean visible = tracked instanceof LivingEntity living && validTarget(bird, living);
                String status = visible ? "TRACKING" : "SIGNAL LOST";
                double range = visible ? bird.distanceTo(tracked) :
                        lastTargetPosition == null ? -1 : bird.position().distanceTo(lastTargetPosition);
                gui.drawString(mc.font, String.format(Locale.ROOT, "LOCK %s  %.1f m", status, range),
                        left, top + 80, visible ? 0xFF65F5C1 : 0xFFFFBD6D, false);
                if (visible) gui.drawString(mc.font, tracked.getDisplayName().getString(), left, top + 93, fg, false);
            } else {
                gui.drawString(mc.font, LOCK.getTranslatedKeyMessage().getString() + ": LOCK TARGET",
                        left, top + 80, muted, false);
            }
            String task = bird.telemetryTask();
            int flags = bird.telemetryFlags();
            if ((flags & BirdTelemetry.RECALL) != 0) task = "RECALL";
            else if ((flags & BirdTelemetry.REMOTE) != 0) task = "REMOTE";
            else if ((flags & BirdTelemetry.TRACKING) != 0) task = (flags & BirdTelemetry.TARGET_VISIBLE) != 0 ? "TRACK" : "TRACK LOST";
            else if ((flags & BirdTelemetry.FOLLOW) != 0) task = "FOLLOW";
            if (bird.telemetryWaypointIndex() >= 0) {
                task += " " + (bird.telemetryWaypointIndex() + 1) + "/" + bird.telemetryWaypointCount();
            }
            if ((flags & BirdTelemetry.WAITING_FOR_OWNER) != 0) task += " / WAIT OWNER";
            if ((flags & BirdTelemetry.RECOVERY) != 0) task += " / RECOVERY";
            gui.drawString(mc.font, bird.getVisualFlightState() + " / " + task, left, top + 106, muted, false);
            gui.pose().popPose();
            // Separate foreground reticle layer: slower inertial motion suggests a
            // holographic plane distinct from the telemetry. This is not 3D geometry.
            gui.pose().pushPose();
            gui.pose().translate(hudSecondaryX, hudSecondaryY, 0);
            // 准星是观察方向标记，不代表弹道或自动瞄准。
            int cx = width / 2;
            int cy = height / 2;
            gui.fill(cx - 12, cy, cx - 4, cy + 1, 0xB87CD5DF);
            gui.fill(cx + 5, cy, cx + 13, cy + 1, 0xB87CD5DF);
            gui.fill(cx, cy - 12, cx + 1, cy - 4, 0xB87CD5DF);
            gui.fill(cx, cy + 5, cx + 1, cy + 13, 0xB87CD5DF);
            double scan = Math.floorMod(Util.getMillis(), 4400) / 4400.0;
            int sweepY = cy - 20 + (int) (scan * 40);
            int scanColor = ((int) (52 * Math.sin(Math.PI * scan)) << 24) | 0x7CD5DF;
            gui.fill(cx - 24, sweepY, cx - 14, sweepY + 1, scanColor);
            gui.fill(cx + 15, sweepY, cx + 25, sweepY + 1, scanColor);
            gui.pose().popPose();
            dev.arglasses.client.camera.HeadDetection.draw(gui, dev.arglasses.client.camera.CameraContext.BIRD_FULLSCREEN,
                    headMarkers, 0, 0, width, height, 1);
        }

        @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
            Minecraft mc = Minecraft.getInstance();
            LocalPlayer player = mc.player;
            if (player != previousPlayer || mc.level != previousLevel) {
                stop(mc);
                previousPlayer = player;
                previousLevel = mc.level;
                while (TOGGLE.consumeClick()) { /* discard an input from the previous world */ }
            }
            if (player == null || mc.level == null) return;
            if (activeBird != null) {
                Entity camera = mc.getCameraEntity();
                Entity bird = findBird(mc, activeBird);
                if (viewWorld != mc.level || !player.isAlive() || player.isRemoved() || !player.getUUID().equals(worldOwner)
                        || !(bird instanceof ReconBirdEntity recon) || !isAllowed(player, recon)
                        || camera != bird || (mc.screen != null && !(mc.screen instanceof PatrolConfigScreen) && !(mc.screen instanceof dev.arglasses.ui.RadialMenu))) {
                    stop(mc);
                }
            }
            while (FREE_LOOK.consumeClick()) if (hasBirdCamera(mc) && mc.screen == null) {
                boolean enabled = dev.arglasses.client.camera.BirdLensRig.toggle(cameraBird);
                player.displayClientMessage(Component.translatable(enabled ? "camera.arglasses.look_enabled" :
                        "camera.arglasses.look_disabled"), true);
            }
            while (CENTER_LOOK.consumeClick()) if (hasBirdCamera(mc) && mc.screen == null)
                dev.arglasses.client.camera.BirdLensRig.center(cameraBird);
            if (activeBird != null) updateRemoteInput(mc, player);
            if (activeBird != null) {
                Entity birdEntity = findBird(mc, activeBird);
                if (birdEntity instanceof ReconBirdEntity reconBird) {
                    if (player.tickCount - observationHeartbeat >= 20) {
                        observationHeartbeat = player.tickCount;
                        sendObservation(reconBird, true);
                    }
                    if ((reconBird.telemetryFlags() & BirdTelemetry.TRACKING) != 0) {
                        lastTargetRequest = player.tickCount;
                    } else if (autoFollowTarget && player.tickCount - lastTargetRequest > 25) {
                        autoFollowTarget = false;
                    }
                    if (lockedTarget != null) {
                        Entity target = findTarget(mc, lockedTarget);
                        if (target instanceof LivingEntity living && validTarget(reconBird, living)) {
                            lastTargetPosition = living.position();
                            lostTicks = 0;
                        } else if (++lostTicks > LOST_GRACE_TICKS) {
                            if (autoFollowTarget) {
                                PacketDistributor.sendToServer(new TargetFollowPayload(ClientBirdRequests.next(reconBird), lockedTarget, false));
                                autoFollowTarget = false;
                            }
                            clearLock();
                            player.displayClientMessage(Component.literal("Target lost"), true);
                        }
                    }
                    while (FOLLOW_TARGET.consumeClick()) {
                        if (autoFollowTarget) {
                            PacketDistributor.sendToServer(new TargetFollowPayload(ClientBirdRequests.next(reconBird),
                                    lockedTarget == null ? new UUID(0L, 0L) : lockedTarget, false));
                            autoFollowTarget = false;
                        } else if (lockedTarget != null) {
                            PacketDistributor.sendToServer(new TargetFollowPayload(ClientBirdRequests.next(reconBird), lockedTarget, true));
                            autoFollowTarget = true;
                            lastTargetRequest = player.tickCount;
                        }
                    }
                    while (LOCK.consumeClick()) {
                        if (lockedTarget != null) {
                            if (autoFollowTarget) {
                                PacketDistributor.sendToServer(new TargetFollowPayload(ClientBirdRequests.next(reconBird), lockedTarget, false));
                                autoFollowTarget = false;
                            }
                            clearLock();
                            player.displayClientMessage(Component.literal("Target unlocked"), true);
                        } else {
                            LivingEntity candidate = acquireTarget(mc, reconBird);
                            if (candidate != null) {
                                lockedTarget = candidate.getUUID();
                                lastTargetPosition = candidate.position();
                                lostTicks = 0;
                                player.displayClientMessage(Component.literal("Target locked: " + candidate.getDisplayName().getString()), true);
                            } else player.displayClientMessage(Component.literal("No visible target within 32 blocks"), true);
                        }
                    }
                }
            } else {
                while (FOLLOW_TARGET.consumeClick()) { /* drain */ }
                while (LOCK.consumeClick()) { /* drain key presses outside observation */ }
            }
            while (TOGGLE.consumeClick()) cameraToggle(mc);
        }
    }

    private static void updateRemoteInput(Minecraft mc, LocalPlayer player) {
        Entity bird = findBird(mc, activeBird);
        if (bird == null) return;
        int forward = (mc.options.keyUp.isDown() ? 1 : 0) - (mc.options.keyDown.isDown() ? 1 : 0);
        int turn = (mc.options.keyRight.isDown() ? 1 : 0) - (mc.options.keyLeft.isDown() ? 1 : 0);
        int vertical = (mc.options.keyJump.isDown() ? 1 : 0) - (mc.options.keyShift.isDown() ? 1 : 0);
        if (mc.screen != null || autoFollowTarget || (forward == 0 && turn == 0 && vertical == 0)) {
            stopRemoteInput(bird);
            return;
        }
        if (!remoteInputSent) {
            remoteYaw = bird.getYRot();
            remotePitch = bird.getXRot();
        } else if (player.tickCount - lastSentTick < 2) {
            return;
        }
        // A/D 继续控制实体航向，观察镜头的角度不参与网络输入。
        remoteYaw = Mth.wrapDegrees(remoteYaw + turn * 6F);
        PacketDistributor.sendToServer(new RemoteControlPayload(ClientBirdRequests.next(bird), (byte) forward, (byte) turn,
                (byte) vertical, remoteYaw, remotePitch, true));
        remoteInputSent = true;
        lastSentTick = player.tickCount;
    }

    private static void stopRemoteInput(Entity bird) {
        if (!remoteInputSent) return;
        remoteInputSent = false;
        PacketDistributor.sendToServer(new RemoteControlPayload(ClientBirdRequests.next(bird), (byte) 0, (byte) 0,
                (byte) 0, 0, 0, false));
    }

    /** 使用本次全屏世界渲染的视图和投影矩阵，识别层坐标和实际画面对齐。 */
    public static void sampleHeadMarkers(Minecraft mc, net.minecraft.client.DeltaTracker delta, net.minecraft.client.Camera camera,
                                         org.joml.Matrix4f view, org.joml.Matrix4f projection) {
        if (!hasBirdCamera(mc)) {
            headMarkers = List.of();
            return;
        }
        headMarkers = DETECTION.project(dev.arglasses.client.camera.CameraContext.BIRD_FULLSCREEN, cameraBird,
                camera, new org.joml.Matrix4f(projection).mul(view), delta.getGameTimeDeltaPartialTick(true), lockedTarget);
    }

    /** 仅锁定客户端已加载且当前可见的目标；不穿墙、不加载区块。 */
    private static LivingEntity acquireTarget(Minecraft mc, ReconBirdEntity bird) {
        var lens = mc.gameRenderer.getMainCamera();
        Vec3 eye = lens.getPosition();
        Vec3 facing = new Vec3(lens.getLookVector()).normalize();
        LivingEntity best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (LivingEntity target : mc.level.getEntitiesOfClass(LivingEntity.class,
                bird.getBoundingBox().inflate(TARGET_RANGE), e -> validTarget(bird, e))) {
            Vec3 offset = target.getEyePosition().subtract(eye);
            double dist = offset.length();
            if (dist < 0.01) continue;
            double alignment = facing.dot(offset.scale(1.0 / dist));
            if (alignment < 0.94) continue;
            double score = (1.0 - alignment) * 100 + dist * 0.01;
            if (score < bestScore) { bestScore = score; best = target; }
        }
        return best;
    }

    private static boolean validTarget(ReconBirdEntity bird, LivingEntity target) {
        return target != bird && target.isAlive() && !target.isSpectator()
                && !target.getUUID().equals(bird.getOwnerId())
                && !dev.arglasses.compat.entity.EntityRelations.friendly(target, Minecraft.getInstance().player, bird.getOwnerId())
                && target.distanceToSqr(bird) <= TARGET_RANGE * TARGET_RANGE
                && bird.hasLineOfSight(target);
    }

    private static Entity findTarget(Minecraft mc, UUID id) {
        if (mc.level == null || activeBird == null) return null;
        Entity bird = findBird(mc, activeBird);
        if (bird == null) return null;
        return mc.level.getEntitiesOfClass(LivingEntity.class,
                bird.getBoundingBox().inflate(TARGET_RANGE), e -> id.equals(e.getUUID()))
                .stream().findFirst().orElse(null);
    }

    private static void clearLock() {
        autoFollowTarget = false;
        lockedTarget = null;
        lastTargetPosition = null;
        lostTicks = 0;
    }

    private static UUID playerId(Minecraft mc) {
        return mc.player == null ? new UUID(0L, 0L) : mc.player.getUUID();
    }

    private static boolean isAllowed(LocalPlayer player, ReconBirdEntity bird) {
        return player.isAlive() && !player.isSpectator() && bird.isAlive()
                && !bird.isRemoved() && player.level() == bird.level()
                && player.getUUID().equals(bird.getOwnerId())
                && player.distanceToSqr(bird) <= MAX_VIEW_DISTANCE * MAX_VIEW_DISTANCE;
    }

    private static Entity findBird(Minecraft mc, UUID uuid) {
        if (uuid == null || mc.level == null || mc.level != viewWorld) return null;
        Entity entity = mc.level.getEntity(observedEntityId);
        return entity instanceof ReconBirdEntity && uuid.equals(entity.getUUID()) ? entity : null;
    }

    private static void sendObservation(Entity bird, boolean viewing) {
        PacketDistributor.sendToServer(new dev.arglasses.reconbird.network.ObservationPayload(
                ClientBirdRequests.next(bird), viewing));
    }

    /** 共享转盘、地图与摄像头的选择。客户端候选仍由控制包重新校验。 */
    public static ReconBirdEntity ownedBird(Minecraft mc) {
        if (mc.player == null || mc.level == null) return null;
        if (hasBirdCamera(mc)) return cameraBird;
        var selected = dev.arglasses.client.camera.ReconWindow.selected(mc);
        if (selected != null && isAllowed(mc.player, selected)) return selected;
        var player = mc.player;
        return mc.level.getEntitiesOfClass(ReconBirdEntity.class, player.getBoundingBox().inflate(MAX_VIEW_DISTANCE),
                bird -> isAllowed(player, bird)).stream().min(Comparator.comparingDouble(player::distanceToSqr)).orElse(null);
    }

    public static void command(Minecraft mc, byte command) {
        var bird = ownedBird(mc);
        if (bird == null || !connectionOpen(mc)) return;
        if (hasBirdCamera(mc)) {
            if (autoFollowTarget && lockedTarget != null)
                PacketDistributor.sendToServer(new TargetFollowPayload(ClientBirdRequests.next(bird), lockedTarget, false));
            stopRemoteInput(bird);
            clearLock();
        }
        PacketDistributor.sendToServer(new WheelCommandPayload(ClientBirdRequests.next(bird), command));
    }

    public static void navigateTo(Minecraft mc, Vec3 point) {
        var bird=ownedBird(mc);
        if (bird!=null && connectionOpen(mc))
            PacketDistributor.sendToServer(new dev.arglasses.reconbird.network.NavigatePayload(ClientBirdRequests.next(bird),point));
    }

    public static void assignRoute(Minecraft mc, List<Vec3> route) {
        var bird = ownedBird(mc);
        if (bird != null && connectionOpen(mc) && !route.isEmpty() && route.size() <= 16)
            PacketDistributor.sendToServer(new dev.arglasses.reconbird.network.PatrolRoutePayload(
                    ClientBirdRequests.next(bird), route));
    }

    public static void cameraToggle(Minecraft mc) {
        if (activeBird != null) stop(mc);
        else if (mc.screen == null) {
            var bird = ownedBird(mc);
            if (bird != null) start(mc, mc.player, bird);
            else if (mc.player != null)
                mc.player.displayClientMessage(Component.translatable("message.arreconbird.camera_not_found"), true);
        }
    }

    public static void patrolEditor(Minecraft mc) {
        var bird = ownedBird(mc);
        if (bird != null) mc.setScreen(new PatrolConfigScreen(bird.getId(),bird.getUUID(),mc.player.position()));
    }

    public static boolean hasBirdCamera(Minecraft mc) {
        return cameraBird != null && mc.level == viewWorld && mc.getCameraEntity() == cameraBird
                && mc.player != null && isAllowed(mc.player, cameraBird);
    }

    private static boolean connectionOpen(Minecraft mc) {
        var listener = mc.getConnection();
        return listener != null && listener.getConnection().isConnected();
    }

    private static void start(Minecraft mc, LocalPlayer player, ReconBirdEntity bird) {
        if (!connectionOpen(mc)) return;
        activeBird = bird.getUUID();
        worldOwner = player.getUUID();
        viewWorld = mc.level;
        observedEntityId = bird.getId();
        observationHeartbeat = player.tickCount;
        lastSentTick = player.tickCount - 2;
        previousPerspective = mc.options.getCameraType();
        previousCameraEntity = mc.getCameraEntity();
        cameraBird = bird;
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.setCameraEntity(bird);
        sendObservation(bird, true);
        player.displayClientMessage(Component.translatable("message.arreconbird.camera_enabled"), true);
    }

    /** 只有玩家已经进入机械鸟全屏、鼠标被抓取并且未打开菜单时才接收观察输入。 */
    public static boolean look(double dx, double dy) {
        var mc = Minecraft.getInstance();
        if (!hasBirdCamera(mc)) return false;
        if (mc.screen == null && mc.mouseHandler.isMouseGrabbed())
            dev.arglasses.client.camera.BirdLensRig.look(cameraBird, dx, dy);
        return true;
    }

    private static void resetConnection(Minecraft mc) {
        resetView(mc);
        if (mc.screen instanceof PatrolConfigScreen) mc.setScreen(null);
        ClientBirdRequests.clear();
        dev.arglasses.client.camera.BirdLensRig.clear();
        previousPlayer = null;
        previousLevel = null;
        while (TOGGLE.consumeClick()) { /* old connection input */ }
        while (LOCK.consumeClick()) { /* old connection input */ }
        while (FOLLOW_TARGET.consumeClick()) { /* old connection input */ }
    }

    private static void stop(Minecraft mc) {
        if (activeBird != null && mc.player != null && mc.player == previousPlayer
                && mc.level != null && mc.level == viewWorld && connectionOpen(mc)) {
            Entity bird = findBird(mc, activeBird);
            if (bird instanceof ReconBirdEntity recon && isAllowed(mc.player, recon)) {
                if (autoFollowTarget) PacketDistributor.sendToServer(new TargetFollowPayload(ClientBirdRequests.next(bird),
                        lockedTarget == null ? new UUID(0L, 0L) : lockedTarget, false));
                stopRemoteInput(bird);
                sendObservation(bird, false);
            }
        }
        if (cameraBird != null && mc.player != null && mc.player == previousPlayer) {
            mc.player.displayClientMessage(Component.translatable("message.arreconbird.camera_disabled"), true);
        }
        resetView(mc);
    }

    private static void resetView(Minecraft mc) {
        if (cameraBird != null && mc.getCameraEntity() == cameraBird) {
            Entity previous = previousCameraEntity;
            mc.setCameraEntity(previous != null && previous.level() == mc.level && !previous.isRemoved()
                    ? previous : mc.player);
        }
        previousCameraEntity = null;
        headMarkers = List.of();
        if (previousPerspective != null && mc.options.getCameraType() == CameraType.FIRST_PERSON)
            mc.options.setCameraType(previousPerspective);
        previousPerspective = null;
        cameraBird = null;
        activeBird = null;
        worldOwner = null;
        viewWorld = null;
        observedEntityId = 0;
        hudInertiaX = hudInertiaY = hudSecondaryX = hudSecondaryY = 0F;
        lastBirdYaw = lastBirdPitch = 0F;
        remoteInputSent = false;
        clearLock();
    }
}
