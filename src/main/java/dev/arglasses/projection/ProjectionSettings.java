package dev.arglasses.projection;

import dev.arglasses.scan.Targets.Kind;
import dev.arglasses.display.DisplayProfile;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Properties;

/** Client preferences, independent of the server's upgrade and inventory state. */
public final class ProjectionSettings {
    public enum Quality {
        LOW(3, 6, 6, 3), MEDIUM(6, 12, 10, 2), HIGH(12, 24, 18, 1), ULTRA(18, 36, 28, 1), CUSTOM(12, 24, 18, 1);
        public final int slots;
        public final int markers;
        public final int trajectory;
        public final int interval;

        Quality(int slots, int markers, int trajectory, int interval) {
            this.slots = slots;
            this.markers = markers;
            this.trajectory = trajectory;
            this.interval = interval;
        }
    }

    public enum Effect { DEPTH, GLASS, GLOW, SCAN, NOISE, SWEEP, TRANSITION }
    public enum Feature { HOTBAR, HEALTH, ARMOR, FOOD, XP, LEAD, ARTILLERY, AIR, EFFECTS, BOSS, MOB_BARS, SCANNER, DAMAGE,
        HEALING, CRITICAL, KILL, TACTICAL, BALLISTIC, NAVIGATION, INVENTORY, ENHANCEMENT, PULSE, LOCK, OUTLINE, CROSSHAIR, AMMO, WARNING, FLIGHT_INSTRUMENTS }
    public enum Ownership { AUTO, AR, HOST }

    public enum Geometry { FULL, LIGHT }
    public enum Parallax {
        OFF(0), LOW(.38f), MEDIUM(.67f), HIGH(1), CUSTOM(1);
        public final float gain;
        Parallax(float gain) { this.gain=gain; }
    }
    public Geometry geometry = Geometry.FULL;
    public Parallax parallax = Parallax.HIGH;
    public Quality quality = Quality.HIGH;
    public float parallaxGain() {
        return parallax == Parallax.CUSTOM ? motionStrength : parallax.gain;
    }
    public final EnumSet<Effect> effects = EnumSet.allOf(Effect.class);
    public final EnumSet<Feature> enabled = EnumSet.allOf(Feature.class);
    public final EnumMap<Feature, Ownership> ownership = new EnumMap<>(Feature.class);
    public final DisplayProfile display = new DisplayProfile();
    public final dev.arglasses.vehicle.TakeoverSettings takeover = new dev.arglasses.vehicle.TakeoverSettings();
    public final dev.arglasses.display.AmmoOptions ammo = new dev.arglasses.display.AmmoOptions();
    public final dev.arglasses.display.WeaponPanelOptions weapon = new dev.arglasses.display.WeaponPanelOptions();
    private final EnumMap<Feature, Float> moduleMotion = new EnumMap<>(Feature.class);
    private final EnumMap<Feature, Float> moduleDamping = new EnumMap<>(Feature.class);
    private final EnumMap<Feature, Float> moduleOpening = new EnumMap<>(Feature.class);

    private final EnumMap<Feature, Float> moduleAnimation = new EnumMap<>(Feature.class);
    private final EnumMap<Feature, Float> moduleInfo = new EnumMap<>(Feature.class);
    private final EnumMap<Feature, Integer> modulePriority = new EnumMap<>(Feature.class);
    public float avoidDistance = 32;
    public int avoidHoldMillis = 240;
    // 固定双列及连接线。数值是 GUI 基准像素、0–1 不透明度或倍率。
    public float gearHorizontal = 64, gearVertical = 28;
    public float gearLineAlpha = .40f, gearLineGlow = .55f, gearLineWidth = 1.05f;
    public float gearHover = .9f, gearSpeed = 1;

    // 每模块参数只覆盖指定值。旧配置继续继承全局设置。
    public float motionMultiplier(Feature feature) { return moduleMotion.getOrDefault(feature, 1f); }
    public void setMotion(Feature feature, float factor) { moduleMotion.put(feature, bounded(factor, 0, 2, 1)); }
    public void setDamping(Feature feature, float value) { moduleDamping.put(feature, bounded(value, 6, 24, 13)); }
    public float animation(Feature feature) { return moduleAnimation.getOrDefault(feature, 1f); }
    public void setAnimation(Feature feature, float speed) { moduleAnimation.put(feature, bounded(speed, .25f, 3, 1)); }
    public float text(Feature feature) { return moduleInfo.getOrDefault(feature, 1f); }
    public void setText(Feature feature, float alpha) { moduleInfo.put(feature, bounded(alpha, 0, 1, 1)); }
    public int priority(Feature feature, int fallback) { return modulePriority.getOrDefault(feature, fallback); }
    public void setPriority(Feature feature, int priority) { modulePriority.put(feature, Math.clamp(priority, 1, 120)); }

    private static float bounded(float value, float minimum, float maximum, float fallback) {
        return Float.isFinite(value) ? Math.clamp(value, minimum, maximum) : fallback;
    }

    public float motion(Feature feature) { return motionStrength * moduleMotion.getOrDefault(feature, 1f); }
    public float damping(Feature feature) { return moduleDamping.getOrDefault(feature, damping); }
    public float opening(Feature feature, float fallback) { return moduleOpening.getOrDefault(feature, fallback); }
    // 不透明度 0–1；手动亮度 0.35–1.5；动态强度和阻尼不写入布局位置。
    public boolean adaptiveLight = true, spatialAvoidance = true, startupAnimation = true;
    public boolean physicsFeedback = true, stackImpacts = true, externalFeedback = true;
    public boolean hoverFeedback = true, hoverRipples = true, reduceHover;
    public float moveInertia = .85f, impactStrength = .95f, projectionInstability = .75f, recoverySpeed = .65f;
    public float hoverDistance = 5, hoverSpeed = 1, hoverGlow = .8f, hoverCompression = 4;
    public float lightAdaptation = 1, lightResponse = 3.2f;
    public float startupStrength = .8f, startupSpeed = 1;
    public float manualLight = 1, motionStrength = .75f, damping = 13;
    public float panelBackground = .35f, panelBorder = .65f, infoAlpha = .93f;
    public float slotBackground = .18f, lightLines = .47f, warningAlpha = .93f;
    /** 阶段 39 默认纯净全息式；两套风格共用同一布局与物理通道。 */
    public HudStyle hudStyle = HudStyle.PURE;
    private final java.util.EnumMap<HudStyle.Part,HudStyle.Choice> styleChoices = new java.util.EnumMap<>(HudStyle.Part.class);

    public HudStyle.Choice skinChoice(HudStyle.Part part) { return styleChoices.getOrDefault(part,HudStyle.Choice.GLOBAL); }
    public HudStyle skin(HudStyle.Part part) {
        return switch (skinChoice(part)) { case GLOBAL -> hudStyle; case PURE -> HudStyle.PURE; case ARMOR -> HudStyle.ARMOR; };
    }
    public void skinChoice(HudStyle.Part part,HudStyle.Choice choice) {
        if (choice==HudStyle.Choice.GLOBAL) styleChoices.remove(part); else styleChoices.put(part,choice);
    }

    public dev.arglasses.physics.GravityMode gravityMode = dev.arglasses.physics.GravityMode.AUTO;

    public float intensity = 1;
    public float hotbarDepth = 2.5f;
    public float hotbarSpacing = 22;
    public float hotbarCenterScale = 1.15f;
    public int themeAccent = HologramPalette.CYAN;
    public enum MotionProfile {
        OFF(0), LOW(.65f), STANDARD(1), HIGH(1.45f);
        public final float multiplier;
        MotionProfile(float multiplier) { this.multiplier=multiplier; }
    }
    public MotionProfile motionProfile=MotionProfile.STANDARD;
    public boolean expandEffects;
    public float themeOpacity = .94f, themeGlow = .9f, themeSpeed = 1;
    public boolean guidanceEnabled = true, guidanceReduced;
    public int guidanceColor = 0x62eafd;
    public float guidanceScale = 1, guidanceOpacity = 1, guidanceGlow = .6f;
    public float guidanceEntrance = 1, guidanceRotation = 1, guidanceCorners = 1, guidanceIntensity = 1;
    public float leadLength = 84, leadOpacity = 1, leadGlow = 1, leadSpeed = 1;
    public float liftLength = 56, liftOpacity = 1, liftGlow = 1, liftSpeed = 1;
    public dev.arglasses.ui.backpack.BackpackSession.Animation bagAnimation =
            dev.arglasses.ui.backpack.BackpackSession.Animation.FULL;
    public record BagMotion(float parallax, float follow, float damping) {}
    public BagMotion firstBagMotion = new BagMotion(.8f, 1, 13);
    public BagMotion thirdBagMotion = new BagMotion(.5f, .85f, 16);
    public BagMotion bagMotion(boolean third) { return third ? thirdBagMotion : firstBagMotion; }
    public void bagMotion(boolean third, BagMotion value) {
        if (third) thirdBagMotion = value;
        else firstBagMotion = value;
    }

    public int scanVisualDensity = 2;
    public int bagTransparencyLayers = 2;
    public boolean backpackDebug;
    public enum JeIView { AUTO, NORMAL, LARGE }
    public JeIView jeiView = JeIView.AUTO;
    public final YsmProfiles ysmProfiles = new YsmProfiles();

    public YsmFit ysmFit(String model, dev.arglasses.equipment.GlassesKind kind) {
        var match = ysmProfiles.find(model, kind);
        if (match == null && !model.isEmpty()) match = ysmProfiles.find(YsmProfiles.DEFAULT, kind);
        return match != null ? match : ysmLegacyFit();
    }

    /** 已经手动对齐的旧档案优先，双眼自动挂点只用于默认佩戴值。 */
    public boolean ysmHasCalibration(String model, dev.arglasses.equipment.GlassesKind kind) {
        return ysmProfiles.find(model, kind) != null || ysmProfiles.find(YsmProfiles.DEFAULT, kind) != null
                || ysmX != 0 || ysmY != .16f || ysmZ != -.24f || ysmPitch != 0 || ysmYaw != 0 || ysmRoll != 0 || ysmScale != .55f;
    }

    private YsmFit legacyFit;

    public YsmFit ysmLegacyFit() {
        var current = legacyFit;
        if (current == null || current.x() != ysmX || current.y() != ysmY || current.z() != ysmZ
                || current.pitch() != ysmPitch || current.yaw() != ysmYaw || current.roll() != ysmRoll
                || current.scale() != ysmScale) {
            current = new YsmFit(ysmX, ysmY, ysmZ, ysmPitch, ysmYaw, ysmRoll, ysmScale, 0, false);
            legacyFit = current;
        }
        return current;
    }

    public float ysmPreviewScale = 1, ysmX = 0, ysmY = .16f, ysmZ = -.24f;
    public float ysmYaw = 0, ysmPitch = 0, ysmRoll = 0, ysmScale = .55f;

    public int craftFlipMillis = 400;
    public float hotbarSpeed = 1;
    public final EnumSet<Kind> scanKinds = EnumSet.allOf(Kind.class);
    private final EnumMap<Kind, Integer> scanColors = new EnumMap<>(Kind.class);
    public float scanRadius = 16;
    public int scanLongPress = 350, scanWaveFade = 8, scanGridLife = 30, scanPanelFade = 5, scanOutlineLife = 140;
    public int scanIntelHold = 100, scanIntelOpen = 7, scanIntelContentFade = 3;
    public boolean scanThroughWalls = true, opticScan = true, opticCompact = true, opticFocus = true, ammoNumbers = true, ammoAnimation = true;
    public float scanRayRange = 32, scanRayAlpha = .8f, scanWaveWidth = .85f, scanWaveHeight = .13f,
            scanGridAlpha = .35f, scanGridWidth = .018f, scanPanelScale = 1, scanPanelOffset = .35f, scanOutlineWidth = 1, scanOutlineMotion = 1;
    public boolean scanGrid = true, scanPanels = true, scanLife = true, scanDistance = true, scanThreat = true, scanAvoid = true;
    public int scanRayColor = 0x55e9ff, scanWaveColor = 0x4deaff, scanGridColor = 0x48d9ed, scanMaxPanels = 4,
            scanVertexBudget = 22000;

    public float scanSpeed = .85f;
    public int scanCooldown = 85;
    public int scanHold = 200;
    public int scanMaxTargets = 8;
    public int outlineLimit = 16;
    public boolean intelDistanceScale = true, scanHalo = true, scanHaloBreath = true, scanHaloShaderSafe = true;
    public float intelScaleStart = 15, intelScaleMinimum = .55f, scanHaloStrength = .30f,
            scanHaloWidth = 4, scanHaloSoftness = .68f;
    public int vitalsGap = 3;
    public boolean pipOutline = true, outlineMetrics;
    public float scanBrightness = 1;
    public float scanOpacity = .68f;
    public float scanIntensity = .92f;
    public int trajectoryTicks = 28;
    public int customSlots = 12;
    public int customMarkers = 24;
    public int customTrajectory = 18;
    public int customInterval = 1;

    public int scanColor(Kind kind) { return scanColors.getOrDefault(kind, kind.color); }
    public void setScanColor(Kind kind, int rgb) { scanColors.put(kind, rgb & 0xffffff); }

    public int slotBudget() { return quality == Quality.CUSTOM ? customSlots : quality.slots; }
    public int markerBudget() { return quality == Quality.CUSTOM ? customMarkers : quality.markers; }
    public int trajectoryBudget() { return quality == Quality.CUSTOM ? customTrajectory : quality.trajectory; }
    public int interval() { return quality == Quality.CUSTOM ? customInterval : quality.interval; }
    public boolean effect(Effect effect) { return effects.contains(effect) && intensity > 0; }

    /** 仅恢复基础 HUD 的接管与显示开关，保留空间变换和样式。 */
    public void restoreBasicHud() {
        enabled.addAll(EnumSet.allOf(Feature.class));
        ownership.clear();
        display.restoreSmart();
        for (var toggle : dev.arglasses.vehicle.TakeoverSettings.Toggle.values())
            if (!takeover.enabled(toggle)) takeover.flip(toggle);
        ammoNumbers=true;
        weapon.expanded=true;
    }

    public void resetAppearance() {
        var defaults = new ProjectionSettings();
        startupAnimation = defaults.startupAnimation;
        startupStrength = defaults.startupStrength;
        startupSpeed = defaults.startupSpeed;
        adaptiveLight = defaults.adaptiveLight;
        lightAdaptation = defaults.lightAdaptation;
        lightResponse = defaults.lightResponse;
        themeAccent = defaults.themeAccent;
        hudStyle = defaults.hudStyle;
        styleChoices.clear();
        gravityMode = defaults.gravityMode;
        dev.arglasses.physics.GravityMode.active(gravityMode);
        themeOpacity = defaults.themeOpacity;
        themeGlow = defaults.themeGlow;
        themeSpeed = defaults.themeSpeed;
        leadLength = defaults.leadLength;
        leadOpacity = defaults.leadOpacity;
        leadGlow = defaults.leadGlow;
        leadSpeed = defaults.leadSpeed;
        liftLength = defaults.liftLength;
        liftOpacity = defaults.liftOpacity;
        liftGlow = defaults.liftGlow;
        liftSpeed = defaults.liftSpeed;
    }

    public static ProjectionSettings load(Path path) throws IOException {
        ProjectionSettings settings = new ProjectionSettings();
        if (!Files.exists(path)) return settings;
        Properties data = new Properties();
        try (Reader reader = Files.newBufferedReader(path)) {
            data.load(reader);
        }
        if (!data.containsKey("hud.schema") || "1".equals(data.getProperty("hud.schema"))) {
            for (var toggle : dev.arglasses.vehicle.TakeoverSettings.Toggle.values())
                data.putIfAbsent("takeover."+dev.arglasses.vehicle.TakeoverSettings.id(toggle),"true");
            data.putIfAbsent("ammo.numbers","true");
        }
        settings.display.load(data);
        settings.hoverFeedback = flag(data, "interaction.enabled");
        settings.hoverRipples = flag(data, "interaction.ripples");
        settings.reduceHover = Boolean.parseBoolean(data.getProperty("interaction.reduced"));
        settings.hoverDistance = value(data, "interaction.lift", 5, 0, 8);
        settings.hoverSpeed = value(data, "interaction.speed", 1, .35f, 2.5f);
        settings.hoverGlow = value(data, "interaction.glow", .8f, 0, 1.5f);
        settings.hoverCompression = value(data, "interaction.compression", 4, 0, 6);
        settings.physicsFeedback = flag(data, "physics.enabled");
        settings.stackImpacts = flag(data, "physics.stack");
        settings.externalFeedback = flag(data, "physics.external");
        settings.moveInertia = value(data, "physics.inertia", .85f, 0, 1.5f);
        settings.impactStrength = value(data, "physics.impact", .95f, 0, 1);
        settings.projectionInstability = value(data, "physics.instability", .75f, 0, 1);
        settings.recoverySpeed = value(data, "physics.recovery", .65f, 0, 1);
        settings.adaptiveLight = flag(data, "space.adaptiveLight");
        settings.lightAdaptation = value(data, "space.lightAdaptation", 1, 0, 1);
        settings.lightResponse = value(data, "space.lightResponse", 3.2f, .5f, 12);
        settings.startupAnimation = flag(data, "space.startupAnimation");
        settings.startupStrength = value(data, "space.startupStrength", .8f, 0, 1);
        settings.startupSpeed = value(data, "space.startupSpeed", 1, .5f, 2);
        settings.spatialAvoidance = flag(data, "space.avoidance");
        settings.avoidDistance = value(data, "space.avoidDistance", 32, 0, 40);
        settings.avoidHoldMillis = Math.round(value(data, "space.avoidHoldMillis", 240, 0, 1000));
        settings.gearHorizontal = value(data, "gear.horizontal", 64, 43, 84);
        settings.gearVertical = value(data, "gear.vertical", 28, 19, 43);
        settings.gearLineAlpha = value(data, "gear.lineAlpha", .40f, 0, 1);
        settings.gearLineGlow = value(data, "gear.lineGlow", .55f, 0, 1.4f);
        settings.gearLineWidth = value(data, "gear.lineWidth", 1.05f, .5f, 2.5f);
        settings.gearHover = value(data, "gear.hover", .9f, 0, 1);
        settings.gearSpeed = value(data, "gear.speed", 1, .4f, 2.5f);
        settings.manualLight = value(data, "space.brightness", 1, .35f, 1.5f);
        settings.motionStrength = value(data, "space.motion", .75f, 0, 1.4f);
        settings.damping = value(data, "space.damping", 13, 6, 24);
        settings.panelBackground = value(data, "material.background", .35f, 0, 1);
        settings.panelBorder = value(data, "material.border", .65f, 0, 1);
        settings.infoAlpha = value(data, "material.info", .93f, 0, 1);
        settings.slotBackground = value(data, "material.slot", .18f, 0, 1);
        settings.lightLines = value(data, "material.lines", .47f, 0, 1);
        settings.warningAlpha = value(data, "material.warning", .93f, 0, 1);
        settings.hudStyle = HudStyle.parse(data.getProperty("hud.style", HudStyle.PURE.id()));
        for (var part:HudStyle.Part.values()) settings.skinChoice(part,
                HudStyle.Choice.parse(data.getProperty("hud.style."+part.id(),"global")));
        settings.gravityMode = dev.arglasses.physics.GravityMode.parse(
                data.getProperty("ballistic.gravity_mode", dev.arglasses.physics.GravityMode.AUTO.id()));
        dev.arglasses.physics.GravityMode.active(settings.gravityMode);
        settings.quality = choice(data, "quality", Quality.HIGH);
        settings.geometry = choice(data, "space.geometry", Geometry.FULL);
        settings.parallax = choice(data, "space.parallax_preset", Parallax.HIGH);
        for (Effect effect : Effect.values()) if (!flag(data, key("effect", effect))) settings.effects.remove(effect);
        for (Feature feature : Feature.values()) {
            if (!flag(data, key("enabled", feature))) settings.enabled.remove(feature);
            settings.ownership.put(feature, choice(data, key("owner", feature), Ownership.AUTO));
            var animation = key("space.animation", feature);
            var info = key("material.info", feature);
            var priority = key("space.priority", feature);
            if (data.containsKey(animation)) settings.setAnimation(feature, value(data, animation, 1, .25f, 3));
            if (data.containsKey(info)) settings.setText(feature, value(data, info, 1, 0, 1));
            if (data.containsKey(priority)) settings.setPriority(feature, Math.round(value(data, priority, 80, 1, 120)));
            var motion = key("space.motion", feature);
            var damping = key("space.damping", feature);
            var opening = key("space.direction", feature);
            if (data.containsKey(motion)) settings.moduleMotion.put(feature, value(data, motion, 1, 0, 2));
            if (data.containsKey(damping)) settings.moduleDamping.put(feature, value(data, damping, 13, 6, 24));
            if (data.containsKey(opening)) settings.moduleOpening.put(feature, value(data, opening, 1, -1, 1));
        }
        settings.intensity = value(data, "intensity", 1, 0, 1.5f);
        settings.hotbarDepth = value(data, "hotbar.depth", 2.5f, 0, 12);
        settings.hotbarSpacing = value(data, "hotbar.spacing", 22, 18, 35);
        settings.hotbarCenterScale = value(data, "hotbar.centerScale", 1.15f, 1, 1.5f);
        String accent = data.getProperty("theme.accent", "");
        if (accent.matches("[0-9a-fA-F]{6}")) settings.themeAccent = Integer.parseInt(accent, 16);
        settings.themeOpacity = value(data, "theme.opacity", .94f, .2f, 1);
        settings.themeGlow = value(data, "theme.glow", .9f, 0, 2);
        settings.motionProfile = choice(data,"theme.motion_profile",MotionProfile.STANDARD);
        settings.expandEffects = Boolean.parseBoolean(data.getProperty("effects.expanded","false"));
        settings.themeSpeed = value(data, "theme.speed", 1, .25f, 3);
        settings.leadLength = value(data, "lead.length", 84, 20, 112);
        settings.leadOpacity = value(data, "lead.opacity", 1, .15f, 1);
        settings.leadGlow = value(data, "lead.glow", 1, 0, 2);
        settings.guidanceEnabled = Boolean.parseBoolean(data.getProperty("guidance.enabled", "true"));
        settings.guidanceReduced = Boolean.parseBoolean(data.getProperty("guidance.reduced", "false"));
        try { settings.guidanceColor = Integer.parseInt(data.getProperty("guidance.color", "6482685")) & 0xffffff; }
        catch (NumberFormatException ignored) { /* 保留默认色。 */ }
        settings.guidanceScale = value(data, "guidance.scale", 1f, 0.65f, 1.6f);
        settings.guidanceOpacity = value(data, "guidance.opacity", 1f, 0f, 1f);
        settings.guidanceGlow = value(data, "guidance.glow", 0.6f, 0f, 1f);
        settings.guidanceEntrance = value(data, "guidance.entrance", 1f, 0.5f, 2f);
        settings.guidanceRotation = value(data, "guidance.rotation", 1f, 0.5f, 2f);
        settings.guidanceCorners = value(data, "guidance.corners", 1f, 0.5f, 2f);
        settings.guidanceIntensity = value(data, "guidance.intensity", 1f, 0.25f, 1f);
        settings.leadSpeed = value(data, "lead.speed", 1, .25f, 3);
        settings.liftLength = value(data, "lift.length", 56, 20, 112);
        settings.liftOpacity = value(data, "lift.opacity", 1, .15f, 1);
        settings.liftGlow = value(data, "lift.glow", 1, 0, 2);
        settings.liftSpeed = value(data, "lift.speed", 1, .25f, 3);
        settings.bagAnimation = choice(data, "bag.animation", settings.bagAnimation);
        for (boolean third : new boolean[]{false, true}) {
            String prefix = third ? "bag.third." : "bag.first.";
            var original = settings.bagMotion(third);
            settings.bagMotion(third, new BagMotion(value(data, prefix + "parallax", original.parallax(), 0, 1.6f),
                    value(data, prefix + "follow", original.follow(), .35f, 2),
                    value(data, prefix + "damping", original.damping(), 6, 24)));
        }
        settings.scanVisualDensity = Math.round(value(data, "scan.visual_density", 2, 1, 3));
        settings.bagTransparencyLayers = Math.round(value(data, "bag.transparent_layers", 2, 1, 3));
        settings.backpackDebug = Boolean.parseBoolean(data.getProperty("gear.debug", "false"));
        settings.ysmProfiles.read(data);
        settings.jeiView = choice(data,"jei.view",JeIView.AUTO);
        settings.ysmPreviewScale = value(data, "ysm.preview_scale", 1, .35f, 1.45f);
        settings.ysmX = value(data, "ysm.x", 0, -.65f, .65f);
        settings.ysmY = value(data, "ysm.y", .16f, -.65f, .65f);
        settings.ysmZ = value(data, "ysm.z", -.24f, -.65f, .65f);
        settings.ysmYaw = value(data, "ysm.yaw", 0, -180, 180);
        settings.ysmPitch = value(data, "ysm.pitch", 0, -180, 180);
        settings.ysmRoll = value(data, "ysm.roll", 0, -180, 180);
        settings.ysmScale = value(data, "ysm.scale", .55f, .1f, 1.6f);
        settings.craftFlipMillis = Math.round(value(data, "craft.flip_millis", 400, 160, 1200));
        settings.hotbarSpeed = value(data, "hotbar.speed", 1, 0, 4);
        settings.trajectoryTicks = Math.round(value(data, "trajectory.ticks", 28, 8, 48));
        settings.customSlots = Math.round(value(data, "custom.slots", 12, 0, 24));
        settings.customMarkers = Math.round(value(data, "custom.markers", 24, 1, 48));
        settings.customTrajectory = Math.round(value(data, "custom.trajectory", 18, 2, 32));
        settings.customInterval = Math.round(value(data, "custom.interval", 1, 1, 5));
        for (var kind : Kind.values()) {
            if (!flag(data, key("scan.kind", kind))) settings.scanKinds.remove(kind);
            String color = data.getProperty(key("scan.color", kind), "");
            if (color.matches("[0-9a-fA-F]{6}")) settings.setScanColor(kind, Integer.parseInt(color, 16));
        }
        settings.scanRadius = value(data, "scan.radius", 16, 6, 36);
        settings.scanSpeed = value(data, "scan.speed", .85f, .25f, 2);
        settings.scanCooldown = Math.round(value(data, "scan.cooldown", 85, 20, 240));
        settings.scanHold = Math.round(value(data, "scan.hold", 200, 30, 400));
        settings.scanLongPress = Math.round(value(data,"scan.long_ms",350,150,1100));
        settings.scanRayRange = value(data,"scan.ray_range",32,8,64);
        settings.scanRayAlpha = value(data,"scan.ray_alpha",.8f,0,1);
        settings.scanWaveWidth = value(data,"scan.wave_width",.85f,.2f,2);
        settings.scanWaveHeight = value(data,"scan.wave_height",.13f,0,.35f);
        settings.scanWaveFade = Math.round(value(data,"scan.wave_fade",8,3,25));
        settings.scanGridLife = Math.round(value(data,"scan.grid_life",30,10,80));
        settings.scanGridAlpha = value(data,"scan.grid_alpha",.35f,0,1);
        settings.scanGridWidth = value(data,"scan.grid_width",.018f,.008f,.055f);
        settings.scanOutlineLife = Math.round(value(data,"scan.outline_life",140,8,400));
        settings.scanOutlineWidth = value(data,"scan.outline_width",1,.5f,2);
        settings.scanOutlineMotion = value(data,"scan.outline_motion",1,0,1);
        settings.scanPanelFade = Math.round(value(data,"scan.panel_fade",5,3,20));
        settings.scanIntelHold = Math.round(value(data,"scan.intel_hold",100,20,300));
        settings.scanIntelOpen = Math.round(value(data,"scan.intel_open",7,2,30));
        settings.scanIntelContentFade = Math.round(value(data,"scan.intel_content_fade",3,1,20));
        settings.scanThroughWalls = flag(data, "scan.through_walls");
        settings.opticScan = flag(data, "scan.optic");
        settings.opticCompact = flag(data, "scan.optic_compact");
        settings.opticFocus = flag(data, "scan.optic_focus");
        settings.ammoNumbers = flag(data, "ammo.numbers");
        settings.ammoAnimation = flag(data, "ammo.animation");
        settings.weapon.load(data);
        settings.ammo.load(data);
        settings.takeover.load(data);
        settings.scanPanelScale = value(data,"scan.panel_scale",1,.5f,1.5f);
        settings.scanPanelOffset = value(data,"scan.panel_offset",.35f,.1f,1.2f);
        settings.scanMaxPanels = Math.round(value(data,"scan.max_panels",4,1,8));
        settings.scanVertexBudget = Math.round(value(data,"scan.vertex_budget",22000,3000,42000));
        settings.scanGrid = flag(data,"scan.grid");
        settings.scanPanels = flag(data,"scan.panels");
        settings.scanLife = flag(data,"scan.life");
        settings.scanDistance = flag(data,"scan.distance");
        settings.scanThreat = flag(data,"scan.threat");
        settings.scanAvoid = flag(data,"scan.avoid");
        settings.scanRayColor = parseRgb(data,"scan.ray_color",settings.scanRayColor);
        settings.scanWaveColor = parseRgb(data,"scan.wave_color",settings.scanWaveColor);
        settings.scanGridColor = parseRgb(data,"scan.grid_color",settings.scanGridColor);
        settings.scanMaxTargets = Math.round(value(data, "scan.maxTargets", 8, 1, 12));
        settings.outlineLimit = Math.round(value(data,"scan.outline_limit",16,1,16));
        settings.intelDistanceScale = flag(data,"scan.intel_distance_scale");
        settings.intelScaleStart = value(data,"scan.intel_scale_start",15,5,45);
        settings.intelScaleMinimum = value(data,"scan.intel_scale_minimum",.55f,.30f,.70f);
        settings.scanHalo = flag(data,"scan.halo");
        settings.scanHaloBreath = flag(data,"scan.halo_breathe");
        settings.scanHaloShaderSafe = flag(data,"scan.halo_shader_safe");
        settings.scanHaloStrength = value(data,"scan.halo_strength",.30f,0,.5f);
        settings.scanHaloWidth = value(data,"scan.halo_width",4,1,4);
        settings.scanHaloSoftness = value(data,"scan.halo_softness",.68f,0,1);
        settings.vitalsGap = Math.round(value(data,"hud.vitals_gap",3,0,8));
        settings.pipOutline = flag(data,"scan.pip_outline");
        settings.outlineMetrics = Boolean.parseBoolean(data.getProperty("scan.outline_metrics","false"));
        settings.scanBrightness = value(data, "scan.brightness", 1, 0, 2);
        settings.scanOpacity = value(data, "scan.opacity", .68f, 0, 1);
        settings.scanIntensity = value(data, "scan.intensity", .92f, 0, 1);
        return settings;
    }

    public void save(Path path) throws IOException {
        Properties data = new Properties();
        display.save(data);
        data.setProperty("interaction.enabled", Boolean.toString(hoverFeedback));
        data.setProperty("interaction.ripples", Boolean.toString(hoverRipples));
        data.setProperty("interaction.reduced", Boolean.toString(reduceHover));
        data.setProperty("interaction.lift", Float.toString(hoverDistance));
        data.setProperty("interaction.speed", Float.toString(hoverSpeed));
        data.setProperty("interaction.glow", Float.toString(hoverGlow));
        data.setProperty("interaction.compression", Float.toString(hoverCompression));
        data.setProperty("physics.enabled", Boolean.toString(physicsFeedback));
        data.setProperty("physics.stack", Boolean.toString(stackImpacts));
        data.setProperty("physics.external", Boolean.toString(externalFeedback));
        data.setProperty("physics.inertia", Float.toString(moveInertia));
        data.setProperty("physics.impact", Float.toString(impactStrength));
        data.setProperty("physics.instability", Float.toString(projectionInstability));
        data.setProperty("physics.recovery", Float.toString(recoverySpeed));
        data.setProperty("space.adaptiveLight", Boolean.toString(adaptiveLight));
        data.setProperty("space.lightAdaptation", Float.toString(lightAdaptation));
        data.setProperty("space.lightResponse", Float.toString(lightResponse));
        data.setProperty("space.startupAnimation", Boolean.toString(startupAnimation));
        data.setProperty("space.startupStrength", Float.toString(startupStrength));
        data.setProperty("space.startupSpeed", Float.toString(startupSpeed));
        data.setProperty("space.avoidance", Boolean.toString(spatialAvoidance));
        data.setProperty("space.avoidDistance", Float.toString(avoidDistance));
        data.setProperty("space.avoidHoldMillis", Integer.toString(avoidHoldMillis));
        moduleAnimation.forEach((feature, speed) -> data.setProperty(key("space.animation", feature), Float.toString(speed)));
        moduleInfo.forEach((feature, alpha) -> data.setProperty(key("material.info", feature), Float.toString(alpha)));
        modulePriority.forEach((feature, priority) -> data.setProperty(key("space.priority", feature), Integer.toString(priority)));
        data.setProperty("gear.horizontal", Float.toString(gearHorizontal));
        data.setProperty("gear.vertical", Float.toString(gearVertical));
        data.setProperty("gear.lineAlpha", Float.toString(gearLineAlpha));
        data.setProperty("gear.lineGlow", Float.toString(gearLineGlow));
        data.setProperty("gear.lineWidth", Float.toString(gearLineWidth));
        data.setProperty("gear.hover", Float.toString(gearHover));
        data.setProperty("gear.speed", Float.toString(gearSpeed));
        data.setProperty("space.brightness", Float.toString(manualLight));
        data.setProperty("space.motion", Float.toString(motionStrength));
        data.setProperty("space.geometry",geometry.name());
        data.setProperty("space.parallax_preset",parallax.name());
        data.setProperty("space.damping", Float.toString(damping));
        data.setProperty("material.background", Float.toString(panelBackground));
        data.setProperty("material.border", Float.toString(panelBorder));
        data.setProperty("material.info", Float.toString(infoAlpha));
        data.setProperty("material.slot", Float.toString(slotBackground));
        data.setProperty("material.lines", Float.toString(lightLines));
        data.setProperty("material.warning", Float.toString(warningAlpha));
        data.setProperty("hud.style", hudStyle.id());
        for (var part:HudStyle.Part.values()) data.setProperty("hud.style."+part.id(),skinChoice(part).id());
        data.setProperty("ballistic.gravity_mode", gravityMode.id());
        data.setProperty("quality", quality.name());
        for (Effect effect : Effect.values()) data.setProperty(key("effect", effect), Boolean.toString(effects.contains(effect)));
        for (Feature feature : Feature.values()) {
            data.setProperty(key("enabled", feature), Boolean.toString(enabled.contains(feature)));
            data.setProperty(key("owner", feature), ownership.getOrDefault(feature, Ownership.AUTO).name());
        }
        moduleMotion.forEach((feature, value) -> data.setProperty(key("space.motion", feature), Float.toString(value)));
        moduleDamping.forEach((feature, value) -> data.setProperty(key("space.damping", feature), Float.toString(value)));
        moduleOpening.forEach((feature, value) -> data.setProperty(key("space.direction", feature), Float.toString(value)));
        data.setProperty("intensity", Float.toString(intensity));
        data.setProperty("hotbar.depth", Float.toString(hotbarDepth));
        data.setProperty("hotbar.spacing", Float.toString(hotbarSpacing));
        data.setProperty("hotbar.centerScale", Float.toString(hotbarCenterScale));
        data.setProperty("theme.accent", String.format(Locale.ROOT, "%06X", themeAccent));
        data.setProperty("theme.opacity", Float.toString(themeOpacity));
        data.setProperty("theme.glow", Float.toString(themeGlow));
        data.setProperty("theme.motion_profile",motionProfile.name());
        data.setProperty("effects.expanded",Boolean.toString(expandEffects));
        data.setProperty("theme.speed", Float.toString(themeSpeed));
        data.setProperty("lead.length", Float.toString(leadLength));
        data.setProperty("lead.opacity", Float.toString(leadOpacity));
        data.setProperty("lead.glow", Float.toString(leadGlow));
        data.setProperty("guidance.enabled", Boolean.toString(guidanceEnabled));
        data.setProperty("guidance.reduced", Boolean.toString(guidanceReduced));
        data.setProperty("guidance.color", Integer.toString(guidanceColor));
        data.setProperty("guidance.scale", Float.toString(guidanceScale));
        data.setProperty("guidance.opacity", Float.toString(guidanceOpacity));
        data.setProperty("guidance.glow", Float.toString(guidanceGlow));
        data.setProperty("guidance.entrance", Float.toString(guidanceEntrance));
        data.setProperty("guidance.rotation", Float.toString(guidanceRotation));
        data.setProperty("guidance.corners", Float.toString(guidanceCorners));
        data.setProperty("guidance.intensity", Float.toString(guidanceIntensity));
        data.setProperty("lead.speed", Float.toString(leadSpeed));
        data.setProperty("lift.length", Float.toString(liftLength));
        data.setProperty("lift.opacity", Float.toString(liftOpacity));
        data.setProperty("lift.glow", Float.toString(liftGlow));
        data.setProperty("lift.speed", Float.toString(liftSpeed));
        data.setProperty("bag.animation", bagAnimation.name());
        for (boolean third : new boolean[]{false, true}) {
            String prefix = third ? "bag.third." : "bag.first.";
            var motion = bagMotion(third);
            data.setProperty(prefix + "parallax", Float.toString(motion.parallax()));
            data.setProperty(prefix + "follow", Float.toString(motion.follow()));
            data.setProperty(prefix + "damping", Float.toString(motion.damping()));
        }
        data.setProperty("scan.visual_density", Integer.toString(scanVisualDensity));
        data.setProperty("bag.transparent_layers", Integer.toString(bagTransparencyLayers));
        data.setProperty("gear.debug", Boolean.toString(backpackDebug));
        ysmProfiles.write(data);
        data.setProperty("jei.view",jeiView.name());
        data.setProperty("ysm.preview_scale", Float.toString(ysmPreviewScale));
        data.setProperty("ysm.x", Float.toString(ysmX));
        data.setProperty("ysm.y", Float.toString(ysmY));
        data.setProperty("ysm.z", Float.toString(ysmZ));
        data.setProperty("ysm.yaw", Float.toString(ysmYaw));
        data.setProperty("ysm.pitch", Float.toString(ysmPitch));
        data.setProperty("ysm.roll", Float.toString(ysmRoll));
        data.setProperty("ysm.scale", Float.toString(ysmScale));
        data.setProperty("craft.flip_millis", Integer.toString(craftFlipMillis));
        data.setProperty("hotbar.speed", Float.toString(hotbarSpeed));
        data.setProperty("trajectory.ticks", Integer.toString(trajectoryTicks));
        data.setProperty("custom.slots", Integer.toString(customSlots));
        data.setProperty("custom.markers", Integer.toString(customMarkers));
        data.setProperty("custom.trajectory", Integer.toString(customTrajectory));
        data.setProperty("custom.interval", Integer.toString(customInterval));
        for (var kind : Kind.values()) {
            data.setProperty(key("scan.kind", kind), Boolean.toString(scanKinds.contains(kind)));
            data.setProperty(key("scan.color", kind), String.format(Locale.ROOT, "%06X", scanColor(kind)));
        }
        data.setProperty("scan.radius", Float.toString(scanRadius));
        data.setProperty("scan.speed", Float.toString(scanSpeed));
        data.setProperty("scan.cooldown", Integer.toString(scanCooldown));
        data.setProperty("scan.hold", Integer.toString(scanHold));
        data.setProperty("scan.long_ms", String.valueOf(scanLongPress));
        data.setProperty("scan.ray_range", String.valueOf(scanRayRange));
        data.setProperty("scan.ray_alpha", String.valueOf(scanRayAlpha));
        data.setProperty("scan.wave_width", String.valueOf(scanWaveWidth));
        data.setProperty("scan.wave_height", String.valueOf(scanWaveHeight));
        data.setProperty("scan.wave_fade", String.valueOf(scanWaveFade));
        data.setProperty("scan.grid_life", String.valueOf(scanGridLife));
        data.setProperty("scan.grid_alpha", String.valueOf(scanGridAlpha));
        data.setProperty("scan.grid_width", String.valueOf(scanGridWidth));
        data.setProperty("scan.outline_life",String.valueOf(scanOutlineLife));
        data.setProperty("scan.outline_width",String.valueOf(scanOutlineWidth));
        data.setProperty("scan.outline_motion",String.valueOf(scanOutlineMotion));
        data.setProperty("scan.panel_fade", String.valueOf(scanPanelFade));
        data.setProperty("scan.intel_hold",Integer.toString(scanIntelHold));
        data.setProperty("scan.intel_open",Integer.toString(scanIntelOpen));
        data.setProperty("scan.intel_content_fade",Integer.toString(scanIntelContentFade));
        data.setProperty("scan.through_walls",Boolean.toString(scanThroughWalls));
        data.setProperty("scan.optic",Boolean.toString(opticScan));
        data.setProperty("scan.optic_compact",Boolean.toString(opticCompact));
        data.setProperty("scan.optic_focus",Boolean.toString(opticFocus));
        data.setProperty("ammo.numbers",Boolean.toString(ammoNumbers));
        data.setProperty("ammo.animation",Boolean.toString(ammoAnimation));
        weapon.save(data);
        ammo.save(data);
        data.setProperty("hud.schema","2");
        takeover.save(data);
        data.setProperty("scan.panel_scale", String.valueOf(scanPanelScale));
        data.setProperty("scan.panel_offset", String.valueOf(scanPanelOffset));
        data.setProperty("scan.max_panels", String.valueOf(scanMaxPanels));
        data.setProperty("scan.vertex_budget", String.valueOf(scanVertexBudget));
        data.setProperty("scan.grid", String.valueOf(scanGrid));
        data.setProperty("scan.panels", String.valueOf(scanPanels));
        data.setProperty("scan.life", String.valueOf(scanLife));
        data.setProperty("scan.distance", String.valueOf(scanDistance));
        data.setProperty("scan.threat", String.valueOf(scanThreat));
        data.setProperty("scan.avoid", String.valueOf(scanAvoid));
        data.setProperty("scan.ray_color", String.format(Locale.ROOT,"%06X",scanRayColor));
        data.setProperty("scan.wave_color", String.format(Locale.ROOT,"%06X",scanWaveColor));
        data.setProperty("scan.grid_color", String.format(Locale.ROOT,"%06X",scanGridColor));
        data.setProperty("scan.maxTargets", Integer.toString(scanMaxTargets));
        data.setProperty("scan.outline_limit",Integer.toString(outlineLimit));
        data.setProperty("scan.intel_distance_scale",Boolean.toString(intelDistanceScale));
        data.setProperty("scan.intel_scale_start",Float.toString(intelScaleStart));
        data.setProperty("scan.intel_scale_minimum",Float.toString(intelScaleMinimum));
        data.setProperty("scan.halo",Boolean.toString(scanHalo));
        data.setProperty("scan.halo_breathe",Boolean.toString(scanHaloBreath));
        data.setProperty("scan.halo_shader_safe",Boolean.toString(scanHaloShaderSafe));
        data.setProperty("scan.halo_strength",Float.toString(scanHaloStrength));
        data.setProperty("scan.halo_width",Float.toString(scanHaloWidth));
        data.setProperty("scan.halo_softness",Float.toString(scanHaloSoftness));
        data.setProperty("hud.vitals_gap",Integer.toString(vitalsGap));
        data.setProperty("scan.pip_outline",Boolean.toString(pipOutline));
        data.setProperty("scan.outline_metrics",Boolean.toString(outlineMetrics));
        data.setProperty("scan.brightness", Float.toString(scanBrightness));
        data.setProperty("scan.opacity", Float.toString(scanOpacity));
        data.setProperty("scan.intensity", Float.toString(scanIntensity));
        Path directory = path.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        Path temporary = Files.createTempFile(directory, "arglasses-projection-", ".tmp");
        try {
            try (Writer writer = Files.newBufferedWriter(temporary)) {
                data.store(writer, "AR Glasses projection and HUD");
            }
            try {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException unavailable) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static String key(String prefix, Enum<?> setting) {
        return prefix + "." + setting.name().toLowerCase(Locale.ROOT);
    }

    private static boolean flag(Properties data, String key) {
        return !"false".equalsIgnoreCase(data.getProperty(key));
    }

    private static <E extends Enum<E>> E choice(Properties data, String key, E fallback) {
        try {
            return Enum.valueOf(fallback.getDeclaringClass(), data.getProperty(key, fallback.name()));
        } catch (IllegalArgumentException invalid) {
            return fallback;
        }
    }

    private static int parseRgb(Properties data, String key, int fallback) {
        String color=data.getProperty(key,"");
        return color.matches("[0-9a-fA-F]{6}") ? Integer.parseInt(color,16) : fallback;
    }

    private static float value(Properties data, String key, float fallback, float min, float max) {
        try {
            float number = Float.parseFloat(data.getProperty(key, Float.toString(fallback)));
            return Float.isFinite(number) ? Math.clamp(number, min, max) : fallback;
        } catch (NumberFormatException invalid) {
            return fallback;
        }
    }
}
