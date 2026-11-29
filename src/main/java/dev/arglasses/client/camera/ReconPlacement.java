package dev.arglasses.client.camera;

import java.util.List;

/** GUI 安全区评分。普通实体的短暂遮挡须连续命中才移动窗口。 */
public final class ReconPlacement {
    public record Zone(float x, float y, float halfWidth, float halfHeight, float priority) {
        public Zone {
            if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(halfWidth) || !Float.isFinite(halfHeight)
                    || !Float.isFinite(priority) || halfWidth < 0 || halfHeight < 0 || priority < 0)
                throw new IllegalArgumentException("HUD zone");
        }
    }
    public record Position(float x, float y, float width, float obstruction) {}
    private static final float[][] SHIFTS = {
            {0, 0}, {-.28f, 0}, {0, .30f}, {-.28f, .30f}, {-.55f, 0}, {0, .65f}, {-.55f, .50f}};
    private static final float[] SCALES = {1, .84f, .67f, .54f};
    private Position chosen;
    private int obstructed, clear, cooldown;

    public void reset() {
        chosen = null;
        obstructed = clear = cooldown = 0;
    }

    /** 低频更新目标位置。渲染帧负责插值，关键区域可立即触发避让。 */
    public Position update(float screenW, float screenH, float desiredX, float desiredY, float width, float aspect,
                           boolean reposition, float range, List<Zone> zones) {
        var home = candidate(screenW, screenH, desiredX, desiredY, width, aspect, zones);
        if (!reposition) return chosen = home;
        if (chosen == null || Math.abs(chosen.width - width) > width * .55f) chosen = home;
        var current = candidate(screenW, screenH, chosen.x, chosen.y, chosen.width, aspect, zones);
        if (cooldown > 0) cooldown--;
        if (home.obstruction < .075f) {
            if (++clear >= 5 && cooldown == 0 || current.obstruction > .30f) {
                chosen = home;
                obstructed = 0;
            }
        } else {
            clear = 0;
        }
        if (current.obstruction > .13f || home.obstruction > .13f && chosen.equals(home)) obstructed++;
        else obstructed = 0;
        if (current.obstruction >= .45f || obstructed >= 3 && cooldown == 0) {
            var best = home;
            float bestScore = score(home, home, screenW, screenH);
            for (float factor : SCALES) {
                for (var shift : SHIFTS) {
                    var next = candidate(screenW, screenH, desiredX + shift[0] * width * range,
                            desiredY + shift[1] * width * range, width * factor, aspect, zones);
                    float score = score(next, home, screenW, screenH);
                    if (score < bestScore) { best = next; bestScore = score; }
                }
            }
            for (int i = 0; i < 4; i++) {
                float offset = width * .34f;
                var next = candidate(screenW, screenH, (i & 1) == 0 ? offset : screenW - offset,
                        i < 2 ? offset : screenH - offset, width * .67f, aspect, zones);
                float score = score(next, home, screenW, screenH) + .22f;
                if (score < bestScore) { best = next; bestScore = score; }
            }
            chosen = best;
            obstructed = 0;
            cooldown = 5;
        }
        return chosen = candidate(screenW, screenH, chosen.x, chosen.y, chosen.width, aspect, zones);
    }

    public static Position candidate(float screenW, float screenH, float x, float y, float width,
                                     float aspect, List<Zone> zones) {
        float margin = Math.max(5, Math.min(screenW, screenH) * .038f);
        float w = Math.min(width, Math.min((screenW - margin * 2) / 1.17f, (screenH - margin * 2) / (.18f + 1.10f / aspect)));
        w = Math.max(1, w);
        float halfW = w * .58f, halfH = w * .55f / aspect, header = w * .16f;
        x = Math.clamp(x, halfW + margin, Math.max(halfW + margin, screenW - halfW - margin));
        y = Math.clamp(y, halfH + header + margin, Math.max(halfH + header + margin, screenH - halfH - margin));
        float penalty = 0;
        for (var z : zones) {
            float overlapW = Math.min(x + halfW, z.x + z.halfWidth) - Math.max(x - halfW, z.x - z.halfWidth);
            float overlapH = Math.min(y + halfH, z.y + z.halfHeight) - Math.max(y - halfH - header, z.y - z.halfHeight);
            if (overlapW > 0 && overlapH > 0) {
                float windowArea = 2 * halfW * (2 * halfH + header);
                penalty += (overlapW * overlapH / windowArea + (z.priority >= 3 ? .21f : 0)) * z.priority;
            }
        }
        return new Position(x, y, w, penalty);
    }

    private static float score(Position p, Position home, float w, float h) {
        return p.obstruction * 2 + .65f * Math.abs(p.x - home.x) / w + .8f * Math.abs(p.y - home.y) / h
                + .32f * (1 - p.width / home.width);
    }
}
