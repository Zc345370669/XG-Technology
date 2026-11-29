package dev.arglasses.ui;

/** Frame-time integration of the lock animation. Host confirmation is the only path into fusion. */
final class LockMotion {
    enum Phase { HIDDEN, ENTERING, ACQUIRING, ALIGNING, FUSING, LOCKED, RELEASING }

    private static final float ENTRANCE = .40f, ALIGN = .22f, FUSION = .15f, CORNERS = .30f;
    private static final float APPROACH_LIMIT = .84f;
    private float presence, alignment, fusion, contraction;
    private Phase phase = Phase.HIDDEN;

    void reset() {
        presence = alignment = fusion = contraction = 0;
        phase = Phase.HIDDEN;
    }

    void advance(float seconds, boolean seen, boolean confirmed, float progress,
                 float entrance, float rotation, float corners, boolean reduced) {
        if (!Float.isFinite(seconds) || seconds <= 0) return;
        float dt = Math.min(seconds, .25f);
        float pace = reduced ? 1.35f : 1;
        float appear = entrance * pace / ENTRANCE;
        float turn = rotation * pace / ALIGN;
        float blend = pace / FUSION;
        float shrink = corners * pace / CORNERS;
        if (seen && confirmed) {
            float toFullSize = (1 - presence) / appear;
            if (toFullSize > 0) turn = Math.min(turn, (1 - alignment) / toFullSize);
            float toContact = turn == 0 ? toFullSize : Math.max(toFullSize, (1 - alignment) / turn);
            presence = move(presence, 1, dt * appear);
            alignment = move(alignment, 1, dt * turn);
            float afterContact = Math.max(0, dt - toContact);
            float toFill = (1 - fusion) / blend;
            fusion = move(fusion, 1, afterContact * blend);
            contraction = move(contraction, 1, Math.max(0, afterContact - toFill) * shrink);
            phase = !coincident() ? Phase.ALIGNING : contraction < 1 ? Phase.FUSING : Phase.LOCKED;
        } else {
            // Reverse the same curve and spend only the remainder of the frame after the fill clears.
            float toOutline = fusion / blend;
            fusion = move(fusion, 0, dt * blend);
            contraction = move(contraction, 0, dt * shrink);
            float goal = !seen ? 0 : Float.isFinite(progress)
                    ? APPROACH_LIMIT * Math.clamp(progress, 0, 1) : Math.min(alignment, APPROACH_LIMIT);
            alignment = move(alignment, goal, Math.max(0, dt - toOutline) * turn);
            presence = move(presence, seen ? 1 : 0, dt * (seen ? appear : pace / .58f));
            if (!seen && presence == 0) reset();
            else phase = !seen ? Phase.RELEASING : presence < 1 ? Phase.ENTERING : Phase.ACQUIRING;
        }
    }

    private static float move(float value, float target, float step) {
        if (Math.abs(target - value) <= step + 1e-6f) return target;
        return value + Math.copySign(step, target - value);
    }

    static float ease(float t) { return t * t * (3 - 2 * t); }
    Phase phase() { return phase; }
    float opacity() { return ease(presence); }
    float join() { return ease(alignment); }
    float fill() { return ease(fusion); }
    float corners() { return ease(contraction); }
    boolean coincident() { return alignment == 1; }

    float offset(float intensity) { return (1 - join()) * (8 + 4 * (1 - opacity()) * intensity); }
    float radius() { return 3.6f + 2.4f * opacity(); }
    float angle(float intensity, boolean reduced) {
        // Signed angle is applied symmetrically. Both endpoints use exactly the same zero-angle geometry.
        return (1 - join()) * (2.20f - .85f * opacity()) * intensity * (reduced ? .35f : 1);
    }
    float contourAlpha(float opacity) {
        float joint = ease(Math.clamp((join() - .90f) / .10f, 0, 1));
        float coincidentAlpha = 1 - (float)Math.sqrt(1 - opacity);
        return opacity + (coincidentAlpha - opacity) * joint;
    }
}
