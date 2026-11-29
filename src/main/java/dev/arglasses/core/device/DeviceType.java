package dev.arglasses.core.device;

import java.util.Set;

/** 三种设备类型，以不可变能力集合表达可组合功能。注册物品 ID 和实例 UUID 独立保存。 */
public enum DeviceType {
    LEFT_GLASSES(Optics.CAPABILITIES), DUAL_GLASSES(Optics.CAPABILITIES),
    RECON_BIRD(Set.of(Capability.FLIGHT, Capability.NAVIGATION, Capability.AVOIDANCE, Capability.MISSION,
            Capability.CAMERA, Capability.DETECTION, Capability.RETURN_HOME, Capability.TELEMETRY));

    public enum Capability {
        HOLOGRAM, LAYOUT, SCAN, TARGET_LOCK, BACKPACK, BALLISTICS, CAMERA_WINDOW,
        FLIGHT, NAVIGATION, AVOIDANCE, MISSION, CAMERA, DETECTION, RETURN_HOME, TELEMETRY
    }

    private final Set<Capability> capabilities;

    DeviceType(Set<Capability> capabilities) {
        this.capabilities = capabilities;
    }

    /** 用于工具和集成层判断功能是否可用。返回值不可修改。 */
    public Set<Capability> capabilities() {
        return capabilities;
    }

    private static final class Optics {
        private static final Set<Capability> CAPABILITIES = Set.of(Capability.HOLOGRAM, Capability.LAYOUT,
                Capability.SCAN, Capability.TARGET_LOCK, Capability.BACKPACK, Capability.BALLISTICS,
                Capability.CAMERA_WINDOW);
    }
}
