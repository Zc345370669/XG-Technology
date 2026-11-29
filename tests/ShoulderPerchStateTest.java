import dev.arglasses.reconbird.module.flight.FlightState;
import dev.arglasses.reconbird.module.flight.FlightStateMachine;
/** 无 Minecraft 依赖的回归测试：召回悬停后必须允许真实停靠。 */
public class ShoulderPerchStateTest {
    public static void main(String[] args) {
        FlightStateMachine f = new FlightStateMachine();
        check(f.transition(FlightState.TAKING_OFF), "ground to takeoff");
        check(f.transition(FlightState.FLYING), "takeoff to flight");
        check(f.transition(FlightState.HOVERING), "flight to hover");
        check(f.transition(FlightState.PERCHED), "hover to perch");
        check(f.transition(FlightState.GROUNDED), "perch to ground");
        check(!f.transition(FlightState.PERCHED), "ground must not skip flight");
        f.restore("PERCHED", 25);
        check(f.state() == FlightState.GROUNDED, "reload safe state");
        System.out.println("Shoulder perch transitions OK");
    }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    private static void check(boolean actual, String message, boolean expected) { if (actual != expected) throw new AssertionError(message); }
}
