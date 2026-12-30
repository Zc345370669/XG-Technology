package dev.arglasses.warehouse;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** 服务端短生命周期材料预约。预览不加锁，计划提交期间独占物理容器的槽位。 */
final class CraftReservations {
    record Key(UUID binding, int slot) {}

    private final Set<Key> active = new HashSet<>();

    boolean holds(Key key) { return active.contains(key); }

    Claim reserve(Collection<Key> keys) {
        var unique = Set.copyOf(keys);
        if (unique.stream().anyMatch(active::contains)) return null;
        active.addAll(unique);
        return new Claim(unique);
    }

    final class Claim implements AutoCloseable {
        private final Set<Key> keys;
        private boolean released;

        private Claim(Set<Key> keys) { this.keys = keys; }

        @Override public void close() {
            if (released) return;
            active.removeAll(keys);
            released = true;
        }
    }
}
