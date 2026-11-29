import dev.arglasses.reconbird.module.flight.FlightState;
import dev.arglasses.reconbird.module.flight.FlightStateMachine;
import java.util.Set;

/** 逐一验证每对飞行阶段，非法请求不得清空当前阶段的计时。 */
public final class FlightTransitionMatrixTest {
    public static void main(String[] args) {
        int count = 0;
        for (FlightState from : FlightState.values()) {
            for (FlightState to : FlightState.values()) {
                FlightStateMachine machine = new FlightStateMachine();
                if (from == FlightState.PERCHED) {
                    machine.restore("HOVERING", 0);
                    machine.transition(FlightState.PERCHED);
                    machine.tick();
                } else {
                    machine.restore(from.name(), 1);
                }
                boolean allowed = nextStates(from).contains(to);
                if (machine.canTransition(to) != allowed || machine.transition(to) != allowed
                        || machine.state() != (allowed ? to : from)
                        || machine.ticksInState() != (allowed ? 0 : 1)) {
                    throw new AssertionError(from + " -> " + to);
                }
                if (machine.transition(null)) throw new AssertionError("null transition");
                count++;
            }
        }
        System.out.println("FlightTransitionMatrixTest: PASS (" + count + " state pairs)");
    }

    private static Set<FlightState> nextStates(FlightState state) {
        return switch (state) {
            case GROUNDED -> Set.of(FlightState.TAKING_OFF);
            case TAKING_OFF -> Set.of(FlightState.FLYING, FlightState.HOVERING, FlightState.LANDING);
            case FLYING -> Set.of(FlightState.GLIDING, FlightState.HOVERING, FlightState.LANDING);
            case GLIDING -> Set.of(FlightState.FLYING, FlightState.HOVERING, FlightState.LANDING);
            case HOVERING -> Set.of(FlightState.FLYING, FlightState.GLIDING, FlightState.LANDING, FlightState.PERCHED);
            case LANDING -> Set.of(FlightState.GROUNDED, FlightState.TAKING_OFF);
            case PERCHED -> Set.of(FlightState.GROUNDED, FlightState.TAKING_OFF);
        };
    }
}
