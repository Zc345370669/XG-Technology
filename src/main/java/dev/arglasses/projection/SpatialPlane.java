package dev.arglasses.projection;

import org.joml.Matrix4f;

/**
 * 【模块关系】布局或动画 -> 空间平面 -> GPU 投影 / 鼠标射线
 * 存储相机相对平面的齐次坐标系。Minecraft GUI 的 Z 附着层级单独保留，
 * 因此原版物品图标和文字内部的绘制层不会改变平面的透视。
 */
public record SpatialPlane(float x, float y, float a, float b, float c, float d, float u, float v, float normalX, float normalY, float normalW) {
    public SpatialPlane(float x, float y, float a, float b, float c, float d, float u, float v) {
        this(x, y, a, b, c, d, u, v, 0, 0, 1f / 375);
    }
    public record Point(float x, float y) {}

    /** 将绕三轴旋转后的局部平面投到距离 focal 的成像平面。 */
    public static SpatialPlane create(float x, float y, float depth, float scale, float pitch, float yaw,
                                      float roll, float focal, float extent) {
        float distance = Math.max(focal * .42f, focal + depth);
        // Rz × Ry × Rx 的三列给出两个面内方向和法向，避免每个模块创建临时矩阵。
        float p = radians(pitch), yv = radians(yaw), r = radians(roll);
        float cp = (float)Math.cos(p), sp = (float)Math.sin(p);
        float cy = (float)Math.cos(yv), sy = (float)Math.sin(yv);
        float cr = (float)Math.cos(r), sr = (float)Math.sin(r);
        float shrink = focal / distance * scale;
        float slope = Math.min(scale / distance, .38f / Math.max(1, extent));
        return new SpatialPlane(x, y, cr * cy * shrink, (cr * sy * sp - sr * cp) * shrink,
                sr * cy * shrink, (sr * sy * sp + cr * cp) * shrink, -sy * slope, cy * sp * slope,
                (cr * sy * cp + sr * sp) * shrink, (sr * sy * cp - cr * sp) * shrink, cy * cp * slope);
    }

    /** 零透视为正交观察，三维旋转与实际侧壁仍然存在。 */
    public SpatialPlane perspective(float strength) {
        float value=Math.clamp(strength,0,1.4f);
        if (value==1) return this;
        return new SpatialPlane(x,y,a,b,c,d,u*value,v*value,normalX,normalY,normalW*value);
    }

    public SpatialPlane move(float dx, float dy) { return new SpatialPlane(x + dx, y + dy, a, b, c, d, u, v, normalX, normalY, normalW); }

    /** 把以父平面坐标表示的立体子面接入同一齐次投影，旋转轴沿局部 Y。 */
    public SpatialPlane localFace(float ox, float oz, float ax, float az) {
        float w = 1 + u * ox + normalW * oz;
        float sx = (a * ox + normalX * oz) / w, sy = (c * ox + normalY * oz) / w;
        float horizontal = (u * ax + normalW * az) / w, vertical = v / w;
        float depth = (-u * az + normalW * ax) / w;
        return new SpatialPlane(x + sx, y + sy,
                (a * ax + normalX * az) / w - sx * horizontal, b / w - sx * vertical,
                (c * ax + normalY * az) / w - sy * horizontal, d / w - sy * vertical,
                horizontal, vertical, (-a * az + normalX * ax) / w - sx * depth,
                (-c * az + normalY * ax) / w - sy * depth, depth);
    }

    /** 以投影后的前后八角为边界；保持比例，也保留原局部坐标供反投影使用。 */
    public SpatialPlane fit(float halfWidth, float halfHeight, float depth, float width, float height,
                            float inset, org.joml.Vector2f scratch) {
        return fitBounds(-halfWidth, -halfHeight, halfWidth, halfHeight, depth, width, height, inset, scratch);
    }

    public SpatialPlane fitBounds(float x0, float y0, float x1, float y1, float depth, float width, float height,
                                  float inset, org.joml.Vector2f scratch) {
        float left = Float.POSITIVE_INFINITY, top = left, right = -left, bottom = -left;
        for (int corner = 0; corner < 8; corner++) {
            projectInto((corner & 1) == 0 ? x0 : x1,
                    (corner & 2) == 0 ? y0 : y1, (corner & 4) == 0 ? 0 : depth, scratch);
            if (!Float.isFinite(scratch.x) || !Float.isFinite(scratch.y)) return this;
            left = Math.min(left, scratch.x);
            top = Math.min(top, scratch.y);
            right = Math.max(right, scratch.x);
            bottom = Math.max(bottom, scratch.y);
        }
        float scale = Math.min(1, Math.min(Math.max(1, width - 2 * inset) / Math.max(1, right - left),
                Math.max(1, height - 2 * inset) / Math.max(1, bottom - top)));
        float dx = Math.clamp(0, inset - (x + (left - x) * scale),
                Math.max(inset - (x + (left - x) * scale), width - inset - (x + (right - x) * scale)));
        float dy = Math.clamp(0, inset - (y + (top - y) * scale),
                Math.max(inset - (y + (top - y) * scale), height - inset - (y + (bottom - y) * scale)));
        if (scale == 1 && dx == 0 && dy == 0) return this;
        return new SpatialPlane(x + dx, y + dy, a * scale, b * scale, c * scale, d * scale,
                u, v, normalX * scale, normalY * scale, normalW);
    }

    public Point project(double lx, double ly) {
        return project(lx, ly, 0);
    }

    /** 沿同一相机空间法向移动顶点。Z 为正表示远离观察者。 */
    public Point project(double lx, double ly, double z) {
        var target = new org.joml.Vector2f();
        projectInto(lx, ly, z, target);
        return new Point(target.x, target.y);
    }

    public void projectInto(double lx, double ly, double z, org.joml.Vector2f target) {
        double w = 1 + u * lx + v * ly + normalW * z;
        if (w <= .01) {
            target.set(Float.NaN, Float.NaN);
            return;
        }
        target.set((float)(x + (a * lx + b * ly + normalX * z) / w),
                (float)(y + (c * lx + d * ly + normalY * z) / w));
    }

    /** 反投影射线与模块平面求交。对退化或背面的投影返回非有限坐标。 */
    public Point intersect(double sx, double sy) {
        var result = intersect(sx, sy, new org.joml.Vector2f());
        return new Point(result.x, result.y);
    }

    /** 高频鼠标查询将结果写入调用方复用的向量。 */
    public org.joml.Vector2f intersect(double sx, double sy, org.joml.Vector2f target) {
        return intersect(sx, sy, 0, target);
    }

    /** 使用与 projectInto 相同的法向深度反解，不扩大交互矩形。 */
    public org.joml.Vector2f intersect(double sx, double sy, double depth, org.joml.Vector2f target) {
        double dx = sx - x, dy = sy - y;
        double aa = a - dx * u, bb = b - dx * v, cc = c - dy * u, dd = d - dy * v;
        double det = aa * dd - bb * cc;
        if (Math.abs(det) < 1e-6 || !Double.isFinite(det)) return target.set(Float.NaN, Float.NaN);
        double w0 = 1 + normalW * depth;
        double rx = dx*w0 - normalX*depth, ry = dy*w0 - normalY*depth;
        double lx = (dd * rx - bb * ry) / det, ly = (aa * ry - cc * rx) / det;
        if (w0 + u * lx + v * ly <= .01 || !Double.isFinite(lx) || !Double.isFinite(ly))
            return target.set(Float.NaN, Float.NaN);
        return target.set((float)lx, (float)ly);
    }

    /** 把法向深度映成前平面的等效输入，只需一次线性缩放，无须逐顶点解逆矩阵。 */
    record DepthMap(float shiftX, float shiftY, float contraction) {
        float factor(float z) {
            return 1 / Math.max(.04f, 1 + z * contraction);
        }
    }

    DepthMap depthMap() {
        float det=a*d-b*c;
        if (!Float.isFinite(det) || Math.abs(det)<1e-6f) return new DepthMap(0,0,0);
        float nx=(d*normalX-b*normalY)/det;
        float ny=(a*normalY-c*normalX)/det;
        return new DepthMap(nx,ny,normalW-u*nx-v*ny);
    }

    /** GUI 坐标先移到平面的局部原点，再施加同一套透视系数。 */
    Matrix4f remap(float originX, float originY, Matrix4f destination) {
        return destination.identity()
                .m00(a + x * u).m10(b + x * v).m01(c + y * u).m11(d + y * v)
                .m03(u).m13(v).m30(x).m31(y).translate(-originX, -originY, 0);
    }

    /** 齐次除法后，参考面仍在原版渲染器的相机空间深度，侧壁仍保留局部深度偏移。 */
    static Matrix4f preserveLayer(Matrix4f remap, float cameraLayer) {
        return remap.m02(cameraLayer * remap.m03())
                .m12(cameraLayer * remap.m13())
                .m32(cameraLayer * (remap.m33() - 1));
    }

    private static float radians(float degrees) { return (float)Math.toRadians(degrees); }
}
