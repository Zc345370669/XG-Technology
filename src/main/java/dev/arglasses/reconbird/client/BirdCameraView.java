package dev.arglasses.reconbird.client;

import dev.arglasses.client.camera.ReconContacts;
import dev.arglasses.reconbird.ARReconBird;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.control.BirdTelemetry;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.Util;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.RenderArmEvent;
import net.neoforged.neoforge.client.event.RenderBlockScreenEffectEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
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
import java.util.List;
import java.util.UUID;
import java.util.Locale;

/**
 * 客户端机械眼观察器，通过指令转盘或用户绑定进入机械鸟视角。
 * 鼠标输入只写入本地镜头。飞行按键另经原有权限和序列号验证。
 * 退出时恢复玩家先前的摄像实体和透视，观察只使用当前客户端加载的区块。
 */
public final class BirdCameraView {
    private static final KeyMapping TOGGLE = new KeyMapping("key.arreconbird.camera_toggle",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, "key.categories.arreconbird");
    private static final KeyMapping FOLLOW_TARGET = new KeyMapping("key.arreconbird.auto_follow_target",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, "key.categories.arreconbird");
    private static final KeyMapping FREE_LOOK = new KeyMapping("key.arglasses.bird_free_look",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, "key.categories.arreconbird");
    private static final KeyMapping CENTER_LOOK = new KeyMapping("key.arglasses.bird_center_look",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, "key.categories.arreconbird");
    private static boolean autoFollowTarget;
    private static int lastTargetRequest;
    private static LocalPlayer previousPlayer;
    private static net.minecraft.client.multiplayer.ClientLevel previousLevel;

    private static final KeyMapping LOCK = new KeyMapping("key.arreconbird.target_lock", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_UNKNOWN, "key.categories.arreconbird");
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
    private static Entity previousCameraEntity, previousMount;
    private static HologramMapScreen returnMap;
    private static boolean control,boosting,obstacle;
    private static int hazardTick;
    private static long transitionAt;
    private static final dev.arglasses.client.camera.HeadDetection DETECTION = dev.arglasses.client.camera.HeadDetection.SHARED;
    private static List<dev.arglasses.client.camera.HeadDetection.Marker> headMarkers = List.of();
    private static ReconBirdEntity cameraBird;
    private static final ResourceLocation TACZ_GUN_HUD = ResourceLocation.fromNamespaceAndPath("tacz", "tac_gun_hud_overlay");
    private static final ResourceLocation TACZ_HEAT_HUD = ResourceLocation.fromNamespaceAndPath("tacz", "tac_heat_bar");
    private static int lastSentTick;
    private static boolean remoteInputSent;
    private static float remoteYaw, remotePitch;
    private static final KeyMapping BRAKE=new KeyMapping("key.arglasses.air_brake",InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_X,"key.categories.arreconbird");
    public static float course(){return remoteYaw;}
    public static float tilt(){return remotePitch;}

    private BirdCameraView() {}

    @EventBusSubscriber(modid = ARReconBird.MOD_ID, value = Dist.CLIENT)
    public static final class KeyRegistration {
        @SubscribeEvent public static void register(RegisterKeyMappingsEvent event) {
            event.register(TOGGLE);event.register(BRAKE);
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
                while (mc.options.keyTogglePerspective.consumeClick())
                    if(mc.screen==null)dev.arglasses.client.camera.BirdLensRig.perspective(cameraBird);
                if (mc.options.getCameraType() != CameraType.FIRST_PERSON)
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
            }
            if (hasBirdCamera(mc) && mc.screen == null
                    && LOCK.getKey().equals(mc.options.keyAdvancements.getKey())) {
                while (mc.options.keyAdvancements.consumeClick()) { /* reserve this press for target lock */ }
            }
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public static void interceptWorldAction(net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered event) {
            if (hasBirdCamera(Minecraft.getInstance())) {
                event.setSwingHand(false);
                event.setCanceled(true);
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
        @SubscribeEvent public static void headView(net.neoforged.neoforge.client.event.RenderLevelStageEvent e){
            if(e.getStage()==net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_PARTICLES
                    &&control&&hasBirdCamera(Minecraft.getInstance()))FlightSight.model(e,cameraBird);
        }

        @SubscribeEvent public static void renderReconHud(RenderGuiEvent.Post event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen != null || mc.player == null || mc.level == null) return;
            GuiGraphics gui = event.getGuiGraphics();
            int width = gui.guiWidth(), height = gui.guiHeight();
            if (!hasBirdCamera(mc)) return;
            ReconBirdEntity bird = cameraBird;
            float opening=Math.clamp((net.minecraft.Util.getMillis()-transitionAt)/180f,0,1);
            if (opening<1) gui.fill(0,0,width,height,(Math.round((1-opening)*85)<<24)|0x0a3144);
            Vec3 speed=FlightSight.motion(bird);
            if(control&&bird.tickCount!=hazardTick&&bird.tickCount%4==0){
                hazardTick=bird.tickCount;
                obstacle=!bird.level().noBlockCollision(bird,bird.getBoundingBox().expandTowards(speed.scale(6)));
            }
            boolean danger=bird.horizontalCollision||bird.verticalCollision||control&&obstacle;
            FlightSight.telemetry(gui,mc,bird,speed,danger,control);
            if(lockedTarget!=null){
                Entity tracked=findTarget(mc,lockedTarget);
                boolean visible=tracked instanceof LivingEntity living&&validTarget(bird,living);
                String title=visible?tracked.getDisplayName().getString()+"  "+Math.round(bird.distanceTo(tracked))+" m":"SIGNAL LOST";
                gui.drawCenteredString(mc.font,mc.font.plainSubstrByWidth(title,width/3),width/2,53,visible?0xff83ffd7:0xffffac73);
            }
            FlightSight.instruments(gui,mc,bird,speed);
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
                        || !(bird instanceof ReconBirdEntity recon) || !canView(mc, recon)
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
            if (activeBird != null && control) {
                if (!isAllowed(player,cameraBird) || player.getVehicle()!=null) {
                    if (isAllowed(player,cameraBird)) stopRemoteInput(cameraBird);
                    control=false;
                    player.displayClientMessage(Component.translatable(player.getVehicle()==null ?
                            "camera.arglasses.control_denied" : "camera.arglasses.control_mounted"),true);
                } else updateRemoteInput(mc,player);
            }
            if (activeBird != null) {
                Entity birdEntity = findBird(mc, activeBird);
                if (birdEntity instanceof ReconBirdEntity reconBird) {
                    if (player.tickCount - observationHeartbeat >= 20) {
                        observationHeartbeat = player.tickCount;
                        if (isAllowed(player,reconBird)) sendObservation(reconBird, true);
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
                        if (!control) continue;
                        if (autoFollowTarget) {
                            PacketDistributor.sendToServer(new TargetFollowPayload(ClientBirdRequests.next(reconBird),
                                    lockedTarget == null ? new UUID(0L, 0L) : lockedTarget, false));
                            autoFollowTarget = false;
                        } else if (lockedTarget != null) {
                            stopRemoteInput(reconBird);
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
        if (autoFollowTarget) {
            stopRemoteInput(bird);
            return;
        }
        if (mc.screen != null || !mc.mouseHandler.isMouseGrabbed()) {
            forward = turn = vertical = 0;
        }
        if(remoteInputSent&&player.tickCount==lastSentTick)return;
        boolean brake=mc.screen!=null||!mc.mouseHandler.isMouseGrabbed()||BRAKE.isDown();
        boolean boost=!brake&&mc.options.keySprint.isDown();
        if(boost&&!boosting)dev.arglasses.ui.OpticAudio.play("boost");
        boosting=boost;
        PacketDistributor.sendToServer(new RemoteControlPayload(ClientBirdRequests.next(bird),(byte)forward,(byte)turn,
                (byte)vertical,remoteYaw,remotePitch,true,boost,brake));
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
        for (LivingEntity target : ReconContacts.nearby(mc, bird, TARGET_RANGE)) {
            if (!validTarget(bird, target)) continue;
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
        var target = ReconContacts.loaded(mc.level, id);
        return target instanceof LivingEntity living
                && bird.getBoundingBox().inflate(TARGET_RANGE).intersects(living.getBoundingBox()) ? living : null;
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
        return player.isAlive() && !player.isSpectator() && visor(player) && bird.isAlive()
                && !bird.isRemoved() && player.level() == bird.level()
                && player.getUUID().equals(bird.getOwnerId())
                && player.distanceToSqr(bird) <= dev.arglasses.core.smart.PlayerTech.communicationsSquared(player);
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

    private static boolean visor(LocalPlayer player) {
        return dev.arglasses.equipment.Equipment.canEquip(dev.arglasses.equipment.Equipment.worn(player));
    }

    private static LocalPlayer candidateOwner;
    private static ClientLevel candidateWorld;
    private static ReconBirdEntity nearby;
    private static int candidateTick=-1;

    /** 本刻的 HUD、地图、智能核心与摄像头共用搜索，实际使用前重新验证候选。 */
    public static ReconBirdEntity ownedBird(Minecraft mc) {
        if (mc.player == null || mc.level == null || !visor(mc.player)) return null;
        if (hasBirdCamera(mc)) return cameraBird;
        var selected = dev.arglasses.client.camera.ReconWindow.selected(mc);
        return selected != null && isAllowed(mc.player, selected) ? selected : searchOwned(mc);
    }

    public static ReconBirdEntity searchOwned(Minecraft mc) {
        var player=mc.player;
        if(player==null || mc.level==null || !player.isAlive() || !visor(player)) return null;
        if(candidateWorld==mc.level && candidateOwner==player && candidateTick==player.tickCount)
            return nearby!=null && isAllowed(player,nearby)?nearby:null;
        candidateWorld=mc.level;
        candidateOwner=player;
        candidateTick=player.tickCount;
        nearby=null;
        double nearest=dev.arglasses.core.smart.PlayerTech.communicationsSquared(player);
        for(var bird:mc.level.getEntitiesOfClass(ReconBirdEntity.class,player.getBoundingBox().inflate(Math.sqrt(nearest)),candidate->isAllowed(player,candidate))) {
            double distance=player.distanceToSqr(bird);
            if(distance<=nearest) {nearest=distance;nearby=bird;}
        }
        return nearby;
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
            if (bird != null) enter(mc,bird,true);
            else if (mc.player != null)
                mc.player.displayClientMessage(Component.translatable("message.arreconbird.camera_not_found"), true);
        }
    }

    /** F8 观察入口不会发送飞行指令。旧的遥控键和画面双击保留主动控制。 */
    public static boolean observeOwned(Minecraft mc) {
        var bird=ownedBird(mc);
        return bird!=null && enter(mc,bird,false);
    }

    public static boolean enter(Minecraft mc, ReconBirdEntity bird, boolean requestControl) {
        if (!connectionOpen(mc) || mc.player==null || !canView(mc,bird) || cameraBird!=null) return false;
        if (mc.getCameraEntity()!=mc.player) {
            mc.player.displayClientMessage(Component.translatable("camera.arglasses.busy_view"),true);
            return false;
        }
        boolean reserve=(bird.telemetryFlags() & BirdTelemetry.ENERGY_RESERVE)!=0;
        control=requestControl && isAllowed(mc.player,bird) && mc.player.getVehicle()==null && !reserve;
        returnMap=mc.screen instanceof HologramMapScreen map ? map : null;
        if (mc.screen!=null) mc.setScreen(null);
        start(mc,mc.player,bird);
        if (requestControl && !control)
            mc.player.displayClientMessage(Component.translatable(reserve ? "camera.arglasses.control_reserve" :
                    mc.player.getVehicle()==null ? "camera.arglasses.control_denied" : "camera.arglasses.control_mounted"),true);
        return hasBirdCamera(mc);
    }

    public static boolean controlsBird(Minecraft mc) { return control && hasBirdCamera(mc); }

    public static boolean exitWithEscape(Minecraft mc) {
        if (cameraBird==null || mc.screen!=null) return false;
        var restore=returnMap;
        boolean sameWorld=mc.level==viewWorld && mc.player!=null && mc.player.isAlive();
        stop(mc);
        if (sameWorld && restore!=null) mc.setScreen(restore);
        return true;
    }

    private static boolean canView(Minecraft mc,ReconBirdEntity bird) {
        return mc.player!=null && bird!=null && bird.isAlive() && !bird.isRemoved()
                && mc.player.isAlive() && !mc.player.isSpectator() && visor(mc.player)
                && mc.level==bird.level() && (isAllowed(mc.player,bird)
                || dev.arglasses.client.camera.ReconWindow.selected(mc)==bird);
    }

    public static void patrolEditor(Minecraft mc) {
        var bird = ownedBird(mc);
        if (bird != null) mc.setScreen(new PatrolConfigScreen(bird.getId(),bird.getUUID(),mc.player.position()));
    }

    public static boolean hasBirdCamera(Minecraft mc) {
        return cameraBird != null && mc.level == viewWorld && mc.getCameraEntity() == cameraBird
                && canView(mc,cameraBird);
    }

    private static boolean connectionOpen(Minecraft mc) {
        var listener = mc.getConnection();
        return listener != null && listener.getConnection().isConnected();
    }

    private static void start(Minecraft mc, LocalPlayer player, ReconBirdEntity bird) {
        if (!connectionOpen(mc) || player==null || !canView(mc,bird)) return;
        activeBird = bird.getUUID();
        worldOwner = player.getUUID();
        viewWorld = mc.level;
        observedEntityId = bird.getId();
        observationHeartbeat = player.tickCount;
        lastSentTick = player.tickCount - 2;
        previousPerspective = mc.options.getCameraType();
        previousCameraEntity = mc.getCameraEntity();
        previousMount = player.getVehicle();
        cameraBird = bird;
        obstacle=boosting=false;hazardTick=-1;
        remoteYaw=Mth.wrapDegrees(bird.getYRot());
        remotePitch=Mth.clamp(bird.getXRot(),-79,79);
        dev.arglasses.client.camera.BirdLensRig.enter(bird,control);
        dev.arglasses.ui.OpticAudio.play("link");
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.setCameraEntity(bird);
        transitionAt=net.minecraft.Util.getMillis();
        if (isAllowed(player,bird)) sendObservation(bird, true);
        player.displayClientMessage(Component.translatable("message.arreconbird.camera_enabled"), true);
    }

    /** 只有玩家已经进入机械鸟全屏、鼠标被抓取并且未打开菜单时才接收观察输入。 */
    public static boolean look(double dx, double dy) {
        var mc = Minecraft.getInstance();
        if (!hasBirdCamera(mc)) return false;
        if (mc.screen == null && mc.mouseHandler.isMouseGrabbed())
            if(control&&!dev.arglasses.client.camera.BirdLensRig.free(cameraBird)){
                double gain=.15*dev.arglasses.core.config.FusionConfig.LENS_SENSITIVITY.get();
                remoteYaw=Mth.wrapDegrees((float)(remoteYaw+dx*gain));
                remotePitch=Mth.clamp((float)(remotePitch+dy*gain),-79,79);
            }else dev.arglasses.client.camera.BirdLensRig.look(cameraBird, dx, dy);
        return true;
    }

    private static void resetConnection(Minecraft mc) {
        candidateOwner=null;
        candidateWorld=null;
        candidateTick=-1;
        nearby=null;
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
                stopRemoteInput(bird);
                sendObservation(bird, false);
            }
        }
        if (!control && cameraBird != null && mc.player != null && mc.player == previousPlayer) {
            mc.player.displayClientMessage(Component.translatable("message.arreconbird.camera_disabled"), true);
        }
        resetView(mc);
    }

    private static void resetView(Minecraft mc) {
        dev.arglasses.client.camera.BirdLensRig.resetZoom();
        boolean owned = cameraBird != null && mc.getCameraEntity() == cameraBird;
        if (owned) {
            Entity previous = previousCameraEntity;
            mc.setCameraEntity(previous != null && previous.level() == mc.level && !previous.isRemoved()
                    && (previous==mc.player || mc.player!=null && mc.player.getVehicle()==previousMount)
                    ? previous : mc.player);
        }
        previousCameraEntity = null;
        previousMount = null;
        headMarkers = List.of();
        if (owned && previousPerspective != null && mc.options.getCameraType() == CameraType.FIRST_PERSON)
            mc.options.setCameraType(previousPerspective);
        previousPerspective = null;
        returnMap=null;
        control=false;
        cameraBird = null;
        activeBird = null;
        worldOwner = null;
        viewWorld = null;
        observedEntityId = 0;
        remoteInputSent = false;
        clearLock();
    }
}
