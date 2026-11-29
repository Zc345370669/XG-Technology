package dev.arglasses.equipment;

public enum GlassesKind {
    LEFT("left_glasses"), DUAL("dual_glasses");

    private final String itemId;
    GlassesKind(String itemId) { this.itemId = itemId; }

    public String itemId() { return itemId; }

    /** 款式只影响物品与模型。所有款式可进入同一个装备槽。 */
    public boolean fits(int position) { return position == Equipment.GLASSES_SLOT; }
}
