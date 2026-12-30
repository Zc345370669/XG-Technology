package dev.arglasses;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.arglasses.ballistic.Ballistics;
import dev.arglasses.ballistic.FlightCue;
import dev.arglasses.ballistic.GameIntercept;
import dev.arglasses.equipment.GlassesTitles;
import dev.arglasses.projection.HologramPalette;
import dev.arglasses.projection.ProjectionSettings;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.List;
import javax.imageio.ImageIO;
import net.minecraft.world.phys.Vec3;

public final class PhaseSevenChecks {
    public static void main(String[] args) throws Exception {
        cursorAndArcs();
        settingsAndIdentity();
        assets();
    }

    private static void cursorAndArcs() {
        var origin = Vec3.ZERO;
        var path = List.of(new Vec3(4, -1, 1), new Vec3(8, -2, 2), new Vec3(12, -3, 3));
        var point = FlightCue.atTargetRange(origin, path, 3, new Vec3(6, 1, 0), new Vec3(1, 0, 0));
        require(point != null && point.point().distanceTo(new Vec3(8, -2, 2)) < 1e-7 && point.ticks() == 2);
        require(FlightCue.atTargetRange(origin, path.subList(0, 1), .6, new Vec3(6, 0, 0), Vec3.ZERO) == null);
        require(FlightCue.atTargetRange(origin, path, 3, new Vec3(-6, 0, 0), Vec3.ZERO) == null);
        var physics = new Ballistics.Parameters(1.25, .05, 1);
        var target = new Vec3(12, .4, 0);
        var movement = new Vec3(.01, 0, .02);
        var arcs = GameIntercept.arcs(origin, target, movement, Vec3.ZERO, physics, 120).orElseThrow();
        require(arcs.high() != null && arcs.low().direction().y < arcs.high().direction().y);
        for (var arc : List.of(arcs.low(), arcs.high())) {
            var location = Vec3.ZERO;
            var velocity = arc.direction().scale(physics.muzzleSpeed());
            int ticks = (int)arc.ticks();
            for (int i = 0; i < ticks; i++) {
                location = location.add(velocity);
                velocity = Ballistics.stepVelocity(velocity, physics);
            }
            location = location.add(velocity.scale(arc.ticks() - ticks));
            require(location.distanceTo(target.add(movement.scale(arc.ticks()))) < 1e-7);
        }
        System.out.println("PASS forward range marker and travel time, truncated/behind range, and both moving-target ballistic arcs");
    }

    private static void settingsAndIdentity() throws Exception {
        var path = Files.createTempFile("arglasses-v7", ".properties");
        try {
            var theme = new ProjectionSettings();
            theme.themeAccent = 0xa498fe;
            theme.themeGlow = 1.3f;
            theme.leadLength = 72;
            theme.liftSpeed = 1.5f;
            theme.ysmRoll = -35;
            theme.save(path);
            var restored = ProjectionSettings.load(path);
            require(restored.themeAccent == theme.themeAccent && restored.themeGlow == theme.themeGlow);
            require(restored.leadLength == 72 && restored.liftSpeed == 1.5f && restored.ysmRoll == -35);
            HologramPalette.frame(restored, 100);
            require(HologramPalette.tint(HologramPalette.DANGER) == HologramPalette.DANGER);
            require(HologramPalette.tint(HologramPalette.CYAN) == theme.themeAccent);
            restored.resetAppearance();
            require(restored.themeAccent == HologramPalette.CYAN && restored.ysmRoll == -35);
            var unique = new HashSet<GlassesTitles.Name>();
            int rare = 0;
            for (long seed = 0; seed < 10000; seed++) {
                var first = GlassesTitles.describe(seed);
                require(first.equals(GlassesTitles.describe(seed)));
                if (first.mythic()) rare++;
                unique.add(first);
            }
            require(unique.size() > 9800 && rare > 0 && rare < 15);
        } finally {
            Files.delete(path);
        }
        System.out.println("PASS shared theme, semantic colors, settings round-trip, reset and deterministic rare names");
    }

    private static void assets() throws Exception {
        for (String variant : List.of("dual")) {
            String location = "models/item/" + variant + "_glasses.json";
            try (var input = new InputStreamReader(resource(location), StandardCharsets.UTF_8)) {
                var model = JsonParser.parseReader(input).getAsJsonObject();
                require(model.get("loader").getAsString().equals("neoforge:composite"));
                var layers = model.getAsJsonObject("children");
                require(layers.getAsJsonObject("glass").get("render_type").getAsString().equals("minecraft:translucent"));
                var logo = new HashSet<String>();
                for (var pair : layers.entrySet()) {
                    for (var json : pair.getValue().getAsJsonObject().getAsJsonArray("elements")) {
                        JsonObject cube = json.getAsJsonObject();
                        String name = cube.get("name").getAsString();
                        if (name.endsWith("AR identification")) logo.add(name);
                        if (pair.getKey().equals("light")) require(cube.getAsJsonObject("neoforge_data").get("block_light").getAsInt() == 15);
                        for (var face : cube.getAsJsonObject("faces").entrySet()) {
                            require(face.getValue().getAsJsonObject().get("texture").getAsString().equals("#atlas"));
                        }
                    }
                }
                require(logo.size() == (variant.equals("dual") ? 2 : 1));
            }
        }
        require(model("models/item/left_glasses.json").get("parent").getAsString()
                .equals("arglasses:item/monocle/left"));
        var monocle = model("models/item/monocle/left.json");
        require(monocle.get("render_type").getAsString().equals("minecraft:translucent"));
        var pieces = new HashSet<String>();
        for (var entry : monocle.getAsJsonArray("elements")) {
            var element = entry.getAsJsonObject();
            var name = element.get("name").getAsString();
            pieces.add(name);
            require(element.getAsJsonArray("to").get(0).getAsFloat() <= 8);
        }
        require(pieces.containsAll(List.of("Graphite temple", "AR enamel faceplate", "Lens bevel 4")));
        // CP5 将光学图集放大八倍，在原 UV 对应的纹素中心检查镜框与镜片透明度。
        for (String texture : List.of("monocle_alloy", "monocle_optic")) {
            try (var input = resource("textures/item/" + texture + ".png")) {
                var image = ImageIO.read(input);
                require(image.getWidth() == 512 && image.getHeight() == 512 && image.getColorModel().hasAlpha());
                int alpha = image.getRGB(10 * 8 + 4, 9 * 8 + 4) >>> 24;
                require(texture.equals("monocle_alloy") ? alpha == 255 : alpha > 0 && alpha < 255);
            }
        }
        try (var input = resource("textures/item/optics/atlas.png")) {
            var image = ImageIO.read(input);
            require(image.getWidth() == 512 && image.getHeight() == 512 && image.getColorModel().hasAlpha());
            int lensAlpha = image.getRGB(8 * 8 + 4, 23 * 8 + 4) >>> 24;
            require(lensAlpha > 0 && lensAlpha < 255 && image.getRGB(8 * 8 + 4, 4 * 8 + 4) >>> 24 == 255);
        }
        System.out.println("PASS dual composite assets and single-sided left geometry with independent 512×512 textures");
    }

    private static JsonObject model(String path) throws Exception {
        try (var input = new InputStreamReader(resource(path), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(input).getAsJsonObject();
        }
    }

    private static InputStream resource(String name) {
        var resource = PhaseSevenChecks.class.getResourceAsStream("/assets/arglasses/" + name);
        if (resource == null) throw new AssertionError(name);
        return resource;
    }

    private static void require(boolean condition) {
        if (!condition) throw new AssertionError();
    }
}
