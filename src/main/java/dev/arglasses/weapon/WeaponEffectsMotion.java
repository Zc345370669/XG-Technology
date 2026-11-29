package dev.arglasses.weapon;

import dev.arglasses.weapon.WeaponCapabilities.ChargePhase;
import dev.arglasses.weapon.WeaponCapabilities.Sample;

/** 用真实快照决定过热、满蓄力和释放；时间仅控制视觉响应。 */
public final class WeaponEffectsMotion {
    public static final int SEGMENTS = 100;
    public enum Shape { NONE, ARROWS, DIAMOND, RELEASE, CANCEL }

    private Object owner;
    private Sample sample = Sample.EMPTY;
    private float heat, heatAlpha;
    private long updated = -1, chargeAt, fullAt = -1, exitAt;
    private float exitRatio;
    private Shape shape = Shape.NONE;
    private long cycle;
    private boolean chargeKnown;

    public void observe(Object source, Sample next, long now) {
        if (source != owner) {
            owner = source;
            updated = -1;
            heat = next.heat() == null ? 0 : next.heat().ratio();
            heatAlpha = 0;
            shape = Shape.NONE;
            chargeKnown = false;
            fullAt = -1;
        }
        sample = next;
        var charge = next.charge();
        if (charge == null) {
            shape = Shape.NONE;
            return;
        }
        if (!chargeKnown || cycle != charge.cycle()) {
            cycle = charge.cycle();
            chargeKnown = true;
            chargeAt = now;
            fullAt = -1;
            shape = Shape.NONE;
        }
        boolean hadArrows = shape == Shape.ARROWS;
        boolean hadFull = shape == Shape.DIAMOND;
        if (charge.phase() == ChargePhase.CHARGING || charge.phase() == ChargePhase.HELD) {
            exitRatio = charge.ratio();
            if (charge.ratio() == 1) {
                if (fullAt < 0) fullAt = now;
                shape = Shape.DIAMOND;
            } else {
                shape = Shape.ARROWS;
            }
        } else if (charge.phase() == ChargePhase.FIRED && (hadFull || hadArrows && charge.ratio() == 1)) {
            shape = Shape.RELEASE;
            exitAt = now;
        } else if ((hadFull || hadArrows) && (charge.phase() == ChargePhase.CANCELED || charge.phase() == ChargePhase.IDLE
                || charge.phase() == ChargePhase.FIRED)) {
            shape = Shape.CANCEL;
            exitAt = now;
        }
    }

    public void advance(long now, float speed) {
        float dt = updated < 0 ? 16 : Math.clamp(now - updated, 0, 100);
        updated = now;
        var observed = sample.heat();
        if (observed == null) {
            heatAlpha = heat = 0;
            return;
        }
        heat += (observed.ratio() - heat) * easing(dt, 36 / speed);
        if (Math.abs(heat - observed.ratio()) < .00005f) heat = observed.ratio();
        float alpha = observed.ratio() > 0 || observed.locked() ? 1 : 0;
        heatAlpha += (alpha - heatAlpha) * easing(dt, (alpha > 0 ? 55 : 220) / speed);
    }

    private static float easing(float dt, float time) {
        return (float)-Math.expm1(-dt / time);
    }

    public float heat() { return heat; }
    public float heatAlpha() { return heatAlpha; }
    public boolean hot() { return sample.heat() != null && (sample.heat().locked() || sample.heat().ratio() == 1); }
    public static float segment(float ratio, int index) { return Math.clamp(ratio * SEGMENTS - index, 0, 1); }

    public Shape shape(long now, float speed) {
        return (shape == Shape.RELEASE || shape == Shape.CANCEL) && exit(now, speed) == 1 ? Shape.NONE : shape;
    }

    public float charge() { return exitRatio; }
    public float entrance(long now, float speed) { return progress(now, chargeAt, 220, speed); }
    public float wave(long now, float speed) { return fullAt < 0 ? 1 : progress(now, fullAt, 440, speed); }
    public float exit(long now, float speed) { return progress(now, exitAt, 270, speed); }

    private static float progress(long now, long start, float duration, float speed) {
        return Math.clamp((now - start) * speed / duration, 0, 1);
    }
}
