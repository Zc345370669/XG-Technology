package dev.arglasses.display;

/** 仅记录已经确认的弹匣变化，最后一次有效射击之后保留三秒。 */
public final class AmmoActivity {
    private long until = Long.MIN_VALUE;
    private long visibleSince;
    private int rounds = -1;
    private boolean reloading;

    public void clear() { until = Long.MIN_VALUE; visibleSince=0; rounds = -1; reloading = false; }

    public void sample(int amount, boolean cooldown, boolean reload, long now) {
        boolean shot=cooldown && amount<rounds && !reload && !reloading;
        if((shot || reload) && alpha(now)<=0) visibleSince=now;
        if(shot) until=now+3000;
        rounds = amount;
        reloading = reload;
    }

    public float alpha(long now) {
        return reloading ? 1 : (float)Math.clamp((until - (double)now) / 320, 0, 1);
    }

    /** 开火或换弹首次激活时快速渐显，连发只延长计时。 */
    public float entry(long now) {
        return (float)Math.clamp((now-visibleSince)/85d,.08,1);
    }

    public static int warning(int amount, int capacity) {
        if (amount <= 0) return 5;
        if (amount == 1) return 4;
        if (capacity <= 0) return 0;
        float ratio = amount / (float)capacity;
        return ratio <= .15f ? 3 : ratio <= .30f ? 2 : ratio <= .50f ? 1 : 0;
    }
}
