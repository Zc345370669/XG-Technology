package dev.arglasses.ui;

import java.util.Locale;
import java.util.UUID;
import static dev.arglasses.ui.LockMotion.Phase.*;

public final class LockMotionChecks {
    public static void main(String[] args) {
        var motion = new LockMotion();
        check(motion.phase() == HIDDEN && motion.opacity() == 0, "initial hidden");
        sample("hidden", motion);

        step(motion, .01f, true, false, 0);
        check(motion.phase() == ENTERING && motion.opacity() > 0 && motion.opacity() < .01f, "start easing");
        sample("entrance-start", motion);
        float start = motion.opacity(), startSize = motion.radius(), startAngle = motion.angle(1,false);
        step(motion, .19f, true, false, 0);
        check(motion.opacity() > start && motion.radius() > startSize && motion.angle(1,false) < startAngle, "coordinated entrance");
        sample("entrance-mid", motion);
        float previous = motion.offset(1);
        for (float progress : new float[]{.25f, .50f, .75f, 1f}) {
            advance(motion, .20f, 60, true, false, progress);
            check(motion.offset(1) < previous && motion.angle(1,false) > 0, "rotation and symmetric approach");
            check(!motion.coincident() && motion.fill() == 0 && motion.corners() == 0, "no center or corners before confirmation");
            previous = motion.offset(1);
            sample("host-progress-" + (int)(progress*100), motion);
        }
        float waiting = motion.join();
        advance(motion, 2, 30, true, false, Float.NaN);
        check(motion.join() == waiting && motion.fill() == 0, "missing progress stays unconfirmed");
        advance(motion, .10f, 60, true, false, .25f);
        check(motion.join() > 0 && motion.join() < waiting, "backward progress continuously retreats");
        advance(motion, .15f, 60, true, false, 1);
        step(motion, .032f, true, true, 1);
        check(!motion.coincident() && motion.fill() == 0, "before contact");
        sample("just-before-contact", motion);
        step(motion, .004f, true, true, 1);
        check(motion.coincident() && motion.offset(1) == 0 && motion.angle(1,false) == 0, "exact centers and angles");
        check(motion.fill() < .001f && motion.corners() == 0, "continuous joint contour");
        sample("coincident", motion);
        step(motion, .040f, true, true, 1);
        check(motion.fill() > 0 && motion.fill() < 1 && motion.corners() == 0, "fusion before contraction");
        sample("fusion", motion);
        advance(motion, .108f, 60, true, true, 1);
        check(motion.fill() < 1 && motion.corners() == 0, "corners stay open up to completed fusion");
        advance(motion, .01f, 60, true, true, 1);
        check(motion.fill() == 1 && motion.corners() > 0 && motion.corners() < .01f, "high contrast and start contraction");
        sample("high-contrast-and-corners-start", motion);
        advance(motion, .30f, 60, true, true, 1);
        check(motion.phase() == LOCKED && motion.fill() == 1 && motion.corners() == 1, "contraction ends");
        sample("contraction-end", motion);
        advance(motion, 2, 60, true, true, 1);
        check(motion.phase() == LOCKED && motion.opacity() == 1 && motion.corners() == 1, "stable lock");
        sample("locked-held", motion);

        step(motion,.02f,false,false,0);
        check(motion.phase() == RELEASING && motion.fill() < 1 && motion.corners() < 1 && motion.coincident(), "release reverses fill first");
        sample("lock-lost", motion);
        float faded = motion.opacity(), reverseFill = motion.fill();
        step(motion, .01f, true, true, 1);
        check(motion.opacity() > faded && motion.fill() >= reverseFill && motion.coincident(), "reacquire from same pose");
        advance(motion, .25f, 120, false, false, 0);
        check(!motion.coincident() && motion.opacity() > 0 && motion.fill() == 0, "separation while still visible");
        sample("release-separation", motion);
        advance(motion, .45f, 10, false, false, 0);
        check(motion.phase() == HIDDEN && motion.opacity()==0 && motion.join()==0, "release complete");
        sample("release-complete", motion);

        var reference = timeline(240);
        for (int fps : new int[]{10, 20, 30, 60, 144}) {
            var result = timeline(fps);
            for (int i=0; i<reference.length; i++)
                check(Math.abs(reference[i]-result[i]) < .002f, "same wall time at " + fps + " FPS");
        }
        var a = HostGuidance.find(new UUID(0,1));
        check(a != null && a == HostGuidance.find(new UUID(0,1)), "same UUID resumes same animation");
        advance(a.motion,.8f,60,true,true,1);
        for (int i=2;i<=12;i++) {
            var next=HostGuidance.find(new UUID(0,i));
            check(next != null && next != a && next.motion.phase()==HIDDEN, "new target does not share state");
        }
        check(HostGuidance.find(new UUID(0,13)) == null, "bounded tracking falls back");
        HostGuidance.clear();
        check(HostGuidance.find(new UUID(0,1)).motion.phase() == HIDDEN, "world unload clears the slot");
        System.out.println("PASS lock phases, zero-frame confirmation, symmetric contact, reverse, exact identity, world reset and 10–240 FPS");
    }

    private static float[] timeline(int fps) {
        var m = new LockMotion();
        advance(m, .4f, fps, true, false, .5f);
        advance(m, .2f, fps, true, false, 1f);
        advance(m, .24f, fps, true, true, 1f);
        float contraction = m.corners();
        advance(m, .18f, fps, false, false, 0);
        return new float[] {contraction,m.opacity(),m.join(),m.fill(),m.corners()};
    }

    private static void advance(LockMotion m, float seconds, int fps, boolean seen, boolean locked, float progress) {
        int frames = (int)Math.ceil(seconds * fps);
        for (int i=0;i<frames;i++) step(m,seconds/frames,seen,locked,progress);
    }

    private static void step(LockMotion m, float dt, boolean seen, boolean locked, float progress) {
        m.advance(dt,seen,locked,progress,1,1,1,false);
    }

    private static void sample(String name, LockMotion motion) {
        System.out.printf(Locale.ROOT,"FRAME,%s,%s,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f%n", name,
                motion.phase(), motion.opacity(), motion.offset(1), motion.radius(), motion.angle(1,false),
                motion.fill(), motion.corners());
    }

    private static void check(boolean expected, String description) {
        if (!expected) throw new AssertionError(description);
    }
}
