package dev.arglasses;

import dev.arglasses.ballistic.Ballistics;
import dev.arglasses.hotbar.Carousel;
import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.projection.ProjectionSettings.Effect;
import dev.arglasses.projection.ProjectionSettings.Feature;
import dev.arglasses.projection.ProjectionSettings.Ownership;
import dev.arglasses.projection.ProjectionSettings.Quality;
import dev.arglasses.ui.LayoutSettings;
import dev.arglasses.ui.LayoutSettings.Element;
import dev.arglasses.ui.LayoutSettings.Preset;
import java.io.IOException;
import java.nio.file.Files;
import java.util.EnumSet;

public final class PhaseThreeChecks {
    public static void main(String[] args) throws Exception {
        var file = Files.createTempFile("arglasses-phase-three", ".properties");
        try {
            var defaults = new ProjectionSettings();
            check(defaults.quality == Quality.HIGH && defaults.effects.size() == Effect.values().length,
                    "High quality and all effects default");
            defaults.quality = Quality.CUSTOM;
            defaults.customInterval = 4;
            defaults.trajectoryTicks = 44;
            defaults.effects.remove(Effect.SCAN);
            defaults.enabled.remove(Feature.MOB_BARS);
            defaults.ownership.put(Feature.HOTBAR, Ownership.HOST);
            defaults.save(file);
            var restored = ProjectionSettings.load(file);
            check(restored.quality == Quality.CUSTOM && restored.interval() == 4 && restored.trajectoryTicks == 44,
                    "Custom quality limits persist");
            check(!restored.effect(Effect.SCAN) && restored.effect(Effect.SWEEP), "Effect toggles are independent");
            check(!restored.enabled.contains(Feature.MOB_BARS) && restored.ownership.get(Feature.HOTBAR) == Ownership.HOST,
                    "Component controls and ownership persist");
            Files.writeString(file, "quality=typo\nintensity=NaN\nhotbar.spacing=999\ncustom.markers=-4\n");
            var clamped = ProjectionSettings.load(file);
            check(clamped.quality == Quality.HIGH && clamped.intensity == 1 && clamped.hotbarSpacing == 35
                    && clamped.customMarkers == 1, "Invalid values fail safe and extreme values clamp");
        } finally {
            Files.deleteIfExists(file);
        }
        System.out.println("PASS projection preferences, quality budgets, ownership and independent effects");

        var layout = LayoutSettings.preset(Preset.EXPLORATION).withSnap(true)
                .group(EnumSet.of(Element.DAMAGE, Element.BALLISTIC), 2).layer(Element.BALLISTIC, -4);
        var imported = LayoutSettings.importLayout(LayoutSettings.exportLayout(layout));
        check(layout.equals(imported) && imported.group(Element.DAMAGE) == 2 && imported.snap(), "Complete clipboard round trip");
        try {
            LayoutSettings.importLayout("unrelated.key=bad");
            throw new AssertionError("Unsupported clipboard must fail without changing the layout");
        } catch (IOException expected) {
            System.out.println("PASS groups, layer order, grid snap and clipboard validation");
        }

        var slow = new Carousel();
        var fast = new Carousel();
        slow.update(8, 10, .5f);
        fast.update(8, 10, 3);
        check(slow.update(0, 11, .5f) == 1 && fast.update(0, 11, 3) == 1, "No wrapped-index jump");
        check(fast.update(0, 100, 3) < slow.update(0, 100, .5f), "Speed affects animation only");
        check(fast.update(7, 101, 0) == 0 && Carousel.index(8, 1) == 0, "Instant setting and vanilla indexing");
        check(new Ballistics.Parameters(3, .05, .99).supported(), "Vanilla physics");
        check(!new Ballistics.Parameters(Double.NaN, .05, .99).supported()
                && !new Ballistics.Parameters(3, -.01, 1.01).supported(), "Reject unsupported adapters");
        System.out.println("PASS carousel speed and parameter validation");
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
