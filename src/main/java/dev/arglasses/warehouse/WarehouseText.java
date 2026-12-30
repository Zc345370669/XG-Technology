package dev.arglasses.warehouse;

import net.minecraft.network.chat.Component;

/** 系统标签由客户端语言解析。用户自定义名称和无法判明的历史值以原文保留。 */
public final class WarehouseText {
    private WarehouseText() {}

    public static Component label(String value) {
        String key = switch (value) {
            case "目标不是可绑定的附近容器" -> "storage.arglasses.message.container_denied";
            case "绑定" -> "storage.arglasses.action.bind";
            case "取出" -> "storage.arglasses.action.take";
            case "合成调用" -> "storage.arglasses.action.craft";
            case "存入" -> "storage.arglasses.action.put";
            case "自动入库" -> "storage.arglasses.action.auto";
            case "自动补货" -> "storage.arglasses.action.refill";
            case "合成产物入库" -> "storage.arglasses.action.craft_output";
            case "跨网络调配" -> "storage.arglasses.action.transfer";
            case "权限" -> "storage.arglasses.action.access";
            case "移除" -> "storage.arglasses.action.remove";
            case "成功" -> "storage.arglasses.action.success";
            case "仓储材料" -> "storage.arglasses.item.craft";
            case "全部物品" -> "storage.arglasses.item.all";
            case "主背包物品" -> "storage.arglasses.item.main";
            case "个人仓储" -> "storage.arglasses.default_name";
            case "个人" -> "storage.arglasses.personal";
            case "通用" -> "storage.arglasses.general";
            case "容器" -> "storage.arglasses.container";
            case "自定义" -> "storage.arglasses.category.custom";
            case "木桶" -> "storage.arglasses.category.barrel";
            case "箱子" -> "storage.arglasses.category.chest";
            case "板条箱" -> "storage.arglasses.category.crate";
            case "储物" -> "storage.arglasses.category.storage";
            default -> value;
        };
        return key.startsWith("storage.arglasses.") || key.startsWith("block.") || key.startsWith("item.")
                ? Component.translatable(key) : Component.literal(key);
    }

    static Component audit(WarehouseStore.Audit record) {
        return label(record.action()).copy().append(" · ").append(label(record.item()))
                .append(" ×"+record.count()+" · ").append(label(record.result()));
    }

    public static Component access(String role) {
        return Component.translatable("storage.arglasses.access." + role.toLowerCase(java.util.Locale.ROOT));
    }

    public static Component link(WarehouseNetwork.Link link) {
        return Component.translatable("storage.arglasses.link."+switch(link) {
            case NORMAL -> "normal";
            case NEAR_BOUNDARY -> "near";
            case OUT_OF_RANGE -> "out";
            case UNLOADED -> "unloaded";
            case FULL -> "full";
            case NO_PERMISSION -> "denied";
            case BROKEN -> "broken";
            case READ_ONLY -> "read_only";
            case IDENTITY_CHANGED -> "identity_changed";
        });
    }
}
