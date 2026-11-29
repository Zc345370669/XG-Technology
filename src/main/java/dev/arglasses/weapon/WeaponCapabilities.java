package dev.arglasses.weapon;

/** 宿主以独立通道提供热量与蓄力。空通道表示当前没有可信的运行数据。 */
public final class WeaponCapabilities {
    public enum ChargePhase { IDLE, CHARGING, HELD, FIRED, CANCELED }

    public record Heat(float ratio, boolean locked) {
        public Heat {
            if (!Float.isFinite(ratio) || ratio < 0 || ratio > 1) throw new IllegalArgumentException("heat ratio");
        }
    }

    public record Charge(float ratio, ChargePhase phase, long cycle) {
        public Charge {
            if (!Float.isFinite(ratio) || ratio < 0 || ratio > 1 || phase == null
                    || phase == ChargePhase.HELD && ratio != 1
                    || phase == ChargePhase.IDLE && ratio != 0) throw new IllegalArgumentException("charge state");
        }
    }

    public record Sample(Heat heat, Charge charge) {
        public static final Sample EMPTY = new Sample(null, null);
    }

    private WeaponCapabilities() {}
}
