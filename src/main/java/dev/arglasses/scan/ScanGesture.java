package dev.arglasses.scan;

/** 使用单调时钟。取消以后必须物理松开，后续的释放不产生扫描。 */
public final class ScanGesture {
    public enum Mode { IDLE, PRESSED, AIMING, CANCELLED }
    public enum Action { NONE, FEET, RAY }
    private Mode mode = Mode.IDLE;
    private long since;

    public Mode mode() { return mode; }

    public void press(long now, boolean allowed) {
        if (mode != Mode.IDLE) return;
        mode = allowed ? Mode.PRESSED : Mode.CANCELLED;
        since = now;
    }

    public void update(long now, long threshold, boolean held, boolean allowed) {
        if (!held) {
            mode = Mode.IDLE; // 丢失释放事件时安全复位，禁止根据轮询补发扫描。
        } else if (!allowed) {
            mode = Mode.CANCELLED;
        } else if (mode == Mode.PRESSED && now - since >= threshold) {
            mode = Mode.AIMING;
        }
    }

    public Action release(long now, long threshold, boolean allowed) {
        var result = switch (mode) {
            case AIMING -> Action.RAY;
            case PRESSED -> now - since >= threshold ? Action.RAY : Action.FEET;
            default -> Action.NONE;
        };
        mode = Mode.IDLE;
        return allowed ? result : Action.NONE;
    }

    public void cancel() { if (mode != Mode.IDLE) mode = Mode.CANCELLED; }
}
