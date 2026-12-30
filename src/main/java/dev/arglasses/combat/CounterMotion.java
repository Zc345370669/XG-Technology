package dev.arglasses.combat;

/** 只负责表现，跨多档时只触发最高一档。时钟与弹字独立，弹字晚到不能重启补间。 */
final class CounterMotion {
    private double start, end;
    private long changed, milestone = -1000;
    private int strength;

    static int tier(double value) {
        if (value < 10 || !Double.isFinite(value)) return 0;
        int decade = (int)Math.floor(Math.log10(value));
        double unit = Math.pow(10, decade);
        return 3 * (decade - 1) + (value >= 5 * unit ? 3 : value >= 2.5 * unit ? 2 : 1);
    }

    void update(double value, double delta, long now) {
        // 补发历史数值直接落位。若同时命中，只播放当刻造成的增量。
        double prior = Math.max(0, value - delta);
        boolean fresh = delta > 0 && value > end;
        start = !fresh ? value : Math.abs(prior - end) <= .0001 ? shown(now) : prior;
        if (fresh && tier(value) > tier(prior)) {
            strength = tier(value);
            milestone = now;
        } else if (!fresh) milestone = -1000;
        end = value;
        changed = now;
    }

    double shown(long now) {
        double u = Math.clamp((now - changed) / 178., 0., 1.);
        return start + (end - start) * (1 - Math.pow(1 - u, 3));
    }

    double pulse(long now) {
        double t = Math.clamp((now - milestone) / 420., 0., 1.);
        double lift = t < .25 ? Math.sin(t * Math.PI * 2) : .5 + .5 * Math.cos((t - .25) * Math.PI / .75);
        return lift * Math.min(1., .57 + strength * .085);
    }
}
