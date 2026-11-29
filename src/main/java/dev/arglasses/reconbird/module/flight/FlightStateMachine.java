package dev.arglasses.reconbird.module.flight;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;

/**
 * 纯 Java 飞行状态机：只决定状态是否合法，不直接修改 Minecraft 实体运动。
 * 修改状态关系请在本类进行；飞行物理与导航应分别放入控制器和导航模块。
 */
public final class FlightStateMachine {
    private static final Map<FlightState, EnumSet<FlightState>> ALLOWED = new EnumMap<>(FlightState.class);
    static {
        ALLOWED.put(FlightState.GROUNDED, EnumSet.of(FlightState.TAKING_OFF));
        ALLOWED.put(FlightState.TAKING_OFF, EnumSet.of(FlightState.FLYING, FlightState.HOVERING, FlightState.LANDING));
        ALLOWED.put(FlightState.FLYING, EnumSet.of(FlightState.GLIDING, FlightState.HOVERING, FlightState.LANDING));
        ALLOWED.put(FlightState.GLIDING, EnumSet.of(FlightState.FLYING, FlightState.HOVERING, FlightState.LANDING));
        ALLOWED.put(FlightState.HOVERING, EnumSet.of(FlightState.FLYING, FlightState.GLIDING, FlightState.LANDING, FlightState.PERCHED));
        ALLOWED.put(FlightState.LANDING, EnumSet.of(FlightState.GROUNDED, FlightState.TAKING_OFF));
        ALLOWED.put(FlightState.PERCHED, EnumSet.of(FlightState.GROUNDED, FlightState.TAKING_OFF));
    }

    private FlightState state = FlightState.GROUNDED;
    private int ticksInState;
    public FlightState state() { return state; }
    public int ticksInState() { return ticksInState; }
    public boolean canTransition(FlightState next) {
        return next != null && next != state && ALLOWED.get(state).contains(next);
    }
    /** 返回是否真正发生了状态变更。非法跳转不改变原状态。 */
    public boolean transition(FlightState next) {
        if (!canTransition(next)) return false;
        state = next;
        ticksInState = 0;
        return true;
    }
    public void tick() { if (ticksInState < Integer.MAX_VALUE) ticksInState++; }
    /** 已验证所有者、安全距离与位置后，重新建立存档中的肩部约束。 */
    void restoreAttachment() {
        state = FlightState.PERCHED;
        ticksInState = 0;
    }
    /** 存档恢复不执行过渡动作；非法存档状态回退到地面待命。 */
    public void restore(String name, int ticks) {
        try {
            state = FlightState.valueOf(name);
        } catch (IllegalArgumentException | NullPointerException ex) {
            state = FlightState.GROUNDED;
            ticksInState = 0;
            return;
        }
        // 肩膀附着模块在重新加载后会清除附着状态；飞行状态也必须同步回地面。
        if (state == FlightState.PERCHED) {
            state = FlightState.GROUNDED;
            ticksInState = 0;
        } else {
            ticksInState = Math.max(0, ticks);
        }
    }
}
