package dev.arglasses.ui;

import dev.arglasses.display.WeaponPanelPolicy;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.ProjectionSettings;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;
import net.minecraft.client.renderer.RenderType;
import org.joml.Vector3f;

import static dev.arglasses.ui.WeaponVehicleHudTakeoverManager.Element.TARGET_LOCK;
import static dev.arglasses.ui.WeaponVehicleHudTakeoverManager.Source.SUPERB_GUIDANCE;

/** 精确包装宿主的目标纹理。距离、进度、敌我识别和危险告警仍由宿主绘制。 */
public final class HostGuidance {
    private static final Track[] TRACKS = new Track[12];
    private static final LockMotion PREVIEW = new LockMotion();
    private static final Vector3f CENTER = new Vector3f(), EDGE = new Vector3f();
    private static Object world, vehicle;
    private static GuiGraphics graphics;
    private static Object target;
    private static long frame, now, seatWeapon;
    private static int duration, elapsed;
    private static boolean sampled, attempted;

    static {
        for (int i=0; i<TRACKS.length; i++) TRACKS[i] = new Track();
    }

    public static void captureDuration(int ticks) { duration = ticks; sampled = false; target = null; }
    public static void captureElapsed(int ticks) { elapsed = ticks; sampled = true; }
    public static void captureEntity(Entity entity) { target = entity != null ? entity.getUUID() : null; }
    public static void captureBlock(Vec3 pos) { target = pos; }

    static final class Track {
        final LockMotion motion = new LockMotion();
        Object key;
        long updated, rendered;
        float x, y, scale;

        void reset() {
            key = null;
            motion.reset();
            updated = rendered = 0;
        }
    }

    private HostGuidance() {}

    static void clear() {
        for (Track track : TRACKS) track.reset();
        world = vehicle = target = null;
        graphics = null;
        duration = elapsed = 0;
        sampled = attempted = false;
    }

    static void begin(GuiGraphics g, Minecraft mc) {
        frame++;
        now = Util.getMillis();
        duration = elapsed = 0;
        sampled = attempted = false;
        target = null;
        graphics = null;
        Object mount = mc.player == null ? null : mc.player.getVehicle();
        long selection = VehicleHud.guidanceSelection();
        if (world != mc.level || mount != vehicle || selection != seatWeapon) clear();
        if (mc.isPaused()) {
            for (Track track : TRACKS) if (track.key != null) track.updated = now;
            return;
        }
        if (!allowed(mc)) {
            clear();
            return;
        }
        seatWeapon = selection;
        world = mc.level;
        vehicle = mount;
        graphics = g;
    }

    private static boolean allowed(Minecraft mc) {
        return VehicleHud.permitsGuidance(mc) && ClientEvents.projection().guidanceEnabled
                && ClientEvents.componentVisible(LayoutSettings.Element.CROSSHAIR)
                && !dev.arglasses.compat.Compatibility.phoneActive(mc);
    }

    public static boolean frame(GuiGraphics g, ResourceLocation texture, float x, float y,
                                float u, float v, float w, float h, float tw, float th) {
        if (!texture.getNamespace().equals("superbwarfare") || u != 0 || v != 0
                || w != 24 || h != 24 || tw != 24 || th != 24 || g != graphics) return false;
        int state = switch (texture.getPath()) {
            case "textures/overlay/frame/frame_target_triangle.png" -> 1;
            case "textures/overlay/frame/frame_target.png" -> 2;
            case "textures/overlay/frame/frame_lock.png" -> 3;
            default -> 0; // 候选框不是武器锁定，保持宿主候选识别。
        };
        if (state == 0) return false;
        Object key = target;
        // Block locks issue only one call per pass. Consume both kinds of identity on their first use.
        target = null;
        attempted = true;
        if (!(key instanceof UUID || key instanceof Vec3)) return false;
        var pose = g.pose().last().pose();
        pose.transformPosition(x+12, y+12, 0, CENTER);
        pose.transformPosition(x+24, y+12, 0, EDGE);
        float size = Math.abs(EDGE.x-CENTER.x) / 12;
        var p = ClientEvents.projection();
        float extent = 25 * size * p.guidanceScale + 2;
        if (!CENTER.isFinite() || !Float.isFinite(size) || size < .1f || p.guidanceOpacity < .1f
                || CENTER.x < extent || CENTER.x > g.guiWidth()-extent
                || CENTER.y < extent || CENTER.y > g.guiHeight()-extent) return false;

        Track track = find(key);
        if (track == null) return false;
        if (track.rendered == frame) return true;
        track.x = CENTER.x;
        track.y = CENTER.y;
        track.scale = size;
        float progress = state == 1 ? 0 : sampled && duration > 0 && elapsed >= 0
                ? Math.clamp(elapsed/(float)duration,0,1) : Float.NaN;
        update(track, true, state == 3, progress, p);
        boolean drawn = ClientEvents.TAKEOVER.inline(TARGET_LOCK, SUPERB_GUIDANCE, () ->
                WeaponPanelPolicy.commit(() -> {
                    draw(g, x+12, y+12, 1, track.motion, p);
                    return true;
                }));
        if (drawn) track.rendered = frame;
        else track.reset();
        return drawn;
    }

    static Track find(Object key) {
        Track available = null;
        for (Track track : TRACKS) {
            if (key.equals(track.key)) return track;
            if (available == null && track.key == null) available = track;
        }
        if (available != null) available.key = key;
        return available;
    }

    static void finish(GuiGraphics g) {
        if (g != graphics) return;
        graphics = null;
        var settings = ClientEvents.projection();
        for (Track track : TRACKS) {
            if (track.key == null || track.rendered == frame) continue;
            // A replacement target or a native fallback is already on screen. Clear the stale target atomically.
            if (attempted) {
                track.reset();
                continue;
            }
            update(track, false, false, 0, settings);
            if (track.motion.phase() == LockMotion.Phase.HIDDEN) track.reset();
            else if (track.x >= 0 && track.x < g.guiWidth() && track.y >= 0 && track.y < g.guiHeight())
                draw(g, track.x, track.y, track.scale, track.motion, settings);
        }
    }

    private static void update(Track track, boolean seen, boolean confirmed, float stage, ProjectionSettings p) {
        float dt = track.updated == 0 ? .001f : (now-track.updated)*.001f;
        track.motion.advance(dt, seen, confirmed, stage, p.guidanceEntrance,
                p.guidanceRotation, p.guidanceCorners, p.guidanceReduced);
        track.updated = now;
    }

    private static int color(int rgb,float alpha) {
        return (rgb & 0xffffff) | Math.round(Math.clamp(alpha,0,1)*255)<<24;
    }

    static void preview(GuiGraphics g, float x, float y, ProjectionSettings p) {
        if (!p.guidanceEnabled) return;
        // 仅编辑器预览使用演示输入，游戏绘制仍由宿主锁定确认驱动。
        long time=Util.getMillis()%3600;
        var motion = PREVIEW;
        motion.reset();
        for (int elapsed=0; elapsed<=time; elapsed+=20) {
            boolean present=elapsed<2600;
            motion.advance(.02f,present,present&&elapsed>=1250,Math.min(1f,elapsed/1250f),
                    p.guidanceEntrance,p.guidanceRotation,p.guidanceCorners,p.guidanceReduced);
        }
        draw(g,x,y,.88f,motion,p);
    }

    private static void draw(GuiGraphics g,float x,float y,float scale,LockMotion motion,ProjectionSettings p) {
        g.pose().pushPose();
        try {
            g.pose().translate(x,y,0);
            float s=p.guidanceScale*scale;
            g.pose().scale(s,s,1);
            float opacity = motion.opacity() * p.guidanceOpacity;
            if (opacity <= .001f) return;
            float radius = motion.radius(), fill = motion.fill();
            int ink = color(p.guidanceColor, opacity);
            float edge = 15 - 4 * motion.corners();
            var feedback = dev.arglasses.hologram.ProjectionFeedback.pose(
                    ClientEvents.layout().get(LayoutSettings.Element.TACTICAL), .28f);
            // 仅外缘承担物理偏移，三角形的重合条件、目标中心与确认状态保持原流程。
            edge += Math.min(.75f, Math.abs(feedback.depth()) * .12f + feedback.surge());
            for (int dx=-1;dx<=1;dx+=2) for (int dy=-1;dy<=1;dy+=2) {
                line(g, dx*edge, dy*edge, dx*(edge-4), dy*edge, ink, p.guidanceGlow*.3f);
                line(g, dx*edge, dy*edge, dx*edge, dy*(edge-4), ink, p.guidanceGlow*.3f);
            }
            if (!motion.coincident()) {
                float distance = motion.offset(p.guidanceIntensity);
                float angle = motion.angle(p.guidanceIntensity, p.guidanceReduced);
                float sine = (float)Math.sin(angle), cosine = (float)Math.cos(angle);
                int paired = color(p.guidanceColor, motion.contourAlpha(opacity));
                // A negative starting angle advances clockwise on the left in screen space.
                triangle(g, -distance, radius, -sine, cosine, paired, p.guidanceGlow);
                triangle(g, distance, radius, sine, cosine, paired, p.guidanceGlow);
            } else {
                if (fill > 0) interior(g, radius, color(p.guidanceColor, opacity*fill));
                float flash = 4*fill*(1-fill);
                if (fill > 0) triangle(g, 0, radius, 0, 1,
                        color(p.guidanceColor, opacity * fill * (.14f + .21f*flash)), p.guidanceGlow);
                int rim = net.minecraft.util.FastColor.ARGB32.lerp(fill, ink, color(0x093847, opacity));
                triangle(g, 0, radius, 0, 1, rim, p.guidanceGlow*(1-fill));
            }
        } finally { g.pose().popPose(); }
    }

    private static final float ROOT_HALF = .8660254f;

    private static void interior(GuiGraphics g, float radius, int tint) {
        float x = radius * ROOT_HALF, y = radius * .5f;
        var matrix = g.pose().last().pose();
        var vertex = g.bufferSource().getBuffer(RenderType.gui());
        vertex.addVertex(matrix, 0, -radius, 0).setColor(tint);
        vertex.addVertex(matrix, -x, y, 0).setColor(tint);
        vertex.addVertex(matrix, x, y, 0).setColor(tint);
        vertex.addVertex(matrix, x, y, 0).setColor(tint);
    }

    private static void triangle(GuiGraphics g,float x,float radius,float sin,float cos,int ink,float glow) {
        float topX = x + sin*radius, topY = -cos*radius;
        float leftX = x + (-ROOT_HALF*cos - .5f*sin)*radius;
        float leftY = (-ROOT_HALF*sin + .5f*cos)*radius;
        float rightX = x + (ROOT_HALF*cos - .5f*sin)*radius;
        float rightY = (ROOT_HALF*sin + .5f*cos)*radius;
        line(g,topX,topY,leftX,leftY,ink,glow);
        line(g,leftX,leftY,rightX,rightY,ink,glow);
        line(g,rightX,rightY,topX,topY,ink,glow);
    }

    private static void line(GuiGraphics g,float ax,float ay,float bx,float by,int ink,float glow) {
        HologramRenderer.stroke(g,ax,ay,bx,by,.85f,ink,glow);
    }
}
