package dev.arglasses.ui.backpack;

/**
 * 原生槽号 --> 两列固定格 --> 最近绘制帧的槽位射线
 *                  \-------> 线条起点
 * 人物关节 -----------------> 线条终点
 */
public final class EquipmentRig {
    public enum Joint { HELMET, CHEST, LEGS, GLASSES, HAND, FEET, MAIN_HAND }
    public record Cell(Joint joint, float x, float y, float scale) {}
    private static final Joint[] JOINTS = Joint.values();

    private EquipmentRig() {}

    public static Joint joint(int slot, int glasses) {
        if (slot == glasses) return Joint.GLASSES;
        return switch (slot) {
            case 5 -> Joint.HELMET;
            case 6 -> Joint.CHEST;
            case 7 -> Joint.LEGS;
            case 8 -> Joint.FEET;
            case 45 -> Joint.HAND;
            default -> null;
        };
    }

    /** 主手使用原版已选中的快捷槽，保持槽号与库存操作一致。 */
    public static Joint visibleJoint(int slot,int glasses,int selectedHotbar) {
        return slot==36+selectedHotbar && selectedHotbar>=0 && selectedHotbar<9 ? Joint.MAIN_HAND : joint(slot,glasses);
    }

    public static Cell cell(Joint joint, int width, int height, float horizontal, float vertical, float opening) {
        int order = joint.ordinal();
        float gap = Math.min(Math.max(0, (width - 20) * .5f), Math.max(43, horizontal) * Math.clamp(1 - opening * .18f, .82f, 1.18f));
        float spacing = Math.min(Math.max(0, (height - 22) / 2f), Math.max(19, vertical));
        float x = width * .5f - 9 + (order < 3 ? -gap : gap);
        float y = height * .5f - 9 + (order % 3 - 1) * spacing;
        return new Cell(joint, x, y, 1);
    }

    public static Joint[] joints() { return JOINTS.clone(); }
}
