package dev.arglasses.display;

/** 换弹事实来自宿主。计时只控制显示插值，旧武器和无可靠读数会即时清空。 */
public final class ReloadReveal {
    private float openness;
    private boolean loading;
    private long sampledAt = -1;
    private String text;

    public void reset() {
        openness = 0;
        loading = false;
        sampledAt = -1;
        text = null;
    }

    public void observe(boolean reloading, String reserve) {
        if (reserve == null) { reset(); return; }
        loading = reloading;
        if (reloading || openness > 0) text = reserve;
    }

    public float step(long now) {
        if (sampledAt < 0) sampledAt = now;
        float elapsed = Math.clamp(now - sampledAt, 0, 80);
        sampledAt = now;
        openness = Math.clamp(openness + (loading ? elapsed / 145f : -elapsed / 205f), 0, 1);
        if (openness == 0 && !loading) text = null;
        return openness * openness * (3 - 2 * openness);
    }

    public String text() { return text; }
}
