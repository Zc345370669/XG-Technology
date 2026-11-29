package dev.arglasses.ui.backpack;

/** 输入只属于一种状态。菜单的服务器响应与本地展开动画各有生命周期。 */
public final class BackpackSession {
    public enum Mode { CLOSED, OBSERVING, REQUESTING, INTERACTING }
    public enum Animation { FULL, FAST, OFF }
    private Mode mode = Mode.CLOSED;
    private float progress;
    private long changedAt = -1;

    public Mode mode() { return mode; }

    public boolean toggle() {
        mode = mode == Mode.CLOSED ? Mode.OBSERVING : Mode.CLOSED;
        return mode == Mode.OBSERVING;
    }

    public boolean alt() {
        if (mode == Mode.OBSERVING) {
            mode = Mode.REQUESTING;
            return true;
        }
        if (mode == Mode.REQUESTING || mode == Mode.INTERACTING) mode = Mode.OBSERVING;
        return false;
    }

    public boolean menuArrived() {
        if (mode != Mode.REQUESTING) return false;
        mode = Mode.INTERACTING;
        return true;
    }

    public void close() { mode = Mode.CLOSED; }
    public void stop() { mode = Mode.CLOSED; progress = 0; changedAt = -1; }

    public float advance(long time, Animation animation) {
        // 改变目标而非重启动画：连续按 E 从当前进度反转。
        float duration = mode == Mode.CLOSED ? 250 : 550;
        float elapsed = changedAt < 0 ? 0 : Math.max(0, time - changedAt);
        changedAt = time;
        if (animation == Animation.OFF) progress = mode == Mode.CLOSED ? 0 : 1;
        else setProgress(progress + (mode == Mode.CLOSED ? -1 : 1) * elapsed / duration *
                (animation == Animation.FAST ? 2.35f : 1));
        return progress;
    }

    private void setProgress(float value) { progress = Math.clamp(value, 0, 1); }

    public static float ramp(float progress, float start, float end) {
        float t = Math.clamp((progress * 550 - start) / (end - start), 0, 1);
        return t * t * (3 - 2 * t);
    }
}
