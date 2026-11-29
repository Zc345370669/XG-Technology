package dev.arglasses.hologram;

/** 局部法向悬停和按压。状态存于控件实例，输入事件不改变已绘制的交点。 */
public final class HologramInteraction {
    private int hovered = -1, leaving = -1, pressed = -1;
    private float lift, previousLift, pressure;
    private long last, tapped;

    public void update(int target, long now, float speed, boolean enabled) {
        if (!enabled) {
            hovered = leaving = pressed = -1;
            lift = previousLift = pressure = 0;
            last = now;
            return;
        }
        float dt = last == 0 ? .016f : Math.clamp((now-last)*.001f, .001f, .1f);
        last = now;
        if (hovered != target) {
            if (target == leaving) {
                float old = lift;
                lift = previousLift;
                previousLift = old;
            } else {
                previousLift = lift;
                lift = 0;
            }
            leaving = hovered;
            hovered = target;
        }
        float blend = (float)-Math.expm1(-17 * dt * speed);
        lift += ((hovered >= 0 ? 1 : 0) - lift) * blend;
        previousLift *= 1-blend;
        if (previousLift < .005f) leaving = -1;
        pressure = pressed < 0 ? 0 : clickPressure(now-tapped, speed);
        if (now-tapped > 400) pressed = -1;
    }

    public static float clickPressure(long age, float speed) {
        float seconds = Math.max(0, age) * .001f * speed;
        return Math.min(1, seconds*45) * (float)Math.exp(-seconds*10);
    }

    public void press(int slot, long now) {
        pressed = slot;
        tapped = now;
    }

    public int hovered() { return hovered; }
    public int leaving() { return leaving; }
    public int pressed() { return pressed; }

    public float hover(int slot) {
        return slot == hovered ? lift : slot == leaving ? previousLift : 0;
    }

    public float depth(int slot, float distance, float compression) {
        return -hover(slot)*distance + (slot == pressed ? pressure*compression : 0);
    }

    public float pulse(int slot, long now) {
        if (slot != pressed) return 0;
        return Math.clamp(1-(now-tapped)/240f, 0, 1);
    }
}
