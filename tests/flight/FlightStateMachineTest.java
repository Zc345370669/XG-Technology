import dev.arglasses.reconbird.module.flight.*;
public final class FlightStateMachineTest {
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    public static void main(String[] args) {
        FlightStateMachine m = new FlightStateMachine();
        check(m.state() == FlightState.GROUNDED, "initial");
        check(!m.transition(FlightState.FLYING), "illegal jump");
        check(m.transition(FlightState.TAKING_OFF), "takeoff");
        check(m.transition(FlightState.FLYING), "flying");
        check(m.transition(FlightState.GLIDING), "gliding");
        check(m.transition(FlightState.HOVERING), "hovering");
        check(m.transition(FlightState.LANDING), "landing");
        check(m.transition(FlightState.GROUNDED), "grounded");
        m.restore("HOVERING", 0);
        check(m.transition(FlightState.PERCHED), "perched");
        check(!m.transition(FlightState.HOVERING), "perched cannot hover");
        m.restore("INVALID", -5);
        check(m.state() == FlightState.GROUNDED && m.ticksInState() == 0, "invalid save");
        m.restore("FLYING", 7); m.tick();
        check(m.state() == FlightState.FLYING && m.ticksInState() == 8, "restore tick");
        System.out.println("FlightStateMachineTest: PASS");
    }
}
