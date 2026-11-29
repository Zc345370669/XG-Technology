package dev.arglasses.display;

import net.minecraft.Util;

/** TaCZ 已确认的本地击中、爆头和击杀时间，由可选渲染钩子记录。 */
public final class TaczFeedback {
    private static long hit = -1, head = -1, kill = -1;
    private static int streak;

    private TaczFeedback() {}

    public static void hit() { hit = Util.getMillis(); }
    public static void headshot() { head = Util.getMillis(); }
    public static void kill() {
        long now = Util.getMillis();
        streak = streak(now) + 1;
        kill = now;
    }

    public static void clearMarks() { hit = head = -1; }
    public static void clearKills() { kill = -1; streak = 0; }
    public static void clear() { clearMarks(); clearKills(); }

    public static float flash(long now) {
        long last = Math.max(hit, kill);
        return last < 0 ? 0 : Math.clamp(1 - (now - last) / 300f, 0, 1);
    }

    public static boolean headshot(long now) { return head >= 0 && now - head < 300; }
    public static boolean killed(long now) { return kill >= 0 && now - kill < 300; }
    public static int streak(long now) {
        return TaczPanelSource.showKills() && kill >= 0 && now - kill < TaczPanelSource.killDuration() ? streak : 0;
    }
}
