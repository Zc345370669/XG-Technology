package dev.arglasses.storage;

import java.util.function.IntPredicate;

public final class StorageCapacity {
    public static final int BASE = 36;
    public static final int MAX_EXTRA = 36; // v0.5 progression metadata
    public static final int MAIN_SLOTS = 27;
    public static final int LEGACY_BACKPACK_EXTRA=45;
    public static final int BACKPACK_EXTRA=108;
    static final int MENU_LIMIT=512;
    public static final int PANEL_SLOTS=MAIN_SLOTS+BACKPACK_EXTRA;

    private StorageCapacity() {}

    public static int total(int level) { return BASE + Math.clamp(level, 0, MAX_EXTRA); }

    public static boolean canReduce(int newLevel, IntPredicate occupied) {
        if (newLevel < 0 || newLevel > MAX_EXTRA) return false;
        for (int i = newLevel; i < MAX_EXTRA; i++) {
            if (occupied.test(i)) return false;
        }
        return true;
    }
}
