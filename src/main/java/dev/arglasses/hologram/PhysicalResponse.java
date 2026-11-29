package dev.arglasses.hologram;

import dev.arglasses.projection.SpatialMotion;

/** 单次采样供 HUD 和背包共同使用。平移输入为相机向量上的块/刻。 */
public final class PhysicalResponse {
    private final SpatialMotion lateral = new SpatialMotion(), tensional = new SpatialMotion();
    private final SpatialMotion delayed = new SpatialMotion();
    private float impactX, impactY, impactZ, accumulated, overload, pitch, yaw;

    public void reset() {
        lateral.reset(1);
        tensional.reset(1);
        delayed.reset(1);
        impactX = impactY = impactZ = accumulated = overload = pitch = yaw = 0;
    }

    public void impulse(float right, float up, float forward, boolean stack) {
        if (!Float.isFinite(right) || !Float.isFinite(up) || !Float.isFinite(forward)) return;
        float magnitude = (float)Math.sqrt(right * right + up * up + forward * forward);
        accumulated = Math.min(2.4f, stack ? accumulated + magnitude : Math.max(accumulated, magnitude));
        overload = Math.max(overload, Math.clamp((accumulated - .65f) * .87f, 0, 1));
        impactX = combine(impactX, right, stack);
        impactY = combine(impactY, up, stack);
        impactZ = combine(impactZ, forward, stack);
    }

    private static float combine(float old, float next, boolean stack) {
        if (!Float.isFinite(next)) return old;
        return Math.clamp(stack ? old + next : Math.abs(next) >= Math.abs(old) ? next : old, -1f, 1f);
    }

    public void advance(float dt, float right, float up, float forward, float yaw, float pitch,
                        float inertia, float impact, float recovery) {
        float decay = (float)Math.exp(-dt * (3.2f + recovery * 4));
        float damping = 9 + 9 * recovery;
        lateral.step(dt, (-right * 23 + yaw) * inertia + impactX * 20 * impact,
                up * 21 * inertia + pitch * inertia + impactY * 17 * impact,
                0, 1, 0, damping);
        tensional.step(dt, (-forward * 28) * inertia + impactZ * 19 * impact,
                (-right * 12 + yaw * .5f) * inertia + impactX * 13 * impact,
                0, 1, 0, damping);
        delayed.step(dt, lateral.x, lateral.y, 0, 1, 0, Math.max(5, damping * .65f));
        float turnRate = 1 - (float)Math.exp(-dt * 14);
        this.pitch += ((pitch + up * 15) * inertia + impactY * 17 * impact - this.pitch) * turnRate;
        this.yaw += ((yaw - right * 7) * inertia + impactX * 14 * impact - this.yaw) * turnRate;
        accumulated *= (float)Math.exp(-dt * 2.1f);
        overload *= (float)Math.exp(-dt * 3.7f);
        impactX *= decay; impactY *= decay; impactZ *= decay;
    }

    public float x() { return lateral.x; }
    public float y() { return lateral.y; }
    public float depth() { return tensional.x; }
    public float roll() { return tensional.y; }
    public float delayedX() { return delayed.x; }
    public float delayedY() { return delayed.y; }
    public float pitch() { return pitch; }
    public float yaw() { return yaw; }
    public float overload() { return overload; }
    /** 把统一强度和模块深度转换为当前投影的倍率。 */
    public static float gain(float strength, float role, float depth) {
        return Math.clamp(strength, 0, 1.5f) * role * layerWeight(depth);
    }

    public static float layerWeight(float depth) { return Math.clamp(1.2f - depth / 180, .42f, 1.35f); }
}
