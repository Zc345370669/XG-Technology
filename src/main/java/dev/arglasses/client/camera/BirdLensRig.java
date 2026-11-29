package dev.arglasses.client.camera;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.arglasses.core.config.FusionConfig;
import dev.arglasses.reconbird.client.ReconBirdModel;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.flight.FlightState;
import java.util.WeakHashMap;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** 一只实体对应一套客户端镜头状态，附加窗口和全屏观察均调用 sample。 */
public final class BirdLensRig {
    public record View(Vec3 position, float yaw, float pitch, float roll) {}
    private static final WeakHashMap<ReconBirdEntity, BirdLensRig> RIGS = new WeakHashMap<>();
    private static ReconBirdModel skeleton;
    private static final boolean DEBUG = Boolean.getBoolean("arglasses.camera.debugRig");
    private static final PoseStack TRANSFORM = new PoseStack();
    private static final Vector3f POINT = new Vector3f(), FORWARD = new Vector3f(), RIGHT = new Vector3f();

    private Vec3 previousPosition, previousVelocity = Vec3.ZERO, velocity = Vec3.ZERO, acceleration = Vec3.ZERO;
    private int tick = -1, lastHurt, loggedTick = -1;
    private float yawLast;
    private double turn, impact;
    private long lastFrame;
    private boolean free = FusionConfig.LENS_FREE_LOOK.get();
    private double aimYaw, aimPitch, lookYaw, lookPitch;
    private BirdLensMotion.Feedback feedback = BirdLensMotion.Feedback.STILL;

    private BirdLensRig() {}

    private static BirdLensRig rig(ReconBirdEntity bird) {
        return RIGS.computeIfAbsent(bird, ignored -> new BirdLensRig());
    }

    /** 鼠标偏转只保存在本客户端，服务端飞行与目标追踪状态不写入此缓冲。 */
    public static void look(ReconBirdEntity bird, double dx, double dy) {
        var rig = rig(bird);
        if (!rig.free) return;
        double sensitivity = .15 * FusionConfig.LENS_SENSITIVITY.get();
        rig.aimYaw = Math.clamp(rig.aimYaw + dx * sensitivity, -FusionConfig.LENS_YAW.get(), FusionConfig.LENS_YAW.get());
        rig.aimPitch = Math.clamp(rig.aimPitch + dy * sensitivity, -FusionConfig.LENS_PITCH.get(), FusionConfig.LENS_PITCH.get());
    }

    public static boolean toggle(ReconBirdEntity bird) {
        var rig = rig(bird);
        rig.free = !rig.free;
        if (!rig.free) center(bird);
        return rig.free;
    }

    public static void center(ReconBirdEntity bird) {
        var rig = rig(bird);
        rig.aimYaw = rig.aimPitch = 0;
    }

    public static void clear() { RIGS.clear(); }

    public static double verticalFov(double aspect) {
        return BirdLensMotion.verticalFov(FusionConfig.LENS_FOV.get(), aspect);
    }

    public static View sample(ReconBirdEntity bird, float partial) {
        return rig(bird).update(bird, partial);
    }

    private View update(ReconBirdEntity bird, float partial) {
        long now = System.nanoTime();
        double dt = lastFrame == 0 ? 0 : Math.clamp((now - lastFrame) / 1e9, 0, .15);
        lastFrame = now;
        if (tick != bird.tickCount) sampleMotion(bird);
        double response = FusionConfig.LENS_SMOOTH.get();
        lookYaw = BirdLensMotion.follow(lookYaw, Math.clamp(aimYaw, -FusionConfig.LENS_YAW.get(), FusionConfig.LENS_YAW.get()), dt, response);
        lookPitch = BirdLensMotion.follow(lookPitch, Math.clamp(aimPitch, -FusionConfig.LENS_PITCH.get(), FusionConfig.LENS_PITCH.get()), dt, response);
        var desired = physical(bird, partial);
        impact = BirdLensMotion.follow(impact, 0, dt, FusionConfig.LENS_RETURN.get());
        feedback = BirdLensMotion.filter(feedback, desired, dt, FusionConfig.LENS_DAMPING.get());

        if (skeleton == null) skeleton = new ReconBirdModel(ReconBirdModel.createBodyLayer().bakeRoot());
        float bodyYaw = Mth.rotLerp(partial, bird.yBodyRotO, bird.yBodyRot);
        float headYaw = Mth.rotLerp(partial, bird.yHeadRotO, bird.yHeadRot);
        skeleton.setupAnim(bird, 0, 0, bird.tickCount + partial, Mth.wrapDegrees(headYaw - bodyYaw), bird.getViewXRot(partial));
        TRANSFORM.pushPose();
        try {
            TRANSFORM.mulPose(Axis.YP.rotationDegrees(180 - bodyYaw));
            TRANSFORM.scale(-bird.getScale(), -bird.getScale(), bird.getScale());
            TRANSFORM.translate(0, -1.501, 0);
            skeleton.opticalAxis(TRANSFORM);
            var matrix = TRANSFORM.last().pose();
            matrix.transformPosition(POINT.zero());
            matrix.transformDirection(FORWARD.set(0, 0, -1)).normalize();
            matrix.transformDirection(RIGHT.set(1, 0, 0)).normalize();
        } finally {
            TRANSFORM.popPose();
        }

        var center = bird.getPosition(partial);
        Vec3 eye = center.add(POINT.x, POINT.y + feedback.lift(), POINT.z)
                .add(FORWARD.x * feedback.travel() + RIGHT.x * feedback.sway(), FORWARD.y * feedback.travel(),
                        FORWARD.z * feedback.travel() + RIGHT.z * feedback.sway());
        // 极近距离遇到方块时退回障碍物前沿，绝不把镜头移动到墙的另一侧。
        Vec3 anchor = center.add(0, Math.min(POINT.y, bird.getBbHeight() * .86), 0);
        var collision = bird.level().clip(new ClipContext(anchor, eye, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, bird));
        if (collision.getType() != HitResult.Type.MISS) eye = collision.getLocation().lerp(anchor, .12);
        float yaw = Mth.wrapDegrees((float)(Math.toDegrees(Math.atan2(-FORWARD.x, FORWARD.z)) + lookYaw));
        float pitch = (float)Math.clamp(-Math.toDegrees(Math.asin(Math.clamp(FORWARD.y, -1, 1))) + lookPitch
                + feedback.pitch(), -88, 88);
        float roll = (float)Math.clamp(-Math.toDegrees(Math.asin(Math.clamp(RIGHT.y, -1, 1))) + feedback.bank(), -19, 19);
        if (DEBUG && tick % 15 == 0 && loggedTick != tick) {
            loggedTick = tick;
            com.mojang.logging.LogUtils.getLogger().info(
                    "Bird lens {} eye={} bodyYaw={} lookOffset=({}, {}) view=({}, {}, {}) horizontalFov={}",
                    bird.getUUID(), eye, bird.getYRot(), lookYaw, lookPitch, yaw, pitch, roll, FusionConfig.LENS_FOV.get());
        }
        return new View(eye, yaw, pitch, roll);
    }

    private void sampleMotion(ReconBirdEntity bird) {
        int elapsed = tick < 0 ? 1 : Math.max(1, bird.tickCount - tick);
        tick = bird.tickCount;
        Vec3 position = bird.position();
        if (previousPosition == null) yawLast = bird.getYRot();
        Vec3 next = previousPosition == null ? Vec3.ZERO : position.subtract(previousPosition).scale(1d / elapsed);
        if (elapsed > 6 || next.lengthSqr() > 16) {
            next = Vec3.ZERO;
            previousVelocity = Vec3.ZERO;
            feedback = BirdLensMotion.Feedback.STILL;
            impact = 0;
        }
        previousPosition = position;
        velocity = velocity.lerp(next, .56);
        acceleration = velocity.subtract(previousVelocity);
        previousVelocity = velocity;
        float change = Mth.wrapDegrees(bird.getYRot() - yawLast);
        turn = elapsed > 6 ? 0 : turn * .45 + Math.clamp(change / elapsed, -18, 18) * .55;
        yawLast = bird.getYRot();
        if (bird.hurtTime > lastHurt || (bird.horizontalCollision || bird.verticalCollision)
                && acceleration.lengthSqr() > .028)
            impact = Math.min(1, impact + .55);
        lastHurt = bird.hurtTime;
    }

    private BirdLensMotion.Feedback physical(ReconBirdEntity bird, float partial) {
        var preset = FusionConfig.LENS_MOTION.get();
        if (!FusionConfig.LENS_FEEDBACK.get() || preset == FusionConfig.LensMotion.OFF)
            return BirdLensMotion.Feedback.STILL;
        boolean custom = preset == FusionConfig.LensMotion.CUSTOM;
        double strength = preset == FusionConfig.LensMotion.STRONG ? 1.55 : 1;
        FlightState state = bird.getVisualFlightState();
        boolean airborne = state != FlightState.GROUNDED && state != FlightState.PERCHED;
        double time = (bird.tickCount + partial) / 20d;
        double flapRate = state == FlightState.FLYING ? 2.5 : state == FlightState.GLIDING ? .65 : 1.55;
        double flap = airborne ? Math.sin(time * Math.PI * 2 * flapRate) : 0;
        Vec3 along = Vec3.directionFromRotation(0, bird.getYRot());
        double airflow = value(custom, FusionConfig.LENS_AIRFLOW, .3);
        double impactStrength = impact * value(custom, FusionConfig.LENS_IMPACT, 1);
        double sway = airborne ? Math.sin(time * 3.6) * .014 * airflow : 0;
        double lift = airborne ? (.022 * flap * value(custom, FusionConfig.LENS_FLAP, 1)
                + Math.sin(time * 4.1) * .018 * value(custom, FusionConfig.LENS_BOB, 1)
                + (state == FlightState.HOVERING ? Math.sin(time * 3.4) * .025 * value(custom, FusionConfig.LENS_HOVER, 1) : 0)) : 0;
        double travel = Math.clamp(-acceleration.dot(along) * .24, -.065, .065) * value(custom, FusionConfig.LENS_ACCEL, 1);
        double pitch = airborne ? Math.clamp(-velocity.y * 8, -4, 4) * value(custom, FusionConfig.LENS_TILT, 1) : 0;
        double bank = airborne ? Math.clamp(-turn * .72, -9, 9) * value(custom, FusionConfig.LENS_BANK, 1) : 0;
        return new BirdLensMotion.Feedback(sway * strength, (lift + impactStrength * .035) * strength,
                travel * strength, (pitch + impactStrength * 5) * strength, bank * strength);
    }

    private static double value(boolean custom, net.neoforged.neoforge.common.ModConfigSpec.DoubleValue v, double base) {
        return custom ? v.get() : base;
    }
}
