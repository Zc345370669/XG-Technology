package dev.arglasses;

import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.projection.ProjectionSettings.Feature;
import dev.arglasses.scan.ScanTimeline;
import dev.arglasses.scan.ScanVisuals;
import dev.arglasses.scan.Targets.Kind;
import dev.arglasses.ui.LayoutSettings;
import dev.arglasses.ui.LayoutSettings.Element;
import dev.arglasses.ui.LayoutSettings.Preset;
import dev.arglasses.ui.backpack.BackpackLayout;
import java.nio.file.Files;

public final class PhaseFiveChecks {
    public static void main(String[] args) throws Exception {
        scanPropagation();
        preferences();
        equipmentLayout();
    }

    private static void scanPropagation() {
        int start = 100;
        require(ScanTimeline.distance(100 - start, .75, 24) == 0 && ScanTimeline.distance(101.5 - start, .75, 24) == 1.125, "interpolation");
        int first = -1, second = -1, edge = -1;
        for (int tick = 101; tick <= 135; tick++) {
            double previous = ScanTimeline.distance(tick - 1 - start, .75, 24), current = ScanTimeline.distance(tick - start, .75, 24);
            if (ScanTimeline.crossed(4, previous, current, 0)) { require(first < 0, "no repeat"); first = tick; }
            if (ScanTimeline.crossed(13, previous, current, 0)) { require(second < 0, "no repeat"); second = tick; }
            if (ScanTimeline.crossed(24, previous, current, 0)) { require(edge < 0, "no repeat at capped radius"); edge = tick; }
            require(!ScanTimeline.crossed(24.001, previous, current, 0), "out-of-range");
        }
        require(first == 106 && second == 118 && edge == 132 && ScanTimeline.distance(133-start,.75,24)==24, "staggered arrivals");
        require(ScanVisuals.waveFade(33,32,8) < 1 && ScanVisuals.waveFade(40,32,8)==0, "fade at hard boundary");
        System.out.println("PASS propagation clock interpolation, staggered discovery and capped fade timing");
    }

    private static void preferences() throws Exception {
        var file = Files.createTempFile("arglasses-scan-test-", ".properties");
        try {
            Files.writeString(file, "hotbar.speed=3\nscan.radius=999\nscan.speed=NaN\nscan.cooldown=-2\n");
            var old = ProjectionSettings.load(file);
            require(old.hotbarSpeed == 3 && old.scanRadius == 36 && old.scanSpeed == .85f && old.scanCooldown == 20, "migration and clamp");
            old.scanKinds.remove(Kind.PLAYER);
            old.setScanColor(Kind.NEUTRAL, 0x557799);
            old.enabled.remove(Feature.LOCK);
            old.scanMaxTargets = 3;
            old.save(file);
            var next = ProjectionSettings.load(file);
            require(!next.scanKinds.contains(Kind.PLAYER) && !next.enabled.contains(Feature.LOCK)
                    && next.scanColor(Kind.NEUTRAL) == 0x557799 && next.scanMaxTargets == 3 && next.enabled.contains(Feature.PULSE), "independent options");
        } finally {
            Files.deleteIfExists(file);
        }
        System.out.println("PASS old and malformed prefs, independent modes and category filters");
    }

    private static void equipmentLayout() throws Exception {
        var layout = LayoutSettings.preset(Preset.EXPLORATION);
        var file = Files.createTempFile("arglasses-gear-test-", ".properties");
        try {
            LayoutSettings.save(file, layout.edit(Element.GEAR_HEAD, layout.get(Element.GEAR_HEAD).move(11, -2)));
            var restored = LayoutSettings.load(file);
            require(restored.get(Element.GEAR_HEAD).x() == 11 && restored.get(Element.GEAR_FEET).x() == 0, "per-slot persistence");
            require(BackpackLayout.gearElement(5) == Element.GEAR_HEAD && BackpackLayout.gearElement(45) == Element.GEAR_HAND
                    && BackpackLayout.gearElement(36) == null, "protocol slot indices");
        } finally {
            Files.deleteIfExists(file);
        }
        System.out.println("PASS independent equipment offsets and unchanged slot IDs");
    }

    private static void require(boolean condition, String problem) {
        if (!condition) throw new AssertionError(problem);
    }
}
