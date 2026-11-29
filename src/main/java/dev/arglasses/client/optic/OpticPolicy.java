package dev.arglasses.client.optic;

import java.util.List;

/** 只使用适配器确认的呈现方式和可视区域，放大倍率本身不决定遮挡。 */
public final class OpticPolicy {
    public enum Mode { NORMAL, IRON, RED_DOT, HOLOGRAPHIC, SMALL_OPTIC, LOCAL_OPTIC,
        FULL_SCOPE, HIGH_POWER, VEHICLE_DRIVER, VEHICLE_GUNNER, TANK_OBSERVER, SPYGLASS, EXTERNAL }

    /** 归一化 GUI 坐标；左上为原点。 */
    public record Rect(float left, float top, float right, float bottom) {
        public Rect {
            if (!(Float.isFinite(left) && Float.isFinite(top) && Float.isFinite(right)
                    && Float.isFinite(bottom) && left <= right && top <= bottom))
                throw new IllegalArgumentException("Invalid optic bounds");
        }

        public Rect screen() {
            return new Rect(Math.clamp(left, 0, 1), Math.clamp(top, 0, 1), Math.clamp(right, 0, 1), Math.clamp(bottom, 0, 1));
        }

        public float area() { return (right - left) * (bottom - top); }
    }

    /** 局部遮挡是宿主前景的实际边界；孔径矩形必须完全位于有效镜内区域。 */
    public record View(Mode mode, Rect covered, Rect aperture, boolean nativeFireControl) {
        public static final View NORMAL = new View(Mode.NORMAL, null, null, false);

        public boolean full() {
            return switch (mode) {
                case FULL_SCOPE, HIGH_POWER, TANK_OBSERVER, SPYGLASS -> true;
                case EXTERNAL -> covered != null && covered.screen().area() >= .8f;
                default -> false;
            };
        }
    }

    private static final Rect SCREEN = new Rect(0, 0, 1, 1);
    private OpticPolicy() {}

    /** 将遮挡补集拆成互不重叠的至多四个矩形，各层只提交自己的可见范围。 */
    public static List<Rect> outside(Rect covered) {
        if (covered == null || covered.screen().area() == 0) return List.of(SCREEN);
        Rect b = covered.screen();
        return List.of(new Rect(0, 0, 1, b.top), new Rect(0, b.bottom, 1, 1),
                        new Rect(0, b.top, b.left, b.bottom), new Rect(b.right, b.top, 1, b.bottom))
                .stream().filter(r -> r.area() > 0).toList();
    }
}
