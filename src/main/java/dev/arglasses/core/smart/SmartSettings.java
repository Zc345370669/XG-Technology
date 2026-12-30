package dev.arglasses.core.smart;

import net.neoforged.neoforge.common.ModConfigSpec;

/** 客户端表现与玩家偏好，服务端权限和等级上限由 TechConfig 单独决定。 */
public final class SmartSettings {
    public enum Mode { MANUAL, BASIC, ADVANCED, CUSTOM }
    public static ModConfigSpec.EnumValue<Mode> MODE;
    public static ModConfigSpec.BooleanValue ENABLED,SCENES,AUTO_HUD,AVOID,PICKUP,REFILL,NOTICES,THREATS,POPUP;
    public static ModConfigSpec.IntValue INTERVAL,HISTORY;
    public static ModConfigSpec.ConfigValue<String> PRESETS;
    private SmartSettings() {}

    public static void define(ModConfigSpec.Builder builder) {
        builder.push("smartCore");
        ENABLED=builder.define("enabled",true);
        MODE=builder.defineEnum("mode",Mode.ADVANCED);
        SCENES=builder.define("scenes",true);
        AUTO_HUD=builder.define("autoHud",true);
        AVOID=builder.define("hudAvoidance",true);
        PICKUP=builder.define("pickup",true);
        REFILL=builder.define("refillBlocks",false);
        NOTICES=builder.define("notifications",true);
        THREATS=builder.define("visibleThreats",true);
        POPUP=builder.define("popupNotifications",true);
        INTERVAL=builder.defineInRange("sampleTicks",4,1,20);
        HISTORY=builder.defineInRange("historyEntries",40,8,96);
        PRESETS=builder.define("hotbarPresets","");
        builder.pop();
    }

    public static boolean active() {return ENABLED.get() && MODE.get()!=Mode.MANUAL;}
    public static boolean advanced() {return active() && MODE.get()!=Mode.BASIC;}
}
