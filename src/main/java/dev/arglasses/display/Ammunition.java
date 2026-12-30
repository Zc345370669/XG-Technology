package dev.arglasses.display;

/** 准星主数字和真实备用弹药分别采集。直供类武器只有一个主数字。 */
public record Ammunition(String primary, String reserve) {
    public static Ammunition magazine(int current, Integer reserve, boolean infinite) {
        if (current < 0) return none();
        String backup = infinite ? "∞" : reserve == null || reserve < 0 ? null : Integer.toString(reserve);
        return new Ammunition(Integer.toString(current), backup);
    }

    public static Ammunition direct(int available) {
        return available < 0 ? none() : new Ammunition(Integer.toString(available), null);
    }

    public static Ammunition infinite() { return new Ammunition("∞", null); }
    public static Ammunition none() { return new Ammunition(null, null); }
    public boolean known() { return primary != null; }
}
