package dev.arglasses.compat;

import dev.arglasses.projection.YsmFit;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import org.joml.Vector3f;

/** 将有明确双眼定位点的 YSM 模型绑定到镜片中心。没有可信定位时沿用头部校准。 */
final class YsmEyeMount {
    private static final String ROOT = "com.elfmcys.yesstevemodel.";
    // 渲染线程读取。缓存只持有数值，模型切换和资源重载可自然回收旧条目。
    private static final Map<Object, Optional<Anchor>> ANCHORS = new WeakHashMap<>();

    private YsmEyeMount() {}

    static YsmFit fit(Object model, List<?> head, YsmFit base) {
        if (head == null || head.isEmpty() || Access.INSTANCE == null) return YsmMount.lowerDefault(base);
        var anchor = ANCHORS.computeIfAbsent(model, key -> scan(key, head.getLast())).orElse(null);
        if (anchor == null) return YsmMount.lowerDefault(base);
        // 眼睛支点是绑定姿态中的参考。随头骨动画移动，眨眼和瞳孔动画不带动眼镜。
        return new YsmFit(base.x() + anchor.x, base.y() + anchor.y - .16f,
                base.z() + anchor.z + .20f, base.pitch(), base.yaw(), base.roll(),
                base.scale() * anchor.scale, base.lensDistance(), false);
    }

    private record Anchor(float x, float y, float z, float scale) {}

    private static Optional<Anchor> scan(Object model, Object head) {
        var access = Access.INSTANCE;
        try {
            var bones = (Map<?, ?>)access.bones.invokeExact(model);
            if (bones.size() > 4096) return Optional.empty();
            Vector3f left = null, right = null, leftPupil = null, rightPupil = null;
            for (var bone : bones.values()) {
                String name = (String)access.name.invokeExact(bone);
                switch (name) {
                    case "LeftEyeLocator" -> left = access.pivot(bone);
                    case "RightEyeLocator" -> right = access.pivot(bone);
                    case "LeftPupil" -> leftPupil = access.pivot(bone);
                    case "RightPupil" -> rightPupil = access.pivot(bone);
                    default -> {}
                }
            }
            if (left == null || right == null) {
                left = leftPupil;
                right = rightPupil;
            }
            var origin = access.pivot(head);
            if (left == null || right == null || !left.isFinite() || !right.isFinite() || !origin.isFinite())
                return Optional.empty();
            float width = Math.abs(left.x - right.x) / 16;
            // 校验双眼确实近似水平并位于同一头部前方，排除同名装饰和异常支点。
            if (width < .10f || width > .65f || Math.abs(left.y - right.y) > 1.4f || Math.abs(left.z - right.z) > 1.4f)
                return Optional.empty();
            var center = left.lerp(right, .5f).sub(origin).div(16);
            if (Math.abs(center.x) > .24f || Math.abs(center.y) > .5f || center.z >= -.035f || center.z < -.6f)
                return Optional.empty();
            if (Boolean.getBoolean("arglasses.ysmProfile"))
                com.mojang.logging.LogUtils.getLogger().info("XG YSM eye mount local coordinates {}", center);
            return Optional.of(new Anchor(center.x, center.y, center.z, Math.clamp(width / .29f, .72f, 1.35f)));
        } catch (Error failure) {
            if (!(failure instanceof LinkageError)) throw failure;
        } catch (Throwable failure) {
            com.mojang.logging.LogUtils.getLogger().debug("XG YSM eye pivots unavailable for this model", failure);
        }
        return Optional.empty();
    }

    private record Access(MethodHandle bones, MethodHandle name, MethodHandle x, MethodHandle y, MethodHandle z) {
        private static final Access INSTANCE = bind();

        private static Access bind() {
            try {
                var model = Class.forName(ROOT + "o0ooO0ooO00oo0o00Oo00000");
                var bone = Class.forName(ROOT + "ooOO0OoOoO0o0o00oO0oo00o");
                return new Access(method(model, "OO000o0ooOooooOOOOO0Ooo0", Map.class),
                        method(bone, "OOO0oooOOo00OOooo0OooOOo", String.class),
                        method(bone, "OOo0O00Ooo00O0Ooo0OoOo0o", float.class),
                        method(bone, "OO0Oo0O00OOOo0oOo0oooooO", float.class),
                        method(bone, "O0O0Oo0Oooo0OOoOOO0ooo0O", float.class));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
                com.mojang.logging.LogUtils.getLogger().debug("XG YSM optional eye pivots unavailable", missing);
                return null;
            }
        }

        private static MethodHandle method(Class<?> type, String name, Class<?> result) throws ReflectiveOperationException {
            return MethodHandles.publicLookup().unreflect(type.getMethod(name)).asType(MethodType.methodType(result, Object.class));
        }

        private Vector3f pivot(Object bone) throws Throwable {
            return new Vector3f((float)x.invokeExact(bone), (float)y.invokeExact(bone), (float)z.invokeExact(bone));
        }
    }
}
