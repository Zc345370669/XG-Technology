package dev.arglasses.compat;

import org.joml.Matrix4fc;

/** 动画矩阵 -> 有限且可逆性检查 -> 附着或同人物空间的眼高估计。 */
public final class YsmMount {
    private YsmMount() {}

    public static boolean usable(Matrix4fc matrix) {
        float determinant = matrix.determinant3x3();
        return matrix.isFinite() && Float.isFinite(determinant) && Math.abs(determinant) > 0.000001f;
    }

    public static float headHeight(float eyeHeight) {
        return Float.isFinite(eyeHeight) ? Math.clamp(eyeHeight - .16f, .25f, 3) : 1.46f;
    }

    public static float safeAngle(float angle) {
        return Float.isFinite(angle) ? Math.clamp(angle, -180, 180) : 0;
    }
}
