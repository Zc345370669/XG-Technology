package dev.arglasses.ui;

import dev.arglasses.api.WeaponEffectSources;
import dev.arglasses.api.WeaponEffectSources.Context;
import dev.arglasses.api.WeaponEffectSources.Resolved;
import dev.arglasses.client.camera.ReconCameraRenderer;
import dev.arglasses.compat.Compatibility;
import dev.arglasses.compat.PipCapture;
import dev.arglasses.core.config.FusionConfig;
import dev.arglasses.display.TaczPanelSource;
import dev.arglasses.hologram.ProjectionFeedback;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.ui.LayoutSettings.Element;
import dev.arglasses.ui.LayoutSettings.Transform;
import dev.arglasses.vehicle.SuperbWeaponEffects;
import dev.arglasses.vehicle.TakeoverSettings.Toggle;
import dev.arglasses.weapon.WeaponCapabilities;
import dev.arglasses.weapon.WeaponCapabilities.ChargePhase;
import dev.arglasses.weapon.WeaponCapabilities.Sample;
import dev.arglasses.weapon.WeaponEffectsMotion;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** 每 tick 从当前装备/炮位读取能力，GUI 只消费缓存和投影。 */
final class WeaponEffectsHud {
    private static final ResourceLocation TACZ = ResourceLocation.fromNamespaceAndPath("tacz", "gun_heat");
    private static final ResourceLocation SUPERB = ResourceLocation.fromNamespaceAndPath("superbwarfare", "gun_data");
    private static final Resolved EMPTY = new Resolved(Sample.EMPTY, null, null);
    private static final WeaponEffectsMotion MOTION = new WeaponEffectsMotion();
    private static final float[] X = new float[WeaponEffectsMotion.SEGMENTS], Y = X.clone();
    private static final int[] HEAT_COLORS = {0x4eeaff, 0xffe77c, 0xffa35d, 0xff504e};
    private static ItemStack held = ItemStack.EMPTY;
    private static ResourceLocation gunId;
    private static Object player, mount, identity;
    private static int heldSlot = -1;
    private static long seat;
    private static Resolved reading = EMPTY;
    private static final boolean DEBUG = Boolean.getBoolean("arglasses.weaponEffects.debug");
    private static int lastHeatBand = -1;
    private static ChargePhase lastChargePhase;
    private static GuiGraphics heatGraphics;
    private static boolean heatDrawn;
    private static final org.joml.Vector2f PROJECTION_FIT = new org.joml.Vector2f();

    static {
        for (int i = 0; i < X.length; i++) {
            double angle = Math.PI * 2 * i / X.length;
            X[i] = (float)Math.sin(angle);
            Y[i] = (float)-Math.cos(angle);
        }
    }

    private WeaponEffectsHud() {}

    static void tick(Minecraft mc, boolean active) {
        if (!active || mc.player == null) {
            player = mount = identity = null;
            held = ItemStack.EMPTY;
            heldSlot = -1;
            gunId = null;
            reading = EMPTY;
            MOTION.observe(null, Sample.EMPTY, Util.getMillis());
            return;
        }
        var p = mc.player;
        var current = p.getMainHandItem();
        var vehicle = p.getVehicle();
        long selection = VehicleHud.guidanceSelection();
        int slot = p.getInventory().selected;
        var taczId = current == held ? gunId : TaczPanelSource.weaponId(current);
        // 宿主同步热量时可替换 ItemStack 实例。同一热栏槽、物品和枪包 ID 沿用动画。
        if (p != player || current.getItem() != held.getItem() || heldSlot != slot
                || !java.util.Objects.equals(gunId, taczId) || vehicle != mount || seat != selection) {
            identity = new Object();
            player = p;
            mount = vehicle;
            seat = selection;
            heldSlot = slot;
            lastHeatBand = -1;
            lastChargePhase = null;
        }
        held = current;
        gunId = taczId;
        var options = ClientEvents.projection().takeover;
        var superb = options.enabled(Toggle.SBW) ? SuperbWeaponEffects.read(p, current, vehicle, selection) : Sample.EMPTY;
        var tacz = vehicle == null && options.enabled(Toggle.TACZ) && superb.heat() == null
                ? TaczPanelSource.heat(p, current) : null;
        var builtIn = new Resolved(new Sample(tacz != null ? tacz : superb.heat(), superb.charge()),
                tacz != null ? TACZ : superb.heat() != null ? SUPERB : null, superb.charge() != null ? SUPERB : null);
        reading = WeaponEffectSources.resolve(new Context(mc, current, vehicle), builtIn);
        if (DEBUG) trace();
        MOTION.observe(identity, reading.sample(), Util.getMillis());
    }

    private static void trace() {
        var heat = reading.sample().heat();
        var charge = reading.sample().charge();
        int band = heat == null ? -1 : heat.locked() ? 11 : (int)(heat.ratio() * 10);
        ChargePhase phase = charge == null ? null : charge.phase();
        if (band != lastHeatBand || phase != lastChargePhase) {
            lastHeatBand = band;
            lastChargePhase = phase;
            com.mojang.logging.LogUtils.getLogger().info("ARGlasses weapon effects heat source={} ratio={} locked={} charge source={} ratio={} phase={}",
                    reading.heatSource(), heat == null ? null : heat.ratio(), heat != null && heat.locked(),
                    reading.chargeSource(), charge == null ? null : charge.ratio(), phase);
        }
    }

    static Resolved reading() { return reading; }

    static void beginFrame() { heatGraphics = null; heatDrawn = false; }

    static boolean active(Minecraft mc) {
        return mc.player != null && mc.player == player && heldSlot == mc.player.getInventory().selected
                && sameHeldWeapon(mc.player.getMainHandItem()) && mount == mc.player.getVehicle() && ClientEvents.visible() && mc.screen == null
                && ClientEvents.mainHudFrame(mc) && !mc.options.hideGui && !mc.isPaused()
                && mc.options.getCameraType().isFirstPerson() && !ReconCameraRenderer.capturing()
                && ClientEvents.allows(ProjectionSettings.Feature.AMMO) && !Compatibility.phoneActive(mc)
                && PipCapture.pass() == PipCapture.Pass.WORLD;
    }

    private static boolean sameHeldWeapon(ItemStack current) {
        return current == held || current.getItem() == held.getItem()
                && (gunId == null || gunId.equals(TaczPanelSource.weaponId(current)));
    }

    static boolean hostHeat(GuiGraphics g, Minecraft mc, boolean tacz) {
        if (reading.heatSource() != (tacz ? TACZ : SUPERB) || mount != null) return false;
        return drawHeat(g, mc);
    }

    static void draw(GuiGraphics g, Minecraft mc) {
        if (!active(mc)) return;
        drawHeat(g, mc);
        var style = ClientEvents.layout().get(Element.WEAPON_CHARGE);
        long now = Util.getMillis();
        float speed = FusionConfig.CHARGE_SPEED.get().floatValue();
        if (!style.visible() || MOTION.shape(now, speed) == WeaponEffectsMotion.Shape.NONE) return;
        float extent = FusionConfig.CHARGE_RANGE.get().floatValue() + FusionConfig.CHARGE_SIZE.get().floatValue() + 12;
        dev.arglasses.display.WeaponPanelPolicy.commit(() -> {
            project(g, style, extent, () -> charge(g, style, MOTION, now, speed, heatDrawn));
            return true;
        });
    }

    private static boolean drawHeat(GuiGraphics g, Minecraft mc) {
        if (heatGraphics == g) return heatDrawn;
        heatGraphics = g;
        if (!active(mc) || reading.sample().heat() == null) return false;
        long now = Util.getMillis();
        MOTION.advance(now, FusionConfig.HEAT_SPEED.get().floatValue());
        var style = ClientEvents.layout().get(Element.WEAPON_HEAT);
        if (!style.visible() || MOTION.heatAlpha() < .018f) return false;
        // 画布太小时保留宿主热量显示。
        if (g.guiWidth() < 128 || g.guiHeight() < 96) return false;
        return heatDrawn = dev.arglasses.display.WeaponPanelPolicy.commit(() -> {
            float extent = FusionConfig.HEAT_RADIUS.get().floatValue() + FusionConfig.HEAT_LENGTH.get().floatValue() + 3;
            project(g, style, extent, () -> {
                heat(g, style, MOTION.heat(), MOTION.heatAlpha(), MOTION.hot(), now);
                heatEcho(g, style);
            });
            return true;
        });
    }

    private static void project(GuiGraphics g, Transform style, float extent, Runnable draw) {
        var projection = ProjectionFeedback.pose(style, .34f).plane(g.guiWidth() * .5f + style.x(),
                g.guiHeight() * .5f + style.y(), style.depth(), style.scale(), style.pitch(),
                style.yaw(), style.roll(), 440, 120, style.perspective())
                .fit(extent, extent, 0, g.guiWidth(), g.guiHeight(), 2, PROJECTION_FIT);
        HologramRenderer.projectLocal(g, projection, 1, 0, draw);
    }

    private static void heat(GuiGraphics g, Transform style, float ratio, float alpha, boolean hot, long now) {
        float radius = FusionConfig.HEAT_RADIUS.get().floatValue();
        float length = FusionConfig.HEAT_LENGTH.get().floatValue();
        float width = Math.min(FusionConfig.HEAT_WIDTH.get().floatValue(), radius * .049f);
        float pulse = hot && style.animated() ? .76f + .23f * (float)Math.sin(now * .012) : 1;
        int background = style.background() == 0 ? 0 : style.argb(alpha * style.background() * .18f, 0x598fa3);
        int foreground = style.argb(alpha * pulse, hot ? HEAT_COLORS[3] : heatColor(ratio));
        float glow = style.glow() * (hot ? .65f : .32f);
        for (int i = 0; i < X.length; i++) {
            float x = X[i], y = Y[i];
            float innerX = x * radius, innerY = y * radius;
            HologramRenderer.stroke(g, innerX, innerY, x * (radius + length), y * (radius + length), width, background, 0);
            float fill = WeaponEffectsMotion.segment(ratio, i);
            if (fill > 0) HologramRenderer.stroke(g, innerX, innerY, x * (radius + length * fill),
                    y * (radius + length * fill), width, foreground, glow);
        }
    }

    private static void heatEcho(GuiGraphics g, Transform style) {
        if (HologramRenderer.slotBudget(2) < 2 || !style.animated()) return;
        var pose = ProjectionFeedback.pose(style, .55f, 7);
        float trail = FusionConfig.HEAT_TRAIL.get().floatValue();
        float power = Math.min(.20f, (Math.abs(pose.splitX()) + Math.abs(pose.splitY())) * .08f)
                * MOTION.heatAlpha() * trail;
        if (power < .018f) return;
        float r = FusionConfig.HEAT_RADIUS.get().floatValue();
        float length = FusionConfig.HEAT_LENGTH.get().floatValue();
        int color = style.argb(power, heatColor(MOTION.heat()));
        var gPose = g.pose();
        gPose.pushPose();
        try {
            gPose.translate(pose.splitX(), pose.splitY(), -2);
            for (int i = 0; i < X.length; i += 4) {
                float fill = WeaponEffectsMotion.segment(MOTION.heat(), i);
                if (fill > 0) HologramRenderer.stroke(g, X[i] * r, Y[i] * r, X[i] * (r + fill * length),
                        Y[i] * (r + fill * length), .85f, color, 0);
            }
        } finally { gPose.popPose(); }
    }

    static float ammoOffset() {
        var style = ClientEvents.layout().get(Element.WEAPON_HEAT);
        if (reading.sample().heat() != null && style.visible())
            return Math.max(27, style.x() + (FusionConfig.HEAT_RADIUS.get().floatValue()
                    + FusionConfig.HEAT_LENGTH.get().floatValue()) * style.scale() + 13);
        style = ClientEvents.layout().get(Element.WEAPON_CHARGE);
        if (reading.sample().charge() != null && style.visible())
            return Math.max(27, style.x() + FusionConfig.CHARGE_RANGE.get().floatValue() * style.scale() + 12);
        return 27;
    }

    private static int heatColor(float ratio) {
        float amount = ratio * 3;
        int stop = Math.min(2, (int)amount);
        float blend = amount - stop;
        int a = HEAT_COLORS[stop], b = HEAT_COLORS[stop + 1];
        return mix(a >> 16, b >> 16, blend) << 16 | mix(a >> 8, b >> 8, blend) << 8 | mix(a, b, blend);
    }

    private static int mix(int a, int b, float blend) {
        return Math.round((a & 255) + ((b & 255) - (a & 255)) * blend);
    }

    private static void charge(GuiGraphics g, Transform style, WeaponEffectsMotion motion, long now, float speed, boolean combined) {
        var shape = motion.shape(now, speed);
        float ratio = motion.charge();
        float entry = style.animated() ? motion.entrance(now, speed) : 1;
        float trail = style.animated() ? FusionConfig.CHARGE_TRAIL.get().floatValue() : 0;
        float size = FusionConfig.CHARGE_SIZE.get().floatValue();
        float range = FusionConfig.CHARGE_RANGE.get().floatValue();
        if (combined) range = Math.min(range, FusionConfig.HEAT_RADIUS.get().floatValue() - size);
        if (shape == WeaponEffectsMotion.Shape.DIAMOND || shape == WeaponEffectsMotion.Shape.RELEASE) {
            float wave = motion.wave(now, speed);
            float exit = shape == WeaponEffectsMotion.Shape.RELEASE ? motion.exit(now, speed) : 0;
            int tint = style.argb((1 - exit) * (.8f + .18f * (float)Math.cos(now * .009)), 0x8cf7ff);
            float r = Math.max(9, size) + 22 * exit;
            for (int i = 0; i < 4; i++) {
                int a = i * 25, b = ((i + 1) & 3) * 25;
                HologramRenderer.stroke(g, X[a] * r * (1 - .38f * exit), Y[a] * r * (1 - .38f * exit),
                        X[b] * r + X[a] * 9 * exit, Y[b] * r + Y[a] * 9 * exit, 1.2f, tint, style.glow());
            }
            if (shape == WeaponEffectsMotion.Shape.DIAMOND && style.animated() && wave < 1) {
                int ring = style.argb((1 - wave) * .7f, 0xc6fcff);
                float radius = r + 22 * wave;
                for (int i = 0; i < 100; i += 5) {
                    int next = (i + 5) % 100;
                    HologramRenderer.stroke(g, X[i] * radius, Y[i] * radius, X[next] * radius, Y[next] * radius, .7f, ring, 0);
                }
            }
            particles(g, style, now, ratio, trail * (1 - exit), r, range);
            return;
        }
        if (shape == WeaponEffectsMotion.Shape.NONE || entry == 0) return;
        float exit = shape == WeaponEffectsMotion.Shape.CANCEL ? motion.exit(now, speed) : 0;
        float lead = ratio * (1 - exit);
        float radius = 9 + Math.max(5, range - 9) * (1 - lead);
        float morph = Math.clamp((lead - .82f) / .18f, 0, 1);
        morph = morph * morph * (3 - 2 * morph);
        float diamondEdge = (float)(Math.max(9, size) / Math.sqrt(2));
        radius += (diamondEdge - radius) * morph;
        float angle = (float)(Math.PI * (.25 + 2 * (1 - lead) * (1 - morph) + .3 * (1 - entry)));
        float arrow = size * (.55f + .45f * (1 - lead)) * (.6f + .4f * entry);
        float alpha = entry * (1 - exit) * (.6f + .4f * lead);
        for (int i = 0; i < 4; i++) {
            float theta = angle + i * (float)(Math.PI / 2);
            if (trail > 0) arrow(g, theta - .13f, radius + 3, arrow, morph, diamondEdge, style.argb(alpha * trail * .24f, 0x3cb1d1), 0);
            arrow(g, theta, radius, arrow, morph, diamondEdge, style.argb(alpha, 0x7eeeff), style.glow() * (.4f + .6f * lead));
        }
        particles(g, style, now, lead, trail * alpha, 9, range);
    }

    private static void arrow(GuiGraphics g, float angle, float r, float size, float morph, float edge, int color, float glow) {
        float dx = (float)Math.cos(angle), dy = (float)Math.sin(angle);
        float halfDepth = size * (1 - morph) * .5f;
        float tipX = dx * (r - halfDepth), tipY = dy * (r - halfDepth);
        float outerX = dx * (r + halfDepth), outerY = dy * (r + halfDepth);
        float wing = size * .43f * (1 - morph) + edge * morph * .97f;
        HologramRenderer.stroke(g, tipX, tipY, outerX - dy * wing, outerY + dx * wing, 1.1f, color, glow);
        HologramRenderer.stroke(g, tipX, tipY, outerX + dy * wing, outerY - dx * wing, 1.1f, color, glow);
        HologramRenderer.stroke(g, outerX - dy * wing, outerY + dx * wing,
                outerX + dy * wing, outerY - dx * wing, .7f, color, 0);
    }

    private static void particles(GuiGraphics g, Transform style, long now, float ratio, float alpha, float inner, float outer) {
        if (alpha < .02f) return;
        for (int i = 0; i < HologramRenderer.slotBudget(8); i++) {
            float t = ((now + i * 151) % 1100) / 1100f;
            int angle = (i * 37 + (int)(now % 3600 / 36)) % X.length;
            float r = inner + (1 - t) * Math.max(3, outer - inner) + 6;
            HologramRenderer.stroke(g, X[angle] * r, Y[angle] * r, X[angle] * (r + 1 + ratio * 3),
                    Y[angle] * (r + 1 + ratio * 3), .75f, style.argb(alpha * t, 0x76e9ff), 0);
        }
    }

    /** 编辑器是唯一使用模拟数据的入口。 */
    static void preview(GuiGraphics g, Element element, Transform style) {
        long now = Util.getMillis();
        float t = (now % 4200) / 4200f;
        var pose = g.pose();
        pose.pushPose();
        try {
            pose.translate(style.x(), style.y(), 0);
            pose.scale(style.scale(), style.scale(), 1);
            if (element == Element.WEAPON_HEAT) {
                float value = t < .5f ? t * 2 : (1 - t) * 2;
                heat(g, style, value, 1, value > .98f, now);
            } else {
                long start = now - now % 4200;
                var preview = new WeaponEffectsMotion();
                preview.observe(style, new Sample(null, new WeaponCapabilities.Charge(0, ChargePhase.CHARGING, 0)), start);
                if (t >= .58f) {
                    preview.observe(style, new Sample(null, new WeaponCapabilities.Charge(1, ChargePhase.HELD, 0)), start + 2436);
                    if (t >= .9f) preview.observe(style, new Sample(null, new WeaponCapabilities.Charge(0, ChargePhase.FIRED, 0)), start + 3780);
                } else {
                    preview.observe(style, new Sample(null, new WeaponCapabilities.Charge(t / .58f, ChargePhase.CHARGING, 0)), now);
                }
                charge(g, style, preview, now, 1, false);
            }
        } finally { pose.popPose(); }
    }
}
