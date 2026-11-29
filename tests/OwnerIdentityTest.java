import dev.arglasses.reconbird.module.core.OwnerIdentity;
import java.util.UUID;

public final class OwnerIdentityTest {
    public static void main(String[] args) {
        UUID owner = new UUID(1, 2);
        if (!OwnerIdentity.matches(owner, new UUID(1, 2))
                || OwnerIdentity.matches(owner, new UUID(1, 3))
                || OwnerIdentity.matches(null, owner)
                || OwnerIdentity.matches(owner, null)
                || OwnerIdentity.matches(null, null)) {
            throw new AssertionError("Only an exact, non-null owner UUID can authorize the action");
        }
        System.out.println("OwnerIdentityTest: PASS");
    }
}
