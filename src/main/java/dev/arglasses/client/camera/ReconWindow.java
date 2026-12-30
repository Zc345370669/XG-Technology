package dev.arglasses.client.camera;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.arglasses.ARGlasses;
import dev.arglasses.core.config.FusionConfig;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.integration.connection.CameraSessions;
import dev.arglasses.integration.connection.CameraSessions.Status;
import dev.arglasses.integration.targetsharing.SharedTarget;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.SpatialPlane;
import dev.arglasses.ui.window.HologramGesture;
import net.minecraft.client.gui.screens.Screen;
import dev.arglasses.hologram.ProjectionFeedback;

import static dev.arglasses.client.camera.ReconPanelProjection.WIDTH;
import static dev.arglasses.client.camera.ReconPanelProjection.HEIGHT;
import static dev.arglasses.client.camera.ReconPanelProjection.HEADER;
import dev.arglasses.reconbird.client.BirdCameraView;
import dev.arglasses.reconbird.client.HologramMapScreen;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.ui.ClientEvents;
import dev.arglasses.ui.LayoutSettings.Element;
import dev.arglasses.ui.LayoutSettings.Transform;
import java.util.ArrayList;
import java.util.List;
import dev.arglasses.api.HudReservations;
import dev.arglasses.client.camera.ReconPlacement.Zone;
import dev.arglasses.client.optic.OpticHud;
import dev.arglasses.scan.Targets;
import dev.arglasses.compat.Compatibility;
import dev.arglasses.compat.PipCapture;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * 眼镜布局中的机械鸟全息窗口。读取服务器租约和离屏帧，将纹理与同一帧的识别角框投影到原编辑器平面。
 */
@EventBusSubscriber(modid = ARGlasses.ID, value = Dist.CLIENT)
public final class ReconWindow {
    private static final KeyMapping MINIMIZE = new KeyMapping("key.arglasses.camera_minimize",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, "key.categories.arreconbird");
    private static CameraSessions.State state = new CameraSessions.State(Status.DISCONNECTED, CameraSessions.NO_DEVICE, -1);
    private static ClientLevel world;
    private static boolean requested;
    private static boolean displayed;
    private static boolean reduced;
    private static UUID candidate = CameraSessions.NO_DEVICE;
    private static int nextHeartbeat;
    private static UUID sharedTarget = CameraSessions.NO_DEVICE;
    private static long targetExpires;
    private static float lift;
    private static int lastCanvasHeight = HEIGHT;
    private static long renderedAt, nextPlacement;
    private static final ReconPlacement PLACEMENT = new ReconPlacement();
    private static final List<Zone> ZONES = new ArrayList<>(26);
    private static final org.joml.Vector2f FIT = new org.joml.Vector2f();
    private static ReconPlacement.Position desired;
    private static float windowX, windowY, windowWidth, windowAlpha = 1, windowTurn;
    private static float speedX, speedY, speedWidth;
    private static int guiW, guiH;
    private static boolean previousCombat;
    private static final Pointer HUD_INPUT = new Pointer();
    private static final Pointer MAP_INPUT = new Pointer();
    private static boolean expanded;
    private static String avoidance = "inactive";

    public static String diagnostics(Minecraft mc) {
        if (BirdCameraView.hasBirdCamera(mc)) return "bird / full-screen";
        if (ReconCameraRenderer.unsupported()) return "player / capture unsupported";
        if (ReconCameraRenderer.failed()) return "player / capture isolated";
        return "player / " + (displayed ? "bird → visor plane / " + avoidance + " / " + state.status() : "window disabled");
    }

    private ReconWindow() {}

    @SubscribeEvent public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(MINIMIZE);
        CameraSessions.bindClient(ReconWindow::accept, ReconWindow::acceptTarget);
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { clear(); }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (world != mc.level) {
            clear();
            world = mc.level;
            BirdLensRig.clear();
        }
        // 授权租约独立于绘制。全屏操控、望远镜和 GUI 只暂停附加捕获。
        boolean equipped = mc.player != null && mc.level != null && mc.player.isAlive() && !mc.player.isSpectator()
                && ClientEvents.layout().get(Element.RECON_CAMERA).visible()
                && Equipment.kind(Equipment.worn(mc.player)) != null;
        displayed = equipped && !ClientEvents.visorPaused() && !mc.options.hideGui && mc.options.getCameraType().isFirstPerson()
                && !Compatibility.phoneActive(mc) && !BirdCameraView.hasBirdCamera(mc)
                && mc.getCameraEntity() == mc.player;
        while (MINIMIZE.consumeClick()) {
            if (!equipped || mc.screen != null || BirdCameraView.hasBirdCamera(mc)) continue;
            toggleMinimized();
        }
        boolean wasReduced=reduced;
        reduced = FusionConfig.CAMERA_MINIMIZED.get();
        if(reduced && !wasReduced) ReconCameraRenderer.reset();
        boolean connected = mc.getConnection() != null && mc.getConnection().getConnection().isConnected();
        if (!equipped || !connected) {
            if (requested && connected) PacketDistributor.sendToServer(new CameraSessions.Request(candidate, false, false));
            if (requested) ReconCameraRenderer.reset();
            requested = false;
            state = disconnected();
            lift = 0;
            return;
        }
        if (!requested || mc.player.tickCount >= nextHeartbeat) {
            var nearest = BirdCameraView.searchOwned(mc);
            var selected = bird(mc);
            candidate = selected != null && mc.player.getUUID().equals(selected.getOwnerId()) ? selected.getUUID()
                    : nearest == null ? CameraSessions.NO_DEVICE : nearest.getUUID();
            boolean initial = !requested;
            if (initial) state = new CameraSessions.State(Status.CONNECTING, candidate, -1);
            requested = true;
            nextHeartbeat = mc.player.tickCount + (state.status()==Status.ACTIVE || !candidate.equals(CameraSessions.NO_DEVICE) ? 20 : 35);
            PacketDistributor.sendToServer(new CameraSessions.Request(candidate, true, initial));
        }
    }

    private static void accept(CameraSessions.State updated) {
        if (!requested) return;
        if (!state.device().equals(updated.device()) || updated.status() != Status.ACTIVE) {
            ReconCameraRenderer.reset();
            targetExpires = 0;
            sharedTarget = CameraSessions.NO_DEVICE;
        }
        state = updated;
    }

    private static void acceptTarget(SharedTarget packet) {
        if (world == null || state.status() != Status.ACTIVE || !state.device().equals(packet.bird())) return;
        sharedTarget = packet.target();
        targetExpires = world.getGameTime() + SharedTarget.TTL_TICKS;
    }

    private static CameraSessions.State disconnected() {
        return new CameraSessions.State(Status.DISCONNECTED, CameraSessions.NO_DEVICE, -1);
    }

    private static void clear() {
        HeadDetection.SHARED.clear();
        ReconCameraRenderer.reset();
        state = disconnected();
        candidate = CameraSessions.NO_DEVICE;
        requested = displayed = reduced = false;
        HUD_INPUT.clear(); MAP_INPUT.clear(); expanded=false;
        renderedAt = 0;
        sharedTarget = CameraSessions.NO_DEVICE;
        targetExpires = 0;
        lift = 0;
        nextPlacement = 0;
        desired = null;
        PLACEMENT.reset();
        ZONES.clear();
        avoidance = "inactive";
    }

    private static ReconBirdEntity bird(Minecraft mc) {
        if (world == null || world != mc.level || state.status() != Status.ACTIVE) return null;
        return world.getEntity(state.entityId()) instanceof ReconBirdEntity bird
                && bird.isAlive() && bird.getUUID().equals(state.device()) ? bird : null;
    }

    /** 仅改动窗口偏好，临时租约和鸟的任务继续有效。 */
    public static void toggleMinimized() {
        if (FusionConfig.CAMERA_CLOSED.get()) {
            FusionConfig.CAMERA_CLOSED.set(false);
            FusionConfig.CAMERA_MINIMIZED.set(false);
        } else FusionConfig.CAMERA_MINIMIZED.set(!FusionConfig.CAMERA_MINIMIZED.get());
        FusionConfig.CLIENT.save();
    }

    /** 全屏优先沿用已授权窗口的当前设备；原遥控真权限仍由调用方校验。 */
    public static ReconBirdEntity selected(Minecraft mc) { return bird(mc); }

    /** 独立捕获只发生在普通游戏世界的主视角之前。菜单编辑使用原布局占位预览。 */
    public static void capture(Minecraft mc, DeltaTracker delta) {
        boolean mapOpen=mc.screen instanceof HologramMapScreen && FusionConfig.MAP_CAMERA.get();
        if (!displayed || reduced || FusionConfig.CAMERA_CLOSED.get()
                || mc.screen != null && !mapOpen && !(mc.screen instanceof PanelScreen) || BirdCameraView.hasBirdCamera(mc)
                || mc.options.hideGui || mc.level == null || mc.getCameraEntity() != mc.player
                || OpticHud.deferOffscreen(mc)) return;
        ReconBirdEntity bird = bird(mc);
        if (bird != null) {
            UUID tracked = world.getGameTime() <= targetExpires ? sharedTarget : null;
            ReconCameraRenderer.capture(mc, delta, bird, tracked,mapOpen);
        } else if (ReconCameraRenderer.hasResources()) ReconCameraRenderer.reset();
    }

    public static void drawMapInset(GuiGraphics g,int left,int top,int right,int bottom,int mx,int my) {
        Minecraft mc=Minecraft.getInstance();
        MAP_INPUT.plane=null;
        if (!FusionConfig.MAP_CAMERA.get() || !displayed || OpticHud.deferOffscreen(mc)) return;
        var bird=bird(mc);
        if (bird==null && !FusionConfig.CAMERA_MINIMIZED.get()) return;
        var frame=liveFrame(bird);
        var style=ClientEvents.layout().get(Element.RECON_CAMERA);
        int h=frame==null?canvasHeight():canvasHeight(frame.width()/(float)frame.height());
        if (right-left<75 || bottom-top<55) return;
        double available=right-left-12;
        float width=(float)Math.min(available*.65, Math.max(84,available*(MAP_INPUT.expanded?.54:.34)*FusionConfig.MAP_INSET_SCALE.get()));
        float scale=Math.min(width/WIDTH,(bottom-top-12f)/(h+HEADER));
        float x=Math.clamp((float)(right-width/2-6+available*FusionConfig.MAP_INSET_X.get()),left+width/2+5,right-width/2-5);
        float y=Math.clamp((float)(bottom-h*scale/2-5+(bottom-top)*FusionConfig.MAP_INSET_Y.get()),
                top+(h/2f+HEADER)*scale+3,bottom-h*scale/2-3);
        var plane=SpatialPlane.create(x,y,0,scale,2,-7,0,390,WIDTH);
        boolean small=reduced || FusionConfig.CAMERA_CLOSED.get();
        MAP_INPUT.set(plane,h,small,frame!=null,mc.screen);
        HologramRenderer.projectLocal(g,plane,1,0,()->panel(g,style,frame,state.status().name().toLowerCase(Locale.ROOT),
                small?0:1,h,MAP_INPUT.focused?1:.88f,MAP_INPUT,mx,my,CameraContext.BIRD_MAP,bird));
        MAP_INPUT.tooltip(g,mc,mx,my);
    }

    private static ReconCameraRenderer.Frame liveFrame(ReconBirdEntity bird) {
        var frame=ReconCameraRenderer.frame();
        return frame!=null && bird!=null && bird.getUUID().equals(frame.bird()) && !ReconCameraRenderer.failed()
                && !ReconCameraRenderer.unsupported() ? frame : null;
    }

    /** 采样实际已绘制的局部命中区域。供开发夹具逐步校验输入链。 */
    public static SpatialPlane.Point testPoint(String part,boolean map) {
        var pointer=map?MAP_INPUT:HUD_INPUT;
        if (pointer.plane==null || part.equals("feed") && !pointer.live) return null;
        float top=-pointer.height/2f;
        return switch(part) {
            case "feed" -> pointer.plane.project(0,0);
            case "title" -> pointer.plane.project(-WIDTH/4f,top-HEADER/2f);
            case "minimize" -> pointer.plane.project(WIDTH/2f-37,top-HEADER/2f);
            case "expand" -> pointer.plane.project(WIDTH/2f-22,top-HEADER/2f);
            case "grip" -> pointer.plane.project(WIDTH/2f-6,pointer.height/2f-4);
            default -> throw new IllegalArgumentException(part);
        };
    }

    public static boolean mapHit(double x,double y) { return MAP_INPUT.hit(x,y)!=Hit.NONE; }
    public static boolean mapClick(double x,double y,int button) { return MAP_INPUT.click(x,y,button,true); }
    public static boolean mapDrag(int button,double dx,double dy) { return MAP_INPUT.drag(button,dx,dy,true); }
    public static boolean mapRelease(int button) { return MAP_INPUT.release(button,true); }
    public static void resetMapInput() { MAP_INPUT.clear(); }

    public static void resetWindowPreferences() {
        FusionConfig.CAMERA_MINIMIZED.set(false);FusionConfig.CAMERA_CLOSED.set(false);
        FusionConfig.MAP_INSET_X.set(0d);FusionConfig.MAP_INSET_Y.set(0d);FusionConfig.MAP_INSET_SCALE.set(1d);
        expanded=false;MAP_INPUT.expanded=false;nextPlacement=0;
        FusionConfig.CLIENT.save();
    }

    public static void openPointer(Minecraft mc) {
        if (mc.screen==null && displayed && !OpticHud.focused(mc)
                && (bird(mc)!=null || BirdCameraView.searchOwned(mc)!=null)) mc.setScreen(new PanelScreen());
    }

    /** 独立鼠标层。不会把落在窗口外的点击转发给攻击、物品或载具。 */
    public static boolean arsenalPointer(Screen screen) { return screen instanceof PanelScreen; }

    private static final class PanelScreen extends Screen {
        private PanelScreen() { super(Component.translatable("camera.arglasses.title")); }
        @Override public boolean isPauseScreen() { return false; }
        @Override public void renderBackground(GuiGraphics g,int x,int y,float partial) {}
        @Override public void render(GuiGraphics g,int x,int y,float partial) { drawHud(g,x,y,this); }
        @Override public boolean mouseClicked(double x,double y,int button) { return HUD_INPUT.click(x,y,button,false); }
        @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy) { return HUD_INPUT.drag(button,dx,dy,false); }
        @Override public boolean mouseReleased(double x,double y,int button) { return HUD_INPUT.release(button,false); }
        @Override public boolean keyReleased(int key,int scan,int mods) {
            if (key==GLFW.GLFW_KEY_LEFT_ALT || key==GLFW.GLFW_KEY_RIGHT_ALT) {
                onClose();
                return true;
            }
            return super.keyReleased(key,scan,mods);
        }
        @Override public void tick() {
            if (!displayed || !minecraft.isWindowActive() || !hasAltDown()) onClose();
        }
        @Override public void removed() { HUD_INPUT.clear(); }
    }

    @SubscribeEvent public static void draw(RenderGuiEvent.Post event) {
        if (Minecraft.getInstance().screen==null) drawHud(event.getGuiGraphics(),-1,-1,null);
    }

    private static void drawHud(GuiGraphics g,int mx,int my,Screen screen) {
        var mc = Minecraft.getInstance();
        HUD_INPUT.plane=null;
        if (!displayed || ClientEvents.visorPaused() || mc.screen != screen || mc.options.hideGui || world != mc.level
                || mc.getCameraEntity() != mc.player || !mc.options.getCameraType().isFirstPerson()
                || screen==null && !ClientEvents.mainHudFrame(mc) || Compatibility.phoneActive(mc)
                || PipCapture.pass() != PipCapture.Pass.WORLD || ReconCameraRenderer.capturing()
                || OpticHud.focused(mc)) return;
        var current=HUD_INPUT.draft==null?ClientEvents.layout():HUD_INPUT.draft;
        Transform style = current.get(Element.RECON_CAMERA);
        if (!style.visible()) return;
        long now = System.nanoTime();
        float dt = renderedAt == 0 ? 1 / 60f : Math.clamp((now - renderedAt) / 1e9f, 0, .05f);
        renderedAt = now;
        var bird = bird(mc);
        var frame = ReconCameraRenderer.frame();
        boolean closed=FusionConfig.CAMERA_CLOSED.get();
        boolean small=reduced || closed;
        if ((closed || bird==null) && screen==null && !reduced) return;
        boolean live = !small && liveFrame(bird)!=null;
        lift += ((live ? 1 : 0) - lift) * (1f - (float)Math.exp(-dt * 22));
        if (!style.animated()) lift = live ? 1 : 0;
        if (lift < .018f && !small && screen==null && bird==null) return;
        // 淡出只保留局部发光边缘，不再持有或显示已失效的帧、空底板和状态窗。
        if (live) lastCanvasHeight = canvasHeight(frame.width() / (float)frame.height());
        int canvasHeight = lastCanvasHeight;
        place(g, mc, style, now, dt, WIDTH / (float)canvasHeight);
        float alpha = windowAlpha * Math.max(screen!=null?.85f:.5f,lift) * OpticHud.recovery();
        if (alpha < .018f) return;
        var feedback = ProjectionFeedback.pose(style, .68f);
        var plane = ReconPanelProjection.adaptive(style, windowX - style.x(), windowY - style.y(), feedback, false,
                windowWidth / (WIDTH * style.scale()) * (.91f + .09f * lift), side(windowX + feedback.x(), guiW),
                windowTurn, verticalTurn(), canvasHeight)
                .fitBounds(-WIDTH / 2f, -canvasHeight * .5f - HEADER, WIDTH / 2f, canvasHeight * .5f,
                        0, guiW, guiH, 5, FIT);
        if (screen!=null) HUD_INPUT.set(plane,canvasHeight,small,live,screen);
        float splitX = feedback.splitX(), splitY = feedback.splitY();
        boolean glow = style.animated() && style.glow() > 0 && HologramRenderer.slotBudget(2) == 2;
        OpticHud.ordinary(g, mc, () -> {
            if (glow) {
                float echo = Math.min(.14f, (Math.abs(splitX) + Math.abs(splitY)) * .046f);
                if (echo > .012f) {
                    var ghost = plane.move(-splitX, -splitY);
                    HologramRenderer.projectLocal(g, ghost, alpha, 0,
                            () -> outline(g, style, -WIDTH / 2, -canvasHeight / 2 - HEADER, canvasHeight + HEADER, echo));
                }
            }
            HologramRenderer.projectLocal(g, plane, alpha, 0, () -> HologramRenderer.material(style, () -> {
                float open=small?0:Math.max(.72f,lift);
                panel(g, style, live?frame:null, state.status().name().toLowerCase(Locale.ROOT), open,
                        canvasHeight,alpha,screen==null?null:HUD_INPUT,mx,my,CameraContext.BIRD_WINDOW,bird);
            }));
        });
        if (screen!=null) HUD_INPUT.tooltip(g,mc,mx,my);
    }

    private static void place(GuiGraphics g, Minecraft mc, Transform style, long now, float dt, float aspect) {
        int w = g.guiWidth(), h = g.guiHeight();
        var optic = OpticHud.view(mc);
        boolean scoped = optic.full();
        boolean combat = Targets.lockedTarget() != null || mc.player.getVehicle() != null
                || mc.player.isUsingItem() && mc.player.getUseItem().getItem() instanceof net.minecraft.world.item.ProjectileWeaponItem;
        boolean reset = desired == null || w != guiW || h != guiH;
        if (reset || combat != previousCombat || now >= nextPlacement) {
            if (reset) PLACEMENT.reset();
            guiW = w;
            guiH = h;
            previousCombat = combat;
            nextPlacement = now + 100_000_000L;
            ZONES.clear();
            boolean avoidCombat = combat && FusionConfig.CAMERA_COMBAT_AVOID.get();
            boolean reposition = !style.locked() && FusionConfig.CAMERA_AVOID.get() || avoidCombat;
            float centerHalf = scoped ? Math.min(w, h) * .46f : combat ? Math.min(w, h) * .22f : 15;
            ZONES.add(new Zone(w * .5f, h * .5f, centerHalf, centerHalf, 5));
            if (reposition) {
                ClientEvents.cameraReservations(mc, w, h, ZONES);
                HudReservations.collect(mc, w, h, ZONES);
            }
            float width = Math.min(w*.55f,w * FusionConfig.CAMERA_WIDTH.get().floatValue() * style.scale() * (expanded?1.55f:1));
            if (combat && FusionConfig.CAMERA_COMBAT_SHRINK.get() && (!style.locked() || avoidCombat))
                width *= FusionConfig.CAMERA_COMBAT_SCALE.get().floatValue();
            float x = defaultX(w, h, width) + style.x();
            float y = defaultY(w, h, width, aspect) + style.y();
            desired = PLACEMENT.update(w, h, x, y, width, aspect, reposition,
                    FusionConfig.CAMERA_AVOID_RANGE.get().floatValue(), ZONES);
            if (reset) {
                windowX = desired.x();
                windowY = desired.y();
                windowWidth = desired.width();
                windowTurn = FusionConfig.CAMERA_TURN.get().floatValue();
                speedX = speedY = speedWidth = 0;
                windowAlpha = 1;
            }
        }

        float frequency = 15 * FusionConfig.CAMERA_RETURN.get().floatValue();
        if (style.animated()) {
            speedX = spring(windowX, desired.x(), speedX, frequency, dt);
            speedY = spring(windowY, desired.y(), speedY, frequency, dt);
            speedWidth = spring(windowWidth, desired.width(), speedWidth, frequency, dt);
            windowX += speedX * dt;
            windowY += speedY * dt;
            windowWidth += speedWidth * dt;
        } else {
            windowX = desired.x();
            windowY = desired.y();
            windowWidth = desired.width();
            speedX = speedY = speedWidth = 0;
        }
        float turn = FusionConfig.CAMERA_TURN.get().floatValue() * (combat ? .82f : 1);
        windowTurn += (turn - windowTurn) * (style.animated() ? (float)-Math.expm1(-dt * frequency) : 1);
        var current = ReconPlacement.candidate(w, h, windowX, windowY, windowWidth, aspect, ZONES.subList(0, 1));
        float targetAlpha = current.obstruction() >= .45f
                ? scoped ? FusionConfig.CAMERA_SCOPE_ALPHA.get().floatValue() : .30f : 1;
        windowAlpha += (targetAlpha - windowAlpha) * (float)-Math.expm1(-dt * (targetAlpha < windowAlpha ? 55 : 9));
        avoidance = targetAlpha < 1 ? "attenuated" : combat ? "combat clearance"
                : desired.obstruction() > .13f ? "HUD overlap" : style.locked() ? "locked" : "safe";
    }

    private static float spring(float current, float target, float speed, float frequency, float dt) {
        return (speed + (target - current) * frequency * frequency * dt) / (1 + 1.75f * frequency * dt);
    }

    public static float side(float x, float width) {
        return FusionConfig.CAMERA_AUTO_SIDE.get() ? ReconPanelProjection.side(x, width) : 0;
    }

    public static float verticalTurn() { return FusionConfig.CAMERA_RISE.get().floatValue(); }

    /** 默认面板中心与游戏宽度、初始比例共用，编辑器在实际横向位置上预览偏转。 */
    public static float defaultX(float width, float height, float projectedWidth) {
        return width - Math.max(8, Math.min(width, height) * .05f) - projectedWidth * .56f;
    }

    public static float defaultY(float width, float height, float projectedWidth, float aspect) {
        return Math.max(8, Math.min(width, height) * .05f) + projectedWidth * (.15f + .52f / aspect);
    }

    public static float inwardTurn() { return FusionConfig.CAMERA_TURN.get().floatValue(); }

    public static int canvasHeight() { return canvasHeight(WIDTH / (float)HEIGHT); }

    private static int canvasHeight(float sourceAspect) {
        return Math.round(WIDTH / (FusionConfig.CAMERA_FIT.get() == FusionConfig.CameraFit.NATIVE
                ? sourceAspect : FusionConfig.CAMERA_ASPECT.get().floatValue()));
    }

    /** 布局编辑使用同一平面和内部图层。 */
    public static void preview(GuiGraphics g, Transform style) {
        HologramRenderer.material(style, () -> panel(g, style, null, "preview", 1, canvasHeight(), 1,null,-1,-1,CameraContext.BIRD_WINDOW,null));
    }

    private static void outline(GuiGraphics g, Transform style, int x, int y, int h, float alpha) {
        if (style.border() == 0) return;
        int ink = style.argb(alpha * style.border(), 0x70efff);
        HologramRenderer.stroke(g, x, y, x + WIDTH, y, 1, ink, style.glow() * .45f);
        HologramRenderer.stroke(g, x, y + h, x + WIDTH, y + h, 1, ink, style.glow() * .45f);
        HologramRenderer.stroke(g, x, y, x, y + h, .85f, ink, style.glow() * .25f);
        HologramRenderer.stroke(g, x + WIDTH, y, x + WIDTH, y + h, .85f, ink, style.glow() * .25f);
    }

    private static void panel(GuiGraphics g, Transform style, ReconCameraRenderer.Frame frame,
                              String status, float open, int height, float alpha,Pointer input,int mx,int my,CameraContext context,ReconBirdEntity bird) {
        var font = Minecraft.getInstance().font;
        int x = -WIDTH / 2, y = -height / 2;
        int h = open < .05f ? 0 : Math.max(2, Math.round(height * open));
        g.fill(x, y - HEADER, x + WIDTH, y, style.argb(.8f, 0x093243));
        boolean entry=h==0;
        String title=Component.translatable(entry?"camera.arglasses.restore_window":"camera.arglasses.title").getString();
        g.drawString(font,font.plainSubstrByWidth(title,WIDTH-53),x+4,y-HEADER+3,style.argb(1,0xbaf5ff),false);
        if (input!=null && !entry) input.controls(g,style,mx,my,y, h);
        else if (input==null && !entry && frame!=null) g.drawString(font,"Alt",x+WIDTH-23,y-HEADER+3,
                style.argb(.8f,0x92dfeb),false);
        if (h == 0) {
            g.drawString(font, "↗", x + WIDTH - 15, y - HEADER + 3,
                    style.argb(.9f, 0x79d4e6), false);
        } else {
            if (style.background() > 0)
                g.fill(x, y, x + WIDTH, y + h, style.argb(.72f * open * style.background(), 0x040e17));
            if (frame != null && open > .96f) {
                var viewport = FeedViewport.create(x, y, WIDTH, height, frame.width() / (float)frame.height(),
                        FusionConfig.CAMERA_FIT.get() == FusionConfig.CameraFit.CROP);
                float feedAlpha = style.opacity() * alpha * open * FusionConfig.CAMERA_FEED_ALPHA.get().floatValue();
                texture(g, frame.texture(), viewport, feedAlpha);
                HeadDetection.draw(g, context, frame.markers(), viewport, style.opacity() * alpha);
                overlay(g, style, viewport, height, bird);
            } else if (h >= 20) {
                g.drawCenteredString(font, Component.translatable("camera.arglasses." + status), 0,
                        y + h / 2 - 4, style.argb(open, 0x9ddce9));
                if (status.equals("preview")) overlay(g, style, FeedViewport.nativeView(x, y, WIDTH, height), height, null);
            }
        }
        outline(g, style, x, y - HEADER, HEADER + h, .8f);
        HologramRenderer.armorCorners(g,dev.arglasses.projection.HudStyle.Part.BIRD,x,y-HEADER,WIDTH,HEADER+h);
    }

    private enum Hit { NONE, TITLE, FEED, GRIP, MINIMIZE, EXPAND, CLOSE, RESTORE }

    private static final class Pointer {
        SpatialPlane plane;
        Screen screen;
        int height;
        boolean small,live,focused;
        Hit drag=Hit.NONE;
        dev.arglasses.ui.LayoutSettings.Layout draft;
        final HologramGesture clicks=new HologramGesture();

        void set(SpatialPlane plane,int height,boolean small,boolean live,Screen screen) {
            this.plane=plane;
            this.height=height;
            this.small=small;
            this.live=live;
            this.screen=screen;
        }

        void clear() {
            plane=null;
            screen=null;
            drag=Hit.NONE;
            draft=null;
            focused=false;
            clicks.reset();
        }

        Hit hit(double x,double y) {
            if (plane==null || screen!=Minecraft.getInstance().screen) return Hit.NONE;
            var p=plane.intersect(x,y);
            if (!Double.isFinite(p.x()) || !Double.isFinite(p.y()) || Math.abs(p.x())>WIDTH/2f) return Hit.NONE;
            double top=-height/2f;
            if (p.y()<top-HEADER || p.y()>height/2f) return Hit.NONE;
            if (small) return p.y()<top?Hit.RESTORE:Hit.NONE;
            if (p.y()<top) {
                if (p.x()>WIDTH/2f-15) return Hit.CLOSE;
                if (p.x()>WIDTH/2f-30) return Hit.EXPAND;
                if (p.x()>WIDTH/2f-45) return Hit.MINIMIZE;
                return Hit.TITLE;
            }
            if (p.y()>height/2f-10 && p.x()>WIDTH/2f-14) return Hit.GRIP;
            return Hit.FEED;
        }

        boolean expanded;

        boolean click(double x,double y,int button,boolean map) {
            Hit hit=hit(x,y);
            if (hit==Hit.NONE) { clicks.reset();focused=false;return false; }
            if (hit!=Hit.FEED || button!=0) clicks.reset();
            focused=true;
            var mc=Minecraft.getInstance();
            if (button==0 && hit==Hit.FEED && Screen.hasControlDown()) {
                var target=bird(mc);
                var frame=liveFrame(target);
                if (target!=null && frame!=null) {
                    clicks.reset();
                    return dev.arglasses.arsenal.client.ArsenalClient.chooseBirdFeed(frame.centerAim(),target.getId());
                }
            }
            if (button==1 && hit==Hit.TITLE) {
                if (map) {
                    FusionConfig.MAP_INSET_X.set(0d); FusionConfig.MAP_INSET_Y.set(0d);
                    FusionConfig.MAP_INSET_SCALE.set(1d); expanded=false;
                } else {
                    ClientEvents.save(ClientEvents.layout().reset(Element.RECON_CAMERA));
                    ReconWindow.expanded=false;
                }
                nextPlacement=0;
                FusionConfig.CLIENT.save();
                return true;
            }
            if (button==1 && hit==Hit.FEED) { enter(mc,false);return true; }
            if (button!=0) return true;
            switch (hit) {
                case FEED -> {
                    var target=bird(mc);
                    if (live && target!=null && clicks.click(target.getUUID(),x,y,net.minecraft.Util.getMillis())) enter(mc,true);
                }
                case TITLE, GRIP -> {
                    if (map || !ClientEvents.layout().get(Element.RECON_CAMERA).locked()) {
                        drag=hit;
                        if (!map) draft=ClientEvents.layout();
                    }
                }
                case MINIMIZE -> { FusionConfig.CAMERA_MINIMIZED.set(true);FusionConfig.CLIENT.save(); }
                case CLOSE -> { FusionConfig.CAMERA_MINIMIZED.set(false);FusionConfig.CAMERA_CLOSED.set(true);FusionConfig.CLIENT.save(); }
                case RESTORE -> {
                    FusionConfig.CAMERA_CLOSED.set(false);
                    FusionConfig.CAMERA_MINIMIZED.set(false);
                    FusionConfig.CLIENT.save();
                }
                case EXPAND -> {
                    if (map) expanded=!expanded;
                    else { ReconWindow.expanded=!ReconWindow.expanded;nextPlacement=0; }
                }
                default -> { }
            }
            return true;
        }

        private void enter(Minecraft mc,boolean control) {
            var target=bird(mc);
            if (target==null || !live || !BirdCameraView.enter(mc,target,control)) {
                if (mc.player!=null) mc.player.displayClientMessage(Component.translatable("camera.arglasses.link_unavailable"),true);
            }
        }

        boolean drag(int button,double dx,double dy,boolean map) {
            if (button!=0 || drag==Hit.NONE) return false;
            clicks.reset();
            if (map) {
                var mc=Minecraft.getInstance();
                double sw=mc.getWindow().getGuiScaledWidth(),sh=mc.getWindow().getGuiScaledHeight();
                if (drag==Hit.TITLE) {
                    FusionConfig.MAP_INSET_X.set(Math.clamp(FusionConfig.MAP_INSET_X.get()+dx/sw,-1,1));
                    FusionConfig.MAP_INSET_Y.set(Math.clamp(FusionConfig.MAP_INSET_Y.get()+dy/sh,-1,1));
                } else FusionConfig.MAP_INSET_SCALE.set(Math.clamp(FusionConfig.MAP_INSET_SCALE.get()+(dx+dy*.4)/100,.65,1.8));
            } else if (draft!=null) {
                var current=draft.get(Element.RECON_CAMERA);
                var updated=drag==Hit.TITLE ? current.move((float)dx,(float)dy) : current.update(2,(float)((dx+dy*.4)/100));
                draft=draft.edit(Element.RECON_CAMERA,updated);
                nextPlacement=0;
            }
            return true;
        }

        boolean release(int button,boolean map) {
            if (button!=0 || drag==Hit.NONE) return false;
            drag=Hit.NONE;
            if (map) FusionConfig.CLIENT.save();
            else if (draft!=null) ClientEvents.save(draft);
            draft=null;
            return true;
        }

        void tooltip(GuiGraphics g,Minecraft mc,int mx,int my) {
            String key=switch(hit(mx,my)) {
                case TITLE -> "window_title_hint";
                case FEED -> live?"window_feed_hint":"link_unavailable";
                case GRIP -> "window_resize";
                case MINIMIZE -> "window_minimize";
                case CLOSE -> "window_close";
                case EXPAND -> "window_expand";
                case RESTORE -> "restore_window";
                default -> null;
            };
            if (key!=null) g.renderTooltip(mc.font,Component.translatable("camera.arglasses."+key),mx,my);
        }

        void controls(GuiGraphics g,Transform style,int mx,int my,int top,int shownHeight) {
            Hit hover=hit(mx,my);
            var buttons=new Hit[]{Hit.MINIMIZE,Hit.EXPAND,Hit.CLOSE};
            String[] symbols={"−","□","×"};
            for (int i=0;i<3;i++) {
                int left=WIDTH/2-45+15*i;
                dev.arglasses.ui.window.HologramChrome.button(g, Minecraft.getInstance().font,
                        new dev.arglasses.ui.window.HologramChrome.Area(left,top-HEADER,15,HEADER),
                        symbols[i],hover==buttons[i],0xffc0f6ff);
            }
            if (focused) g.hLine(-WIDTH/2,WIDTH/2,top-HEADER,0xffaeffff);
            g.drawString(Minecraft.getInstance().font,"◢", WIDTH/2-10,top+shownHeight-9,0xffa7ebfc,false);
        }
    }

    private static void overlay(GuiGraphics g, Transform style, FeedViewport view, int height, ReconBirdEntity bird) {
        int centerY = view.y() + view.height() / 2;
        int centerX = view.x() + view.width() / 2;
        int ink = style.argb(.62f, 0x94faff);
        for (int sign = -1; sign <= 1; sign += 2) {
            g.hLine(centerX + (sign < 0 ? -9 : 4), centerX + (sign < 0 ? -4 : 9), centerY, ink);
            g.vLine(centerX, centerY + (sign < 0 ? -9 : 4), centerY + (sign < 0 ? -4 : 9), ink);
        }
        if (style.scan() > 0) {
            int grid = style.argb(.13f * style.scan(), 0x83e9fa);
            for (int i = 1; i < 4; i++) {
                int xx = view.x() + i * view.width() / 4;
                int yy = view.y() + i * view.height() / 4;
                g.vLine(xx, view.y() + 1, view.y() + view.height() - 1, grid);
                g.hLine(view.x() + 1, view.x() + view.width() - 1, yy, grid);
            }
            if (style.animated()) {
                int yy = view.y() + 1 + (int)(net.minecraft.Util.getMillis() % 2500 * (view.height() - 2) / 2500);
                g.hLine(view.x() + 1, view.x() + view.width() - 1, yy, style.argb(.25f * style.scan(), 0x83e9fa));
            }
        }
        var font = Minecraft.getInstance().font;
        var live = Component.translatable("camera.arglasses.live");
        int liveWidth = font.width(live);
        g.drawString(font, live, WIDTH/2-liveWidth-15, height/2-10, style.argb(.85f, 0x9df7e3), true);
        if (bird != null) g.drawString(font, font.plainSubstrByWidth(bird.activityLabel().getString(), WIDTH-liveWidth-26),
                -WIDTH/2+4, height/2-10, style.argb(.92f, 0xc5f8ff), true);
    }

    private static void texture(GuiGraphics g, int texture, FeedViewport view, float alpha) {
        g.flush();
        int previousTexture = RenderSystem.getShaderTexture(0);
        var previousShader = RenderSystem.getShader();
        boolean blend = org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_BLEND);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, texture);
        try {
            var pose = g.pose().last().pose();
            var mesh = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            int opacity = Math.round(alpha * 255);
            int x = view.x(), y = view.y(), endX = x + view.width(), endY = y + view.height();
            float left = view.u0(), right = view.u1(), top = 1 - view.v0(), bottom = 1 - view.v1();
            mesh.addVertex(pose, x, y, 0).setUv(left, top).setColor(255, 255, 255, opacity);
            mesh.addVertex(pose, x, endY, 0).setUv(left, bottom).setColor(255, 255, 255, opacity);
            mesh.addVertex(pose, endX, endY, 0).setUv(right, bottom).setColor(255, 255, 255, opacity);
            mesh.addVertex(pose, endX, y, 0).setUv(right, top).setColor(255, 255, 255, opacity);
            BufferUploader.drawWithShader(mesh.buildOrThrow());
        } finally {
            RenderSystem.setShaderTexture(0, previousTexture);
            RenderSystem.setShader(() -> previousShader);
            if (!blend) RenderSystem.disableBlend();
        }
    }
}
