package dev.arglasses.client.camera;

import dev.arglasses.client.camera.ReconPlacement.Zone;
import dev.arglasses.display.AmmoMotion;
import dev.arglasses.hologram.ProjectionFeedback.Pose;
import dev.arglasses.ui.LayoutSettings;
import dev.arglasses.weapon.WeaponCapabilities.Charge;
import dev.arglasses.weapon.WeaponCapabilities.ChargePhase;
import dev.arglasses.weapon.WeaponCapabilities.Heat;
import dev.arglasses.weapon.WeaponCapabilities.Sample;
import dev.arglasses.weapon.WeaponEffectsMotion;
import dev.arglasses.weapon.WeaponEffectsMotion.Shape;
import java.io.IOException;
import java.util.List;

/** 过热刻度、蓄力状态、弹药与摄像窗口的 CPU 回归。 */
public final class WeaponAndCameraChecks {
    public static void main(String[] args) throws IOException {
        heat();
        charge();
        reserve();
        placement();
        geometry();
        System.out.println("PASS phase 30 heat, charge, reserve, safe zones, camera geometry and crop coordinates");
    }

    private static void heat() {
        check(WeaponEffectsMotion.SEGMENTS == 100, "fixed segment count");
        near(WeaponEffectsMotion.segment(.345f, 34), .5f, "sub-percent geometry");
        near(WeaponEffectsMotion.segment(.345f, 33), 1, "inner segment complete");
        near(WeaponEffectsMotion.segment(.345f, 35), 0, "later segment empty");
        near(WeaponEffectsMotion.segment(.343f, 34), .3f, "cooling contracts same segment");
        near(WeaponEffectsMotion.segment(1, 99), 1, "full red ring");
        var motion = new WeaponEffectsMotion();
        var gun = new Object();
        motion.observe(gun, new Sample(new Heat(1, true), null), 10);
        motion.advance(15, 1);
        check(motion.hot() && motion.heatAlpha() > 0, "locked heat pulses");
        float alpha = motion.heatAlpha();
        motion.observe(gun, new Sample(new Heat(0, false), null), 16);
        motion.advance(30, 1);
        check(motion.heat() > 0 && motion.heat() < 1 && motion.heatAlpha() < alpha, "cooling and fade");
        motion.observe(new Object(), Sample.EMPTY, 31);
        motion.advance(32, 1);
        check(!motion.hot() && motion.heat() == 0 && motion.heatAlpha() == 0, "switch clears stale ring");
    }

    private static void charge() {
        var motion = new WeaponEffectsMotion();
        var gun = new Object();
        var heat = new Heat(.4f, false);
        motion.observe(gun, new Sample(heat, new Charge(.99999f, ChargePhase.CHARGING, 1)), 10);
        check(motion.shape(10, 1) == Shape.ARROWS && motion.wave(10, 1) == 1, "incomplete stays arrows");
        motion.observe(gun, new Sample(heat, new Charge(.70f, ChargePhase.CANCELED, 1)), 60);
        check(motion.shape(70, 1) == Shape.CANCEL && motion.wave(70, 1) == 1, "interrupt moves out without explosion");
        motion.observe(gun, new Sample(heat, new Charge(1, ChargePhase.HELD, 2)), 100);
        check(motion.shape(100, 1) == Shape.DIAMOND && motion.wave(100, 1) == 0, "true full charge");
        motion.observe(gun, new Sample(heat, new Charge(1, ChargePhase.HELD, 2)), 250);
        check(motion.wave(250, 1) > 0 && motion.shape(650, 1) == Shape.DIAMOND, "one shock wave per cycle");
        motion.observe(gun, new Sample(heat, new Charge(0, ChargePhase.FIRED, 2)), 660);
        check(motion.shape(661, 1) == Shape.RELEASE && motion.shape(940, 1) == Shape.NONE, "verified fire exits");
        motion.observe(new Object(), new Sample(null, new Charge(0, ChargePhase.FIRED, 2)), 680);
        check(motion.shape(681, 1) == Shape.NONE, "weapon switch cannot inherit confirmed shot");
    }

    private static void reserve() {
        var rounds = new AmmoMotion();
        rounds.observe(8, 30, false, false, 100);
        rounds.observe(8, 30, true, false, 110);
        check(rounds.frame(120, 460, 1).loaded() == 0, "reload start does not imply any added rounds");
        rounds.observe(30, 30, false, false, 130);
        check(rounds.frame(130, 460, 1).loaded() == 1, "actual added rounds trigger loading feedback");
        rounds.reset();
        check(rounds.frame(321, 460, 1).loaded() == 0, "loading feedback cannot carry across held weapons");
    }

    private static void placement() {
        var placement = new ReconPlacement();
        var home = placement.update(480,270,400,70,120,16f/9,true,1,List.of());
        check(home.x() > 360 && home.y() < 100, "right-top original anchor");
        var lock = List.of(new Zone(home.x(), home.y(), 69, 40, 5));
        var away = placement.update(480,270,400,70,120,16f/9,true,1,lock);
        check(away.obstruction() < .45f && (away.x() != home.x() || away.y() != home.y()), "critical zone moves window");
        var keep = placement.update(480,270,400,70,120,16f/9,true,1,List.of());
        check(keep.x() == away.x() && keep.y() == away.y(), "return debounce");
        for (int i=0;i<6;i++) keep = placement.update(480,270,400,70,120,16f/9,true,1,List.of());
        check(keep.x() == home.x() && keep.y() == home.y(), "clear zone returns to default");
        check(placement.update(480,270,400,70,120,16f/9,false,1,lock).x() == home.x(), "manual anchor lock");
        placement.reset();
        var passing = List.of(new Zone(440, 70, 45, 34, .7f));
        var unchanged = placement.update(480,270,400,70,120,16f/9,true,1,passing);
        check(unchanged.x() == home.x() && unchanged.y() == home.y(), "one ordinary target does not jump window");
    }

    private static void geometry() throws IOException {
        var layout = LayoutSettings.preset(LayoutSettings.Preset.EXPLORATION);
        var camera = layout.get(LayoutSettings.Element.RECON_CAMERA);
        var plane = ReconPanelProjection.plane(camera, 320, 70, Pose.STILL, false);
        check(plane.u() < 0 && plane.a() * plane.d() - plane.b() * plane.c() > 0, "right side closer with matching winding");
        var world = plane.project(32, -16);
        var inverse = plane.intersect(world.x(), world.y());
        near(inverse.x(), 32, "common U transform");
        near(inverse.y(), -16, "common V transform");
        var crop = FeedViewport.create(-72, -50, 144, 100, 16f/9, true);
        check(crop.u0() > 0 && crop.v0() == 0 && crop.mapX(.5f) == 0 && crop.mapY(.5f) == 0, "crop keeps marker aligned");
        var fit = FeedViewport.create(-72, -50, 144, 100, 16f/9, false);
        check(fit.width() == 144 && fit.height() == 81, "fit keeps original aspect");
        var change = layout.edit(LayoutSettings.Element.WEAPON_HEAT, layout.get(LayoutSettings.Element.WEAPON_HEAT).toggle());
        var saved = LayoutSettings.importLayout(LayoutSettings.exportLayout(change));
        check(!saved.get(LayoutSettings.Element.WEAPON_HEAT).visible(), "module visibility persists");
        check(saved.reset(LayoutSettings.Element.WEAPON_HEAT).get(LayoutSettings.Element.WEAPON_HEAT).visible(), "module reset");
    }

    private static void near(float actual, float expected, String message) {
        check(Math.abs(actual - expected) < .001f, message + " got " + actual);
    }

    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }
}
