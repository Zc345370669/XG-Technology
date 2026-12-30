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
    private double gimbalYaw, gimbalPitch, gimbalRoll;
    private boolean resetGimbal = true;
    private double turn, impact;
    private long lastFrame;
    private boolean free = FusionConfig.LENS_FREE_LOOK.get();
    private double aimYaw, aimPitch, lookYaw, lookPitch;
    private BirdLensMotion.Feedback feedback = BirdLensMotion.Feedback.STILL;

    private BirdLensRig() {}
    private boolean chase, clean;
    /** F5 只切换成像通道，既不写实体旋转也不修改服务端任务。 */
    public static boolean glass(ReconBirdEntity b){return rig(b).clean;}
    public static float noseYaw(ReconBirdEntity b,float partial){return Mth.rotLerp(partial,b.yRotO,b.getYRot());}
    public static float nosePitch(ReconBirdEntity b,float partial){return Mth.lerp(partial,b.xRotO,b.getXRot());}
    private double boom=3.25, distance;
    private long spring;
    /** 主控会话初始锁定机头，纯观察保留原来的云台偏好。 */
    public static void enter(ReconBirdEntity bird,boolean control){
        var r=rig(bird);r.free=!control&&FusionConfig.LENS_FREE_LOOK.get();
        r.chase=false;r.clean=!control;r.distance=0;r.spring=0;center(bird);
    }
    public static boolean free(ReconBirdEntity b){return rig(b).free;}
    public static boolean tail(ReconBirdEntity b){return rig(b).chase;}
    public static void perspective(ReconBirdEntity bird){var r=rig(bird);if(r.chase){r.chase=false;r.clean=false;}
        else if(!r.clean)r.clean=true;
        else {r.clean=false;r.chase=true;}}
    public static boolean adjust(ReconBirdEntity bird,double dy){
        var r=rig(bird);if(!r.chase)return false;
        r.boom=Math.clamp(r.boom-dy*.38,1.65,7.5);return true;
    }

    /** 用中心及近裁面四角分别检测墙面。遇阻立即缩臂，离墙时缓慢复位。
     * 该方法仅由全屏相机调用，绝不将尾随偏移传给小窗或服务端。
     */
    public static View fullscreen(ReconBirdEntity b,float partial,View eye){
        var r=rig(b);
        long now=System.nanoTime();
        double dt=r.spring==0?0:Math.clamp((now-r.spring)*1e-9,0,.12);r.spring=now;
        boolean pilot=dev.arglasses.reconbird.client.BirdCameraView.controlsBird(net.minecraft.client.Minecraft.getInstance());
        // CP5 在转向时用鼠标目标角取景，而服务端每刻最多转 18 度。
        // 现在用实体同步角插值，观察偏移只影响镜头，不参与机头轴或飞行输入。
        float head=noseYaw(b,partial), tilt=nosePitch(b,partial);
        float yaw=pilot?head+(float)r.lookYaw:eye.yaw;
        float pitch=Mth.clamp(pilot?tilt+(float)r.lookPitch:eye.pitch,-86,86);
        if(pilot){
            // 从双目中线的前向传感器取样。避免单侧原镜头偏置和转头时的云台位置滞后。
            skeleton.neutralOptics();
            TRANSFORM.pushPose();
            try {
                TRANSFORM.mulPose(Axis.YP.rotationDegrees(180-head));
                TRANSFORM.scale(-b.getScale(),-b.getScale(),b.getScale());
                TRANSFORM.translate(0,-1.501,0);
                skeleton.pilotAxis(TRANSFORM,tilt);
                TRANSFORM.last().pose().transformPosition(POINT.zero());
            }finally{TRANSFORM.popPose();}
            Vec3 base=b.getPosition(partial),socket=base.add(POINT.x,POINT.y,POINT.z);
            Vec3 start=base.add(0,b.getBbHeight()*.64,0);
            var wall=b.level().clip(new ClipContext(start,socket,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,b));
            if(wall.getType()!=HitResult.Type.MISS)socket=wall.getLocation().lerp(start,.22);
            eye=new View(socket,yaw,pitch,0);
        }
        r.distance+=((r.chase?r.boom:0)-r.distance)*(1-Math.exp(-dt*10));
        if(r.distance<.03)return new View(eye.position,yaw,pitch,eye.roll);
        Vec3 from=b.getPosition(partial).add(0,b.getBbHeight()*.68,0);
        Vec3 back=Vec3.directionFromRotation(pitch,yaw).scale(-1);
        Vec3 side=Vec3.directionFromRotation(0,yaw+90);
        Vec3 up=side.cross(back).normalize();
        Vec3 travel=back.add(0,.21,0).normalize();
        double limit=r.distance;
        for(int i=-1;i<4;i++){
            Vec3 origin=i<0?from:from.add(side.scale((i%2==0?1:-1)*.15)).add(up.scale(i<2?.15:-.15));
            var hit=b.level().clip(new ClipContext(origin,origin.add(travel.scale(limit+.12)),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,b));
            if(hit.getType()==HitResult.Type.BLOCK)limit=Math.min(limit,Math.max(0,origin.distanceTo(hit.getLocation())-.14));
        }
        r.distance=limit;
        if(limit<.65)return new View(eye.position,yaw,pitch,0);
        return new View(eye.position.lerp(from.add(travel.scale(limit)),Math.min(1,(limit-.65)/.9)),yaw,pitch,0);
    }
    public static boolean detached(ReconBirdEntity b){return rig(b).distance>=.65;}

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
        // 回正后退出自由观察，保留当前插值角，避免下一次鼠标输入仍被云台吞掉。
        rig.free=false;
        rig.aimYaw = rig.aimPitch = 0;
    }

    private static double opticalZoom=1;
    public static void clear() { RIGS.clear();resetZoom(); }
    public static void resetZoom() {opticalZoom=1;}

    public static boolean zoom(net.minecraft.client.Minecraft mc,double wheel) {
        if(!dev.arglasses.reconbird.client.BirdCameraView.hasBirdCamera(mc)) return false;
        double limit=opticalLimit(mc);
        opticalZoom=Math.clamp(opticalZoom+Math.signum(wheel)*.055,1,limit);
        return true;
    }

    private static double opticalLimit(net.minecraft.client.Minecraft mc) {
        double gain=dev.arglasses.core.smart.PlayerTech.bonus(mc.player,dev.arglasses.core.smart.PlayerTech.Module.OPTICS);
        return 1+Math.min(.6,gain);
    }

    public static double verticalFov(double aspect) {
        return BirdLensMotion.verticalFov(FusionConfig.LENS_FOV.get(),aspect);
    }

    /** 主动全屏观察的变焦只作用于该会话，不改变悬浮画面及后续鸟。 */
    public static double fullscreenFov(net.minecraft.client.Minecraft mc,double aspect) {
        opticalZoom=Math.clamp(opticalZoom,1,opticalLimit(mc));
        return BirdLensMotion.verticalFov(FusionConfig.LENS_FOV.get()/opticalZoom,aspect);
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

        var mode = FusionConfig.LENS_MOTION.get();
        boolean custom = mode == FusionConfig.LensMotion.CUSTOM;
        boolean immersive = mode == FusionConfig.LensMotion.STRONG;
        boolean stable = mode == FusionConfig.LensMotion.OFF;
        double coupling = !FusionConfig.LENS_FEEDBACK.get() ? 0
                : custom ? FusionConfig.LENS_BODY_COUPLING.get() : immersive ? .82 : 0;
        double aimResponse = custom ? FusionConfig.LENS_GIMBAL_RESPONSE.get() : immersive ? 17 : stable ? 5.5 : 8.5;
        float steeringYaw = bird.getViewYRot(partial);
        float steeringPitch = bird.getViewXRot(partial);
        double targetYaw = steeringYaw, targetPitch = steeringPitch, targetRoll = 0;
        double offsetX = 0, offsetY = 0, offsetZ = 0;
        if (skeleton == null) skeleton = new ReconBirdModel(ReconBirdModel.createBodyLayer().bakeRoot());
        if (coupling > 0) {
            float bodyYaw = Mth.rotLerp(partial, bird.yBodyRotO, bird.yBodyRot);
            float headYaw = Mth.rotLerp(partial, bird.yHeadRotO, bird.yHeadRot);
            skeleton.setupAnim(bird, 0, 0, bird.tickCount + partial, Mth.wrapDegrees(headYaw - bodyYaw), steeringPitch);
            axis(bird, bodyYaw);
            offsetX = POINT.x;
            offsetY = POINT.y;
            offsetZ = POINT.z;
            targetYaw += Mth.wrapDegrees(Math.toDegrees(Math.atan2(-FORWARD.x, FORWARD.z)) - steeringYaw) * coupling;
            targetPitch += (-degreesAsin(FORWARD.y) - steeringPitch) * coupling;
            targetRoll = -degreesAsin(RIGHT.y) * coupling;
        }
        if (resetGimbal) {
            gimbalYaw = targetYaw;
            gimbalPitch = targetPitch;
            gimbalRoll = targetRoll;
            resetGimbal = false;
        } else {
            // 跟随目标的轻微方向变化留在画面死区内；自由观察随后单独叠加。
            boolean following = (bird.telemetryFlags() & 1) != 0;
            double deadZone = stable ? 2 : immersive ? .12 : following ? 1.35 : .45;
            gimbalYaw = BirdLensMotion.angle(gimbalYaw, targetYaw, dt, aimResponse, deadZone);
            gimbalPitch = BirdLensMotion.follow(gimbalPitch, targetPitch, dt, aimResponse);
            gimbalRoll = BirdLensMotion.follow(gimbalRoll, targetRoll, dt, aimResponse * .70);
        }

        // 默认镜头只使用原始光轴位置。振翅和转向侧倾仍完整绘制在鸟模上。
        skeleton.neutralOptics();
        axis(bird, (float)gimbalYaw);
        var center = bird.getPosition(partial);
        Vec3 eye = center.add(POINT.x + (offsetX - POINT.x) * coupling,
                POINT.y + (offsetY - POINT.y) * coupling + feedback.lift(),
                POINT.z + (offsetZ - POINT.z) * coupling)
                .add(FORWARD.x * feedback.travel() + RIGHT.x * feedback.sway(), FORWARD.y * feedback.travel(),
                        FORWARD.z * feedback.travel() + RIGHT.z * feedback.sway());
        // 极近距离遇到方块时退回障碍物前沿，绝不把镜头移动到墙的另一侧。
        Vec3 anchor = center.add(0, Math.min(POINT.y, bird.getBbHeight() * .86), 0);
        var collision = bird.level().clip(new ClipContext(anchor, eye, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, bird));
        if (collision.getType() != HitResult.Type.MISS) eye = collision.getLocation().lerp(anchor, .12);
        float yaw = Mth.wrapDegrees((float)(gimbalYaw + lookYaw));
        float pitch = (float)Math.clamp(gimbalPitch + lookPitch + feedback.pitch(), -88, 88);
        float roll = (float)Math.clamp(gimbalRoll + feedback.bank(), -19, 19);
        if (DEBUG && tick % 15 == 0 && loggedTick != tick) {
            loggedTick = tick;
            com.mojang.logging.LogUtils.getLogger().info(
                    "Bird lens {} eye={} bodyYaw={} lookOffset=({}, {}) view=({}, {}, {}) horizontalFov={}",
                    bird.getUUID(), eye, bird.getYRot(), lookYaw, lookPitch, yaw, pitch, roll, FusionConfig.LENS_FOV.get());
        }
        return new View(eye, yaw, pitch, roll);
    }

    private static double degreesAsin(float value) {
        return Math.toDegrees(Math.asin(Math.clamp(value, -1, 1)));
    }

    private static void axis(ReconBirdEntity bird, float yaw) {
        TRANSFORM.pushPose();
        try {
            TRANSFORM.mulPose(Axis.YP.rotationDegrees(180 - yaw));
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
    }

    private void sampleMotion(ReconBirdEntity bird) {
        int elapsed = tick < 0 ? 1 : Math.max(1, bird.tickCount - tick);
        tick = bird.tickCount;
        Vec3 position = bird.position();
        if (previousPosition == null) yawLast = bird.getYRot();
        Vec3 next = previousPosition == null ? Vec3.ZERO : position.subtract(previousPosition).scale(1d / elapsed);
        if (elapsed > 6 || next.lengthSqr() > 16) {
            next = Vec3.ZERO;
            previousVelocity = velocity = Vec3.ZERO;
            resetGimbal = true;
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
        if (!FusionConfig.LENS_FEEDBACK.get()) return BirdLensMotion.Feedback.STILL;
        if (preset == FusionConfig.LensMotion.OFF)
            return new BirdLensMotion.Feedback(0, impact * .008, 0, impact * .8, 0);
        boolean custom = preset == FusionConfig.LensMotion.CUSTOM;
        double strength = preset == FusionConfig.LensMotion.STRONG ? 1.55 : custom ? 1 : .46;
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
