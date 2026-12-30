package dev.arglasses.arsenal;

import net.neoforged.neoforge.common.ModConfigSpec;

/** 任务预算和显示选项相互独立。服务器配置控制实际发射。 */
public final class ArsenalConfig {
    public enum Quality { QUALITY, BALANCED, PERFORMANCE }
    public static final ModConfigSpec.IntValue NAV_RGB,NAV_RANGE,DETAIL;
    public static final ModConfigSpec.DoubleValue NAV_ALPHA,NAV_WIDTH,NAV_LIGHT,NAV_SPEED,RADAR_VOLUME,OPTIC_VOLUME;
    public static final ModConfigSpec.BooleanValue MINERAL;
    public static final ModConfigSpec SERVER, CLIENT;
    public static final ModConfigSpec.BooleanValue ENABLED, CREATIVE_FREE, PROJECTILES, GLITCH;
    public static final ModConfigSpec.IntValue WORLD_RANGE, MAP_RANGE, BIRD_RANGE, MIN_AREA, MAX_AREA, MODELS, WAVES, MARKERS;
    public static int range(ArsenalNetwork.Source s){return switch(s){case WORLD -> WORLD_RANGE.get(); case MAP -> MAP_RANGE.get(); case BIRD -> BIRD_RANGE.get();};}
    public static int maxArea(){return Math.max(MIN_AREA.get(),MAX_AREA.get());}
    public static final ModConfigSpec.IntValue MAX_UNITS, MAX_TASKS, MAX_DURATION, COOLDOWN, COST, TYPE_MASK, COLOR;
    public static final ModConfigSpec.DoubleValue ARC, STRETCH, WAVE, OPACITY, GLOW, DISTORTION, INTERFERENCE, PARTICLES, TRAIL, VOLUME, TEXTURE_RETENTION, SCAN_DENSITY;
    public static final ModConfigSpec.EnumValue<Quality> QUALITY;

    /** 仅影响本地显示，视距不放宽服务端的跟踪和视线检查。 */
    public static final ModConfigSpec.BooleanValue HIT_POP,HIT_SUM,HIT_MINE,HIT_MERGE;
    public static final ModConfigSpec.DoubleValue HIT_SCALE,HIT_ALPHA,HIT_MOTION,HIT_CRIT;
    public static final ModConfigSpec.IntValue HIT_RANGE,HIT_HOLD;
    static {
        var server = new ModConfigSpec.Builder();
        MINERAL=server.define("operatorMineralScan",false);
        WORLD_RANGE=server.defineInRange("arRange",256,16,1024);
        MAP_RANGE=server.defineInRange("mapRange",512,16,2048);
        BIRD_RANGE=server.defineInRange("birdRange",256,16,1024);
        MIN_AREA=server.defineInRange("minimumRadius",4,1,32);
        MAX_AREA=server.defineInRange("maximumRadius",128,32,512);
        ENABLED = server.define("enabled", true);
        PROJECTILES = server.comment("Hostile Minecraft mobs only. No block damage or player damage.")
                .define("nativeProjectiles", true);
        MAX_UNITS = server.defineInRange("maxUnitsPerMission", 8, 1, 12);
        MAX_TASKS = server.defineInRange("maxSimultaneousMissions", 6, 1, 12);
        MAX_DURATION = server.defineInRange("durationTicks", 300, 100, 600);
        COOLDOWN = server.defineInRange("cooldownTicks", 240, 20, 2400);
        COST = server.defineInRange("redstoneCost", 2, 0, 64);
        TYPE_MASK = server.comment("1 light, 2 heavy, 4 ground, 8 air. 15 allows mixed missions.")
                .defineInRange("allowedTypes", 15, 0, 15);
        CREATIVE_FREE = server.define("creativeFree", true);
        SERVER = server.build();

        var client = new ModConfigSpec.Builder();
        HIT_POP=client.define("hitNumbers",true);
        HIT_SUM=client.define("hitTotal",true);
        HIT_MINE=client.define("hitOnlyMine",true);
        HIT_MERGE=client.define("hitMerge",true);
        HIT_SCALE=client.defineInRange("hitSize",1.,.5,2.);
        HIT_ALPHA=client.defineInRange("hitOpacity",.96,0.,1.);
        HIT_MOTION=client.defineInRange("hitMotion",1.,0.,1.5);
        HIT_CRIT=client.defineInRange("hitCritical",1.,0.,2.);
        HIT_RANGE=client.defineInRange("hitDistance",24,3,24);
        HIT_HOLD=client.defineInRange("hitHoldMs",3500,1000,15000);
        NAV_RGB=client.defineInRange("routeRGB",0x24ebff,0,16777215);
        NAV_RANGE=client.defineInRange("routeRange",48,4,256);
        DETAIL=client.defineInRange("tableDetail",0,0,4);
        NAV_ALPHA=client.defineInRange("roadOpacity",.20,0.,1.);
        NAV_WIDTH=client.defineInRange("roadHalfWidth",.56,.2,1.4);
        NAV_LIGHT=client.defineInRange("arrowLight",1.,0.,1.5);
        NAV_SPEED=client.defineInRange("routeMotion",1.,0.,2.);
        OPTIC_VOLUME=client.defineInRange("deviceVolume",.48,0.,1.);
        RADAR_VOLUME=client.defineInRange("radarVolume",.46,0.,1.);
        MODELS=client.defineInRange("modelDistance",512,32,2048);
        WAVES=client.defineInRange("warpDistance",512,16,2048);
        MARKERS=client.defineInRange("markerDistance",512,16,2048);
        QUALITY = client.defineEnum("quality", Quality.BALANCED);
        COLOR = client.defineInRange("color", 0x79efff, 0, 0xffffff);
        GLITCH = client.define("glitch", true);
        OPACITY = client.defineInRange("opacity", .66, .12, 1.0);
        GLOW = client.defineInRange("glow", .75, 0.0, 1.0);
        ARC = client.defineInRange("arcIntensity", .85, 0.0, 1.5);
        STRETCH = client.defineInRange("modelStretch", 1.0, 0.0, 1.5);
        WAVE = client.defineInRange("waveIntensity", 1.0, 0.0, 1.5);
        DISTORTION = client.defineInRange("distortion", .85, 0.0, 1.5);
        INTERFERENCE = client.defineInRange("interference", .65, 0.0, 1.0);
        PARTICLES = client.defineInRange("fragments", .7, 0.0, 1.0);
        TRAIL = client.defineInRange("trail", .84, 0.0, 1.4);
        TEXTURE_RETENTION = client.comment("Retention of the original host texture relative to the cyan holographic tint.")
                .defineInRange("originalTexture", .82, .35, 1.0);
        SCAN_DENSITY = client.comment("Density of the fine scanlines, zero disables them.")
                .defineInRange("scanDensity", .32, 0.0, 1.0);
        VOLUME = client.defineInRange("volume", .55, 0.0, 1.0);
        CLIENT = client.build();
    }

    private ArsenalConfig() {}
}
