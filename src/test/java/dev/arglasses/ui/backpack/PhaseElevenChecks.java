package dev.arglasses.ui.backpack;

import com.google.gson.JsonParser;
import dev.arglasses.compat.YsmBridge;
import dev.arglasses.compat.YsmMount;
import dev.arglasses.equipment.GlassesKind;
import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.projection.SpatialPlane;
import dev.arglasses.projection.YsmFit;
import dev.arglasses.projection.YsmProfiles;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;

/** 纯 JVM 检查。真实物品组件与穿戴生命周期另由运行中的游戏和服务器验证。 */
public final class PhaseElevenChecks {
    public static void main(String[] args) throws IOException {
        models();
        profiles();
        mounts();
        hits();
    }

    private static void models() throws IOException {
        require(GlassesKind.values().length == 2, "只保留正式两款");
        for (var kind : GlassesKind.values()) {
            require(kind.fits(0) && !kind.fits(1) && !kind.fits(2), "每款只接受统一槽");
        }
        var dual = JsonParser.parseString(resource("assets/arglasses/models/item/dual_glasses.json")).getAsJsonObject();
        var left = JsonParser.parseString(resource("assets/arglasses/models/item/left_glasses.json")).getAsJsonObject();
        var legacy = JsonParser.parseString(resource("assets/arglasses/models/item/right_glasses.json")).getAsJsonObject();
        require(dual.has("children"), "双眼独立模型");
        require(left.equals(legacy), "旧模型是左眼资源别名");
        require(PhaseElevenChecks.class.getResource("/data/arglasses/recipe/right_glasses.json") == null, "删除旧配方");
        System.out.println("PASS two styles, one accepted slot, shared legacy appearance and no legacy recipe");
    }

    private static void profiles() throws IOException {
        var settings = new ProjectionSettings();
        var first = new YsmFit(.1f, .5f, -.24f, 2, 35, 5, .8f, .15f, false);
        var second = new YsmFit(-.2f, .15f, -.23f, 9, 0, 30, .5f, .1f, true);
        settings.ysmProfiles.set("体型/A.1", GlassesKind.LEFT, first);
        settings.ysmProfiles.set("体型/A.1", GlassesKind.DUAL, second);
        settings.ysmProfiles.set(YsmProfiles.DEFAULT, GlassesKind.LEFT, second);
        settings.backpackDebug = true;
        var path = Files.createTempFile("arglasses-p11-", ".properties");
        try {
            settings.save(path);
            settings = ProjectionSettings.load(path);
            require(settings.backpackDebug, "性能开关持久化");
            require(settings.ysmFit("体型/A.1", GlassesKind.LEFT).equals(first), "左眼独立档案");
            require(settings.ysmFit("体型/A.1", GlassesKind.DUAL).equals(second), "双眼独立档案");
            require(!settings.ysmFit("体型/B.1", GlassesKind.LEFT).equals(first), "不同模型不共享专属校准");
            settings.ysmProfiles.set("体型/A.1", GlassesKind.LEFT, null);
            require(settings.ysmFit("体型/A.1", GlassesKind.LEFT).equals(second), "单款复位回共同默认");
            require(YsmProfiles.modelKey("bad\nmodel").isEmpty(), "错误的标识进入保守档案");
        } finally {
            Files.delete(path);
        }
        var invalid = new YsmFit(Float.NaN, 9, 0, 0, 0, 0, -4, Float.NEGATIVE_INFINITY, false);
        require(Float.isFinite(invalid.x()) && invalid.y() == .8f && invalid.scale() == .1f, "无效配置安全降级");
        System.out.println("PASS independent model/style settings, reset, defaults, diagnostic toggle and corrupt input");
    }

    private static void mounts() {
        require(YsmBridge.isReferenceBuild("2.6.5-neoforge+mc1.21.1") && !YsmBridge.isReferenceBuild("2.6.4"), "参考版本标记");
        var current = new Matrix4f().translation(2, 4, 6).rotateY(1).scale(.6f, 2, 1);
        require(YsmMount.preservesHandedness(1,2) && !YsmMount.preservesHandedness(1,-2), "YSM 相对奇偶性");
        var fit=new dev.arglasses.projection.YsmFit(0,.16f,-.24f,0,0,0,.55f,0,false);
        var lowered=YsmMount.lowerDefault(fit);
        require(lowered.y()<fit.y() && lowered.scale()==fit.scale() && lowered.z()==fit.z(),"回退只降低挂点");
        require(YsmMount.usable(current), "头骨组合矩阵可用");
        var point = current.transformPosition(0, 1, 0, new Vector3f());
        require(point.distance(2, 6, 6) < .00001f, "模型组合变换比例和锚点");
        require(!YsmMount.usable(new Matrix4f().scale(0, 1, 1)), "丢失骨骼退化矩阵");
        require(!YsmMount.usable(new Matrix4f().m30(Float.NaN)), "禁止非有限骨骼");
        require(Float.isFinite(YsmMount.headHeight(Float.NaN)) && YsmMount.safeAngle(Float.NaN) == 0, "估算降级");
        var joints = new AvatarJoints();
        for (var joint : EquipmentRig.Joint.values()) {
            require(joints.point(joint)==null, "关节丢失时不绘制错误连线");
        }
        System.out.println("PASS pinned YSM version, composed pose/scale, invalid transform gate and safe rig fallback");
    }

    private static void hits() {
        var point = new Vector2f();
        for (float scale : new float[]{.45f, .85f, 1, 1.4f, 2.6f}) {
            var plane = SpatialPlane.create(30, 20, 14, scale, 25, -23, 8, 190, 140);
            var grid = BackpackInput.grid(178, 110, 72, 2);
            for (int absolute = grid.first(); absolute < grid.end(); absolute++) {
                var cell = grid.cell(absolute, absolute + 9);
                var screen = plane.project(cell.x() + 9, cell.y() + 9);
                plane.intersect(screen.x(), screen.y(), point);
                require(grid.visibleIndex(point.x, point.y) == absolute - grid.first(), "缩放不会改变真实格索引");
            }
            require(grid.visibleIndex(Float.NaN, 25) == -1, "非法投影可安全忽略");
        }
        var last = new BackpackInput.Grid(9, 1, 7, 7, 70);
        require(last.visibleIndex(5 + 7 * 18, 15) == -1, "尾部空白格不能命中");
        System.out.println("PASS allocation-free hit inverse across scales, viewport clipping and empty tail rejection");
    }

    private static String resource(String path) throws IOException {
        try (var stream = PhaseElevenChecks.class.getResourceAsStream("/" + path)) {
            if (stream == null) throw new IOException(path);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void require(boolean condition, String note) {
        if (!condition) throw new AssertionError(note);
    }
}
