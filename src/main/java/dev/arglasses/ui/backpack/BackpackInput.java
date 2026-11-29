package dev.arglasses.ui.backpack;

/** 屏幕射线 -> 格子索引 -> 原生槽号。列数变化不触及服务器槽号。 */
public final class BackpackInput {
    public static final int PITCH = 18;
    public static final int GRID_X = 5;
    public static final int GRID_Y = 15;

    private BackpackInput() {}

    public record Cell(int slot, float x, float y, float scale) {
        public boolean contains(float localX, float localY) {
            return localX >= x && localX < x + PITCH * scale && localY >= y && localY < y + PITCH * scale;
        }
    }

    public record Grid(int columns, int rows, int firstRow, int maxScroll, int count) {
        public int first() { return firstRow * columns; }
        public int end() { return Math.min(count, first() + rows * columns); }
        /** 常数时间查找。边界按左上闭合、右下开放；滚动的空白尾格不接收点击。 */
        public int visibleIndex(float x, float y) {
            if (!Float.isFinite(x) || !Float.isFinite(y) || x < GRID_X || y < GRID_Y) return -1;
            int column = (int)((x - GRID_X) / PITCH), row = (int)((y - GRID_Y) / PITCH);
            if (column >= columns || row >= rows) return -1;
            int index = row * columns + column;
            return index + first() < end() ? index : -1;
        }

        public Cell cell(int index, int protocolSlot) {
            int local = index - first();
            return new Cell(protocolSlot, GRID_X + local % columns * PITCH,
                    GRID_Y + local / columns * PITCH, 1);
        }
    }

    public static Grid grid(int width, int height, int slots, int scroll) {
        int columns = Math.max(1, (width - 16) / PITCH);
        int rows = Math.max(1, (height - GRID_Y - 4) / PITCH);
        int max = Math.max(0, Math.ceilDiv(slots, columns) - rows);
        return new Grid(columns, rows, Math.clamp(scroll, 0, max), max, slots);
    }
}
