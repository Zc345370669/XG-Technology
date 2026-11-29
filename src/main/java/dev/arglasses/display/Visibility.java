package dev.arglasses.display;

/** 去抖门：连续成立 70 毫秒后打开，条件结束后保留 550 毫秒。 */
public final class Visibility {
    private long begin = -1;
    private long last = -1;
    private boolean shown;
    private DisplayProfile.Mode previous;

    public void reset() {
        begin = last = -1;
        shown = false;
    }

    public boolean update(DisplayProfile.Mode mode, boolean ready, boolean trigger, boolean manual, long now) {
        if (previous != mode) {
            reset();
            previous = mode;
        }
        if (!ready || mode == DisplayProfile.Mode.OFF) {
            begin = last = -1;
            return shown = false;
        }
        if (mode == DisplayProfile.Mode.ALWAYS) return shown = true;
        if (mode == DisplayProfile.Mode.MANUAL) return shown = manual;
        if (trigger) {
            // 玩家暂停或离开后不利用失去采样的间隔完成防抖。
            if (begin < 0 || !shown && now - begin > 260) begin = now;
            if (now - begin >= 70) shown = true;
            if (shown) last = now;
        } else {
            begin = -1;
            if (last < 0 || now - last >= 550) shown = false;
        }
        return shown;
    }
}
