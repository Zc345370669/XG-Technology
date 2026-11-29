package dev.arglasses.vehicle;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** 统一的只读快照。缺失字段用 null，不能将未同步状态当成零。 */
public record VehicleReading(Kind kind, Role role, Component name, int seat, int selected,
                             float hull, float maxHull, double speed, double altitude, double vertical, double forward,
                             float yaw, float pitch, Float roll, Float turret, Integer energy, Integer maxEnergy,
                             List<Weapon> weapons, boolean replacesSlots) {
    public enum Kind { GROUND, PLANE, HELICOPTER, SHIP, UNKNOWN }
    public enum Role { DRIVER, GUNNER, PASSENGER, OPERATOR }
    public enum Feed { MAGAZINE, DIRECT, ENERGY, INFINITE, UNKNOWN }

    /** 容量为零表示直供、能量或无限弹药，弹匣字段只对 MAGAZINE 有意义。 */
    public record Weapon(Component name, int rounds, int capacity, Integer reserve, int cooldown,
                         boolean reloading, String mode, Integer heat, Feed feed, ResourceLocation icon,
                         int ammoChoices) {
        public Weapon(Component name, int rounds, int capacity, Integer reserve, int cooldown,
                      boolean reloading, String mode, Integer heat) {
            this(name, rounds, capacity, reserve, cooldown, reloading, mode, heat, Feed.MAGAZINE, null, 1);
        }

        /** 只在对应供弹模式所需信息可验证时允许移除宿主读数。 */
        public boolean complete() {
            return switch (feed) {
                case MAGAZINE -> rounds >= 0 && capacity > 0 && rounds <= capacity && reserve != null && reserve >= 0;
                case DIRECT -> rounds >= 0 && capacity == 0;
                case ENERGY -> rounds >= 0 && rounds <= 100 && capacity == 0;
                case INFINITE -> rounds == Integer.MAX_VALUE;
                case UNKNOWN -> false;
            };
        }

        /** 根据确认的供弹类型格式化状态栏数值，直供武器没有弹匣容量。 */
        public String readout() {
            if (!complete()) return "—";
            return switch (feed) {
                case MAGAZINE -> rounds + "/" + capacity + " · " + (reserve == Integer.MAX_VALUE ? "∞" : reserve);
                case DIRECT -> Integer.toString(rounds);
                case ENERGY -> rounds + "%";
                case INFINITE -> "∞";
                case UNKNOWN -> "—";
            };
        }

        public Weapon withHeat(Integer heat) {
            return new Weapon(name, rounds, capacity, reserve, cooldown, reloading, mode, heat, feed, icon, ammoChoices);
        }

        public static Weapon unknown(Component name) {
            return new Weapon(name, -1, 0, null, 0, false, null, null, Feed.UNKNOWN, null, 0);
        }
    }

    public VehicleReading { weapons = List.copyOf(weapons); }

    public static Kind classify(String type) {
        return switch (type) {
            case "TANK", "APC", "AA", "CAR", "ARTILLERY", "DEFENSE" -> Kind.GROUND;
            case "AIRPLANE" -> Kind.PLANE;
            case "HELICOPTER" -> Kind.HELICOPTER;
            case "BOAT" -> Kind.SHIP;
            default -> Kind.UNKNOWN;
        };
    }
}
