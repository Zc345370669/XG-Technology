import dev.arglasses.reconbird.module.navigation.StuckRecoveryTracker;

public final class StuckRecoveryTest {
    public static void main(String[] args) {
        StuckRecoveryTracker tracker = new StuckRecoveryTracker();
        check(!tracker.sample(0, 0, 0, 0), "initial sample");
        check(!tracker.sample(0, 0, 0, 20), "first stalled interval");
        check(!tracker.sample(0, 0, 0, 40), "second stalled interval");
        check(tracker.sample(0, 0, 0, 60), "replan after three stalled intervals");
        check(!tracker.sample(1, 0, 0, 80) && tracker.moving(), "progress resumes");
        tracker.reset();
        check(!tracker.sample(1, 0, 0, 160) && !tracker.moving(), "new target resets tracking");
        check(!tracker.sample(1, 0, 0, 10), "tick counter reset");
        check(!tracker.sample(Double.NaN, 0, 0, 20), "invalid sample ignored");
        System.out.println("StuckRecoveryTest: PASS");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
