package dev.arglasses.core.smart;

/** 通信科技下的距离规则。侦察与仓储沿用各自的距离策略及上限。 */
public final class CommunicationRange {
    private CommunicationRange() {}

    static double recon(double bonus) { return 128 + Math.min(64, bonus); }

    public static int storage(int level, int base, int maximum) {
        int start = Math.clamp(base, 4, maximum);
        long extended = (long) start << Math.clamp(level, 0, 5);
        return (int) Math.min(maximum, extended);
    }
}
