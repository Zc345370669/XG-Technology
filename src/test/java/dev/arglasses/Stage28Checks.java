package dev.arglasses;

import dev.arglasses.ballistic.RealtimeIntercept;
import dev.arglasses.client.camera.ReconPanelProjection;
import dev.arglasses.display.AmmoMotion;
import dev.arglasses.display.AmmoOptions;
import dev.arglasses.hologram.PhysicalResponse;
import dev.arglasses.hologram.ProjectionFeedback;
import dev.arglasses.physics.BallisticPredictor;
import dev.arglasses.physics.PhysicsEnvironmentAdapter;
import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.ui.LayoutSettings;
import java.util.Optional;
import java.util.Properties;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/** 第 28 阶段的可重复回归。渲染和外部模组交互另由真实客户端验证。 */
public final class Stage28Checks {
    public static void main(String[] args) throws Exception {
        ammo();
        response();
        camera();
        environment();
    }

    private static void ammo() {
        for (int boundary : new int[]{10, 20, 30}) {
            var motion = new AmmoMotion();
            motion.observe(boundary, 30, false, false, 10);
            motion.observe(boundary - 1, 30, false, true, 20);
            var peak = motion.frame(20, 460, 1);
            require(peak.milestone() > .9, "实际十位跨越");
            motion.observe(boundary - 1, 30, false, true, 21);
            var duplicate = motion.frame(21, 460, 1);
            require(duplicate.milestone() < peak.milestone(), "重复同步不重置脉冲");
        }
        var motion = new AmmoMotion();
        motion.observe(12, 30, false, false, 10);
        motion.observe(11, 30, false, true, 20);
        var single = motion.frame(20, 460, 1);
        require(single.recoil() > .8 && single.milestone() == 0, "普通开火");
        motion.observe(10, 30, false, true, 57);
        require(motion.frame(57, 460, 1).recoil() > single.recoil(), "连发叠加弹簧速度");
        motion.observe(10, 30, true, false, 100);
        motion.observe(10, 30, false, false, 200);
        require(motion.frame(200, 460, 1).loaded() == 0, "换弹取消");
        motion.observe(10, 30, true, false, 220);
        motion.observe(30, 30, false, false, 260);
        require(motion.frame(260, 460, 1).loaded() > .9, "真实提交装填");
        motion.observe(0, 45, false, true, 280);
        require(motion.frame(280, 460, 1).recoil() == 0, "容量变更时清除上一把武器冲量");
        motion.reset();
        motion.observe(20, 0, false, false, 300);
        motion.observe(19, 0, false, true, 310);
        require(motion.frame(310, 460, 1).milestone() == 0, "直供不存在弹匣十位脉冲");

        var properties = new Properties();
        var settings = new AmmoOptions();
        require(settings.get(AmmoOptions.Parameter.CAPACITY) == .70f && settings.reserveSize() < settings.get(AmmoOptions.Parameter.CURRENT), "备用弹药使用小号字体");
        settings.set(AmmoOptions.Parameter.CAPACITY, 9);
        settings.save(properties);
        var decoded = new AmmoOptions();
        decoded.load(properties);
        require(decoded.get(AmmoOptions.Parameter.CAPACITY) == 1.35f && decoded.reserveSize() <= .78f, "设置持久化且备用字号不得超过主数字");
        System.out.println("PASS stage 28 single, continuous, three milestones, interrupted reload, magazine and direct feed");
    }

    private static void response() {
        require(new ProjectionSettings().moveInertia == .85f, "默认惯性");
        require(PhysicalResponse.gain(0, 1, 36) == 0
                && PhysicalResponse.gain(1.5f, 1, 36) > PhysicalResponse.gain(.85f, 1, 36)
                && PhysicalResponse.gain(.85f, 1, 0) > PhysicalResponse.gain(.85f, 1, 70),
                "关闭、85%、150% 和不同层深度");
        var response = new PhysicalResponse();
        response.impulse(.45f, .24f, .3f, true);
        response.impulse(-.3f, .24f, .3f, true);
        response.advance(.05f, 0, 0, 0, 0, 0, 1, 1, .65f);
        require(response.overload() > .1 && Math.abs(response.y() - response.delayedY()) > .2, "累计过载与图层延迟");
        for (int i = 0; i < 300; i++) response.advance(.016f, 0, 0, 0, 0, 0, 1, 1, .65f);
        require(response.overload() < .001 && Math.abs(response.y()) < .001, "平滑回位");
        System.out.println("PASS stage 28 default, layered decay and combined shocks");
    }

    private static void camera() {
        for (int yaw : new int[]{-50, 0, 50}) {
            var style = new LayoutSettings.Transform(-14, -28, 65, yaw, 1.2f, .9f, 0, true);
            var plane = ReconPanelProjection.plane(style, 220, 61, ProjectionFeedback.Pose.STILL, false);
            var center = plane.project(0, 0);
            require(center.x() == 206 && center.y() == 33, "上方组件旋转保持中心");
            var edge = plane.project(64, -41);
            require(ReconPanelProjection.hit(plane, edge.x(), edge.y()), "倾斜平面反投影");
            var miss = plane.project(76, 0);
            require(!ReconPanelProjection.hit(plane, miss.x(), miss.y()), "不扩大命中矩形");
        }
        System.out.println("PASS stage 28 camera fixed center and sloped visual/input agreement");
    }

    private static void environment() throws Exception {
        var context = new PhysicsEnvironmentAdapter.Context(null, BallisticPredictor.Source.VANILLA,
                ResourceLocation.withDefaultNamespace("arrow"), Vec3.ZERO);
        var original = new RealtimeIntercept.Launch(Vec3.ZERO, new Vec3(0,0,1), new Vec3(.4,0,0),
                new RealtimeIntercept.Flight(3,.05,.99,0,60,256));
        try (var readOnly = BallisticPredictor.registerEnvironment(c -> Optional.of(new PhysicsEnvironmentAdapter.Forces(.08,.93)))) {
            var result = BallisticPredictor.resolve(context, original).orElseThrow();
            require(result.flight().gravity() == .08 && result.flight().retention() == .93
                    && result.inherited().equals(original.inherited()), "载具速度与环境分离");
            require(BallisticPredictor.intercept(result, new RealtimeIntercept.Motion(
                    new Vec3(0,3,22), new Vec3(.09,0,0), Vec3.ZERO, 0)).isPresent(), "运动目标轨迹求解");
        }
        try (var invalid = BallisticPredictor.registerEnvironment(c ->
                Optional.of(new PhysicsEnvironmentAdapter.Forces(Double.NaN,.93)))) {
            require(BallisticPredictor.resolve(context, original).isEmpty(), "坏样本关闭精确提示");
        }
        require(BallisticPredictor.resolve(context, original).orElseThrow().equals(original), "提供器移除恢复宿主");
        System.out.println("PASS stage 28 projectile forces, vehicle inheritance isolation and safe prediction fallback");
    }

    private static void require(boolean value, String description) {
        if (!value) throw new AssertionError(description);
    }
}
