package dev.arglasses;

import dev.arglasses.ballistic.Ballistics;
import dev.arglasses.ballistic.GameIntercept;
import dev.arglasses.ui.LayoutSettings;
import dev.arglasses.ui.LayoutSettings.Element;
import dev.arglasses.ui.LayoutSettings.Preset;
import dev.arglasses.ui.backpack.BackpackInput;
import dev.arglasses.ui.backpack.BackpackLayout;
import dev.arglasses.ui.backpack.BackpackLayout.Module;
import java.util.List;
import net.minecraft.world.phys.Vec3;

public final class PhaseFourChecks {
    private PhaseFourChecks() {}

    public static void main(String[] args) throws Exception {
        var defaults = LayoutSettings.preset(Preset.EXPLORATION);
        var moved = defaults.edit(Element.AVATAR, defaults.get(Element.AVATAR).move(24, -2).update(2, .5f));
        var bound = placed(moved, Module.EQUIPMENT);
        var detached = placed(moved.withEquipmentBound(false), Module.EQUIPMENT);
        check(bound.scale() == 1.5f && detached.scale() == 1 && bound.x() != detached.x(), "Avatar link changes equipment transform");
        var style = defaults.edit(Element.STORAGE, defaults.get(Element.STORAGE).move(22, -12).update(2, .5f)
                .update(1, 30).update(5, 16));
        var storage = placed(style, Module.STORAGE);
        var slot = new BackpackInput.Cell(9, 7, 83, 1);
        var pointer = storage.screen(15, 91);
        var local = storage.local(pointer.x(), pointer.y());
        check(slot.contains(local.x(), local.y()), "Scaled, tilted visual point resolves to native slot");
        check(BackpackLayout.resolve(style.edit(Element.STORAGE, style.get(Element.STORAGE).toggle()), 600, 360)
                .stream().noneMatch(p -> p.module() == Module.STORAGE), "Hidden module has no geometry");
        var overlap = defaults.layer(Element.STORAGE, 14);
        var order = BackpackLayout.resolve(overlap, 600, 360).stream().map(BackpackLayout.Placement::module).toList();
        check(order.indexOf(Module.STORAGE) > order.indexOf(Module.EQUIPMENT), "Layer changes update drawing and hit priority");
        check(new BackpackInput.Cell(44, 78, 140, 1.12f).slot() == 44, "Hotbar visual slot retains the native index");
        var preset = moved.withEquipmentBound(false).edit(Element.STORAGE, moved.get(Element.STORAGE).withAnimation(false));
        check(LayoutSettings.importLayout(LayoutSettings.exportLayout(preset)).equals(preset),
                "Animation and equipment binding persist with presets");
        System.out.println("PASS linked transforms, placement, occlusion, slot identity and config round-trip");

        var zero = new Ballistics.Parameters(3, 0, 1);
        var gravity = new Ballistics.Parameters(3, .05, .99);
        var position = new Vec3(0, 0, 24);
        var velocity = new Vec3(.2, 0, 0);
        var straight = GameIntercept.solve(Vec3.ZERO, position, velocity, Vec3.ZERO, zero, 48).orElseThrow();
        check(straight.direction().y == 0 && straight.direction().x > 0, "No-gravity path only leads laterally");
        verify(straight, zero);
        var drop = GameIntercept.solve(Vec3.ZERO, position, velocity, Vec3.ZERO, gravity, 48).orElseThrow();
        check(drop.direction().y > 0 && drop.ticks() > straight.ticks(), "Drop and drag modify flight solution");
        verify(drop, gravity);
        check(GameIntercept.solve(Vec3.ZERO, position, velocity, Vec3.ZERO, gravity, 3).isEmpty(), "Limited lifetime hides impossible solution");
        check(!new Ballistics.Flight(Ballistics.Mechanism.HITSCAN, zero, 48, false).canPredict(), "Hitscan cannot show flight guide");
        check(!new Ballistics.Flight(Ballistics.Mechanism.UNKNOWN, zero, 48, false).canPredict(), "Unknown flight is fail-closed");
        System.out.println("PASS zero-gravity, gravity, discrete drag, lifetime and unsupported mechanism gates");
    }

    private static BackpackLayout.Placement placed(LayoutSettings.Layout layout, Module module) {
        return BackpackLayout.resolve(layout, 600, 360).stream().filter(p -> p.module() == module).findFirst().orElseThrow();
    }

    private static void verify(GameIntercept.Solution result, Ballistics.Parameters physics) {
        Vec3 at = Vec3.ZERO, velocity = result.direction().scale(physics.muzzleSpeed());
        int whole = (int) result.ticks();
        for (int i = 0; i < whole; ++i) {
            at = at.add(velocity);
            velocity = Ballistics.stepVelocity(velocity, physics);
        }
        at = at.add(velocity.scale(result.ticks() - whole));
        check(at.distanceTo(result.intercept()) < .001, "Discrete engine replay reaches reported point");
    }

    private static void check(boolean good, String label) {
        if (!good) throw new AssertionError(label);
    }
}
