package dev.arglasses.ui.backpack;

import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.ui.LayoutSettings;
import java.nio.file.Files;

public final class PhaseTwelveChecks {
    public static void main(String[] args) throws Exception {
        controls();
        animation();
        picking();
        settings();
    }

    private static void controls() {
        var session = new BackpackSession();
        require(session.toggle() && session.mode() == BackpackSession.Mode.OBSERVING, "E opens read-only view");
        require(session.alt() && session.mode() == BackpackSession.Mode.REQUESTING, "Alt requests server menu");
        require(!session.alt() && !session.menuArrived(), "late response must not steal input");
        require(session.alt() && session.menuArrived(), "accepted menu enters interaction");
        require(!session.alt() && session.mode() == BackpackSession.Mode.OBSERVING, "Alt releases interaction");
        require(session.alt() && !session.toggle() && !session.menuArrived(), "E cancels pending interaction");
        session.stop();
        require(session.mode() == BackpackSession.Mode.CLOSED, "lifecycle reset closes view");
        System.out.println("PASS phase12 backpack input states and late menu rejection");
    }

    private static void animation() {
        var session = new BackpackSession();
        var full = BackpackSession.Animation.FULL;
        session.toggle();
        session.advance(0, full);
        float partial = session.advance(220, full);
        require(Math.abs(partial - .4) < .001, "full opening uses expected duration");
        require(BackpackSession.ramp(partial, 100, 220) == 1
                && BackpackSession.ramp(partial, 220, 380) == 0, "frame appears before cells");
        session.toggle();
        float reversed = session.advance(270, full);
        require(reversed < partial && reversed > 0, "close reverses from current progress");
        session.toggle();
        require(session.advance(300, full) > reversed, "reopen continues without jumping to endpoint");
        require(session.advance(301, BackpackSession.Animation.OFF) == 1, "off has no opening wait");
        session.stop();
        session.toggle();
        session.advance(0, BackpackSession.Animation.FAST);
        require(session.advance(260, BackpackSession.Animation.FAST) == 1, "fast profile completes sooner");
        System.out.println("PASS phase12 four animation stages, reversal and speed presets");
    }

    private static void picking() {
        var layout = LayoutSettings.preset(LayoutSettings.Preset.EXPLORATION);
        for (int[] viewport : new int[][]{{320, 180}, {427, 240}, {854, 480}, {640, 480}, {960, 360}}) {
            for (boolean third : new boolean[]{false, true}) {
                var panels = BackpackLayout.resolve(layout, viewport[0], viewport[1], true, .84f,
                        third, true, 6, -4, -8);
                for (var panel : panels) {
                    float x = panel.width() * .7f;
                    float y = panel.height() * .2f;
                    var point = panel.screen(x, y);
                    var local = panel.local(point.x(), point.y());
                    require(Math.abs(local.x() - x) < .01 && Math.abs(local.y() - y) < .01,
                            "projected point must agree with ray intersection under parallax");
                }
            }
        }
        System.out.println("PASS phase12 dual perspective round-trip with parallax and scaled viewports");
    }

    private static void settings() throws Exception {
        var path = Files.createTempFile("arglasses-spatial-bag", ".properties");
        try {
            Files.writeString(path, "bag.third.follow=100\nbag.first.parallax=-5\n");
            var settings = ProjectionSettings.load(path);
            require(settings.thirdBagMotion.follow() == 2 && settings.firstBagMotion.parallax() == 0,
                    "legacy and invalid profiles clamp safely");
            settings.firstBagMotion = new ProjectionSettings.BagMotion(.32f, .8f, 12);
            settings.thirdBagMotion = new ProjectionSettings.BagMotion(.68f, 1.1f, 19);
            settings.bagAnimation = BackpackSession.Animation.FAST;
            settings.bagTransparencyLayers = 3;
            settings.scanVisualDensity = 1;
            settings.save(path);
            var read = ProjectionSettings.load(path);
            require(read.firstBagMotion.equals(settings.firstBagMotion) && read.thirdBagMotion.equals(settings.thirdBagMotion)
                    && read.bagAnimation == settings.bagAnimation && read.bagTransparencyLayers == 3
                    && read.scanVisualDensity == 1, "both view profiles and settings persist independently");
        } finally {
            Files.deleteIfExists(path);
        }
        System.out.println("PASS phase12 view settings round-trip and bounds");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
