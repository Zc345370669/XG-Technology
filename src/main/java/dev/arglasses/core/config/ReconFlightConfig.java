package dev.arglasses.core.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/** 服务端盘旋参数。由世界配置决定；客户端不能通过指令包覆盖。 */
public final class ReconFlightConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    public static final ModConfigSpec.DoubleValue RADIUS = BUILDER.defineInRange("radius", 10.0, 4.0, 28.0);
    public static final ModConfigSpec.DoubleValue HEIGHT = BUILDER.defineInRange("height", 12.0, 4.0, 40.0);
    public static final ModConfigSpec.DoubleValue SPEED = BUILDER.defineInRange("speed", .28, .09, .38);
    public static final ModConfigSpec.BooleanValue CLOCKWISE = BUILDER.define("clockwise", true);
    public static final ModConfigSpec.BooleanValue TRACK_OWNER = BUILDER.define("followOwner", true);
    public static final ModConfigSpec.BooleanValue ADAPT_TERRAIN = BUILDER.define("terrainAdaptation", true);
    public static final ModConfigSpec.BooleanValue ADAPT_RADIUS = BUILDER.define("adaptRadiusAroundObstacles", true);
    public static final ModConfigSpec SPEC = BUILDER.build();

    private ReconFlightConfig() {}
}
