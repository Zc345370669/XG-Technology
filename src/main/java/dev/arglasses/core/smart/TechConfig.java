package dev.arglasses.core.smart;

import java.util.EnumMap;
import net.neoforged.neoforge.common.ModConfigSpec;

/** 服务端配置。最大等级和容量改变时不删除已存物品或已购买等级。 */
public final class TechConfig {
    public static final ModConfigSpec SPEC;
    static final ModConfigSpec.IntValue[] CAPACITY=new ModConfigSpec.IntValue[6];
    private static final EnumMap<PlayerTech.Module,Rules> MODULES=new EnumMap<>(PlayerTech.Module.class);
    private record Rules(ModConfigSpec.BooleanValue enabled,ModConfigSpec.IntValue maximum,
                         ModConfigSpec.IntValue[] costs,ModConfigSpec.DoubleValue step,ModConfigSpec.DoubleValue cap) {}

    static {
        var builder=new ModConfigSpec.Builder();
        builder.push("storage");
        for(int i=1;i<6;i++) CAPACITY[i]=builder.defineInRange("extra"+i,PlayerTech.defaultExtra(i),0,108);
        builder.pop();
        builder.push("modules");
        for(var module:PlayerTech.Module.values()) {
            builder.push(module.id());
            var enabled=builder.define("enabled",true);
            var maximum=builder.defineInRange("maximum",5,0,5);
            var costs=new ModConfigSpec.IntValue[5];
            for(int i=0;i<5;i++) costs[i]=builder.defineInRange("cost"+(i+1),PlayerTech.defaultCost(i),0,1000);
            var step=builder.defineInRange("bonusPerLevel",module.step,0d,64d);
            var cap=builder.defineInRange("bonusLimit",module.step*5,0d,256d);
            MODULES.put(module,new Rules(enabled,maximum,costs,step,cap));
            builder.pop();
        }
        builder.pop();
        SPEC=builder.build();
    }
    private TechConfig() {}

    public static int maximum(PlayerTech.Module module) {
        var rule=MODULES.get(module);
        return rule.enabled.get()?rule.maximum.get():0;
    }

    public static int cost(PlayerTech.Module module,int current) {
        return current<0||current>=5?-1:MODULES.get(module).costs[current].get();
    }

    static int extra(int level) {
        int result=0;
        for(int i=1;i<=level;i++) result=Math.max(result,CAPACITY[i].get());
        return result;
    }

    public static double bonus(PlayerTech.Module module,int level) {
        var rule=MODULES.get(module);
        return Math.min(rule.cap.get(),Math.min(maximum(module),level)*rule.step.get());
    }
}
