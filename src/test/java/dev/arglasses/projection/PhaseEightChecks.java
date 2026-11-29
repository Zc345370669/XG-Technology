package dev.arglasses.projection;

import dev.arglasses.display.DisplayProfile;
import dev.arglasses.display.Visibility;
import dev.arglasses.display.HudSpace;
import dev.arglasses.projection.ProjectionSettings.Feature;
import dev.arglasses.ui.LayoutSettings;
import dev.arglasses.ui.backpack.BackpackLayout;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import java.nio.file.Files;

public final class PhaseEightChecks {
    public static void main(String[] args) throws Exception {
        var p = SpatialPlane.create(255, 144, 24, 1.1f, 31, -35, 19, 320, 260);
        var global = p.remap(34, 18, new Matrix4f());
        for (int x = -70; x <= 170; x += 15) {
            for (int y = -15; y <= 160; y += 10) {
                var projected = p.project(x, y);
                var ray = p.intersect(projected.x(), projected.y());
                close(ray.x(), x);
                close(ray.y(), y);
                var clip = global.transform(new Vector4f(x + 34, y + 18, 300, 1));
                close(clip.x / clip.w, projected.x());
                close(clip.y / clip.w, projected.y());
            }
        }
        var near = SpatialPlane.create(0, 0, 8, 1, 0, 30, 0, 320, 260);
        var far = SpatialPlane.create(0, 0, 80, 1, 0, 30, 0, 320, 260);
        check(near.project(70, 0).x() > far.project(70, 0).x(), "Distance changes field of view");
        check(Math.abs(p.u()) + Math.abs(p.v()) > .0001, "Projectivity is not affine");
        System.out.println("PASS homogeneous GPU transform, near/far projection, and inverse pointer rays");

        var layout = LayoutSettings.preset(LayoutSettings.Preset.EXPLORATION);
        layout = layout.edit(LayoutSettings.Element.STORAGE, layout.get(LayoutSettings.Element.STORAGE).update(1, 26).update(5, 19));
        for (float animation : new float[]{0, .1f, .5f, .9f, 1}) {
            for (int width : new int[]{240, 400, 768}) {
                var module = BackpackLayout.resolve(layout, width, width * 3 / 5, true, animation).stream()
                        .filter(entry -> entry.module() == BackpackLayout.Module.STORAGE).findFirst().orElseThrow();
                var spot = module.screen(21, 31);
                var slot = module.local(spot.x(), spot.y());
                close(slot.x(), 21);
                close(slot.y(), 31);
                check(module.contains(slot) && !module.contains(module.local(-900, -900)), "Bounds at rendered animation position");
            }
        }
        System.out.println("PASS shared slot placement during opening at three GUI sizes");

        var gate = new Visibility();
        var auto = DisplayProfile.Mode.AUTO;
        check(!gate.update(auto, true, true, false, 0), "First sample debounced");
        check(!gate.update(auto, true, true, false, 69), "Transient target does not open");
        check(gate.update(auto, true, true, false, 70), "Stable target");
        check(gate.update(auto, true, false, false, 619), "Hold on target loss");
        check(!gate.update(auto, true, false, false, 620), "Close after hold");
        check(gate.update(DisplayProfile.Mode.MANUAL, true, false, true, 640), "Manual signal");
        check(!gate.update(DisplayProfile.Mode.OFF, true, true, true, 640), "Off overrides all triggers");
        var prefs = new ProjectionSettings();
        prefs.display.set(Feature.AMMO, DisplayProfile.Mode.MANUAL);
        prefs.display.active = DisplayProfile.Preset.IMMERSIVE;
        prefs.display.set(Feature.AMMO, DisplayProfile.Mode.ALWAYS);
        prefs.slotBackground = .27f;
        var file = Files.createTempFile("ar8-display-test", ".properties");
        try {
            prefs.save(file);
            var loaded = ProjectionSettings.load(file);
            check(loaded.display.active == DisplayProfile.Preset.IMMERSIVE
                    && loaded.display.mode(Feature.HEALTH) == DisplayProfile.Mode.OFF
                    && loaded.display.mode(Feature.AMMO) == DisplayProfile.Mode.ALWAYS, "Immersive defaults and override");
            loaded.display.active = DisplayProfile.Preset.SMART;
            check(loaded.display.mode(Feature.AMMO) == DisplayProfile.Mode.MANUAL, "Per-preset isolation");
            close(loaded.slotBackground, .27);
        } finally { Files.deleteIfExists(file); }
        System.out.println("PASS context debounce, manual trigger, preset isolation, and material persistence");

        var motion = new SpatialMotion();
        for (int i = 0; i < 90; i++) motion.step(.016f, 95, -100, 90, 1, .3f, 13);
        check(motion.x <= 14 && motion.y >= -12 && motion.slide <= 29, "Bounded motion");
        for (int i = 0; i < 150; i++) motion.step(.016f, 0, 0, 0, 0, 0, 13);
        check(Math.abs(motion.x) < .05 && Math.abs(motion.y) < .05 && motion.visibility < .02, "Damped return");
        var center = new HudSpace.Rectangle(10, 20, 12, 4);
        check(center.overlaps(new HudSpace.Rectangle(15, 22, 10, 10))
                && !center.overlaps(new HudSpace.Rectangle(50, 22, 10, 10)), "Avoidance uses actual occupancy");
        System.out.println("PASS bounded spring, fade-out and occupancy intersection");
    }

    private static void close(double value, double expected) {
        check(Math.abs(value - expected) < .001, value + " differed from " + expected);
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
