package dev.arglasses.ui;

/** JEI 可见目录几何。点击、分页和绘制使用相同的格子范围。 */
record IngredientGrid(int columns, int rows, int cell) {
    static final int HEADER = 41, FOOTER = 25, INSET = 2;

    // 预览、布局调整及真实背包共用默认值，避免图标跟随窗口横向拉伸。
    static int preferredWidth(int viewport) { return Math.clamp(viewport/3-10, 74, 360); }

    static int widthFor(int viewport, boolean large) {
        return large ? Math.min(360, viewport * 45 / 100) : preferredWidth(viewport);
    }

    static int heightFor(int viewport, boolean large) {
        return large ? Math.min(520, viewport * 92 / 100) : viewport * 3 / 5;
    }

    static IngredientGrid fit(int width, int height, int cell) {
        int columns = Math.max(0,(width - 2 * INSET) / cell);
        int rows = Math.max(0,(height - HEADER - FOOTER) / cell);
        // 物品渲染预算只约束实际可见页面。
        return new IngredientGrid(columns,columns==0 ? 0 : Math.min(rows,320 / columns),cell);
    }

    int width() { return columns * cell + INSET * 2; }
    int height() { return rows * cell + HEADER + FOOTER; }
    int capacity() { return columns * rows; }
    int maxFirst(int count) {
        return columns == 0 ? 0 : Math.max(0,(Math.ceilDiv(Math.max(0,count),columns) - rows) * columns);
    }

    int itemAt(double x, double y) {
        double gridX = x - INSET, gridY = y - HEADER;
        if (gridX < 0 || gridY < 0 || gridX >= columns * cell || gridY >= rows * cell) return -1;
        return (int)(gridY / cell) * columns + (int)(gridX / cell);
    }
}
