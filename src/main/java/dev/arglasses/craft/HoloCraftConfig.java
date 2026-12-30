package dev.arglasses.craft;

import net.neoforged.neoforge.common.ModConfigSpec;

/** 游戏规则只由逻辑服务端读取，视觉设置独立保存。 */
public final class HoloCraftConfig {
    private static final ModConfigSpec.Builder RULES = new ModConfigSpec.Builder();
    public static final ModConfigSpec.BooleanValue ENABLED = RULES.define("enabled", true);
    public static final ModConfigSpec.BooleanValue UNLOCK = RULES.define("unlockOnCraft", true);
    public static final ModConfigSpec.BooleanValue AUTO_FILL = RULES.define("automaticFill", true);
    public static final ModConfigSpec.BooleanValue USE_EXPANSION = RULES.define("useExpansion", true);
    public static final ModConfigSpec.BooleanValue USE_HOTBAR = RULES.define("useHotbar", true);
    public static final ModConfigSpec.BooleanValue EXPANSION_FIRST = RULES.define("expansionMaterialsFirst", false);
    public static final ModConfigSpec.BooleanValue PROTECT_LOCKS = RULES.define("protectLockedSlots", true);
    public static final ModConfigSpec.BooleanValue PROTECT_FAVORITES = RULES.define("protectFavorites", true);
    public static final ModConfigSpec.BooleanValue STORE_HOTBAR = RULES.define("storeInHotbar", true);
    public static final ModConfigSpec.BooleanValue STORE_EXPANSION_FIRST = RULES.define("storeInExpansionFirst", false);
    public static final ModConfigSpec.BooleanValue WAREHOUSE = RULES.define("warehouseMaterials", true);
    public static final ModConfigSpec.BooleanValue WAREHOUSE_OUTPUT = RULES.define("warehouseOutput", false);
    public static final ModConfigSpec.BooleanValue BATCH = RULES.define("batchEnabled", true);
    public static final ModConfigSpec.IntValue BATCH_LIMIT = RULES.defineInRange("batchLimit", 16, 1, 32);
    public static final ModConfigSpec.BooleanValue HISTORY = RULES.define("recentRecipes", true);
    public static final ModConfigSpec.BooleanValue FAVORITES = RULES.define("favoriteRecipes", true);
    public static final ModConfigSpec SERVER = RULES.build();

    private static final ModConfigSpec.Builder VISUAL = new ModConfigSpec.Builder();
    public static final ModConfigSpec.BooleanValue ANIMATE = VISUAL.define("animateUnlock", true);
    public static final ModConfigSpec.BooleanValue JEI = VISUAL.define("jei", true);
    public static final ModConfigSpec.BooleanValue EMI = VISUAL.define("emi", true);
    public static final ModConfigSpec SPEC_CLIENT = VISUAL.build();

    private HoloCraftConfig() {}

    /** 通过开菜单时的服务端握手同步给界面，禁止以客户端配置推断权限。 */
    public static int flags() {
        return (ENABLED.get() ? 1 : 0) | (AUTO_FILL.get() ? 2 : 0) | (BATCH.get() ? 4 : 0)
                | (FAVORITES.get() ? 8 : 0) | (HISTORY.get() ? 16 : 0)
                | (USE_EXPANSION.get() ? 32 : 0) | (USE_HOTBAR.get() ? 64 : 0) | (PROTECT_FAVORITES.get() ? 128 : 0)
                | (PROTECT_LOCKS.get() ? 256 : 0) | (WAREHOUSE.get() ? 512 : 0);
    }
}
