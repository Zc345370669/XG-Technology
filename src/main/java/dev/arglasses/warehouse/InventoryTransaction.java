package dev.arglasses.warehouse;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.world.item.ItemStack;

/** 服务器主线程的库存写入日志。只提交实际读到的栈，回滚到原槽，不调用反向存取推测数量。 */
final class InventoryTransaction {
    interface Stock {
        int slots();
        ItemStack get(int slot);
        int room(int slot, ItemStack stack);
        void set(int slot, ItemStack stack);
        default String journalLocation() { return "unresolved"; }
        default boolean writable() { return true; }
    }

    record Slot(Stock stock, int index) {
        ItemStack get() { return stock.get(index); }
        int room(ItemStack stack) { return stock.room(index, stack); }
        void set(ItemStack stack) { stock.set(index, stack.copy()); }
    }

    record Snapshot(String location, int slot, ItemStack before, ItemStack after) {}

    @FunctionalInterface
    interface Journal {
        boolean prepare(List<Snapshot> edits);
        default boolean outcome(boolean applied, boolean rolledBack) { return true; }
    }

    private record Change(ItemStack before, ItemStack after) {}
    private static final ThreadLocal<Boolean> WRITING = ThreadLocal.withInitial(() -> false);
    private final LinkedHashMap<Slot, Change> edits = new LinkedHashMap<>();
    private boolean used;

    private ItemStack current(Slot slot) {
        var change = edits.get(slot);
        return change == null ? slot.get().copy() : change.after();
    }

    private void stage(Slot slot, ItemStack after) {
        var change = edits.get(slot);
        edits.put(slot, new Change(change == null ? slot.get().copy() : change.before(), after.copy()));
    }

    boolean replace(Slot slot, ItemStack expected, ItemStack after) {
        if (!ItemStack.matches(current(slot),expected)) return false;
        stage(slot,after);
        return true;
    }

    /** 填格只能搬运材料。按具体物品和组件核对两端净变化，禁止凭空增减。 */
    boolean balanced() {
        record Kind(net.minecraft.world.item.Item item,net.minecraft.core.component.DataComponentPatch components) {}
        var net=new java.util.HashMap<Kind,Long>();
        for (var change:edits.values()) {
            var before=change.before();
            var after=change.after();
            if (!before.isEmpty()) net.merge(new Kind(before.getItem(),before.getComponentsPatch()),-(long)before.getCount(),Long::sum);
            if (!after.isEmpty()) net.merge(new Kind(after.getItem(),after.getComponentsPatch()),(long)after.getCount(),Long::sum);
        }
        return net.values().stream().allMatch(count->count==0);
    }

    int extract(List<Slot> slots, ItemStack sample, int amount) {
        int left = amount;
        for (Slot slot : slots) {
            if (left <= 0) break;
            ItemStack current = current(slot);
            if (!ItemStack.isSameItemSameComponents(current, sample)) continue;
            int taken = Math.min(left, current.getCount());
            stage(slot, sample.copyWithCount(current.getCount() - taken));
            left -= taken;
        }
        return amount - left;
    }

    int insert(List<Slot> slots, ItemStack sample, int amount) {
        int left = amount;
        for (boolean empty : new boolean[]{false, true}) {
            for (Slot slot : slots) {
                if (left == 0) return amount;
                ItemStack current = current(slot);
                if (current.isEmpty() != empty || !empty && !ItemStack.isSameItemSameComponents(current, sample)) continue;
                int reserved = edits.containsKey(slot) ? current.getCount() - edits.get(slot).before().getCount() : 0;
                int added = Math.min(left, slot.room(sample) - reserved);
                if (added <= 0) continue;
                stage(slot, sample.copyWithCount(current.getCount() + added));
                left -= added;
            }
        }
        return amount - left;
    }

    static int move(List<Slot> source, List<Slot> destination, ItemStack sample, int max, BooleanSupplier valid) {
        return move(source, destination, sample, max, valid, edits -> true, () -> {});
    }

    static int move(List<Slot> source, List<Slot> destination, ItemStack sample, int max, BooleanSupplier valid,
                    Journal journal, Runnable failedRollback) {
        if (sample.isEmpty() || max <= 0 || WRITING.get()) return 0;
        int available = 0;
        for (Slot slot : source) {
            ItemStack stack = slot.get();
            if (ItemStack.isSameItemSameComponents(stack, sample)) available = Math.min(max, available + stack.getCount());
            if (available == max) break;
        }
        if (available == 0) return 0;
        // 发现目标容量后重排提交顺序，先扣来源，后写目标。目标未提交时不产生额外栈。
        var targetPlan = new InventoryTransaction();
        int fit = targetPlan.insert(destination, sample, available);
        if (fit == 0) return 0;
        var transaction = new InventoryTransaction();
        if (transaction.extract(source, sample, fit) != fit
                || targetPlan.edits.keySet().stream().anyMatch(transaction.edits::containsKey)) return 0;
        transaction.edits.putAll(targetPlan.edits);
        return transaction.commit(valid, journal, failedRollback) ? fit : 0;
    }

    /** 整理使用原槽快照，保留不符合过滤条件的栈与组件。 */
    static boolean compact(List<Slot> slots, java.util.function.Predicate<ItemStack> accepted, BooleanSupplier valid,
                           Journal journal, Runnable failedRollback) {
        if (WRITING.get()) return false;
        var transaction = new InventoryTransaction();
        for (int source = 0; source < slots.size(); source++) {
            var from = slots.get(source);
            var stack = transaction.current(from);
            if (stack.isEmpty() || !accepted.test(stack)) continue;
            int remaining = transaction.insert(slots.subList(0, source), stack, stack.getCount());
            if (remaining != 0) transaction.stage(from, stack.copyWithCount(stack.getCount() - remaining));
        }
        return transaction.commit(valid, journal, failedRollback);
    }

    boolean commit(BooleanSupplier valid) {
        return commit(valid, edits -> true, () -> {});
    }

    boolean commit(BooleanSupplier valid, Journal journal, Runnable failedRollback) {
        if (used || WRITING.get() || edits.isEmpty() || !valid.getAsBoolean()) return false;
        used = true;
        for (var entry : edits.entrySet()) {
            if (!ItemStack.matches(entry.getKey().get(), entry.getValue().before())) return false;
        }
        var snapshots = edits.entrySet().stream().map(entry -> new Snapshot(
                entry.getKey().stock().journalLocation(),entry.getKey().index(),
                entry.getValue().before(),entry.getValue().after())).toList();
        // 准备和写入共用重入保护。即使第三方组件在序列化时回调也不能嵌套提交。
        WRITING.set(true);
        try {
            if (!journal.prepare(snapshots)) return false;
            return apply(valid,journal,failedRollback);
        } finally { WRITING.remove(); }
    }

    private boolean apply(BooleanSupplier valid, Journal journal, Runnable failedRollback) {
        var written = new ArrayList<Slot>();
        try {
            if (!valid.getAsBoolean()) throw new IllegalStateException("authorization changed");
            for (var entry : edits.entrySet()) {
                var slot = entry.getKey();
                var change = entry.getValue();
                if (!ItemStack.matches(slot.get(), change.before())) throw new IllegalStateException("slot changed before commit");
                written.add(slot);
                slot.set(change.after());
                if (!ItemStack.matches(slot.get(), change.after())) throw new IllegalStateException("slot rejected commit");
            }
            // 复核联动容器，只有结果也刷盘成功才允许上层记账、发放或回执成功。
            for (var entry:edits.entrySet())
                if (!ItemStack.matches(entry.getKey().get(),entry.getValue().after()))
                    throw new IllegalStateException("coupled slot changed during commit");
            if (!journal.outcome(true,false)) throw new IllegalStateException("warehouse result not durable");
            return true;
        } catch (RuntimeException failure) {
            for (Slot slot : written.reversed()) {
                var edit = edits.get(slot);
                try {
                    if (ItemStack.matches(slot.get(),edit.before())) continue;
                    if (!ItemStack.matches(slot.get(),edit.after()))
                        throw new IllegalStateException("unexpected slot state, manual review required");
                    slot.set(edit.before());
                    if (!ItemStack.matches(slot.get(), edit.before())) throw new IllegalStateException("slot rejected rollback");
                } catch (RuntimeException recoveryFailure) {
                    failure.addSuppressed(recoveryFailure);
                }
            }
            for (Slot slot : written) {
                try {
                    if (!ItemStack.matches(slot.get(),edits.get(slot).before()))
                        failure.addSuppressed(new IllegalStateException("rollback verification failed"));
                } catch (RuntimeException error) { failure.addSuppressed(error); }
            }
            boolean rolledBack = failure.getSuppressed().length == 0;
            boolean recorded=false;
            try { recorded=journal.outcome(false,rolledBack); }
            catch (RuntimeException error) { failure.addSuppressed(error); }
            if (!rolledBack || !recorded) failedRollback.run();
            LogUtils.getLogger().error("XG Storage transaction rejected; {} slot writes attempted, {} rollback errors",
                    written.size(), failure.getSuppressed().length, failure);
            return false;
        }
    }
}
