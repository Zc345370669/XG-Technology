package dev.arglasses.projection;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.Util;
import dev.arglasses.ui.ClientEvents;
import dev.arglasses.projection.ProjectionSettings.Effect;
import dev.arglasses.projection.ProjectionSettings.Feature;
import org.joml.Matrix4f;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.phys.Vec3;

/**
 * 【模块关系】HUD / 背包 -> 空间投影 -> 原版 GUI 缓冲和分层材质
 * 投影只在提交当前模块的顶点时生效。刷出缓冲后恢复 Minecraft 的投影矩阵和顶点排序。
 */
public final class HologramRenderer {
    private static final float FOCAL_LENGTH = 192;
    private HologramRenderer() {}

    public record Panel(float x, float y, float depth, float pitch, float yaw, float roll, float scale, float intensity) {
        public Panel(float x, float y, float depth, float pitch, float yaw, float roll, float scale) {
            this(x, y, depth, pitch, yaw, roll, scale, 1);
        }
    }

    private static final Matrix4f REMAP = new Matrix4f();
    private static final Matrix4f PROJECTED = new Matrix4f();
    private static final Matrix4f BASIS = new Matrix4f();
    private static final Matrix4f INVERSE = new Matrix4f();
    private static final Matrix4f COATING = new Matrix4f(), AURA = new Matrix4f();
    private static boolean projecting;
    private static SpatialPlane.DepthMap depthMap;
    private static float originX, originY, basisX = 1, basisY = 1, basisLeft, basisTop;
    private static float thickness = 1, surfaceOpening = 1;
    private static dev.arglasses.hologram.ProjectionFeedback.Pose materialMotion =
            dev.arglasses.hologram.ProjectionFeedback.Pose.STILL;
    private static final float[] meshX = new float[8], meshY = new float[8], meshZ = new float[8];
    private static final Solid[] SIDE_ORDER = {Solid.BOTTOM, Solid.LEFT, Solid.RIGHT, Solid.TOP};
    private enum Solid {
        BOTTOM(3,2,6,7), LEFT(0,3,7,4), RIGHT(2,1,5,6), TOP(1,0,4,5);
        final int a,b,c,d;
        Solid(int a,int b,int c,int d) { this.a=a; this.b=b; this.c=c; this.d=d; }
    }

    public enum Space { VISOR, SAFE_SCREEN, INTERFACE, ENTITY }

    /** 共享入口区分面板的坐标来源，原版 GUI 顶点沿用各自的提交顺序。 */
    public static void panel(GuiGraphics g, Space space, SpatialPlane plane, float x, float y, float alpha,
                             Feature feature, Runnable draw) {
        if (space == Space.INTERFACE || space == Space.ENTITY) projectLocal(g, plane, alpha, 0, feature, draw);
        else project(g, plane, x, y, alpha, feature, draw);
    }

    /** 组件级材质范围；异常退出时也恢复外层组件的厚度。 */
    public static void material(dev.arglasses.ui.LayoutSettings.Transform style, Runnable draw) {
        float old = thickness;
        var previousMotion = materialMotion;
        thickness=style.thickness();
        materialMotion = !reducedEffects && preview == null
                ? dev.arglasses.hologram.ProjectionFeedback.pose(style, .75f)
                : dev.arglasses.hologram.ProjectionFeedback.Pose.STILL;
        try { draw.run(); }
        finally { thickness=old; materialMotion=previousMotion; }
    }

    /** 先展开背板与侧壁的法向距离。它不会修改前框的位置和物品命中平面。 */
    public static void opening(float fraction, Runnable draw) {
        float previous = surfaceOpening;
        surfaceOpening *= Math.clamp(fraction,.12f,1);
        try { draw.run(); }
        finally { surfaceOpening = previous; }
    }

    private static ProjectionSettings preview;

    /** 预览在当前线程局部生效，不将尚未保存的设置应用到游戏。 */
    public static void preview(ProjectionSettings options, Runnable draw) {
        var old = preview;
        float edge = ambient, glass = backgroundLight;
        preview = options;
        var sample = dev.arglasses.display.EnvironmentLight.sample(8, 0, 0, false, options.manualLight,
                options.adaptiveLight, options.lightAdaptation);
        ambient = sample.border();
        backgroundLight = sample.background();
        try {
            draw.run();
        } finally {
            preview = old;
            ambient = edge;
            backgroundLight = glass;
        }
    }

    private static ProjectionSettings settings() { return preview == null ? ClientEvents.projection() : preview; }

    public static boolean lightGeometry() {
        return settings().geometry == ProjectionSettings.Geometry.LIGHT;
    }

    private static float moduleAlpha = 1;
    private static float ambient = 1, backgroundLight = 1, moduleInfo = 1;
    private static boolean reducedEffects;
    private static float frameInterval = 16;
    private static long previousFrame, nextBudgetLog;

    public static void project(GuiGraphics g, SpatialPlane plane, float originX, float originY, float alpha, Runnable draw) {
        project(g, plane, originX, originY, alpha, null, draw);
    }

    public static void project(GuiGraphics g, SpatialPlane plane, float originX, float originY, float alpha,
                               Feature feature, Runnable draw) {
        project(g, plane, originX, originY, alpha, feature, false, g.pose().last().pose().m32(), draw);
    }

    public static void projectLocal(GuiGraphics g, SpatialPlane plane, float alpha, float layer, Runnable draw) {
        projectLocal(g, plane, alpha, layer, null, draw);
    }

    public static void projectLocal(GuiGraphics g, SpatialPlane plane, float alpha, float layer, Feature feature, Runnable draw) {
        project(g, plane, 0, 0, alpha, feature, true, g.pose().last().pose().m32() + layer, draw);
    }

    private static void project(GuiGraphics g, SpatialPlane plane, float originX, float originY, float alpha,
                                Feature feature, boolean local, float layer, Runnable draw) {
        var original = RenderSystem.getProjectionMatrix();
        var sorting = RenderSystem.getVertexSorting();
        float previousAlpha = moduleAlpha, previousInfo = moduleInfo;
        boolean previousProjection = projecting;
        var color = RenderSystem.getShaderColor();
        float red = color[0], green = color[1], blue = color[2], savedAlpha = color[3];
        g.flush();
        projecting = true;
        moduleAlpha *= alpha;
        if (feature != null) moduleInfo *= ClientEvents.projection().text(feature);
        var previousDepth=depthMap;
        float oldX=HologramRenderer.originX, oldY=HologramRenderer.originY;
        float oldBasisX=basisX, oldBasisY=basisY, oldLeft=basisLeft, oldTop=basisTop;
        depthMap=plane.depthMap();
        HologramRenderer.originX=originX;
        HologramRenderer.originY=originY;
        basisX=basisY=1; basisLeft=basisTop=0;
        plane.remap(originX, originY, REMAP);
        if (local) {
            var pose = g.pose().last().pose();
            // 背包预览的外层缩放和平移同样适用于透视投影。
            basisX=pose.m00(); basisY=pose.m11(); basisLeft=pose.m30(); basisTop=pose.m31();
            BASIS.identity().m00(basisX).m11(basisY).m30(basisLeft).m31(basisTop);
            BASIS.mul(REMAP, PROJECTED).mul(BASIS.invertAffine(INVERSE));
            REMAP.set(PROJECTED);
        }
        // 原版另外在 ModelView 中平移整个 GUI；保持实际相机深度，避免斜视时左半边沉入网格。
        SpatialPlane.preserveLayer(REMAP,layer+RenderSystem.getModelViewMatrix().m32());
        PROJECTED.set(original).mul(REMAP);
        RenderSystem.setProjectionMatrix(PROJECTED, sorting);
        try {
            draw.run();
        } finally {
            try {
                g.flush();
            } finally {
                RenderSystem.setProjectionMatrix(original, sorting);
                RenderSystem.setShaderColor(red, green, blue, savedAlpha);
                projecting = previousProjection;
                depthMap=previousDepth;
                HologramRenderer.originX=oldX; HologramRenderer.originY=oldY;
                basisX=oldBasisX; basisY=oldBasisY; basisLeft=oldLeft; basisTop=oldTop;
                moduleAlpha = previousAlpha;
                moduleInfo = previousInfo;
            }
        }
    }

    public static void screen(GuiGraphics graphics, Panel panel, Runnable draw) {
        PoseStack pose = graphics.pose();
        boolean spatial = (panel.depth() != 0 || panel.pitch() != 0 || panel.yaw() != 0) && configured(Effect.DEPTH);
        pose.pushPose();
        try {
            pose.translate(panel.x(), panel.y(), 0);
            // HUD 已由外层相机平面旋转。内部只做局部布局，以免重复旋转或透视。
            if (!projecting) {
                if (panel.roll() != 0) pose.mulPose(Axis.ZP.rotationDegrees(panel.roll()));
                if (spatial) {
                    pose.mulPose(Axis.YP.rotationDegrees(panel.yaw()));
                    pose.mulPose(Axis.XP.rotationDegrees(panel.pitch()));
                }
            }
            float scale = panel.scale();
            if (!projecting && spatial) scale *= FOCAL_LENGTH / (FOCAL_LENGTH + Math.clamp(panel.depth() * panel.intensity(), -90, 320));
            pose.scale(scale, scale, 1);
            draw.run();
        } finally {
            pose.popPose();
        }
    }

    public static void frame(Minecraft client, boolean active) {
        long now = Util.getMillis();
        HologramPalette.frame(ClientEvents.projection(), now);
        if (previousFrame != 0 && active && !client.isPaused()) {
            float millis = Math.clamp(now - previousFrame, 1, 100);
            frameInterval += (millis - frameInterval) * .035f;
            if (!reducedEffects && frameInterval > 38 || reducedEffects && frameInterval < 25) {
                reducedEffects = !reducedEffects;
                if (now >= nextBudgetLog) {
                    nextBudgetLog = now + 4000;
                    com.mojang.logging.LogUtils.getLogger().debug("ARGlasses 渲染预算：装饰降级={}，帧间隔={}ms",
                            reducedEffects, Math.round(frameInterval));
                }
            }
        }
        previousFrame = now;
    }

    public static void lighting(float brightness, float yawDegrees, float pitchDegrees) {
        lighting(brightness, brightness, yawDegrees, pitchDegrees);
    }

    public static void lighting(float brightness, float background, float yawDegrees, float pitchDegrees) {
        ambient = brightness;
        backgroundLight = background;
    }

    public static float moduleAlpha() { return moduleAlpha; }
    public static float moduleInfo() { return moduleInfo; }
    public static int slotBudget(int configured) { return reducedEffects ? configured / 2 : configured; }

    public static boolean configured(Effect effect) { return settings().effect(effect); }

    public static void stroke(GuiGraphics g, float x, float y, float endX, float endY, float width, int tint, float glow) {
        float dx = endX - x, dy = endY - y;
        float length = (float)Math.hypot(dx, dy);
        if (length == 0 || (tint >>> 24) == 0) return;
        float nx = -.5f * dy / length, ny = .5f * dx / length;
        VertexConsumer vertices = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f matrix = g.pose().last().pose();
        int alpha = tint >>> 24;
        if (glow > 0 && configured(Effect.GLOW)) {
            lineQuad(vertices, matrix, x, y, endX, endY, nx * (width + 4), ny * (width + 4), color(tint, alpha * .10f * glow));
            lineQuad(vertices, matrix, x, y, endX, endY, nx * (width + 2), ny * (width + 2), color(tint, alpha * .26f * glow));
        }
        lineQuad(vertices, matrix, x, y, endX, endY, nx * width, ny * width, tint);
    }

    /** 用窄立体截面承载战术刻线，前缘仍在原来的瞄准坐标。 */
    public static void spatialStroke(GuiGraphics g,float x,float y,float ex,float ey,float width,int tint,float glow) {
        if (Math.abs(x-ex)<.001f || Math.abs(y-ey)<.001f) {
            float w=Math.max(width, Math.abs(x-ex)), h=Math.max(width, Math.abs(y-ey));
            int alpha=tint>>>24;
            solid(g,Math.min(x,ex)-(x==ex?width*.5f:0),Math.min(y,ey)-(y==ey?width*.5f:0),
                    w,h,0,2.5f,0,color(tint,alpha*.46f));
        }
        stroke(g,x,y,ex,ey,width,tint,glow);
    }

    /** 连接局部几何的两条深度边；投影前的中心线仍与槽位和关节重合。 */
    public static void linkStroke(GuiGraphics g,float x,float y,float ex,float ey,float width,int tint,float glow) {
        float dx=ex-x,dy=ey-y;
        float length=(float)Math.hypot(dx,dy);
        if(length<.001f || tint>>>24==0)return;
        float nx=-dy/length*width*.5f,ny=dx/length*width*.5f;
        float depth=lightGeometry()?1.15f:2.4f;
        var matrix=g.pose().last().pose();
        putCorner(matrix,0,x-nx,y-ny,depth);
        putCorner(matrix,1,ex-nx,ey-ny,depth);
        putCorner(matrix,2,ex+nx,ey+ny,depth);
        putCorner(matrix,3,x+nx,y+ny,depth);
        putCorner(matrix,4,x-nx,y-ny,0);
        putCorner(matrix,5,ex-nx,ey-ny,0);
        putCorner(matrix,6,ex+nx,ey+ny,0);
        putCorner(matrix,7,x+nx,y+ny,0);
        var vertices=g.bufferSource().getBuffer(RenderType.gui());
        int side=color(tint,(tint>>>24)*.32f);
        meshQuad(vertices,0,1,2,3,side);
        for(var wall:SIDE_ORDER){
            float area=(meshX[wall.b]-meshX[wall.a])*(meshY[wall.c]-meshY[wall.a])
                    -(meshY[wall.b]-meshY[wall.a])*(meshX[wall.c]-meshX[wall.a]);
            if(area<-.001f)meshQuad(vertices,wall.d,wall.c,wall.b,wall.a,side);
        }
        stroke(g,x,y,ex,ey,width,tint,glow);
    }

    private static void lineQuad(VertexConsumer vertices, Matrix4f matrix, float x, float y,
                                 float endX, float endY, float nx, float ny, int tint) {
        vertices.addVertex(matrix, x - nx, y - ny, 0).setColor(tint);
        vertices.addVertex(matrix, x + nx, y + ny, 0).setColor(tint);
        vertices.addVertex(matrix, endX + nx, endY + ny, 0).setColor(tint);
        vertices.addVertex(matrix, endX - nx, endY - ny, 0).setColor(tint);
    }

    /** 只有装甲皮肤添加实体切角与内线，已有交互边界使用同一矩形。 */
    public static void armorCorners(GuiGraphics g,HudStyle.Part part,int x,int y,int w,int h) {
        if (settings().skin(part)!=HudStyle.ARMOR || w<16 || h<12) return;
        int ink=0xc381e3f1, dim=0x7151aabf;
        for (int i=0;i<4;++i) {
            int left=(i&1)==0?x:x+w, top=i<2?y:y+h;
            int dx=(i&1)==0?1:-1,dy=i<2?1:-1;
            stroke(g,left,top,left+15*dx,top,1.45f,ink,.22f);
            stroke(g,left,top,left,top+10*dy,1.35f,ink,.18f);
            stroke(g,left+2*dx,top+2*dy,left+8*dx,top+2*dy,.7f,dim,0);
        }
    }

    public static void surface(GuiGraphics g, int x, int y, int width, int height, int tint, float opacity,
                               float glass, float glow, float scan, int seed) {
        surface(g,x,y,width,height,tint,opacity,glass,glow,scan,seed,HudStyle.Part.HUD);
    }

    public static void surface(GuiGraphics g, int x, int y, int width, int height, int tint, float opacity,
                               float glass, float glow, float scan, int seed, HudStyle.Part part) {
        if (width < 2 || height < 2 || opacity <= 0) return;
        var settings = settings();
        opacity *= HologramPalette.opacity();
        glow *= HologramPalette.glow();
        int decoration = slotBudget(settings.slotBudget());
        float power = settings.intensity * ClientEvents.projectionGain();
        float strength = power * opacity * settings.lightLines * ambient;
        boolean pure = settings.skin(part) == HudStyle.PURE;
        int right = x + width, bottom = y + height;
        int rear = color(0x061525, 255 * settings.panelBackground * (pure ? .34f : 1f) *
                (settings.effect(Effect.GLASS) ? .72f + .28f * glass : 1) * opacity * backgroundLight);
        int side = color(tint, 126 * opacity * (pure ? .16f : .55f + .45f * settings.lightLines));
        cavity(g,x,y,width,height,1,Math.min(10,5+height*.12f),Math.min(2.1f,height*.13f),
                rear,color(side,(side>>>24)*(pure ? .18f : .54f)),0,0,0);
        VertexConsumer vertices = g.bufferSource().getBuffer(RenderType.gui());
        var content=g.pose().last().pose();
        // 材质、发光和原版字体采用不同深度。斜视时玻璃面不会和同高文字争夺深度。
        Matrix4f matrix=COATING.set(content).m32(content.m32()-3);
        Matrix4f glowLayer=AURA.set(content).m32(content.m32()-1.4f);
        if (settings.effect(Effect.GLASS) && glass > 0) {
            gradient(vertices, matrix, x + 1, y + 1, right - 1, bottom - 1, color(tint, 25 * glass * strength), 0x00000000);
        }
        int frame = color(tint, 255 * settings.panelBorder * opacity * ambient * (pure ? 0f : 1f));
        rect(vertices, matrix, x, y, right, y + 1, frame);
        rect(vertices, matrix, x, bottom - 1, right, bottom, frame);
        int edge = Math.min(8, height / 2);
        if (!pure) {
            rect(vertices, matrix, x, y + 1, x + 1, y + edge, frame);
            rect(vertices, matrix, x, bottom - edge, x + 1, bottom - 1, frame);
            rect(vertices, matrix, right - 1, y + 1, right, y + edge, frame);
            rect(vertices, matrix, right - 1, bottom - edge, right, bottom - 1, frame);
        }
        if (!pure && settings.effect(Effect.GLOW) && glow > 0) {
            if (decoration >= 6 && !lightGeometry() && width > 5 && height > 4) {
                // 两条低强度过渡带提供柔光，主体边框继续独立控制。
                rect(vertices, glowLayer, x + 2, y + 1, right - 2, y + 2, color(tint, 37 * glow * strength));
                rect(vertices, glowLayer, x + 3, y + 2, right - 3, y + 3, color(tint, 16 * glow * strength));
            }
            int length = Math.clamp(width / 5, 1, 20);
            rect(vertices, glowLayer, x, y, x + length, y + 1, color(tint, 212 * glow * strength));
            rect(vertices, glowLayer, right - length, bottom - 1, right, bottom, color(tint, 180 * glow * strength));
        }
        long now = HologramPalette.animationMillis();
        if (settings.effect(Effect.SCAN) && scan > 0) {
            int row = y + 1 + Math.floorMod(now / 33 + seed, Math.max(1, height - 2));
            rect(vertices, matrix, x + 1, row, right - 1, row + 1, color(tint, 37 * scan * strength));
        }
        if (settings.effect(Effect.SWEEP) && glow > 0) {
            int band = x + Math.floorMod(now / 16 + 7L * seed, Math.max(1, width - 3));
            rect(vertices, matrix, band, y, band + 3, y + 1, color(tint, 166 * glow * strength));
        }
        if (settings.effect(Effect.NOISE) && decoration >= 6) {
            int px = x + 1 + Math.floorMod(now / 191 + 17L * seed, Math.max(1, width - 2));
            int py = y + 1 + Math.floorMod(now / 137 + 11L * seed, Math.max(1, height - 2));
            rect(vertices, matrix, px, py, px + 1, py + 1, color(tint, 74 * strength));
        }
        g.flush();
    }

    private static void rect(VertexConsumer consumer, Matrix4f matrix, int x, int y, int right, int bottom, int color) {
        gradient(consumer, matrix, x, y, right, bottom, color, color);
    }

    private static void gradient(VertexConsumer consumer, Matrix4f matrix, int x, int y, int right, int bottom,
                                 int upper, int lower) {
        if (right <= x || bottom <= y || ((upper | lower) >>> 24) == 0) return;
        consumer.addVertex(matrix, right, y, 0).setColor(upper);
        consumer.addVertex(matrix, x, y, 0).setColor(upper);
        consumer.addVertex(matrix, x, bottom, 0).setColor(lower);
        consumer.addVertex(matrix, right, bottom, 0).setColor(lower);
    }

    /**
     * 连接前后平面的四个真实侧壁。网格沿相机法向投影，同时用 GUI 深度表达遮挡。
     * 字体与原版物品含大量内部 Z 层，不能把它们误当几何长度；只有这里的顶点进入法向投影。
     */
    public static void solid(GuiGraphics g, float x, float y, float width, float height,
                             float front, float depth, int backColor, int sideColor) {
        if (width <= 0 || height <= 0 || ((backColor | sideColor) >>> 24) == 0) return;
        var matrix=g.pose().last().pose();
        float factor=thickness * (lightGeometry() ? .64f : 1);
        float far=front + depth * factor;
        if (far <= front) return;
        putCorner(matrix, 0,x,y,far); putCorner(matrix, 1,x+width,y,far);
        putCorner(matrix, 2,x+width,y+height,far); putCorner(matrix, 3,x,y+height,far);
        putCorner(matrix, 4,x,y,front); putCorner(matrix, 5,x+width,y,front);
        putCorner(matrix, 6,x+width,y+height,front); putCorner(matrix, 7,x,y+height,front);
        VertexConsumer vertices=g.bufferSource().getBuffer(RenderType.gui());
        meshQuad(vertices,0,1,2,3,backColor);
        // 可见侧壁由投影后的顶点绕序决定。透明角部不会因重复画背面加亮。
        for (var face : SIDE_ORDER) {
            float area=(meshX[face.b]-meshX[face.a])*(meshY[face.c]-meshY[face.a])
                    -(meshY[face.b]-meshY[face.a])*(meshX[face.c]-meshX[face.a]);
            if (area < -.001f) meshQuad(vertices,face.d,face.c,face.b,face.a,sideColor);
        }
    }

    /**
     * 共享空腔材质：内收后板、四个斜面、悬浮内沿、前框及独立柔光。
     * 向内收缩的壁面在相机正对面板时仍有可见面积。前框的缺口可容纳跨框文字。
     * 所有面片写入同一 GUI 材质批次，以远到近提交。世界和镜内深度缓冲不参与。
     */
    public static void cavity(GuiGraphics g,float x,float y,float w,float h,float front,float depth,float bevel,
                              int back,int side,int rim,float glow,float notch) {
        if (w<=2 || h<=2 || ((back|side|rim)>>>24)==0) return;
        boolean light=lightGeometry();
        var matrix=g.pose().last().pose();
        var vertices=g.bufferSource().getBuffer(RenderType.gui());
        float far=front+depth*thickness*(light?.69f:1)*(.38f+.62f*surfaceOpening);
        float right=x+w, bottom=y+h;
        // 深色背板收进斜壁内，动画像素宽度保持稳定。轻量档仍绘制实际法向深度。
        float inset=Math.min(bevel*(light?.88f:1.16f), Math.min(w,h)*.30f);
        putCorner(matrix,0,x+inset,y+inset,far); putCorner(matrix,1,right-inset,y+inset,far);
        putCorner(matrix,2,right-inset,bottom-inset,far); putCorner(matrix,3,x+inset,bottom-inset,far);
        putCorner(matrix,4,x,y,front); putCorner(matrix,5,right,y,front);
        putCorner(matrix,6,right,bottom,front); putCorner(matrix,7,x,bottom,front);
        meshQuad(vertices,0,1,2,3,back);
        for (var face:SIDE_ORDER) {
            float area=(meshX[face.b]-meshX[face.a])*(meshY[face.c]-meshY[face.a])
                    -(meshY[face.b]-meshY[face.a])*(meshX[face.c]-meshX[face.a]);
            if (Math.abs(area) <= .001f) continue;
            float lightFace = switch (face) {
                case TOP -> .76f; case LEFT -> .9f; case RIGHT -> 1.22f; case BOTTOM -> 1.48f;
            };
            int wall = color(side, (side >>> 24) * lightFace * (.38f+.62f*surfaceOpening));
            if (area < 0) meshQuad(vertices,face.d,face.c,face.b,face.a,wall);
            else meshQuad(vertices,face.a,face.b,face.c,face.d,wall);
        }
        if(!light && w>=14 && h>=8) {
            // 内沿缩入空腔，和文字所在的平面保持安全深度差。
            // 内沿与背板采用独立截面。缺口格保留上框干净的字形空间。
            float middleDepth = front + (far-front)*.53f;
            float step = inset * .59f;
            float inner = bottom-step;
            flat(vertices,matrix,x+step,inner-.75f,right-step,inner,middleDepth,color(rim,(rim>>>24)*.44f));
            flat(vertices,matrix,right-step-.7f,y+step,right-step,inner-.75f,middleDepth,color(rim,(rim>>>24)*.28f));
            if (notch==0 && h>=16) {
                flat(vertices,matrix,x+step,y+step,right-step,y+step+.55f,middleDepth,color(rim,(rim>>>24)*.27f));
                // 边缘阶梯采用另一个法向截面，内容区与跨边框字形仍各自独立。
                float innerDepth=front+(far-front)*.77f;
                float innerStep=inset*.79f;
                flat(vertices,matrix,x+innerStep,y+innerStep,x+innerStep+.55f,bottom-innerStep,
                        innerDepth,color(rim,(rim>>>24)*.27f));
            }
        }
        // 超载只重画短装饰边，避免重复提交文字、物品或摄像头纹理。
        if (materialMotion.surge() > .12f && !light && (rim >>> 24) > 0) {
            float sx = materialMotion.splitX() * 1.4f, sy = materialMotion.splitY() * 1.4f;
            int ghost = (int)((rim >>> 24) * materialMotion.surge() * .62f) << 24 | 0x4edcff;
            rail(vertices,matrix,x+sx,y+sy,right+sx,y+sy+.7f,front+2,ghost);
            rail(vertices,matrix,x+sx,bottom+sy-.7f,right+sx,bottom+sy,front+2,ghost);
        }
        float middle=x+w*.5f;
        float gap=Math.clamp(notch,0,w*.5f-.2f);
        float edge=Math.min(.9f,Math.min(w,h)*.14f);
        rail(vertices,matrix,x,y,middle-gap,y+edge,front,rim);
        rail(vertices,matrix,middle+gap,y,right,y+edge,front,rim);
        rail(vertices,matrix,x,bottom-edge,right,bottom,front,rim);
        rail(vertices,matrix,x,y+edge,x+edge,bottom-edge,front,rim);
        rail(vertices,matrix,right-edge,y+edge,right,bottom-edge,front,rim);
        if (!light && glow>0 && surfaceOpening>.45f && configured(Effect.GLOW)) {
            int soft=color(rim,(rim>>>24)*Math.min(.34f,glow*.27f));
            float span=Math.min(w*.28f,18);
            rail(vertices,matrix,x,y-edge,Math.min(x+span,middle-gap),y,front-.35f,soft);
            rail(vertices,matrix,right-span,bottom,right,bottom+edge,front-.35f,soft);
        }
    }

    /** 背包的格子装饰以同材质批量提交，不强制清空字体或物品缓冲。 */
    private static void rail(VertexConsumer vertices,Matrix4f matrix,float x,float y,float right,float bottom,
                             float z,int rgba) {
        if(z==0) {
            if (right<=x || bottom<=y || (rgba>>>24)==0) return;
            vertices.addVertex(matrix,right,y,0).setColor(rgba);
            vertices.addVertex(matrix,x,y,0).setColor(rgba);
            vertices.addVertex(matrix,x,bottom,0).setColor(rgba);
            vertices.addVertex(matrix,right,bottom,0).setColor(rgba);
        } else flat(vertices,matrix,x,y,right,bottom,z,rgba);
    }

    private static void flat(VertexConsumer vertices,Matrix4f matrix,float x,float y,float right,float bottom,
                             float z,int rgba) {
        if (right<=x || bottom<=y || (rgba>>>24)==0) return;
        putCorner(matrix,0,x,y,z); putCorner(matrix,1,right,y,z);
        putCorner(matrix,2,right,bottom,z); putCorner(matrix,3,x,bottom,z);
        meshQuad(vertices,0,1,2,3,rgba);
    }

    /** 能量与上一层的背景分离，前表面高光保持细窄。 */
    public static void energy(GuiGraphics g, int x, int y, int width, int height, int tint) {
        if (width < 1 || height < 1) return;
        int alpha=tint >>> 24;
        solid(g,x,y,width,height,1.1f,2.4f,color(tint,alpha*.68f),color(tint,alpha*.92f));
        // 能量前缘占据独立的深度；沿轮廓保留少量亮边用于小尺寸 HUD。
        var matrix=g.pose().last().pose();
        putCorner(matrix,0,x,y,1.1f);
        putCorner(matrix,1,x+width,y,1.1f);
        putCorner(matrix,2,x+width,y+height,1.1f);
        putCorner(matrix,3,x,y+height,1.1f);
        meshQuad(g.bufferSource().getBuffer(RenderType.gui()),0,1,2,3,color(tint,alpha*.86f));
        g.fill(x,y,x+width,y+1,color(tint,alpha*.61f));
    }

    /** 为原版物品绘制应用与凸起格面相同的法向对齐变换。 */
    public static void itemDepth(PoseStack pose, float depth) {
        if (depthMap == null || depth == 0) return;
        float f = depthMap.factor(depth);
        pose.translate(originX*(1-f)+depth*depthMap.shiftX()*f, originY*(1-f)+depth*depthMap.shiftY()*f, -depth);
        pose.scale(f, f, 1);
    }

    public static float adaptiveGlow() { return Math.clamp(ambient, .4f, 1.15f); }

    private static void putCorner(Matrix4f matrix,int i,float x,float y,float depth) {
        float px=matrix.m00()*x+matrix.m10()*y+matrix.m30();
        float py=matrix.m01()*x+matrix.m11()*y+matrix.m31();
        if (depthMap != null && depth != 0) {
            float sx=(px-basisLeft)/basisX-originX, sy=(py-basisTop)/basisY-originY;
            float factor=depthMap.factor(depth);
            px=((sx+depth*depthMap.shiftX())*factor+originX)*basisX+basisLeft;
            py=((sy+depth*depthMap.shiftY())*factor+originY)*basisY+basisTop;
        } else if (depthMap == null) {
            // 未由相机组件调度的容器入口仍使用同一几何，仅以固定斜视补足视觉深度。
            px += matrix.m00() * depth * .41f;
            py -= matrix.m11() * depth * .30f;
        }
        meshX[i]=px; meshY[i]=py;
        meshZ[i]=matrix.m02()*x+matrix.m12()*y+matrix.m32()-depth;
    }

    private static void meshQuad(VertexConsumer vertices,int a,int b,int c,int d,int rgba) {
        if ((rgba >>> 24) == 0) return;
        meshVertex(vertices,b,rgba); meshVertex(vertices,a,rgba);
        meshVertex(vertices,d,rgba); meshVertex(vertices,c,rgba);
    }

    private static void meshVertex(VertexConsumer vertices,int i,int rgba) {
        vertices.addVertex(meshX[i],meshY[i],meshZ[i]).setColor(rgba);
    }

    private static int color(int rgb, float alpha) {
        return Math.clamp(Math.round(alpha), 0, 255) << 24 | rgb & 0xffffff;
    }

    public static void world(PoseStack pose, Camera camera, Vec3 position, float size, Runnable draw) {
        world(pose, camera, position, size, null, draw);
    }

    public static void world(PoseStack pose, Camera camera, Vec3 position, float size, Panel style, Runnable draw) {
        Vec3 relative = position.subtract(camera.getPosition());
        pose.pushPose();
        try {
            pose.translate(relative.x, relative.y, relative.z);
            pose.mulPose(camera.rotation());
            if (style != null) {
                if (style.roll() != 0) pose.mulPose(Axis.ZP.rotationDegrees(-style.roll()));
                if (configured(Effect.DEPTH)) {
                    if (style.depth() != 0) pose.translate(0, 0, -style.depth() * 0.004 * style.intensity());
                    if (style.yaw() != 0) pose.mulPose(Axis.YP.rotationDegrees(style.yaw()));
                    if (style.pitch() != 0) pose.mulPose(Axis.XP.rotationDegrees(-style.pitch()));
                }
            }
            pose.scale(size, -size, size);
            draw.run();
        } finally {
            pose.popPose();
        }
    }
}
