package dev.arglasses.compat;

import java.lang.reflect.Field;

/** 读取已核对的独立瞄具宿主通道。只观察状态，由宿主管理镜片遮罩和最终合成。 */
public final class PipCapture {
    private record Access(Field active, Field shaders, Field supplementary) {}
    private static final Access ACCESS = find();
    private static boolean failed;

    private PipCapture() {}

    private static Access find() {
        if (!OptionalHosts.lensZoom()) return null;
        try {
            var state = Class.forName("com.i50208.taczpip.client.LensZoomState", false, PipCapture.class.getClassLoader());
            return new Access(state.getField("capturingWorld"),state.getField("shaderOnThisFrame"),
                    state.getField("supplementDrawing"));
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }

    public static boolean available() { return ACCESS!=null && !failed; }

    public enum Pass { WORLD, LENS, UNSUPPORTED }

    /** 宿主会暂时把 Minecraft 的主目标换成镜内目标，判断通道不能仅比较该对象。 */
    public static Pass pass() {
        if (ACCESS == null || failed) return Pass.WORLD;
        try {
            if (!ACCESS.active.getBoolean(null)) return Pass.WORLD;
            if (ACCESS.shaders.getBoolean(null) || ACCESS.supplementary.getBoolean(null)) return Pass.UNSUPPORTED;
            return Pass.LENS;
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            failed = true;
            return Pass.UNSUPPORTED;
        }
    }
}
