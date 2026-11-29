package dev.arglasses.ballistic;

import dev.arglasses.projection.HologramPalette;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.ui.ClientEvents;
import dev.arglasses.ui.LayoutSettings;
import dev.arglasses.ui.LayoutSettings.Transform;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;

public final class AimOverlay {
    private static final Matrix4f VIEW_PROJECTION = new Matrix4f();
    private static final Vector4f POINT = new Vector4f();
    private static Vec3 camera = Vec3.ZERO;
    private static Track track;
    private static long validAt;
    private static boolean fresh;

    private record Track(int entity, Vec3 point, Vec3 target, double ticks, boolean artillery,
                         double elevation, GameIntercept.Arcs arcs, double drop, boolean confirmed, Vec3 lead) {}

    private AimOverlay() {}

    static void clear() {
        track = null;
        fresh = false;
    }

    static void update(RenderLevelStageEvent event, int entity, Vec3 point, Vec3 target,
                       double ticks, boolean artillery, double elevation, GameIntercept.Arcs arcs, double drop, boolean confirmed, Vec3 lead) {
        updateCamera(event);
        track = new Track(entity, point, target, ticks, artillery, elevation, arcs, drop, confirmed, lead);
        fresh = true;
        validAt = Util.getMillis();
    }

    static void invalidate(RenderLevelStageEvent event) {
        updateCamera(event);
        fresh = false;
        if (Util.getMillis() - validAt > 420) clear();
    }

    private static void updateCamera(RenderLevelStageEvent event) {
        camera = event.getCamera().getPosition();
        VIEW_PROJECTION.set(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
    }

    private static boolean project(Vec3 world) {
        if (world == null) return false;
        VIEW_PROJECTION.transform(POINT.set((float)(world.x - camera.x), (float)(world.y - camera.y),
                (float)(world.z - camera.z), 1));
        if (!(POINT.w > .001f) || !Float.isFinite(POINT.w)) return false;
        POINT.div(POINT.w);
        return Math.abs(POINT.x) < 1 && Math.abs(POINT.y) < 1 && Math.abs(POINT.z) <= 1.001f;
    }

    public static boolean available(boolean artillery) {
        return track!=null && (artillery ? track.artillery || track.drop>.005 : !track.artillery);
    }

    public static void draw(GuiGraphics g, Transform style, boolean artillery) {
        if (!available(artillery) || !style.visible()) return;
        var settings = ClientEvents.projection();
        float opacity = artillery ? settings.liftOpacity : settings.leadOpacity;
        float glow = (artillery ? settings.liftGlow : settings.leadGlow) * HologramPalette.glow() * style.glow();
        float speed = (artillery ? settings.liftSpeed : settings.leadSpeed) * settings.themeSpeed;
        float fade = fresh ? 1 : HologramPalette.ease(1 - (Util.getMillis() - validAt) * Math.max(.5f, speed) / 275f);
        if (fade <= 0) return;
        int ink = style.argb(opacity * fade, HologramPalette.CYAN);
        float cx = g.guiWidth() / 2f, cy = g.guiHeight() / 2f;

        // 模拟碰撞标记与解算建议分别投影，且不会把世界坐标吸附到屏幕中心。
        if (artillery == track.artillery && fresh && project(track.point)) {
            float x = cx + POINT.x * cx, y = cy - POINT.y * cy;
            drawCue(g, cx, cy, x, y, alpha(ink, .68f), ink, glow);
        }
        if (!artillery && project(track.lead)) {
            float x = cx + POINT.x * cx, y = cy - POINT.y * cy;
            diamond(g, x, y, Math.clamp(style.scale() * 4, 3, 7), ink, glow);
        }
        if (artillery && track.artillery) {
            float x = Math.clamp(cx + style.x() - 84, 8, g.guiWidth() - 76);
            float y = Math.clamp(cy + style.y() + 20, 8, g.guiHeight() - 40);
            HologramRenderer.screen(g, new HologramRenderer.Panel(x, y, 0, 0, 0, 0, style.scale()),
                    () -> elevationSummary(g, ink));
        }
    }

    private static void drawCue(GuiGraphics g, float cx, float cy, float x, float y, int color, int label, float glow) {
        float distance = (float)Math.hypot(x - cx, y - cy);
        int segments = Math.clamp(Math.round(distance / 5), 1, 28);
        for (int i = 2; i < segments - 1; i++) {
            float start = (float)i / segments, end = (i + .47f) / segments;
            HologramRenderer.spatialStroke(g, cx + (x - cx) * start, cy + (y - cy) * start,
                    cx + (x - cx) * end, cy + (y - cy) * end, .65f, color, 0);
        }
        HologramRenderer.spatialStroke(g, x-4, y, x+4, y, .9f, label, glow);
        HologramRenderer.spatialStroke(g, x, y-4, x, y+4, .9f, label, glow);
    }

    private static void diamond(GuiGraphics g,float x,float y,float size,int label,float glow) {
        HologramRenderer.spatialStroke(g, x, y - size, x + size, y, .94f, label, glow);
        HologramRenderer.spatialStroke(g, x + size, y, x, y + size, .94f, label, glow);
        HologramRenderer.spatialStroke(g, x, y + size, x - size, y, .94f, label, glow);
        HologramRenderer.spatialStroke(g, x - size, y, x, y - size, .94f, label, glow);
    }

    private static int alpha(int color,float width) {
        return (color&0xffffff) | (Math.round((color>>>24)*Math.clamp(width,0,1))<<24);
    }

    /** 两个实时数字沿用轨迹观测与淡出时钟，但使用各自的布局键。 */
    public static void drawLabels(GuiGraphics g, LayoutSettings.Layout layout, boolean time, boolean drop) {
        if(track==null || track.artillery) return;
        var options=ClientEvents.projection();
        long elapsed=Util.getMillis()-validAt;
        if(time && track.ticks > 0) showLabel(g,layout.get(LayoutSettings.Element.FLIGHT_TIME),true,options.leadOpacity
                *(fresh?1:HologramPalette.ease(1-elapsed*Math.max(.5f,options.leadSpeed)/275f)));
        if(drop && track.drop>=.02) showLabel(g,layout.get(LayoutSettings.Element.DROP_DISTANCE),false,options.liftOpacity
                *(fresh?1:HologramPalette.ease(1-elapsed*Math.max(.5f,options.liftSpeed)/275f)));
    }

    private static void showLabel(GuiGraphics g,Transform style,boolean time,float alpha) {
        if(!style.visible() || alpha<=0) return;
        var font=Minecraft.getInstance().font;
        var data=time ? Component.translatable("aim.arglasses.time_compact",Math.round(track.ticks*50))
                : Component.translatable("aim.arglasses.drop_compact",String.format(java.util.Locale.ROOT,"%.2f",track.drop));
        float extent=font.width(data)*style.scale()*(time?.5f:1);
        float side = time && Math.abs(style.x()) < 38 ? 46 : 0;
        float x=Math.clamp(g.guiWidth()/2f+style.x()+side, time?extent:2,Math.max(time?extent:2,g.guiWidth()-extent-2));
        float y=Math.clamp(g.guiHeight()/2f+style.y(),2,Math.max(2,g.guiHeight()-12*style.scale()));
        var plane=dev.arglasses.hologram.ProjectionFeedback.pose(style, .4f).plane(x,y,style.depth(),style.scale(),
                style.pitch()+5,style.yaw()-7,style.roll(),390,font.width(data)*1.2f,style.perspective());
        HologramRenderer.panel(g,HologramRenderer.Space.INTERFACE,plane,0,0,1,null,() -> {
            int color=style.argb(alpha,HologramPalette.ICE);
            HologramRenderer.material(style,() -> {
                int offset=time ? -font.width(data)/2 : 0;
                HologramRenderer.solid(g,offset-2,-1,font.width(data)+4,10,0,3,
                        style.argb(alpha*.25f,HologramPalette.GLASS),style.argb(alpha*.27f,HologramPalette.CYAN));
                if(time) g.drawCenteredString(font,data,0,0,color);
                else g.drawString(font,data,0,0,color,false);
            });
        });
    }

    /** 编辑预览即使没有可用弹道也展示字形大小。预览保留单位，数值只从实时弹道取得。 */
    public static void editorPreview(GuiGraphics g,Transform style,LayoutSettings.Element element) {
        HologramRenderer.screen(g,style.panel(),()->{
            int line=style.argb(.9f,HologramPalette.CYAN), text=style.argb(1,HologramPalette.ICE);
            switch(element) {
                case LEAD -> diamond(g, 0, 0, 4, text, style.glow());
                case ARTILLERY -> drawCue(g, -12, 0, 0, 0, line, text, style.glow());
                case FLIGHT_TIME -> g.drawCenteredString(Minecraft.getInstance().font,"—ms",0,0,text);
                case DROP_DISTANCE -> g.drawString(Minecraft.getInstance().font,"↓ —m",0,0,text,false);
                default -> { }
            }
        });
    }

    private static void elevationSummary(GuiGraphics g, int color) {
        var font = Minecraft.getInstance().font;
        g.drawString(font, Component.translatable("aim.arglasses.elevation", Math.round(track.elevation)), 0, 0, color, false);
        if (track.arcs != null) {
            arc(g, track.arcs.low(), "aim.arglasses.arc_low", 10, color);
            if (track.arcs.high() != null) arc(g, track.arcs.high(), "aim.arglasses.arc_high", 20, color);
        }
    }

    private static void arc(GuiGraphics g, GameIntercept.Solution arc, String key, int y, int color) {
        double angle = FlightCue.elevation(arc.direction());
        g.drawString(Minecraft.getInstance().font, Component.translatable(key, Math.round(angle)), 0, y, color, false);
    }
}
