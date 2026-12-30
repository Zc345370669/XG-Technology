package dev.arglasses.ui.backpack;

import dev.arglasses.projection.SpatialPlane;

/** 将工作台外壳上的每个面旋转到同一立体坐标系，再交给全息投影器。 */
public final class CraftBlockProjection {
    public record Face(SpatialPlane plane, int width) {
        public boolean visible() { return plane.a() * plane.d() - plane.b() * plane.c() > .0001f; }
    }

    private CraftBlockProjection() {}

    public static Face face(SpatialPlane parent, int width, float progress, int index) {
        int depth = Math.clamp(width / 4, 14, 30);
        double turn = progress * Math.PI + index * Math.PI / 2;
        float cos = (float)Math.cos(turn), sin = (float)Math.sin(turn);
        boolean operation = (index & 1) == 0;
        int faceWidth = operation ? width : depth;
        float radius = operation ? depth * .5f : width * .5f;
        // 上左坐标由旋转后的面中心退半个面宽得到；相邻面共用真实边缘。
        float x = width * .5f - sin * radius - cos * faceWidth * .5f;
        float z = depth * .5f - cos * radius + sin * faceWidth * .5f;
        return new Face(parent.localFace(x, z, cos, -sin), faceWidth);
    }
}
