package dev.arglasses;

import com.mojang.serialization.JsonOps;
import dev.arglasses.equipment.GlassesKind;
import dev.arglasses.hotbar.Carousel;
import dev.arglasses.projection.ProjectionGate;
import dev.arglasses.storage.StorageCapacity;
import dev.arglasses.ui.LayoutSettings;
import dev.arglasses.ui.LayoutSettings.Element;
import dev.arglasses.ui.LayoutSettings.Preset;
import dev.arglasses.upgrade.ModuleLevels;
import dev.arglasses.upgrade.UpgradeModule;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Map;
import javax.imageio.ImageIO;

public final class CoreChecks {
    public static void main(String[] args) throws IOException {
        equipmentAndCamera();
        carousel();
        layouts();
        levelsAndStorage();
        sprites();
    }

    private static void equipmentAndCamera() {
        var ids = new HashSet<String>();
        for (GlassesKind kind : GlassesKind.values()) {
            require(ids.add(kind.itemId()), "Unique item id");
            require(!kind.fits(-1) && !kind.fits(3), "Reject out-of-range slot");
            for (GlassesKind other : GlassesKind.values()) {
                require(kind.fits(other.ordinal()) == (other.ordinal() == 0), "All glasses styles share slot zero");
            }
        }
        for (int flags = 0; flags < 16; flags++) {
            require(ProjectionGate.visible((flags & 1) != 0, (flags & 2) != 0,
                    (flags & 4) != 0, (flags & 8) != 0) == (flags == 3), "Perspective truth table");
        }
        System.out.println("PASS equipment slot map and first-person gate");
    }

    private static void carousel() {
        for (int selected = 0; selected < 9; selected++) {
            var unique = new HashSet<Integer>();
            for (int offset = -4; offset <= 4; offset++) unique.add(Carousel.index(selected, offset));
            require(unique.size() == 9 && unique.contains(selected), "Nine distinct vanilla slots");
        }
        var motion = new Carousel();
        require(motion.update(8, 0) == 0, "Initial state");
        require(motion.update(0, 1) == 1, "Last-to-first forward wrap");
        double rapid = motion.update(1, 2);
        require(rapid > 1 && rapid <= 2, "Rapid forward input continues smoothly");
        require(Math.abs(motion.update(1, 1002)) < .001, "Converges to real selected index");
        require(Carousel.wrap(4.75) == -4.25, "Edge coordinate wraps");
        require(Carousel.wrap(-4.75) == 4.25, "Negative edge coordinate wraps");
        System.out.println("PASS vanilla hotbar index and animation");
    }

    private static void layouts() throws IOException {
        var directory = Files.createTempDirectory("arglasses-test");
        var file = directory.resolve("layout.properties");
        try {
            var base = LayoutSettings.load(file);
            require(base.preset() == Preset.EXPLORATION, "Default preset");
            var layout = base.edit(Element.HOTBAR, base.get(Element.HOTBAR).move(7, -2).update(2, .15f).toggle());
            LayoutSettings.save(file, layout);
            require(layout.equals(LayoutSettings.load(file)), "Save / reload");
            Files.writeString(file, "preset=INVALID\nhotbar.x=NaN\nhotbar.scale=3000\nhotbar.depth=garbage");
            var safe = LayoutSettings.load(file).get(Element.HOTBAR);
            require(safe.x() == 0 && safe.scale() == 2 && safe.depth() == 0, "Malformed layout clamped");
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(directory);
        }
        System.out.println("PASS layout persistence, clamps and damaged-file defaults");
    }

    private static void levelsAndStorage() {
        var levels = new ModuleLevels(Map.of("ballistic_prediction", 8, "storage_expansion", 36,
                "navigation", -4, "invalid", 9));
        require(levels.level(UpgradeModule.BALLISTIC_PREDICTION) == 4, "Maximum level 4");
        require(levels.values().size() == 2, "Unknown and non-positive levels excluded");
        var encoded = ModuleLevels.CODEC.encodeStart(JsonOps.INSTANCE, levels).getOrThrow();
        require(ModuleLevels.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow().equals(levels), "Codec round trip");
        require(StorageCapacity.total(0) == 36 && StorageCapacity.total(36) == 72, "Inventory limits");
        require(!StorageCapacity.canReduce(3, i -> i == 4), "Protect occupied slots");
        require(StorageCapacity.canReduce(5, i -> i == 4), "Accept wholly retained storage");
        require(!StorageCapacity.canReduce(37, i -> false), "Reject invalid capacity");
        System.out.println("PASS module level codec and safe capacity reduction");
    }

    private static void sprites() throws IOException {
        for (String layer : new String[]{"background", "frame", "corners", "selected", "scanline", "glint", "particle"}) {
            var path = "/assets/arglasses/textures/gui/slot/" + layer + ".png";
            try (var input = CoreChecks.class.getResourceAsStream(path)) {
                require(input != null, "Packaged layer: " + layer);
                BufferedImage image = ImageIO.read(input);
                require(image.getWidth() == 18 && image.getHeight() == 18 && image.getColorModel().hasAlpha(),
                        "RGBA and pixel geometry: " + layer);
                require((image.getRGB(0, 0) >>> 24) == 0, "Transparent cut corner: " + layer);
                int visible = 0;
                for (int x = 0; x < 18; x++) for (int y = 0; y < 18; y++) {
                    if ((image.getRGB(x, y) >>> 24) != 0) visible++;
                }
                require(visible > 0 && visible < 324, "Paint and transparency: " + layer);
            }
        }
        System.out.println("PASS seven independent transparent PNG layers");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
