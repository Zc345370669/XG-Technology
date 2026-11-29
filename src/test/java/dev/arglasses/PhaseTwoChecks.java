package dev.arglasses;

import dev.arglasses.ballistic.Ballistics;
import dev.arglasses.hotbar.Carousel;
import dev.arglasses.storage.StorageCapacity;
import dev.arglasses.ui.LayoutSettings;
import dev.arglasses.ui.LayoutSettings.Element;
import dev.arglasses.ui.LayoutSettings.Preset;
import java.nio.file.Files;
import net.minecraft.world.phys.Vec3;

public final class PhaseTwoChecks {
    public static void main(String[] args) throws Exception {
        for (int total : new int[]{36, 37, 45, 54, 63, 72}) {
            int extra = total - 36;
            check(StorageCapacity.total(extra) == total, "Requested total " + total);
            if (extra > 0) {
                int occupied = extra - 1;
                check(!StorageCapacity.canReduce(extra - 1, i -> i == occupied), "Cannot close an occupied tail");
                check(StorageCapacity.canReduce(extra, i -> i == occupied), "Can retain an occupied tail");
                check(StorageCapacity.canReduce(extra - 1, i -> false), "May close an empty tail");
            }
        }
        check(StorageCapacity.total(-3) == 36 && StorageCapacity.total(39) == 72, "Bounds");
        System.out.println("PASS 36, 37, 45, 54, 63 and 72 slots and downgrade tail protection");

        var carousel = new Carousel();
        carousel.update(8, 100);
        for (int i = 0; i < 140; i++) {
            double offset = carousel.update(i % 9, 101 + i);
            check(offset >= -4.5 && offset < 4.5, "Circular position");
        }
        check(carousel.update(4, 700) == 0, "Pause snaps to current vanilla selection");
        carousel.reset();
        check(carousel.update(8, 701) == 0 && carousel.update(0, 702) == 1, "Reset and 8 to 0");
        System.out.println("PASS sustained carousel wrapping and pause reset");

        var original = LayoutSettings.preset(Preset.COMBAT);
        var transform = original.get(Element.HOTBAR).move(14, -25).update(5, 21)
                .update(6, -35).update(7, -.3f).update(8, -.7f).update(9, -.2f).update(10, -.4f)
                .update(11, -.35f).tint(LayoutSettings.rgb("#24DB9A", 0)).flags(false, true);
        var file = Files.createTempFile("arglasses-phase-two", ".properties");
        try {
            var layout = original.edit(Element.HOTBAR, transform);
            LayoutSettings.save(file, layout);
            check(layout.equals(LayoutSettings.load(file)), "Render style and lock survive file round trip");
            Files.writeString(file, "preset=COMBAT\nhotbar.pitch=NaN\nhotbar.color=garbage\nhotbar.visible=nope");
            var bad = LayoutSettings.load(file).get(Element.HOTBAR);
            check(bad.pitch() == 0 && bad.color() == 0xffffff && bad.visible(), "Malformed keys recover individually");
            var safe = transform.move(200, 100).fit(140, 80, 120, 30);
            check(Math.abs(safe.x()) <= 20 && Math.abs(safe.y()) <= 50, "Viewport limits");
        } finally {
            Files.deleteIfExists(file);
        }
        System.out.println("PASS advanced layout serialization, legacy compatibility, invalid data and bounds");

        var params = new Ballistics.Parameters(3.0, .05, .99);
        Vec3 v = Ballistics.stepVelocity(new Vec3(3, 0, 0), params);
        check(Math.abs(v.x - 2.97) < 1e-8 && Math.abs(v.y + .05) < 1e-8, "Air drag before gravity");
        v = Ballistics.stepVelocity(v, params);
        check(Math.abs(v.y + .0995) < 1e-8, "Gravity accumulates across ticks");
        System.out.println("PASS vanilla projectile discrete drag and gravity");
    }

    private static void check(boolean result, String description) {
        if (!result) throw new AssertionError(description);
    }
}
