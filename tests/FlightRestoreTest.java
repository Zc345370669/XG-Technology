import dev.arglasses.reconbird.module.flight.*;
public final class FlightRestoreTest {
 public static void main(String[] args) {
   FlightStateMachine m = new FlightStateMachine();
   m.restore("PERCHED", 55);
   if (m.state()!=FlightState.GROUNDED || m.ticksInState()!=0) throw new AssertionError("perched persisted after reload or stale tick counter");
   m.restore("FLYING", 3);
   if (m.state()!=FlightState.FLYING || m.ticksInState()!=3) throw new AssertionError("flight restore");
   m.restore("UNKNOWN", 87);
   if (m.state()!=FlightState.GROUNDED || m.ticksInState()!=0) throw new AssertionError("invalid restore");
   System.out.println("FlightRestoreTest OK");
 }
}
