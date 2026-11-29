import dev.arglasses.reconbird.module.flight.FlightState;
public class FlightStateWireIdTest {
    public static void main(String[] args) {
        for (FlightState state : FlightState.values()) {
            if (FlightState.fromWireId(state.wireId()) != state) throw new AssertionError(state);
        }
        if (FlightState.fromWireId(-1) != FlightState.GROUNDED) throw new AssertionError();
        if (FlightState.fromWireId(999) != FlightState.GROUNDED) throw new AssertionError();
        System.out.println("FlightState wire IDs OK");
    }
}
