package dev.arglasses.client;

import java.util.concurrent.atomic.AtomicInteger;

/** 验证读数复用和切换时的失效条件，包括空结果。 */
public final class TickReadoutsChecks {
    public static void main(String[] args) {
        var cache = new TickReadouts<Integer>();
        var reads = new AtomicInteger();
        var level = new Object();
        var player = new Object();
        var held = new Object();
        var other = new Object();
        require(cache.read(level, player, 45, held, reads::incrementAndGet) == 1);
        require(cache.read(level, player, 45, held, reads::incrementAndGet) == 1);
        require(cache.read(level, player, 45, other, () -> null) == null);
        require(cache.read(level, player, 45, other, reads::incrementAndGet) == null);
        require(cache.read(level, player, 46, held, reads::incrementAndGet) == 2);
        require(cache.read(level, other, 46, held, reads::incrementAndGet) == 3);
        require(cache.read(other, other, 46, held, reads::incrementAndGet) == 4);
        require(cache.read(other, other, 46, new Object(), reads::incrementAndGet) == 5);
        cache.clear();
        require(cache.read(other, other, 46, held, reads::incrementAndGet) == 6);
        System.out.println("PASS shared readouts: one sample per subject, missing values, identity and scope invalidation");
    }

    private static void require(boolean condition) {
        if (!condition) throw new AssertionError("Shared readouts regression");
    }
}
