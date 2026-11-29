package dev.arglasses.hologram;

import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.projection.SpatialPlane;
import dev.arglasses.ui.LayoutSettings.Transform;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** 客户端运动入口。只记当前世界、玩家和载具的真实样本。 */
public final class ProjectionFeedback {
    private static final PhysicalResponse RESPONSE = new PhysicalResponse();
    private static Object world, owner, mount;
    private static Vec3 position, velocity = Vec3.ZERO;
    private static boolean grounded;
    private static float yaw, pitch, mountYaw, mountPitch, mountTurn, mountTilt;
    private static long framed, ticked;
    private static long blastTick = Long.MIN_VALUE;
    private static Vec3 blastCenter;
    private static boolean enabled;
    private static Float lastBank;
    private static float bankSpeed;

    private ProjectionFeedback() {}

    public static PhysicalResponse response() { return RESPONSE; }

    public static void tick(Minecraft mc, boolean active, ProjectionSettings options, long now) {
        var player = mc.player;
        if (!active || player == null || mc.level == null || mc.isPaused() || !options.physicsFeedback) {
            if (enabled) clear();
            return;
        }
        var vehicle = player.getVehicle();
        var actor = vehicle == null ? player : vehicle;
        var next = actor.position();
        if (!enabled || world != mc.level || owner != player || mount != vehicle || now - ticked > 400
                || position == null || next.distanceToSqr(position) > 36) {
            clear();
            enabled = true;
            owner = player; world = mc.level; mount = vehicle;
            position = next;
            yaw = player.getYRot(); pitch = player.getXRot();
            mountYaw = actor.getYRot(); mountPitch = actor.getXRot();
            grounded = actor.onGround();
            ticked = now;
            return;
        }
        var observed = next.subtract(position);
        var delta = observed.subtract(velocity);
        float strength = (float)delta.length();
        boolean landed = actor.onGround() && !grounded && velocity.y < -.18;
        // 小步态变化仅驱动惯性；高速变化、着地和真实水流等共用同一加速度路径。
        if ((landed || strength > .32f) && (blastTick == Long.MIN_VALUE || mc.level.getGameTime() - blastTick > 1)) {
            push(player.getYRot(), delta.x, landed ? Math.max(.18, delta.y) : delta.y, delta.z, options.stackImpacts);
        }
        // 载具本身的旋转使用已同步姿态，乘员无需主动转头。
        mountTurn = vehicle == null ? 0 : Math.clamp(-Mth.wrapDegrees(actor.getYRot() - mountYaw) * 1.2f, -10, 10);
        mountTilt = vehicle == null ? 0 : Math.clamp(-(actor.getXRot() - mountPitch), -8, 8);
        mountYaw = actor.getYRot();
        mountPitch = actor.getXRot();
        grounded = actor.onGround();
        position = next;
        velocity = observed;
        ticked = now;
    }

    /** 可选客户端适配器可在游戏线程提交世界方向的真实冲击，连续震源按刻提交。 */
    public static void externalImpulse(Vec3 worldAcceleration) {
        if (!enabled || worldAcceleration == null) return;
        var options = dev.arglasses.ui.ClientEvents.projection();
        if (options.externalFeedback) push(yaw, worldAcceleration.x, worldAcceleration.y, worldAcceleration.z, options.stackImpacts);
    }

    /** 同一位置与世界刻的爆炸只提交一次。客户端物理冲量与中继模组共享此入口。 */
    public static void explosion(Minecraft mc, Vec3 center, float power, Vec3 knockback) {
        if (!enabled || mc.level != world || mc.player != owner || !Float.isFinite(power) || power <= 0) return;
        long tick = mc.level.getGameTime();
        if (blastTick == tick && center.equals(blastCenter)) return;
        Vec3 away = mc.player.getEyePosition().subtract(center);
        double exposure = Math.max(0, 1 - away.length() / Math.max(5, power * 3.6));
        if (exposure <= 0 && knockback.lengthSqr() < .001) return;
        blastTick = tick;
        blastCenter = center;
        externalImpulse(knockback.add(away.normalize().scale(exposure * Math.min(.95, power * .1))));
        if (Boolean.getBoolean("arglasses.physicsProfile"))
            com.mojang.logging.LogUtils.getLogger().info("AR physics explosion tick={} overload={}", tick, RESPONSE.overload());
    }

    /** 相机空间动画姿态。只传给绘制和反投影，不调整世界坐标或输入方向。 */
    public record Pose(float x, float y, float depth, float pitch, float yaw, float roll,
                       float splitX, float splitY, float surge) {
        public static final Pose STILL = new Pose(0, 0, 0, 0, 0, 0, 0, 0, 0);

        public SpatialPlane plane(float anchorX, float anchorY, float z, float scale, float basePitch, float baseYaw,
                                  float baseRoll, float focal, float extent, float perspective) {
            return SpatialPlane.create(anchorX + x, anchorY + y, z + depth, scale,
                    basePitch + pitch, baseYaw + yaw, baseRoll + roll, focal, extent).perspective(perspective);
        }
    }

    public static Pose pose(Transform style, float role) { return pose(style, role, 0); }

    /** 按模块角色、视差、深度、动画强度和全局惯性混合快慢两个模拟层。 */
    public static Pose pose(Transform style, float role, float layerDepth) {
        var options = dev.arglasses.ui.ClientEvents.projection();
        if (!enabled || !options.physicsFeedback || !style.animated() || options.moveInertia <= 0 || role <= 0
                || Minecraft.getInstance().screen != null) return Pose.STILL;
        float gain = PhysicalResponse.gain(options.moveInertia, role, style.depth() + layerDepth)
                * options.motionProfile.multiplier * style.parallax() * Math.min(1.5f, style.animationStrength());
        if (gain == 0) return Pose.STILL;
        float instability = options.projectionInstability;
        float fast = Math.clamp(.72f - (style.depth() + layerDepth) * .006f, .22f, .9f);
        float x = Mth.lerp(fast, RESPONSE.delayedX(), RESPONSE.x());
        float y = Mth.lerp(fast, RESPONSE.delayedY(), RESPONSE.y());
        return new Pose(x * gain, y * gain, RESPONSE.depth() * gain * instability * 2.5f,
                RESPONSE.pitch() * gain * instability * .82f, RESPONSE.yaw() * gain * instability * .82f,
                (RESPONSE.roll() + bankSpeed * .8f) * gain * instability, (RESPONSE.delayedX() - x) * gain,
                (RESPONSE.delayedY() - y) * gain, RESPONSE.overload() * Math.min(1, gain * instability));
    }

    /** 机体滚转来自正在乘坐的适配器快照，缺失时清除遗留姿态。 */
    public static void vehicleBank(Object vehicle, Float bank) {
        if (!enabled || mount == null || mount != vehicle || bank == null || !Float.isFinite(bank)) {
            lastBank = null;
            bankSpeed = 0;
            return;
        }
        bankSpeed = lastBank == null ? 0 : Math.clamp(Mth.wrapDegrees(lastBank - bank), -14, 14);
        lastBank = bank;
    }

    private static void push(float heading, double x, double y, double z, boolean stack) {
        double a = Math.toRadians(heading), c = Math.cos(a), s = Math.sin(a);
        RESPONSE.impulse((float)(x*c+z*s), (float)y, (float)(-x*s+z*c), stack);
    }

    public static void frame(Minecraft mc, ProjectionSettings options, long now) {
        if (!enabled || !options.physicsFeedback) return;
        if (mc.player != owner || mc.level != world || mc.isPaused()) {
            clear();
            return;
        }
        float dt = framed == 0 ? 0 : Math.clamp((now - framed) * .001f, .001f, .08f);
        var camera = mc.gameRenderer.getMainCamera();
        float nextYaw = camera.getYRot(), nextPitch = camera.getXRot();
        double a = Math.toRadians(nextYaw), c = Math.cos(a), s = Math.sin(a);
        float turn = dt > 0 ? Math.clamp(-Mth.wrapDegrees(nextYaw-yaw) * .075f/dt, -18, 18) : 0;
        float tilt = dt > 0 ? Math.clamp(-(nextPitch-pitch) * .065f/dt, -15, 15) : 0;
        RESPONSE.advance(dt, (float)(velocity.x*c+velocity.z*s), (float)velocity.y,
                (float)(-velocity.x*s+velocity.z*c), Math.clamp(turn + mountTurn, -18, 18), Math.clamp(tilt + mountTilt, -15, 15), 1,
                options.impactStrength, options.recoverySpeed);
        yaw = nextYaw;
        pitch = nextPitch;
        framed = now;
    }

    private static void clear() {
        RESPONSE.reset();
        enabled = false;
        owner = world = mount = null;
        position = null; velocity = Vec3.ZERO;
        framed = 0;
        mountTurn = mountTilt = 0;
        blastTick = Long.MIN_VALUE;
        blastCenter = null;
        vehicleBank(null, null);
    }
}
