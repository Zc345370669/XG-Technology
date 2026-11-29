package dev.arglasses.reconbird.module.core;

import java.util.UUID;

/** Shared UUID check for commands, recovery and item deployment. */
public final class OwnerIdentity {
    private OwnerIdentity() {}

    public static boolean matches(UUID owner, UUID operator) {
        return owner != null && owner.equals(operator);
    }
}
