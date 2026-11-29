package dev.arglasses;

import dev.arglasses.storage.StorageCapacity;
import dev.arglasses.ui.LayoutSettings;
import dev.arglasses.ui.LayoutSettings.Element;
import dev.arglasses.ui.LayoutSettings.Preset;
import dev.arglasses.ui.LayoutSettings.Size;
import dev.arglasses.ui.backpack.BackpackInput;
import dev.arglasses.ui.backpack.BackpackLayout;
import dev.arglasses.ui.backpack.BackpackLayout.Module;
import dev.arglasses.ui.backpack.CraftFlip;
import java.util.HashSet;

public final class PhaseSixChecks {
    public static void main(String[] args) throws Exception {
        var base = LayoutSettings.preset(Preset.EXPLORATION);
        var size = BackpackLayout.size(base, Module.STORAGE);
        var grid = BackpackInput.grid(size.width(), size.height(), StorageCapacity.PANEL_SLOTS, 0);
        check(grid.columns() == 9 && grid.rows() == 8 && grid.end() == 72, "Default is a full 9×8 storage grid");
        check(StorageCapacity.BACKPACK_EXTRA + StorageCapacity.MAIN_SLOTS == 72 && StorageCapacity.BACKPACK_EXTRA == 45,
                "Hotbar is separate from the 72 tray slots");
        int firstGlasses = 46 + StorageCapacity.BACKPACK_EXTRA;
        var ids = new HashSet<Integer>();
        for (int i = 0; i < firstGlasses; i++)
            if (BackpackLayout.slotModule(i, firstGlasses) == Module.STORAGE) ids.add(i);
        check(ids.size() == 72 && ids.contains(90) && !ids.contains(45) && !ids.contains(44), "72 unique native slot IDs");
        var narrow = BackpackInput.grid(132, 80, 72, 999);
        check(narrow.columns() == 6 && narrow.rows() == 3 && narrow.end() == 72 && narrow.first() == 54,
                "Reflow and final scroll position expose the tail");
        int i = narrow.end() - 1;
        var last = narrow.cell(i, 90);
        check(last.slot() == 90 && last.contains(last.x() + 10, last.y() + 10) && !last.contains(last.x() + 18, last.y() + 9),
                "Scrolled hit cell maps only to its native index");
        System.out.println("PASS 72 real inventory IDs, default 9×8, width reflow, whole-row scroll and final slot mapping");

        var layout = base.resize(Element.STORAGE, new Size(172, 95)).withAutoFlip(true).withSnap(true)
                .edit(Element.STORAGE, base.get(Element.STORAGE).move(-15, 7).update(2, .25f).update(1, 22))
                .edit(Element.AVATAR, base.get(Element.AVATAR).move(24, 10));
        check(LayoutSettings.importLayout(LayoutSettings.exportLayout(layout)).equals(layout), "Phase 6 profile persists");
        check(!layout.reset(Element.STORAGE).sizes().containsKey(Element.STORAGE), "One-module reset restores default dimensions");
        var placement = placed(layout, Module.STORAGE, 320, 180);
        var point = placement.screen(47.3, 42.5);
        var inverted = placement.local(point.x(), point.y());
        check(Math.abs(inverted.x() - 47.3) < .001 && Math.abs(inverted.y() - 42.5) < .001,
                "Pointer and draw matrices agree in compact viewport");
        var parent = placed(base, Module.AVATAR, 600, 400);
        var child = placed(base, Module.EQUIPMENT, 600, 400);
        var movedParent = placed(layout, Module.AVATAR, 600, 400);
        var movedChild = placed(layout, Module.EQUIPMENT, 600, 400);
        check(movedParent.x() - parent.x() == movedChild.x() - child.x()
                && movedParent.y() - parent.y() == movedChild.y() - child.y(), "Equipment translates with avatar");
        System.out.println("PASS editable layout persistence, reset, avatar binding and projective hit inversion");

        var flip = new CraftFlip();
        check(!flip.result(999), "Ingredients face by default");
        flip.toggle(1000, 400);
        check(flip.moving(1199) && !flip.result(1199) && flip.width(1200) < .04, "First half contracts continuously");
        flip.toggle(1200, 400);
        check(flip.result(1201) && flip.moving(1399) && !flip.moving(1400), "Flip stays gated and ignores repeated triggers");
        check(flip.result(1400) && flip.width(1400) == 1, "Only settled result face is interactive");
        System.out.println("PASS 400 ms 3D card transition, input gate, and repeat protection");
    }

    private static BackpackLayout.Placement placed(LayoutSettings.Layout layout, Module module, int w, int h) {
        return BackpackLayout.resolve(layout, w, h).stream().filter(placement -> placement.module() == module).findFirst().orElseThrow();
    }

    private static void check(boolean passed, String label) {
        if (!passed) throw new AssertionError(label);
    }
}
