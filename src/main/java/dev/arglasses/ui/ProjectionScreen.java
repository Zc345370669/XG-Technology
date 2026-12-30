package dev.arglasses.ui;

import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.display.DisplayProfile;
import dev.arglasses.projection.ProjectionSettings.Effect;
import dev.arglasses.projection.ProjectionSettings.Feature;
import dev.arglasses.projection.ProjectionSettings.Ownership;
import dev.arglasses.projection.ProjectionSettings.Quality;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

final class ProjectionScreen extends ConsoleScreen {
    private final LayoutEditor parent;
    private final ProjectionSettings settings = ClientEvents.editProjection();
    private int page;
    private final dev.arglasses.display.ProjectionStartup previewStartup = new dev.arglasses.display.ProjectionStartup();
    private dev.arglasses.display.HudModule module;

    ProjectionScreen(LayoutEditor parent) {
        super("projection.arglasses.title");
        this.parent = parent;
    }

    ProjectionScreen(LayoutEditor parent, dev.arglasses.display.HudModule module) {
        this(parent);
        this.module = module;
        page = 14;
    }

    static ProjectionScreen equipment(LayoutEditor parent) {
        var screen = new ProjectionScreen(parent);
        screen.page = 16;
        return screen;
    }

    private static Component label(String suffix, Object... args) {
        return Component.translatable("projection.arglasses." + suffix, args);
    }

    @Override protected void init() {
        super.init();
        configure();
    }

    private void configure() {
        clearWidgets();
        long now = net.minecraft.Util.getMillis();
        previewStartup.update(this, false, now);
        previewStartup.update(this, true, now);
        int rows = Math.max(1, (panelHeight - 48) / 20);
        int featurePages = Math.ceilDiv(Feature.values().length, rows);
        int total = 37 + 2 * featurePages;
        page = Math.clamp(page, 0, total - 1);
        int y = top + 21;
        if (page == 0) {
            button(left + 6, y, panelWidth - 12, label("quality", name("quality", settings.quality)), ignored -> {
                settings.quality = Quality.values()[(settings.quality.ordinal() + 1) % Quality.values().length];
                configure();
            });
            int half=(panelWidth-15)/2;
            button(left+6,y+21,half,label("geometry",name("geometry",settings.geometry)),ignored -> {
                settings.geometry=settings.geometry==ProjectionSettings.Geometry.FULL
                        ? ProjectionSettings.Geometry.LIGHT : ProjectionSettings.Geometry.FULL;
                configure();
            });
            button(left+9+half,y+21,half,label("parallax",name("parallax",settings.parallax)),ignored -> {
                var values=ProjectionSettings.Parallax.values();
                settings.parallax=values[(settings.parallax.ordinal()+1)%values.length];
                configure();
            });
            var effects = Effect.values();
            int columns = 2, width = (panelWidth - 15) / columns;
            for (int i = 0; i < effects.length; i++) {
                Effect effect = effects[i];
                button(left + 6 + i % columns * (width + 3), y + 41 + i / columns * 20, width,
                        label("toggle", name("effect", effect), label(settings.effects.contains(effect) ? "on" : "off")), ignored -> {
                    if (!settings.effects.remove(effect)) settings.effects.add(effect);
                    configure();
                });
            }
        } else if (page == 1) {
            value(0, "intensity", settings.intensity, .1f, 0, 1.5f, value -> settings.intensity = value);
            value(1, "spacing", settings.hotbarSpacing, 1, 18, 35, value -> settings.hotbarSpacing = value);
            value(2, "depth", settings.hotbarDepth, .5f, 0, 12, value -> settings.hotbarDepth = value);
            value(3, "scale", settings.hotbarCenterScale, .05f, 1, 1.5f, value -> settings.hotbarCenterScale = value);
            value(4, "speed", settings.hotbarSpeed, .25f, 0, 4, value -> settings.hotbarSpeed = value);
            value(5, "ticks", settings.trajectoryTicks, 2, 8, 48, value -> settings.trajectoryTicks = Math.round(value));
        } else if (page == 2) {
            value(0, "custom_slots", settings.customSlots, 1, 0, 24, value -> settings.customSlots = Math.round(value));
            value(1, "custom_markers", settings.customMarkers, 2, 1, 48, value -> settings.customMarkers = Math.round(value));
            value(2, "custom_trajectory", settings.customTrajectory, 2, 2, 32, value -> settings.customTrajectory = Math.round(value));
            value(3, "custom_interval", settings.customInterval, 1, 1, 5, value -> settings.customInterval = Math.round(value));
            value(4, "craft_duration", settings.craftFlipMillis, 40, 160, 1200, value -> settings.craftFlipMillis = Math.round(value));
        } else if (page == 3) {
            toggle(0,"intel_distance_scale",settings.intelDistanceScale,v -> settings.intelDistanceScale=v);
            value(1, "scan_speed", settings.scanSpeed, .1f, .25f, 2, v -> settings.scanSpeed = v);
            value(2, "scan_cooldown", settings.scanCooldown, 5, 20, 240, v -> settings.scanCooldown = Math.round(v));
            value(3,"intel_scale_start",settings.intelScaleStart,1,5,45,v -> settings.intelScaleStart=v);
        } else if (page == 4) {
            value(0,"intel_scale_minimum",settings.intelScaleMinimum,.05f,.30f,.70f,v -> settings.intelScaleMinimum=v);
            value(1, "scan_brightness", settings.scanBrightness, .1f, 0, 2, v -> settings.scanBrightness = v);
            value(2, "scan_alpha", settings.scanOpacity, .05f, 0, 1, v -> settings.scanOpacity = v);
            value(3, "scan_intensity", settings.scanIntensity, .05f, 0, 1, v -> settings.scanIntensity = v);
        } else if (page == 5) {
            var kinds = dev.arglasses.scan.Targets.Kind.values();
            int width = (panelWidth - 15) / 2;
            for (int i = 0; i < kinds.length; i++) {
                var kind = kinds[i];
                var title = Component.translatable("scan.arglasses.kind." + kind.name().toLowerCase(Locale.ROOT));
                button(left + 6 + i % 2 * (width + 3), y + i / 2 * 20, width,
                        label("toggle", title, label(settings.scanKinds.contains(kind) ? "on" : "off")), ignored -> {
                    if (!settings.scanKinds.remove(kind)) settings.scanKinds.add(kind);
                    configure();
                });
            }
        } else if (page == 6) {
            var kinds = dev.arglasses.scan.Targets.Kind.values();
            int width = (panelWidth - 15) / 2;
            for (int i = 0; i < kinds.length - 2; i++) {
                var kind = kinds[i];
                int color = settings.scanColor(kind);
                var title = Component.translatable("scan.arglasses.kind." + kind.name().toLowerCase(Locale.ROOT));
                var sample = color==kind.color ? label("scan_auto_color") : Component.literal(String.format(Locale.ROOT, "#%06X", color)).withColor(color);
                button(left + 6 + i % 2 * (width + 3), y + i / 2 * 20, width,
                        label("toggle", title, sample), ignored -> {
                    int[] choices = {kind.color, 0xff6a25, 0xffdd75, 0x70eb88, 0x43cfff, 0xbd87fa};
                    int position = 0;
                    while (position < choices.length && choices[position] != color) position++;
                    settings.setScanColor(kind, choices[(position + 1) % choices.length]);
                    configure();
                });
            }
        } else if (page == 7) {
            int[] colors = {0x6ddff4, 0x53dfc8, 0x78bdfd, 0xb49aff, 0xf6c27e};
            int current = settings.themeAccent;
            button(left + 6, y, panelWidth - 12, label("toggle", label("theme_accent"),
                    Component.literal(String.format(Locale.ROOT, "#%06X", current)).withColor(current)), ignored -> {
                int index = 0;
                while (index < colors.length && colors[index] != current) index++;
                settings.themeAccent = colors[(index + 1) % colors.length];
                configure();
            });
            value(1, "theme_alpha", settings.themeOpacity, .05f, .2f, 1, v -> settings.themeOpacity = v);
            value(2, "theme_glow", settings.themeGlow, .1f, 0, 2, v -> settings.themeGlow = v);
            value(3, "theme_speed", settings.themeSpeed, .25f, .25f, 3, v -> settings.themeSpeed = v);
            button(left + 6, y + 80, panelWidth - 12, label("theme_reset"), ignored -> {
                settings.resetAppearance();
                configure();
            });
        } else if (page == 8) {
            value(0, "lead_length", settings.leadLength, 4, 20, 112, v -> settings.leadLength = v);
            value(1, "lead_alpha", settings.leadOpacity, .1f, 0, 1, v -> settings.leadOpacity = v);
            value(2, "lead_glow", settings.leadGlow, .1f, 0, 2, v -> settings.leadGlow = v);
            value(3, "lead_speed", settings.leadSpeed, .25f, .25f, 3, v -> settings.leadSpeed = v);
        } else if (page == 9) {
            value(0, "lift_length", settings.liftLength, 4, 20, 112, v -> settings.liftLength = v);
            value(1, "lift_alpha", settings.liftOpacity, .1f, 0, 1, v -> settings.liftOpacity = v);
            value(2, "lift_glow", settings.liftGlow, .1f, 0, 2, v -> settings.liftGlow = v);
            value(3, "lift_speed", settings.liftSpeed, .25f, .25f, 3, v -> settings.liftSpeed = v);
        } else if (page == 10) {
            value(0, "ysm_x", settings.ysmX, .025f, -.65f, .65f, v -> settings.ysmX = v);
            value(1, "ysm_y", settings.ysmY, .025f, -.65f, .65f, v -> settings.ysmY = v);
            value(2, "ysm_z", settings.ysmZ, .025f, -.65f, .65f, v -> settings.ysmZ = v);
            value(3, "ysm_scale", settings.ysmScale, .05f, .1f, 1.6f, v -> settings.ysmScale = v);
            value(4, "ysm_preview", settings.ysmPreviewScale, .05f, .35f, 1.45f, v -> settings.ysmPreviewScale = v);
            button(left + 6, y + 100, panelWidth - 12, Component.translatable("ysm.arglasses.title"),
                    ignored -> minecraft.setScreen(new YsmCalibrationScreen(this, settings)));
        } else if (page == 11) {
            value(0, "ysm_pitch", settings.ysmPitch, 5, -180, 180, v -> settings.ysmPitch = v);
            value(1, "ysm_yaw", settings.ysmYaw, 5, -180, 180, v -> settings.ysmYaw = v);
            value(2, "ysm_roll", settings.ysmRoll, 5, -180, 180, v -> settings.ysmRoll = v);
        } else if (page == 12) {
            button(left + 6, y, panelWidth - 12, label("toggle", label("display_preset"), name("display", settings.display.active)), ignored -> {
                var list = DisplayProfile.Preset.values();
                settings.display.active = list[(settings.display.active.ordinal() + 1) % list.length];
                configure();
            });
            toggle(1, "adaptive_light", settings.adaptiveLight, v -> settings.adaptiveLight = v);
            toggle(2, "avoidance", settings.spatialAvoidance, v -> settings.spatialAvoidance = v);
            value(3, "brightness", settings.manualLight, .05f, .35f, 1.5f, v -> settings.manualLight = v);
            value(4, "motion", settings.motionStrength, .05f, 0, 1.4f, v -> settings.motionStrength = v);
            value(5, "damping", settings.damping, 1, 6, 24, v -> settings.damping = v);
        } else if (page == 13) {
            value(0, "material_background", settings.panelBackground, .025f, 0, 1, v -> settings.panelBackground = v);
            value(1, "material_border", settings.panelBorder, .025f, 0, 1, v -> settings.panelBorder = v);
            value(2, "material_info", settings.infoAlpha, .025f, 0, 1, v -> settings.infoAlpha = v);
            value(3, "material_slot", settings.slotBackground, .025f, 0, 1, v -> settings.slotBackground = v);
            value(4, "material_lines", settings.lightLines, .025f, 0, 1, v -> settings.lightLines = v);
            value(5, "material_warning", settings.warningAlpha, .025f, 0, 1, v -> settings.warningAlpha = v);
        } else if (page == 14) {
            var selected = module == null ? dev.arglasses.display.HudModule.CROSSHAIR : module;
            var feature = selected.feature;
            button(left + 6, y, panelWidth - 12, name("feature", feature), ignored -> {
                var modules = dev.arglasses.display.HudModule.VALUES;
                module = modules[(selected.ordinal() + 1) % modules.length];
                configure();
            });
            value(1, "motion", settings.motionMultiplier(feature), .1f, 0, 2, v -> settings.setMotion(feature, v));
            value(2, "damping", settings.damping(feature), 1, 6, 24, v -> settings.setDamping(feature, v));
            value(3, "module_animation", settings.animation(feature), .1f, .25f, 3, v -> settings.setAnimation(feature, v));
            value(4, "material_info", settings.text(feature), .05f, 0, 1, v -> settings.setText(feature, v));
            value(5, "avoid_priority", settings.priority(feature, selected.priority), 2, 1, 120,
                    v -> settings.setPriority(feature, Math.round(v)));
            var mode = settings.display.mode(feature);
            button(left + 6, y + 120, panelWidth - 12, name("mode", mode), ignored -> {
                var modes = DisplayProfile.Mode.values();
                settings.display.set(feature, modes[(mode.ordinal() + 1) % modes.length]);
                configure();
            });
        } else if (page == 15) {
            value(0, "avoid_distance", settings.avoidDistance, 2, 0, 40, v -> settings.avoidDistance = v);
            value(1, "avoid_hold", settings.avoidHoldMillis, 20, 0, 1000, v -> settings.avoidHoldMillis = Math.round(v));
        } else if (page == 16) {
            value(0, "gear_horizontal", settings.gearHorizontal, 2, 43, 84, v -> settings.gearHorizontal = v);
            value(1, "gear_vertical", settings.gearVertical, 1, 19, 43, v -> settings.gearVertical = v);
            value(2, "gear_alpha", settings.gearLineAlpha, .05f, 0, 1, v -> settings.gearLineAlpha = v);
            value(3, "gear_glow", settings.gearLineGlow, .05f, 0, 1.4f, v -> settings.gearLineGlow = v);
            value(4, "gear_width", settings.gearLineWidth, .1f, .5f, 2.5f, v -> settings.gearLineWidth = v);
            value(5, "gear_hover", settings.gearHover, .05f, 0, 1, v -> settings.gearHover = v);
            value(6, "gear_speed", settings.gearSpeed, .1f, .4f, 2.5f, v -> settings.gearSpeed = v);
            if (panelHeight >= 202) toggle(7, "gear_debug", settings.backpackDebug, v -> settings.backpackDebug = v);
        } else if (page == 17 || page == 18) {
            boolean third = page == 18;
            var profile = settings.bagMotion(third);
            var heading = Button.builder(label(third ? "bag_third" : "bag_first"), ignored -> {})
                    .bounds(left + 6, y, panelWidth - 12, 18).build();
            heading.active = false;
            addRenderableWidget(heading);
            value(1, "bag_parallax", profile.parallax(), .1f, 0, 1.6f, v ->
                    settings.bagMotion(third, new ProjectionSettings.BagMotion(v, profile.follow(), profile.damping())));
            value(2, "bag_follow", profile.follow(), .1f, .35f, 2, v ->
                    settings.bagMotion(third, new ProjectionSettings.BagMotion(profile.parallax(), v, profile.damping())));
            value(3, "bag_damping", profile.damping(), 1, 6, 24, v ->
                    settings.bagMotion(third, new ProjectionSettings.BagMotion(profile.parallax(), profile.follow(), v)));
        } else if (page == 19) {
            button(left + 6, y, panelWidth - 12, label("toggle", label("bag_animation"), name("animation", settings.bagAnimation)), ignored -> {
                var list = dev.arglasses.ui.backpack.BackpackSession.Animation.values();
                settings.bagAnimation = list[(settings.bagAnimation.ordinal() + 1) % list.length];
                configure();
            });
            value(1, "scan_density", settings.scanVisualDensity, 1, 1, 3, v -> settings.scanVisualDensity = Math.round(v));
            value(2, "bag_layers", settings.bagTransparencyLayers, 1, 1, 3, v -> settings.bagTransparencyLayers = Math.round(v));
        } else if (page == 20) {
            value(0, "scan_long_ms", settings.scanLongPress, 25, 150, 1100, v -> settings.scanLongPress=Math.round(v));
            value(1,"vitals_gap",settings.vitalsGap,1,0,8,v -> settings.vitalsGap=Math.round(v));
            value(2, "scan_ray_alpha", settings.scanRayAlpha, .05f, 0, 1, v -> settings.scanRayAlpha=v);
            scanTint(3,"scan_ray_color",settings.scanRayColor,v -> settings.scanRayColor=v);
        } else if (page == 21) {
            value(0,"scan_wave_width",settings.scanWaveWidth,.05f,.2f,2,v -> settings.scanWaveWidth=v);
            value(1,"scan_wave_height",settings.scanWaveHeight,.025f,0,.35f,v -> settings.scanWaveHeight=v);
            value(2,"scan_wave_fade",settings.scanWaveFade,1,3,25,v -> settings.scanWaveFade=Math.round(v));
            scanTint(3,"scan_wave_color",settings.scanWaveColor,v -> settings.scanWaveColor=v);
        } else if (page == 22) {
            toggle(0,"scan_grid",settings.scanGrid,v -> settings.scanGrid=v);
            value(1,"scan_grid_life",settings.scanGridLife,2,10,80,v -> settings.scanGridLife=Math.round(v));
            value(2,"scan_grid_alpha",settings.scanGridAlpha,.05f,0,1,v -> settings.scanGridAlpha=v);
            value(3,"scan_grid_width",settings.scanGridWidth,.005f,.008f,.055f,v -> settings.scanGridWidth=v);
            value(5,"scan_halo_softness",settings.scanHaloSoftness,.05f,0,1,v -> settings.scanHaloSoftness=v);
            scanTint(4,"scan_grid_color",settings.scanGridColor,v -> settings.scanGridColor=v);
        } else if (page == 23) {
            toggle(0,"scan_panels",settings.scanPanels,v -> settings.scanPanels=v);
            value(1,"scan_panel_fade",settings.scanPanelFade,1,3,20,v -> settings.scanPanelFade=Math.round(v));
            value(2,"scan_panel_scale",settings.scanPanelScale,.05f,.5f,1.5f,v -> settings.scanPanelScale=v);
            value(3,"scan_panel_offset",settings.scanPanelOffset,.05f,.1f,1.2f,v -> settings.scanPanelOffset=v);
            toggle(5,"scan_avoid",settings.scanAvoid,v -> settings.scanAvoid=v);
        } else if (page == 24) {
            toggle(0,"scan_life",settings.scanLife,v -> settings.scanLife=v);
            toggle(1,"scan_distance",settings.scanDistance,v -> settings.scanDistance=v);
            toggle(2,"scan_threat",settings.scanThreat,v -> settings.scanThreat=v);
            value(3,"scan_vertex_budget",settings.scanVertexBudget,1000,3000,42000,v -> settings.scanVertexBudget=Math.round(v));
        } else if (page == 25) {
            toggle(0,"feature.outline",settings.enabled.contains(Feature.OUTLINE),v -> {
                if(v) settings.enabled.add(Feature.OUTLINE); else settings.enabled.remove(Feature.OUTLINE);
            });
            value(1,"scan_outline_life",settings.scanOutlineLife,5,8,400,v -> settings.scanOutlineLife=Math.round(v));
            value(2,"scan_outline_width",settings.scanOutlineWidth,.05f,.5f,2,v -> settings.scanOutlineWidth=v);
            value(3,"scan_outline_motion",settings.scanOutlineMotion,.05f,0,1,v -> settings.scanOutlineMotion=v);
            value(4,"outline_limit",settings.outlineLimit,1,1,16,v->settings.outlineLimit=Math.round(v));
            toggle(5,"outline_metrics",settings.outlineMetrics,v->settings.outlineMetrics=v);
        } else if(page==26) {
            button(left+6,y,panelWidth-12,label("toggle",label("motion_profile"),name("motion_profile",settings.motionProfile)),ignored->{
                var profiles=ProjectionSettings.MotionProfile.values();
                settings.motionProfile=profiles[(settings.motionProfile.ordinal()+1)%profiles.length];
                configure();
            });
            toggle(3,"scan_halo_breathe",settings.scanHaloBreath,v->settings.scanHaloBreath=v);
            toggle(4,"scan_halo_shader_safe",settings.scanHaloShaderSafe,v->settings.scanHaloShaderSafe=v);
            toggle(1,"effects_expanded",settings.expandEffects,v->settings.expandEffects=v);
            if (panelWidth < 280) button(left+6,y+40,panelWidth-12,Component.translatable("compat.arglasses.title"),
                    ignored->minecraft.setScreen(new CompatibilityScreen(this)));
        } else if (page==27) {
            toggle(0,"scan_through_walls",settings.scanThroughWalls,v->settings.scanThroughWalls=v);
            value(1,"scan_intel_open",settings.scanIntelOpen,1,2,30,v->settings.scanIntelOpen=Math.round(v));
            value(2,"scan_intel_content_fade",settings.scanIntelContentFade,1,1,20,v->settings.scanIntelContentFade=Math.round(v));
            toggle(3,"scan_halo",settings.scanHalo,v->settings.scanHalo=v);
            value(4,"scan_halo_strength",settings.scanHaloStrength,.05f,0,.5f,v->settings.scanHaloStrength=v);
            value(5,"scan_halo_width",settings.scanHaloWidth,1,1,4,v->settings.scanHaloWidth=v);
        } else if (page==28) {
            toggle(0,"optic_scan",settings.opticScan,v->settings.opticScan=v);
            toggle(1,"optic_compact",settings.opticCompact,v->settings.opticCompact=v);
            toggle(2,"optic_focus",settings.opticFocus,v->settings.opticFocus=v);
            toggle(3,"ammo_numbers",settings.ammoNumbers,v->settings.ammoNumbers=v);
            toggle(4,"ammo_animation",settings.ammoAnimation,v->settings.ammoAnimation=v);
            toggle(5,"pip_outline",settings.pipOutline,v->settings.pipOutline=v);
        } else if (page == 29) {
            toggle(0, "startup_animation", settings.startupAnimation, v -> settings.startupAnimation = v);
            value(1, "startup_strength", settings.startupStrength, .1f, 0, 1, v -> settings.startupStrength = v);
            value(2, "startup_speed", settings.startupSpeed, .1f, .5f, 2, v -> settings.startupSpeed = v);
            value(3, "light_adaptation", settings.lightAdaptation, .1f, 0, 1, v -> settings.lightAdaptation = v);
            value(4, "light_response", settings.lightResponse, .5f, .5f, 12, v -> settings.lightResponse = v);
        } else if (page == 30) {
            toggle(0, "physics_enabled", settings.physicsFeedback, v -> settings.physicsFeedback = v);
            value(1, "move_inertia", settings.moveInertia, .05f, 0, 1.5f, v -> settings.moveInertia = v);
            value(2, "impact_strength", settings.impactStrength, .05f, 0, 1, v -> settings.impactStrength = v);
            value(3, "instability", settings.projectionInstability, .05f, 0, 1, v -> settings.projectionInstability = v);
            value(4, "recovery", settings.recoverySpeed, .05f, 0, 1, v -> settings.recoverySpeed = v);
        } else if (page == 31) {
            toggle(0, "impact_stack", settings.stackImpacts, v -> settings.stackImpacts = v);
            toggle(1, "external_feedback", settings.externalFeedback, v -> settings.externalFeedback = v);
            button(left + 6, y + 42, panelWidth - 12,
                    label("toggle", label("hud_style"), Component.translatable(
                            "projection.arglasses.hud_style." + settings.hudStyle.id())), ignored -> {
                        settings.hudStyle = settings.hudStyle.next();
                        configure();
                    });
            button(left + 6, y + 63, panelWidth - 12,
                    label("toggle", label("gravity_mode"), Component.translatable(
                            "projection.arglasses.gravity_mode." + settings.gravityMode.id())), ignored -> {
                        settings.gravityMode = settings.gravityMode.next();
                        dev.arglasses.physics.GravityMode.active(settings.gravityMode);
                        configure();
                    });
        } else if (page == 32) {
            toggle(0, "hover_feedback", settings.hoverFeedback, v -> settings.hoverFeedback = v);
            value(1, "hover_lift", settings.hoverDistance, .5f, 0, 8, v -> settings.hoverDistance = v);
            value(2, "hover_speed", settings.hoverSpeed, .1f, .35f, 2.5f, v -> settings.hoverSpeed = v);
            value(3, "hover_glow", settings.hoverGlow, .1f, 0, 1.5f, v -> settings.hoverGlow = v);
            value(4, "hover_compression", settings.hoverCompression, .5f, 0, 6, v -> settings.hoverCompression = v);
        } else if (page == 33) {
            toggle(0, "hover_ripples", settings.hoverRipples, v -> settings.hoverRipples = v);
            toggle(1, "hover_reduce", settings.reduceHover, v -> settings.reduceHover = v);
        } else if (page == 34) {
            toggle(0, "guidance_enabled", settings.guidanceEnabled, v -> settings.guidanceEnabled = v);
            value(1, "guidance_scale", settings.guidanceScale, .1f, .65f, 1.6f, v -> settings.guidanceScale = v);
            value(2, "guidance_alpha", settings.guidanceOpacity, .1f, 0, 1, v -> settings.guidanceOpacity = v);
            value(3, "guidance_glow", settings.guidanceGlow, .1f, 0, 1, v -> settings.guidanceGlow = v);
            scanTint(4, "guidance_color", settings.guidanceColor, v -> settings.guidanceColor = v);
        } else if (page == 35) {
            toggle(0, "guidance_reduced", settings.guidanceReduced, v -> settings.guidanceReduced = v);
            value(1, "guidance_enter", settings.guidanceEntrance, .1f, .5f, 2, v -> settings.guidanceEntrance = v);
            value(2, "guidance_rotation", settings.guidanceRotation, .1f, .5f, 2, v -> settings.guidanceRotation = v);
            value(3, "guidance_corners", settings.guidanceCorners, .1f, .5f, 2, v -> settings.guidanceCorners = v);
            value(4, "guidance_intensity", settings.guidanceIntensity, .1f, .25f, 1, v -> settings.guidanceIntensity = v);
        } else if (page == 36) {
            var parts=dev.arglasses.projection.HudStyle.Part.values();
            int width=(panelWidth-16)/2;
            for (int i=0;i<parts.length;i++) {
                var part=parts[i];
                var choice=settings.skinChoice(part);
                button(left+6+i%2*(width+4),y+i/2*19,width,
                        label("toggle",label("skin."+part.id()),label("skin.choice."+choice.id())), ignored -> {
                    settings.skinChoice(part,choice.next());
                    configure();
                });
            }
        } else if (page >= 37 + featurePages) {
            int offset = (page - 37 - featurePages) * rows;
            for (int i = 0; i < rows && offset + i < Feature.values().length; i++) {
                var feature = Feature.values()[offset + i];
                var mode = settings.display.mode(feature);
                button(left + 6, y + i * 20, panelWidth - 12,
                        label("toggle", name("feature", feature), name("mode", mode)), ignored -> {
                    var modes = DisplayProfile.Mode.values();
                    settings.display.set(feature, modes[(mode.ordinal() + 1) % modes.length]);
                    configure();
                });
            }
        } else {
            int offset = (page - 37) * rows;
            int width = panelWidth - 12;
            for (int i = 0; i < rows && offset + i < Feature.values().length; i++) {
                Feature feature = Feature.values()[offset + i];
                int line = y + i * 20;
                var current = settings.ownership.getOrDefault(feature, Ownership.AUTO);
                button(left + 6, line, width * 2 / 3 - 2,
                        label("toggle", name("feature", feature), label(settings.enabled.contains(feature) ? "on" : "off")), ignored -> {
                    if (!settings.enabled.remove(feature)) settings.enabled.add(feature);
                    configure();
                });
                button(left + 6 + width * 2 / 3, line, width - width * 2 / 3, name("owner", current), ignored -> {
                    settings.ownership.put(feature, Ownership.values()[(current.ordinal() + 1) % Ownership.values().length]);
                    configure();
                });
            }
        }
        int bottom = top + panelHeight - 22;
        if(panelWidth>=280) button(left+123,bottom,Math.min(112,panelWidth-214),
                Component.translatable("compat.arglasses.short"),ignored->minecraft.setScreen(new CompatibilityScreen(this)));
        if(panelWidth>=280) button(left+58,bottom,62,VehicleHud.key("short"),
                ignored->minecraft.setScreen(new TakeoverScreen(this,settings)));
        button(left + 6, bottom, 23, Component.literal("<"), ignored -> {
            page = Math.floorMod(page - 1, total);
            configure();
        });
        button(left + 32, bottom, 23, Component.literal(">"), ignored -> {
            page = (page + 1) % (total);
            configure();
        });
        button(left + panelWidth - 84, bottom, 78, Component.translatable("layout.arglasses.save"), ignored -> {
            if (ClientEvents.saveProjection(settings)) onClose();
        });
    }

    private void scanTint(int row, String id, int tint, java.util.function.IntConsumer set) {
        button(left+6,top+21+row*20,panelWidth-12,label("toggle",label(id),
                Component.literal(String.format(Locale.ROOT,"#%06X",tint)).withColor(tint)),ignored -> {
            int[] sample={0x55e9ff,0x4deaff,0x48d9ed,0x76f2cf,0x83b6ff,0xbba7ff};
            int current=0;
            while(current<sample.length && sample[current]!=tint)current++;
            set.accept(sample[(current+1)%sample.length]);
            configure();
        });
    }

    private void toggle(int row, String id, boolean current, Consumer<Boolean> set) {
        button(left + 6, top + 21 + row * 20, panelWidth - 12, label("toggle", label(id), label(current ? "on" : "off")), ignored -> {
            set.accept(!current);
            configure();
        });
    }

    private void value(int row, String id, float current, float step, float from, float to, Consumer<Float> set) {
        int y = top + 21 + row * 20, width = panelWidth - 12;
        var caption = Button.builder(label("toggle", label(id), Component.literal(String.format(Locale.ROOT, "%.2f", current))), ignored -> {})
                .bounds(left + 6, y, width - 48, 18).build();
        caption.active = false;
        addRenderableWidget(caption);
        button(left + width - 40, y, 22, Component.literal("−"), ignored -> {
            set.accept(Math.max(from, current - step));
            configure();
        });
        button(left + width - 16, y, 22, Component.literal("+"), ignored -> {
            set.accept(Math.min(to, current + step));
            configure();
        });
    }

    private void button(int x, int y, int width, Component title, Button.OnPress action) {
        addRenderableWidget(new HologramButton(x, y, width, 18, title, action));
    }

    private static Component name(String group, Enum<?> value) {
        return label(group + "." + value.name().toLowerCase(Locale.ROOT));
    }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        console(g);
        dev.arglasses.projection.HologramRenderer.armorCorners(g,dev.arglasses.projection.HudStyle.Part.SETTINGS,
                left,top,panelWidth,panelHeight);
        if (page == 29 && panelHeight >= 185) {
            float openness = settings.startupAnimation && settings.effect(Effect.TRANSITION)
                    ? previewStartup.visibility(net.minecraft.Util.getMillis(), settings.startupSpeed, settings.startupStrength, 50)
                    : 1;
            dev.arglasses.projection.HologramRenderer.preview(settings, () ->
                    dev.arglasses.projection.HologramRenderer.opening(openness, () ->
                            dev.arglasses.projection.HologramRenderer.surface(g, left + 6, top + 124, panelWidth - 12, 28,
                                    settings.themeAccent, openness, .65f, settings.themeGlow, .6f, 5)));
            fittedText(g, label("startup_animation"), 13, 134, panelWidth - 26, TEXT);
        }
        if ((page == 34 || page == 35) && panelHeight >= 185)
            HostGuidance.preview(g, left + panelWidth * .5f, top + 144, settings);
        g.drawString(font, (page + 1) + " / " + (37 + 2 * Math.ceilDiv(Feature.values().length, Math.max(1, (panelHeight - 48) / 20))),
                left + 61, top + panelHeight - 17, TEXT, false);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
}
