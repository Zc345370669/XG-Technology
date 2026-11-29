package dev.arglasses.core.config;

import java.util.List;
import net.neoforged.neoforge.common.ModConfigSpec;

/** 客户端视觉设置。服务器敌我判断和遮挡校验独立运行。 */
public final class IdentificationConfig {
    public static ModConfigSpec.BooleanValue ENABLED,HOSTILE,FRIEND,NEUTRAL,SCAN,ALERT,DISTANCE,DETAIL_OCCLUSION;
    public static ModConfigSpec.IntValue RANGE,MAX;
    public static ModConfigSpec.DoubleValue TOTAL,CACHE,SCAN_FRACTION,ALERT_FRACTION,ALPHA,WIDTH,CORNERS,FADE,MIN,MAX_SIZE,PULSE,HIGHLIGHT;
    public static ModConfigSpec.ConfigValue<String> SCAN_COLOR,ALERT_COLOR,HOSTILE_COLOR,FRIEND_COLOR,NEUTRAL_COLOR;

    private IdentificationConfig() {}

    static void define(ModConfigSpec.Builder b) {
        b.push("identification");
        ENABLED=b.define("enabled",true);
        HOSTILE=b.define("hostile",true);
        FRIEND=b.define("friendly",false);
        NEUTRAL=b.define("neutral",false);
        SCAN=b.define("scan",true);
        ALERT=b.define("alert",true);
        DISTANCE=b.define("distanceScaling",true);
        DETAIL_OCCLUSION=b.define("preciseOcclusion",true);
        RANGE=b.defineInRange("range",48,12,64);
        MAX=b.defineInRange("maxTargets",12,1,24);
        TOTAL=b.defineInRange("seconds",1.2,.3,3);
        CACHE=b.defineInRange("cacheSeconds",2.5,.5,8);
        SCAN_FRACTION=b.defineInRange("scanShare",.33,.12,.72);
        ALERT_FRACTION=b.defineInRange("alertShare",.42,.12,.72);
        ALPHA=b.defineInRange("opacity",.96,.15,1);
        WIDTH=b.defineInRange("stroke",1.25,.5,3);
        CORNERS=b.defineInRange("cornerLength",.30,.15,.46);
        FADE=b.defineInRange("fadeSeconds",.42,.12,1.8);
        MIN=b.defineInRange("minSize",5d,3,20);
        MAX_SIZE=b.defineInRange("maxSize",76d,20,144);
        PULSE=b.defineInRange("pulse",.4,0,1);
        HIGHLIGHT=b.defineInRange("highlight",.5,0,1);
        SCAN_COLOR=b.define("scanColor","#B9DCE5",IdentificationConfig::validColor);
        ALERT_COLOR=b.define("alertColor","#EAB308",IdentificationConfig::validColor);
        HOSTILE_COLOR=b.define("hostileColor","#EF4444",IdentificationConfig::validColor);
        FRIEND_COLOR=b.define("friendColor","#22C55E",IdentificationConfig::validColor);
        NEUTRAL_COLOR=b.define("neutralColor","#A3A3A3",IdentificationConfig::validColor);
        b.pop();
    }

    public static List<ModConfigSpec.ConfigValue<?>> values() {
        return List.of(ENABLED,HOSTILE,FRIEND,NEUTRAL,SCAN,ALERT,DISTANCE,DETAIL_OCCLUSION,RANGE,MAX,TOTAL,CACHE,
                SCAN_FRACTION,ALERT_FRACTION,ALPHA,WIDTH,CORNERS,FADE,MIN,MAX_SIZE,PULSE,HIGHLIGHT,
                SCAN_COLOR,ALERT_COLOR,HOSTILE_COLOR,FRIEND_COLOR,NEUTRAL_COLOR);
    }

    public static <T> void reset(ModConfigSpec.ConfigValue<T> value) { value.set(value.getDefault()); }

    private static boolean validColor(Object input) { return input instanceof String s && parse(s)>=0; }

    public static int parse(String input) {
        if (input==null) return -1;
        var text=input.trim();
        if (text.matches("#?[A-Fa-f0-9]{6}"))
            return Integer.parseInt(text.startsWith("#")?text.substring(1):text,16);
        if (!text.matches("[0-9]{1,3} *, *[0-9]{1,3} *, *[0-9]{1,3}")) return -1;
        int value=0;
        for (var channel:text.split(",")) {
            int component=Integer.parseInt(channel.trim());
            if (component>255) return -1;
            value=value<<8 | component;
        }
        return value;
    }
}
