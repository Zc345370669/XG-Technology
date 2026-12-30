package dev.arglasses.warehouse;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * XG Storage 服务端规则。
 *
 * <p>通信半径仍由玩家眼镜的通信科技等级决定；这里只限制基准值、上限和
 * 服务端事务预算，避免管理员配置直接越过已购买的科技等级。</p>
 */
public final class WarehouseConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.IntValue BASE_RANGE;
    public static final ModConfigSpec.IntValue MAX_RANGE;
    public static final ModConfigSpec.IntValue MAX_CONTAINERS;
    public static final ModConfigSpec.IntValue MAX_NETWORKS;
    public static final ModConfigSpec.IntValue MAX_BIND_DISTANCE;
    public static final ModConfigSpec.IntValue MAX_AUDIT;
    public static final ModConfigSpec.IntValue MAX_SNAPSHOT_ITEMS;

    static {
        var builder = new ModConfigSpec.Builder();
        builder.push("range");
        BASE_RANGE = builder.comment("Lv.0 仓储访问半径（格）。每级通信科技翻倍。")
                .defineInRange("base", 16, 4, 64);
        MAX_RANGE = builder.comment("任何等级允许的最大仓储半径（格）。")
                .defineInRange("maximum", 512, 32, 1024);
        builder.pop();
        builder.push("limits");
        MAX_CONTAINERS = builder.comment("单个存档最多绑定的容器数量。").defineInRange("containers", 512, 16, 4096);
        MAX_NETWORKS = builder.comment("单个存档最多仓储网络数量。").defineInRange("networks", 64, 2, 256);
        MAX_BIND_DISTANCE = builder.comment("主动绑定时玩家到容器的最大操作距离（格）。")
                .defineInRange("bind_distance", 8, 4, 32);
        MAX_AUDIT = builder.comment("操作记录保留上限。").defineInRange("audit", 600, 64, 5000);
        MAX_SNAPSHOT_ITEMS = builder.comment("单次同步的最大聚合物品种类。").defineInRange("snapshot_items", 768, 64, 2048);
        builder.pop();
        SPEC = builder.build();
    }

    private WarehouseConfig() {}
}
