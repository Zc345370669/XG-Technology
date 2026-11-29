package dev.arglasses.ui.backpack;

import dev.arglasses.projection.HologramPalette;
import dev.arglasses.ui.LayoutSettings.Element;
import dev.arglasses.ui.LayoutSettings.Layout;
import dev.arglasses.ui.LayoutSettings.Size;
import dev.arglasses.ui.backpack.BackpackLayout.Module;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** 背包投影编辑：鼠标反投影选中和缩放，历史只保存不可变布局快照。 */
public final class BackpackEditor {
    public enum Control { SAVE, CANCEL, RESET, DEFAULTS, SNAP, AUTO }
    private static final Control[] CONTROLS = Control.values();
    private final java.util.ArrayDeque<Layout> undo = new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<Layout> redo = new java.util.ArrayDeque<>();
    private Layout draft;
    private Element selected = Element.STORAGE;
    private Layout starting;
    private BackpackLayout.Placement anchor;
    private double downX, downY;
    private boolean resizing;

    public BackpackEditor(Layout source) { draft = source; }
    public Layout layout() { return draft; }
    public Element selected() { return selected; }

    public void press(BackpackCanvas canvas, double x, double y) {
        var current = canvas.panel(Module.of(selected));
        var hit = current != null && grip(current.placement(), x, y) ? current.module().element : canvas.select(x, y);
        if (hit == null) return;
        var place = canvas.panel(Module.of(hit)).placement();
        resizing = grip(place, x, y);
        selected = resizing ? place.module().element : hit;
        starting = draft;
        anchor = place;
        downX = x;
        downY = y;
    }

    public void drag(double x, double y, int viewWidth, int viewHeight) {
        if (starting == null) return;
        var element = selected;
        var style = starting.get(element);
        if (style.locked()) return;
        if (resizing) {
            var initial = anchor.local(downX, downY);
            var current = anchor.local(x, y);
            int w = Math.round(snap(anchor.width() + current.x() - initial.x(), starting.snap()));
            int h = Math.round(snap(anchor.height() + current.y() - initial.y(), starting.snap()));
            draft = starting.resize(element, new Size(w, h));
        } else {
            float basis = BackpackLayout.viewportScale(viewWidth, viewHeight);
            if (element.gear()) basis = anchor.scale();
            else if (element == Element.EQUIPMENT && starting.equipmentBound()) basis *= starting.get(Element.AVATAR).scale();
            float targetX = snap(style.x() + (float)(x - downX) / basis, starting.snap());
            float targetY = snap(style.y() + (float)(y - downY) / basis, starting.snap());
            draft = starting.edit(element, style.move(targetX - style.x(), targetY - style.y()));
        }
    }

    private static boolean grip(BackpackLayout.Placement place, double x, double y) {
        var point = place.local(x, y);
        return place.contains(point) && point.x() >= place.width() - 7 && point.y() >= place.height() - 7;
    }

    public void release() {
        if (starting != null && !starting.equals(draft)) remember(starting);
        starting = null;
        resizing = false;
    }

    private void remember(Layout previous) {
        if (undo.size() >= 32) undo.removeFirst();
        undo.addLast(previous);
        redo.clear();
    }

    public void history(boolean forward) {
        var source = forward ? redo : undo;
        var target = forward ? undo : redo;
        if (source.isEmpty()) return;
        target.addLast(draft);
        draft = source.removeLast();
    }

    public void importLayout(Layout next) { change(next); }

    private void change(Layout next) {
        if (!draft.equals(next)) {
            remember(draft);
            draft = next;
        }
    }

    private static float snap(float value, boolean enabled) {
        return enabled ? Math.round(value / 6) * 6 : Math.round(value);
    }

    public void wheel(double delta, boolean shift, boolean control, boolean alt) {
        if (delta == 0) return;
        int direction = (int)Math.signum(delta);
        var style = draft.get(selected);
        if (style.locked()) return;
        if (alt && !selected.gear()) {
            int axis = control && shift ? 0 : control ? 5 : shift ? 6 : 1;
            change(draft.edit(selected, style.update(axis, direction * 5)));
        } else if (control) change(draft.layer(Module.of(selected).element, direction));
        else change(draft.edit(selected, style.update(shift ? 3 : 2, direction * .05f)));
    }

    public void move(int dx, int dy) {
        var style = draft.get(selected);
        if (!style.locked()) change(draft.edit(selected, style.move(dx, dy)));
    }

    public void apply(Control control) {
        Layout previous = draft;
        switch (control) {
            case RESET -> draft = draft.reset(selected);
            case DEFAULTS -> {
                // Only reset the backpack arrangement. Combat and navigation layouts are independent.
                for (Element element : Element.values()) if (Module.of(element) != null)
                    draft = draft.reset(element);
                draft = draft.withEquipmentBound(true).withAutoFlip(false);
            }
            case SNAP -> draft = draft.withSnap(!draft.snap());
            case AUTO -> draft = draft.withAutoFlip(!draft.autoFlip());
            default -> { }
        }
        if (!previous.equals(draft)) remember(previous);
    }

    public Control button(double x, double y, int width, int height) {
        if (y < height - 16 || y >= height || x < 0 || x >= width) return null;
        return CONTROLS[Math.min(CONTROLS.length - 1, (int)x * CONTROLS.length / width)];
    }

    public void render(GuiGraphics g, Font font, int width, int height, BackpackCanvas canvas) {
        var style = draft.get(selected);
        var module = Module.of(selected);
        var size = BackpackLayout.size(draft, module);
        var name = Component.translatable("layout.arglasses." + selected.name().toLowerCase(java.util.Locale.ROOT));
        var label = Component.translatable("screen.arglasses.edit_selection", name, size.width(), size.height(),
                Math.round(style.scale() * 100), Math.round(style.opacity() * 100), draft.layer(module.element));
        if ((selected.gear() || selected == Element.EQUIPMENT) && draft.equipmentBound())
            label.append(Component.translatable("screen.arglasses.avatar_parent"));
        // 网格和三轴只在编辑中显示。斜轴提示深度，不更改点击或保存坐标。
        if (draft.snap()) {
            int spacing = Math.max(6, Math.round(6 * BackpackLayout.viewportScale(width, height)));
            for (int x = width / 2 % spacing; x < width; x += spacing) g.fill(x, 24, x + 1, height - 16, 0x176acfe5);
            for (int y = height / 2 % spacing; y < height - 16; y += spacing) {
                if (y >= 24) g.fill(0, y, width, y + 1, 0x176acfe5);
            }
        }
        var selection = canvas.panel(module);
        if (selection != null) {
            var point = selection.placement().screen(0, 0);
            int x = Math.clamp(Math.round(point.x()), 8, Math.max(8, width - 29));
            int y = Math.clamp(Math.round(point.y()), 28, Math.max(28, height - 42));
            g.fill(x, y, x + 13, y + 1, 0xffe88e82);
            g.fill(x, y, x + 1, y + 13, 0xff83dab2);
            dev.arglasses.projection.HologramRenderer.stroke(g, x, y, x + 9, y + 9, .8f, 0xff68cce9, 0);
            g.drawString(font, "X", x + 14, y - 3, 0xffe88e82, false);
            g.drawString(font, "Y", x - 5, y + 14, 0xff83dab2, false);
            g.drawString(font, "Z", x + 10, y + 10, 0xff68cce9, false);
        }
        g.fill(0, 0, width, 24, 0xd90a1825);
        g.drawString(font, font.plainSubstrByWidth(label.getString(), width - 12), 6, 3, 0xffe0f7ff, false);
        boolean covered = canvas.cellsObscured(selected);
        var hint = Component.translatable(covered ? "screen.arglasses.edit_overlap" : "screen.arglasses.edit_controls");
        g.drawString(font, font.plainSubstrByWidth(hint.getString(), width - 12), 6, 13, 0xff78d8ed, false);
        for (int i = 0; i < CONTROLS.length; i++) {
            int left = (i * width + CONTROLS.length - 1) / CONTROLS.length;
            int right = ((i + 1) * width + CONTROLS.length - 1) / CONTROLS.length;
            Control control = CONTROLS[i];
            String key = switch (control) {
                case SNAP -> draft.snap() ? "snap_on" : "snap_off";
                case AUTO -> draft.autoFlip() ? "auto_on" : "auto_off";
                default -> control.name().toLowerCase(java.util.Locale.ROOT);
            };
            g.fill(left, height - 16, right - 1, height, 0xe3153447);
            g.drawCenteredString(font, font.plainSubstrByWidth(Component.translatable("screen.arglasses.edit_" + key).getString(),
                    Math.max(0, right - left - 4)), (left + right) / 2, height - 12, 0xff000000 | HologramPalette.ICE);
        }
    }
}
