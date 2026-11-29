package dev.arglasses.display;

import java.util.function.BooleanSupplier;

/** 先提交可读弹药，再取消宿主层。读取、裁剪或绘制失败时宿主继续执行。 */
public final class WeaponPanelPolicy {
    private WeaponPanelPolicy() {}

    public static boolean canReplace(boolean sameStack, boolean live, boolean hostCanceled,
                                     boolean current, boolean reserve, int amount, int capacity, boolean hasReserve) {
        return sameStack && live && !hostCanceled && current && reserve && amount >= 0 && capacity > 0 && amount <= capacity && hasReserve;
    }

    /** 准星数字接管只需要可信的当前弹量，备用弹药缺失时仍可绘制数字。 */
    public static boolean canReplaceCount(boolean sameStack, boolean hostCanceled,
                                          boolean current, int amount, int capacity) {
        return canReplaceCount(sameStack, hostCanceled, current, amount, capacity, false);
    }

    /** 直供枪械以已确认的库存池为当前量，弹匣上限不适用于这类武器。 */
    public static boolean canReplaceCount(boolean sameStack, boolean hostCanceled,
                                          boolean current, int amount, int capacity, boolean inventoryFeed) {
        return sameStack && !hostCanceled && current && amount >= 0
                && (inventoryFeed || capacity > 0 && amount <= capacity);
    }

    public static boolean commit(BooleanSupplier render) {
        try { return render.getAsBoolean(); }
        catch (RuntimeException | LinkageError unavailable) { return false; }
    }

    /** 弹药必须常驻。动画只控制几何展开，文字保留下限。 */
    public static float unfold(long elapsedMillis, float speed) {
        float t = Math.clamp(elapsedMillis * speed / 230f, 0, 1);
        return t * t * (3 - 2 * t);
    }

    public static float reloadFraction(long remaining, long length) {
        return remaining < 0 || length <= 0 || remaining > length ? -1 : 1 - remaining / (float) length;
    }
}
