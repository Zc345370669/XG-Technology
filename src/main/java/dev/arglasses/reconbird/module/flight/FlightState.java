package dev.arglasses.reconbird.module.flight;

/** 飞行阶段。此枚举不依赖 Minecraft API，便于单独测试。 */
public enum FlightState {
    /** 地面待命 */ GROUNDED(0),
    /** 起飞过渡 */ TAKING_OFF(1),
    /** 动力飞行 */ FLYING(2),
    /** 无动力滑翔 */ GLIDING(3),
    /** 空中悬停 */ HOVERING(4),
    /** 降落过渡 */ LANDING(5),
    /** 肩膀停靠（由交互模块提供实际附着行为） */ PERCHED(6);

    private final int wireId;
    FlightState(int wireId) { this.wireId = wireId; }
    /** 稳定网络标识：禁止因枚举重排而改变。 */
    public int wireId() { return wireId; }
    public static FlightState fromWireId(int id) {
        for (FlightState state : values()) if (state.wireId == id) return state;
        return GROUNDED;
    }
}
