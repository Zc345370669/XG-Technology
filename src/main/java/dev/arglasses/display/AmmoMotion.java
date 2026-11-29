package dev.arglasses.display;

/** 区分射击、装填、换枪与容量变化。快照合并时仍能捕获十位跨越。 */
public final class AmmoMotion {
    private int rounds = -1, capacity = -1, previous = -1;
    private boolean reloading;
    private long spentAt = -1, milestoneAt = -1, loadedAt = -1, reloadEndedAt = -1;
    private float spring, speedAtSpring, queued;
    private long frameAt = -1;

    public record Frame(int previous, float recoil, float milestone, float ring, float ghost, float loaded) {}

    public static boolean crossedTen(int before, int after) {
        return after >= 0 && after < before && before / 10 > after / 10;
    }

    public void reset() {
        rounds = capacity = previous = -1;
        spentAt = milestoneAt = loadedAt = reloadEndedAt = -1;
        reloading = false;
        spring = speedAtSpring = queued = 0;
        frameAt = -1;
    }

    /** 同一快照只处理一次。没有实际新增弹量的换弹中断不触发装填反馈。 */
    public void observe(int count, int max, boolean reload, boolean shotEvidence, long now) {
        if (count < 0 || count == rounds && max == capacity && reload == reloading) return;
        if (max != capacity) reset();
        if (rounds >= 0 && count < rounds && !reload && !reloading && shotEvidence) {
            queued = Math.min(2.4f, queued + Math.min(3, rounds - count));
            previous = rounds;
            spentAt = now;
            if (max > 0 && crossedTen(rounds, count)) milestoneAt = now;
        } else if (rounds >= 0 && count > rounds && (reload || reloading)) {
            loadedAt = now;
        }
        if (reloading && !reload) reloadEndedAt = now;
        rounds = count;
        capacity = max;
        reloading = reload;
    }

    /** 备用弹药显示随真实换弹开启，随后平滑淡出。 */
    public float reserveAlpha(long now) {
        return reloading ? 1 : sample(now, reloadEndedAt, 380);
    }

    public Frame frame(long now, float duration, float speed) {
        // 推进阻尼弹簧后才注入新冲量，连射不清零位置或速度。
        float dt = frameAt < 0 ? 0 : Math.clamp((now - frameAt) * speed / duration, 0, 4);
        float decay = (float)Math.exp(-dt * 11);
        float c = (float)Math.cos(dt * 17), s = (float)Math.sin(dt * 17);
        float old = spring;
        spring = (old * c + speedAtSpring * s) * decay;
        speedAtSpring = (speedAtSpring * c - old * s) * decay;
        if (queued > 0) {
            spring = Math.clamp(spring + Math.min(1.4f, (1.30f - spring) * .73f * queued), -.4f, 1.5f);
            speedAtSpring = Math.min(1.6f, speedAtSpring + .33f * queued);
            queued = 0;
        }
        frameAt = now;
        float milestone = sample(now, milestoneAt, duration / speed);
        float progress = 1 - milestone;
        return new Frame(previous, spring,
                milestone * milestone * (float)Math.cos(progress * 11),
                milestone > 0 && progress < .74f ? progress / .74f : -1,
                sample(now, spentAt, duration * .32f), sample(now, loadedAt, duration * .7f));
    }

    private static float sample(long now, long start, float duration) {
        return start < 0 ? 0 : Math.clamp(1 - (now - start) / Math.max(1, duration), 0, 1);
    }
}
