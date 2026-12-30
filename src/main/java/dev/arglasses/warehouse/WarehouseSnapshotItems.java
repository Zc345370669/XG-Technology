package dev.arglasses.warehouse;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import net.minecraft.world.item.ItemStack;

/** 单次只读快照的聚合器。总量包含全部匹配槽位，定位来源继续限制数量。 */
final class WarehouseSnapshotItems {
    private record StackKey(ItemStack stack) {
        @Override public boolean equals(Object other) {
            return other instanceof StackKey key && ItemStack.isSameItemSameComponents(stack, key.stack);
        }

        @Override public int hashCode() { return ItemStack.hashItemAndComponents(stack); }
    }

    private static final class Totals {
        final ItemStack display;
        int count;
        final LinkedHashMap<String, WarehouseNetwork.Source> sources = new LinkedHashMap<>();

        Totals(ItemStack stack) { display = stack.copyWithCount(1); }
    }

    private final LinkedHashMap<StackKey, Totals> items = new LinkedHashMap<>();

    void add(ItemStack stack, WarehouseNetwork.Source source) {
        var key = new StackKey(stack);
        var totals = items.get(key);
        if (totals == null) {
            totals = new Totals(stack);
            items.put(new StackKey(totals.display), totals);
        }
        totals.count += stack.getCount();
        var previous = totals.sources.get(source.container());
        if (previous != null) {
            totals.sources.put(source.container(), new WarehouseNetwork.Source(source.container(), source.network(),
                    previous.count() + source.count(), source.distance(), source.link()));
        } else if (totals.sources.size() < WarehouseNetwork.MAX_ITEM_SOURCES) {
            totals.sources.put(source.container(), source);
        }
    }

    List<WarehouseNetwork.ItemInfo> items(int limit) {
        return items.values().stream()
                .sorted(Comparator.comparing((Totals total) -> total.display.getHoverName().getString(),
                        String.CASE_INSENSITIVE_ORDER).thenComparingInt(total -> -total.count))
                .limit(limit)
                .map(total -> new WarehouseNetwork.ItemInfo(total.display, total.count, List.copyOf(total.sources.values())))
                .toList();
    }
}
