package dev.arglasses.core.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/** 客户端摄像头设置。服务端权限、飞行与流量限制不读取这些字段。 */
public final class FusionConfig {
    public enum CameraQuality {
        QUALITY(60, 1f), BALANCED(30, .75f), PERFORMANCE(15, .5f);
        public final int fps;
        public final float scale;
        CameraQuality(int fps, float scale) {
            this.fps = fps;
            this.scale = scale;
        }
    }

    public static final ModConfigSpec CLIENT;
    public static final ModConfigSpec.EnumValue<CameraQuality> CAMERA_QUALITY;
    public static final ModConfigSpec.DoubleValue TECH_WINDOW_X, TECH_WINDOW_Y, TECH_WINDOW_SCALE;
    public static final ModConfigSpec.BooleanValue CAMERA_MINIMIZED, CAMERA_CLOSED, MAP_IMMERSIVE;
    public static final ModConfigSpec.DoubleValue MAP_WINDOW_X, MAP_WINDOW_Y, MAP_WINDOW_WIDTH, MAP_WINDOW_HEIGHT, MAP_INSET_X, MAP_INSET_Y, MAP_INSET_SCALE;

    public static final ModConfigSpec.DoubleValue HEAT_RADIUS, HEAT_LENGTH, HEAT_WIDTH, HEAT_SPEED, HEAT_TRAIL;
    public static final ModConfigSpec.DoubleValue CHARGE_SIZE, CHARGE_RANGE, CHARGE_SPEED, CHARGE_TRAIL;
    public static final ModConfigSpec.DoubleValue CAMERA_TURN, CAMERA_WIDTH, CAMERA_FEED_ALPHA, CAMERA_RETURN,
            CAMERA_AVOID_RANGE, CAMERA_COMBAT_SCALE, CAMERA_SCOPE_ALPHA;
    public static final ModConfigSpec.BooleanValue CAMERA_AVOID, CAMERA_COMBAT_AVOID, CAMERA_COMBAT_SHRINK;
    public static final ModConfigSpec.DoubleValue CAMERA_RISE;
    public static final ModConfigSpec.BooleanValue CAMERA_AUTO_SIDE, HUD_OPTIC_MASK, HUD_FULL_FOCUS, HUD_OBSERVE_RANGE;
    public enum LensMotion { OFF, DEFAULT, STRONG, CUSTOM }
    public static final ModConfigSpec.EnumValue<LensMotion> LENS_MOTION;
    public static final ModConfigSpec.BooleanValue LENS_FREE_LOOK, LENS_FEEDBACK;
    public static final ModConfigSpec.DoubleValue LENS_FOV, LENS_SENSITIVITY, LENS_YAW, LENS_PITCH, LENS_SMOOTH,
            LENS_BOB, LENS_FLAP, LENS_BANK, LENS_ACCEL, LENS_TILT, LENS_HOVER, LENS_AIRFLOW, LENS_IMPACT,
            LENS_DAMPING, LENS_RETURN, LENS_BODY_COUPLING, LENS_GIMBAL_RESPONSE;
    public enum CameraFit { NATIVE, FIT, CROP }
    public static final ModConfigSpec.EnumValue<CameraFit> CAMERA_FIT;
    public static final ModConfigSpec.DoubleValue CAMERA_ASPECT;

    public static final ModConfigSpec.DoubleValue RADIAL_SCALE, RADIAL_BACKGROUND, RADIAL_TEXT,
            RADIAL_GLOW, RADIAL_SPEED, RADIAL_INERTIA, RADIAL_X, RADIAL_Y, RADIAL_ICON;
    public static final ModConfigSpec.ConfigValue<String> RADIAL_FAVORITES, RADIAL_ORDER;

    public enum MapQuality { LOW, MEDIUM, HIGH, ULTRA, ADAPTIVE, CUSTOM }
    public enum CameraPriority { MAP, BALANCED, CAMERA }
    public static final ModConfigSpec.EnumValue<MapQuality> MAP_QUALITY;
    public static final ModConfigSpec.EnumValue<CameraPriority> MAP_CAMERA_PRIORITY;
    public static final ModConfigSpec.BooleanValue MAP_AUTO, MAP_SHELL, MAP_WATER, MAP_COLOR, MAP_SMOOTH,
            MAP_DYNAMIC, MAP_BIRD_EXPLORATION, MAP_TRAIL, MAP_SAVE_TRAIL, MAP_CAMERA;
    public static final ModConfigSpec.IntValue MAP_TARGET_FPS, MAP_NEAR, MAP_MID, MAP_FAR, MAP_DISTANT,
            MAP_DETAIL_RANGE, MAP_MAX_RANGE, MAP_CAPACITY, MAP_SAMPLE_INTERVAL;
    public static final ModConfigSpec.DoubleValue MAP_HEIGHT, MAP_GRID, MAP_BACKGROUND, MAP_GLOW, MAP_INERTIA;
    public static final ModConfigSpec.DoubleValue RADIAL_SENSITIVITY;

    static {
        var builder = new ModConfigSpec.Builder();
        builder.push("techWindow");
        TECH_WINDOW_X = builder.defineInRange("offsetX", 0d, -.5d, .5d);
        TECH_WINDOW_Y = builder.defineInRange("offsetY", 0d, -.5d, .5d);
        TECH_WINDOW_SCALE = builder.defineInRange("scale", 1d, .55d, 1.25d);
        builder.pop();
        builder.push("reconCamera");
        CAMERA_QUALITY = builder.comment("Offscreen camera frame rate and resolution budget.")
                .defineEnum("quality", CameraQuality.BALANCED);
        CAMERA_MINIMIZED = builder.comment("Hide the hologram feed until toggled again.")
                .define("minimized", false);
        CAMERA_CLOSED = builder.define("windowClosed",false);
        CAMERA_AUTO_SIDE = builder.define("adaptiveSide", true);
        CAMERA_RISE = builder.defineInRange("verticalTurn", 9d, 0d, 24d);
        CAMERA_TURN = builder.defineInRange("inwardYaw", 20d, 0d, 38d);
        CAMERA_WIDTH = builder.defineInRange("relativeWidth", .25d, .12d, .45d);
        CAMERA_FEED_ALPHA = builder.defineInRange("feedAlpha", 1d, .15d, 1d);
        CAMERA_RETURN = builder.defineInRange("returnSpeed", 1d, .35d, 2.5d);
        CAMERA_AVOID = builder.define("avoidHud", true);
        CAMERA_AVOID_RANGE = builder.defineInRange("avoidanceRange", 1d, .25d, 2d);
        CAMERA_COMBAT_AVOID = builder.define("combatAvoidance", true);
        CAMERA_COMBAT_SHRINK = builder.define("combatShrink", true);
        CAMERA_COMBAT_SCALE = builder.defineInRange("combatScale", .78d, .48d, 1d);
        CAMERA_SCOPE_ALPHA = builder.defineInRange("scopeConflictAlpha", .40d, 0d, 1d);
        CAMERA_ASPECT = builder.defineInRange("canvasAspect", 16d / 9d, 1.25d, 2.5d);
        CAMERA_FIT = builder.defineEnum("canvasFit", CameraFit.NATIVE);
        builder.pop();
        builder.push("birdLens");
        LENS_FOV = builder.comment("Horizontal field of view in degrees. Independent of the player FOV.")
                .defineInRange("horizontalFov", 110d, 80d, 130d);
        LENS_FREE_LOOK = builder.define("freeLook", true);
        LENS_SENSITIVITY = builder.defineInRange("mouseSensitivity", 1d, .2d, 3d);
        LENS_YAW = builder.defineInRange("maxLookYaw", 145d, 0d, 165d);
        LENS_PITCH = builder.defineInRange("maxLookPitch", 82d, 0d, 85d);
        LENS_SMOOTH = builder.defineInRange("lookResponse", 18d, 3d, 48d);
        LENS_FEEDBACK = builder.define("physics", true);
        // 保留已保存的枚举键，界面名称对应完全稳定、智能防抖、沉浸式和自定义。
        LENS_MOTION = builder.defineEnum("motionPreset", LensMotion.DEFAULT);
        LENS_BODY_COUPLING = builder.defineInRange("mountAnimation", .20d, 0d, 1d);
        LENS_GIMBAL_RESPONSE = builder.defineInRange("gimbalResponse", 10d, 3d, 24d);
        LENS_BOB = builder.defineInRange("bob", 1d, 0d, 2.5d);
        LENS_FLAP = builder.defineInRange("flap", 1d, 0d, 2.5d);
        LENS_BANK = builder.defineInRange("bank", 1d, 0d, 2.5d);
        LENS_ACCEL = builder.defineInRange("acceleration", 1d, 0d, 2.5d);
        LENS_TILT = builder.defineInRange("pitch", 1d, 0d, 2.5d);
        LENS_HOVER = builder.defineInRange("hover", 1d, 0d, 2.5d);
        LENS_AIRFLOW = builder.comment("Visual simulation only; Minecraft has no measured wind.")
                .defineInRange("visualAirflow", .3d, 0d, 2.5d);
        LENS_IMPACT = builder.defineInRange("impact", 1d, 0d, 2.5d);
        LENS_DAMPING = builder.defineInRange("damping", 10d, 4d, 26d);
        LENS_RETURN = builder.defineInRange("returnResponse", 15d, 4d, 35d);
        builder.pop();
        builder.push("opticHud");
        HUD_OPTIC_MASK = builder.define("clipLocalOptics", true);
        HUD_FULL_FOCUS = builder.define("fullScreenFocus", true);
        HUD_OBSERVE_RANGE = builder.define("spyglassRange", true);
        builder.pop();
        builder.push("weaponHeat");
        HEAT_RADIUS = builder.defineInRange("radius", 48d, 26d, 84d);
        HEAT_LENGTH = builder.defineInRange("tickLength", 5d, 2d, 12d);
        HEAT_WIDTH = builder.defineInRange("tickWidth", .95d, .45d, 2.5d);
        HEAT_SPEED = builder.defineInRange("speed", 1d, .35d, 2.5d);
        HEAT_TRAIL = builder.defineInRange("trail", .75d, 0d, 1d);
        builder.pop();
        builder.push("weaponCharge");
        CHARGE_SIZE = builder.defineInRange("arrowSize", 9d, 5d, 18d);
        CHARGE_RANGE = builder.defineInRange("gatherRadius", 37d, 20d, 72d);
        CHARGE_SPEED = builder.defineInRange("speed", 1d, .35d, 2.5d);
        CHARGE_TRAIL = builder.defineInRange("trail", .75d, 0d, 1d);
        builder.pop();
        builder.push("radial");
        RADIAL_SCALE = builder.defineInRange("scale", 1d, .72, 1.3);
        RADIAL_BACKGROUND = builder.defineInRange("backgroundAlpha", .82, .15, 1d);
        RADIAL_TEXT = builder.defineInRange("textAlpha", 1d, .3, 1d);
        RADIAL_GLOW = builder.defineInRange("glow", .8, 0d, 1d);
        RADIAL_SPEED = builder.defineInRange("animationSpeed", 1d, .35, 2.5);
        RADIAL_INERTIA = builder.defineInRange("inertia", .75, 0d, 2d);
        RADIAL_ICON = builder.defineInRange("iconScale",1d,.7,1.5);
        RADIAL_SENSITIVITY = builder.defineInRange("selectionSensitivity",1d,.65,1.6);
        RADIAL_FAVORITES = builder.define("favorites","");
        RADIAL_ORDER = builder.define("order","");
        RADIAL_X = builder.defineInRange("offsetX", 0d, -.16, .16);
        RADIAL_Y = builder.defineInRange("offsetY", 0d, -.16, .16);
        builder.pop();
        builder.push("holographicMap");
        MAP_QUALITY = builder.defineEnum("quality",MapQuality.ADAPTIVE);
        MAP_AUTO = builder.define("smartPerformance",true);
        MAP_TARGET_FPS = builder.defineInRange("targetFps",60,20,240);
        MAP_NEAR = builder.defineInRange("nearLod",0,0,4);
        MAP_MID = builder.defineInRange("midLod",1,0,4);
        MAP_FAR = builder.defineInRange("farLod",2,0,4);
        MAP_DISTANT = builder.defineInRange("distantLod",4,0,4);
        MAP_DETAIL_RANGE = builder.defineInRange("fullDetailRadius",38,12,112);
        MAP_MAX_RANGE = builder.defineInRange("maximumViewRadius",128,32,256);
        MAP_CAPACITY = builder.defineInRange("recordLimit",196608,8192,1048576);
        MAP_SAMPLE_INTERVAL = builder.defineInRange("sampleIntervalTicks",3,2,20);
        MAP_HEIGHT = builder.defineInRange("heightScale",1d,.3d,2.6d);
        MAP_SHELL = builder.define("buildingExterior",true);
        MAP_WATER = builder.define("waterColor",true);
        MAP_COLOR = builder.define("surfaceColor",true);
        MAP_SMOOTH = builder.define("smoothRelief",false);
        MAP_DYNAMIC = builder.define("dynamicStructureMarkers",true);
        MAP_BIRD_EXPLORATION = builder.define("birdExploration",true);
        MAP_TRAIL = builder.define("flightTrail",true);
        MAP_SAVE_TRAIL = builder.define("saveFlightTrail",true);
        MAP_IMMERSIVE = builder.define("immersiveWindow",true);
        MAP_WINDOW_X = builder.defineInRange("windowX",0d,0d,1d);
        MAP_WINDOW_Y = builder.defineInRange("windowY",0d,0d,1d);
        MAP_WINDOW_WIDTH = builder.defineInRange("windowWidth",1d,.35d,1.6d);
        MAP_WINDOW_HEIGHT = builder.defineInRange("windowHeight",1d,.35d,1.6d);
        MAP_INSET_X = builder.defineInRange("cameraInsetX",0d,-1d,1d);
        MAP_INSET_Y = builder.defineInRange("cameraInsetY",0d,-1d,1d);
        MAP_INSET_SCALE = builder.defineInRange("cameraInsetScale",1d,.65d,1.8d);
        MAP_GRID = builder.defineInRange("gridOpacity",.55d,0d,1d);
        MAP_BACKGROUND = builder.defineInRange("backgroundOpacity",.90d,.35d,1d);
        MAP_GLOW = builder.defineInRange("glow",.72d,0d,1d);
        MAP_INERTIA = builder.defineInRange("inertia",.70d,0d,1.5d);
        MAP_CAMERA = builder.define("liveCameraInset",true);
        MAP_CAMERA_PRIORITY = builder.defineEnum("cameraPriority",CameraPriority.BALANCED);
        builder.pop();
        IdentificationConfig.define(builder);
        dev.arglasses.core.smart.SmartSettings.define(builder);
        CLIENT = builder.build();
    }

    private FusionConfig() {}
}
