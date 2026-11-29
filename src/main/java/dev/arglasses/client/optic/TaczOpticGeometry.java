package dev.arglasses.client.optic;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.arglasses.client.optic.OpticPolicy.Mode;
import dev.arglasses.client.optic.OpticPolicy.Rect;
import dev.arglasses.client.optic.OpticPolicy.View;
import dev.arglasses.display.WeaponReadout;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** 从 TaCZ 实际眼片几何推导安全绘制区域。作为普通客户端类供可选注入调用。 */
public final class TaczOpticGeometry {
    private static boolean reportedFailure;

    private TaczOpticGeometry() {}

    public static boolean ads() {
        var mc = Minecraft.getInstance();
        return mc.player != null && mc.options.getCameraType().isFirstPerson()
                && WeaponReadout.taczReticle(mc.player) == WeaponReadout.Reticle.ADS
                && !dev.arglasses.client.camera.ReconCameraRenderer.capturing();
    }

    public static void observe(float x, float y, float radius, Consumer<VertexConsumer> ocular) {
        if (!ads() || radius <= 0 || !Float.isFinite(radius)) return;
        Matrix4f projection = RenderSystem.getProjectionMatrix();
        Bounds bounds = new Bounds(new Matrix4f(projection).mul(RenderSystem.getModelViewMatrix()));
        try {
            ocular.accept(bounds);
        } catch (RuntimeException | LinkageError failure) {
            if (!reportedFailure) {
                reportedFailure = true;
                com.mojang.logging.LogUtils.getLogger().warn("ARGlasses could not inspect the TaCZ scope", failure);
            }
            return;
        }
        Rect frame = bounds.rect();
        if (frame == null) return;
        // 圆形眼盒须完全位于眼片内，辅助只使用两者交集内的矩形。
        var center = new Vector4f(x, y, -90, 1).mul(projection);
        var corner = new Vector4f(x + radius * .55f, y + radius * .55f, -90, 1).mul(projection);
        Rect aperture = null;
        if (center.w > 0 && corner.w > 0) {
            float cx = .5f + .5f * center.x / center.w, cy = .5f - .5f * center.y / center.w;
            float dx = Math.abs(.5f + .5f * corner.x / corner.w - cx);
            float dy = Math.abs(.5f - .5f * corner.y / corner.w - cy);
            float l = Math.max(frame.left() + .025f, cx - dx);
            float r = Math.min(frame.right() - .025f, cx + dx);
            float t = Math.max(frame.top() + .025f, cy - dy);
            float b = Math.min(frame.bottom() - .025f, cy + dy);
            if (l < r && t < b) aperture = new Rect(l, t, r, b).screen();
        }
        boolean full = frame.screen().area() >= .72f
                || frame.top() <= .015f && frame.bottom() >= .985f && frame.right() - frame.left() >= .5f;
        OpticHud.observe(new View(full ? Mode.FULL_SCOPE : Mode.LOCAL_OPTIC, frame, aperture, false));
    }

    /** 回调只提供顶点，本类不提交绘制、不读取 GPU 像素。 */
    private static final class Bounds implements VertexConsumer {
        private final Matrix4f matrix;
        private final Vector4f point = new Vector4f();
        private float left = Float.POSITIVE_INFINITY, top = left, right = -left, bottom = -left;
        private boolean invalid;
        private Bounds(Matrix4f matrix) { this.matrix = matrix; }

        Rect rect() {
            return !invalid && left < right && top < bottom ? new Rect(left, top, right, bottom) : null;
        }

        @Override public VertexConsumer addVertex(float x, float y, float z) {
            point.set(x, y, z, 1).mul(matrix);
            if (!(point.w > .0001f) || !Float.isFinite(point.x) || !Float.isFinite(point.y)) invalid = true;
            else {
                float u = .5f + .5f * point.x / point.w, v = .5f - .5f * point.y / point.w;
                if (!Float.isFinite(u) || !Float.isFinite(v)) invalid = true;
                else {
                    left = Math.min(left, u); right = Math.max(right, u);
                    top = Math.min(top, v); bottom = Math.max(bottom, v);
                }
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
