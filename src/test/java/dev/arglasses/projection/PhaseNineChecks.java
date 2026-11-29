package dev.arglasses.projection;

import dev.arglasses.display.DisplayProfile;
import dev.arglasses.display.EnvironmentLight;
import dev.arglasses.display.HudSpace.Rectangle;
import dev.arglasses.display.SpatialAvoidance;
import dev.arglasses.display.SmartDisplay;
import dev.arglasses.display.Visibility;
import dev.arglasses.display.WeaponReadout;
import dev.arglasses.projection.ProjectionSettings.Feature;
import dev.arglasses.ui.LayoutSettings;
import dev.arglasses.ui.backpack.BackpackLayout;
import dev.arglasses.ui.backpack.BackpackEditor;
import java.nio.file.Files;
import org.joml.Matrix4f;

/** 数学测试只验证算法和配置；窗口像素、网络与兼容由实机回归检查。 */
public final class PhaseNineChecks {
    public static void main(String[] args) throws Exception {
        for (float yaw : new float[] {-60, -10, 0, 15, 60}) {
            for (float roll : new float[] {-35, 0, 48}) {
                var plane = SpatialPlane.create(91, 71, 26, 1.14f, 22, yaw, roll, 330, 240);
                var r = new Matrix4f().rotateZ((float)Math.toRadians(roll))
                        .rotateY((float)Math.toRadians(yaw)).rotateX((float)Math.toRadians(22));
                near(plane.a(), r.m00() * 330 * 1.14 / 356, .00001);
                near(plane.b(), r.m10() * 330 * 1.14 / 356, .00001);
                var spot = plane.project(63.5, 22.9);
                var hit = plane.intersect(spot.x(), spot.y());
                near(hit.x(), 63.5, .0001);
                near(hit.y(), 22.9, .0001);
            }
        }
        System.out.println("PASS 无临时矩阵的三轴透视与反投影");
        var layout = LayoutSettings.preset(LayoutSettings.Preset.EXPLORATION);
        var state = layout.get(LayoutSettings.Element.STORAGE).update(1, 25).update(5, -18).update(6, 12).update(0, 35);
        layout = layout.edit(LayoutSettings.Element.STORAGE, state);
        for (int[] dimensions : new int[][]{{320, 180}, {480, 270}, {640, 360}, {1920, 450}, {224, 300}}) {
            for (float phase : new float[]{0, .17f, .74f, 1}) {
                var location = BackpackLayout.resolve(layout, dimensions[0], dimensions[1], true, phase).stream()
                        .filter(p -> p.module() == BackpackLayout.Module.STORAGE).findFirst().orElseThrow();
                var spot = location.screen(8, 25);
                var click = location.local(spot.x(), spot.y());
                near(8, click.x(), .001);
                near(25, click.y(), .001);
                check(location.contains(click), "格子必须能在绘制透视下命中");
            }
        }
        var editor = new BackpackEditor(layout);
        editor.move(8, -2);
        var moved = editor.layout();
        editor.history(false);
        check(layout.equals(editor.layout()), "撤销须恢复完整布局");
        editor.history(true);
        check(moved.equals(editor.layout()), "重做须恢复完整布局");
        System.out.println("PASS 多宽高比/动画阶段槽位与背包撤销重做");

        var low = motion(15);
        var high = motion(144);
        near(low.x, high.x, .12);
        near(low.slideY, high.slideY, .18);
        near(low.visibility, high.visibility, .0001);
        low.reset(1);
        low.step(.1f, 0, 0, 0, 0, 1, 0, 13, 1);
        near(low.x, 0, .0001);
        var obstacle = new Rectangle(110, 90, 14, 10);
        var profile = SpatialAvoidance.choose(new Rectangle(110, 90, 8, 8),
                new Rectangle[]{obstacle}, 1, 220, 190, 32, SpatialAvoidance.CLEAR, false, true);
        check(profile.y() != 0 && profile.fade() == 0 && Math.hypot(profile.x(), profile.y()) <= 32, "可避让时优先位移");
        check(SpatialAvoidance.choose(new Rectangle(110, 90, 8, 8),
                new Rectangle[]{obstacle}, 0, 220, 190, 32, profile, true, true).equals(profile), "恢复延迟保留稳定位置");
        check(SpatialAvoidance.choose(new Rectangle(110, 90, 8, 8),
                new Rectangle[]{new Rectangle(110, 90, 110, 90)}, 1, 220, 190, 32,
                SpatialAvoidance.CLEAR, false, false).fade() > .7, "只能淡化时保留受限效果");
        System.out.println("PASS 15/144 FPS 阻尼、二维避让、淡化和恢复延迟");

        var day = EnvironmentLight.sample(15, 0, 0, false, 1, true);
        var night = EnvironmentLight.sample(15, 0, 12, false, 1, true);
        var cave = EnvironmentLight.sample(0, 0, 0, false, 1, true);
        var torch = EnvironmentLight.sample(0, 12, 0, false, 1, true);
        check(day.border() > night.border() && night.border() > cave.border()
                && torch.background() > cave.background(), "应响应区分天空和方块光");
        check(EnvironmentLight.sample(0, 0, 15, true, 1.25f, false).border() == 1.25f, "关闭自适应使用手动值");
        near(EnvironmentLight.blend(1, .6f, .1f, 3), EnvironmentLight.blend(
                EnvironmentLight.blend(1, .6f, .05f, 3), .6f, .05f, 3), .0001);
        var gate = new Visibility();
        check(!gate.update(DisplayProfile.Mode.AUTO, true, true, false, 0)
                && !gate.update(DisplayProfile.Mode.AUTO, true, true, false, 1000)
                && gate.update(DisplayProfile.Mode.AUTO, true, true, false, 1080), "中断采样后必须重新去抖");
        var combat = new SmartDisplay();
        check(!combat.combat(10), "无事件时不进入专注");
        combat.markCombat(10);
        check(combat.combat(4509) && !combat.combat(4510), "专注有恢复延迟");
        check(!new WeaponReadout.Ammo(-1, false, false).low() && !new WeaponReadout.Ammo(1, true, false).low()
                && new WeaponReadout.Ammo(3, true, true).low(), "低弹条件尊重实际供弹模式");
        System.out.println("PASS 天空/方块光、自适应覆盖、显示防抖、战斗冷却和低弹规则");

        var prefs = new ProjectionSettings();
        prefs.setText(Feature.AMMO, -2);
        prefs.setMotion(Feature.HEALTH, Float.NaN);
        prefs.setPriority(Feature.AMMO, 500);
        prefs.setAnimation(Feature.WARNING, .4f);
        prefs.avoidHoldMillis = 420;
        var file = Files.createTempFile("arglasses-phase9", ".properties");
        try {
            prefs.save(file);
            var loaded = ProjectionSettings.load(file);
            check(loaded.text(Feature.AMMO) == 0 && loaded.motionMultiplier(Feature.HEALTH) == 1
                    && loaded.priority(Feature.AMMO, 0) == 120 && loaded.avoidHoldMillis == 420, "配置保存与边界");
            near(loaded.animation(Feature.WARNING), .4, .0001);
        } finally { Files.deleteIfExists(file); }
        System.out.println("PASS 每模块参数边界及持久化");
    }

    private static SpatialMotion motion(int fps) {
        var motion = new SpatialMotion();
        for (int i = 0; i < fps; i++) motion.step(1f / fps, 10, -5, 15, -21, 1, 0, 13, 1);
        return motion;
    }

    private static void near(double a, double b, double tolerance) {
        check(Math.abs(a - b) <= tolerance, "数值误差 " + a + " / " + b);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
