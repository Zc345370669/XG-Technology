package dev.arglasses.warehouse;

import dev.arglasses.ARGlasses;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** GameTest 专用入口。验证真实原版容器的身份与事务精确写入。 */
@GameTestHolder(ARGlasses.ID)
@PrefixGameTestTemplate(false)
public final class WarehouseGameTests {
    private WarehouseGameTests() {}

    @GameTest(template = "warehouse_empty", templateNamespace = ARGlasses.ID)
    public static void replacedBarrelLosesAuthorization(GameTestHelper helper) {
        var relative = new BlockPos(1,1,1);
        var absolute = helper.absolutePos(relative);
        var world = helper.getLevel();
        helper.setBlock(relative, Blocks.BARREL);
        var first = ContainerIdentity.view(world, absolute);
        helper.assertTrue(first != null, "Barrel view was missing");
        String authorized = first.fingerprint(true);
        helper.assertTrue(!authorized.isBlank() && authorized.equals(first.fingerprint(false)), "Barrel identity was not stored");
        helper.setBlock(relative, Blocks.AIR);
        helper.setBlock(relative, Blocks.BARREL);
        var replacement = ContainerIdentity.view(world, absolute);
        helper.assertTrue(replacement != null && replacement.fingerprint(false).isEmpty(), "Replacement inherited an invalid identity");
        helper.assertTrue(!authorized.equals(replacement.fingerprint(true)), "Replacement generated the old identity");
        helper.succeed();
    }

    @GameTest(template = "warehouse_empty", templateNamespace = ARGlasses.ID)
    public static void actualContainerCapacity(GameTestHelper helper) {
        var first = new BlockPos(1,1,1);
        var second = new BlockPos(2,1,1);
        helper.setBlock(first, Blocks.BARREL);
        helper.setBlock(second, Blocks.BARREL);
        var source = new Slots((Container)helper.getLevel().getBlockEntity(helper.absolutePos(first)));
        var target = new Slots((Container)helper.getLevel().getBlockEntity(helper.absolutePos(second)));
        var stone = new ItemStack(Items.COBBLESTONE, 16);
        source.set(0,stone.copy());
        target.set(0,stone.copyWithCount(61));
        int count=InventoryTransaction.move(List.of(new InventoryTransaction.Slot(source,0)),
                List.of(new InventoryTransaction.Slot(target,0)), stone, 16, () -> true);
        helper.assertTrue(count==3 && source.get(0).getCount()==13 && target.get(0).getCount()==64,
                "Expected a real transfer of precisely three items");
        helper.succeed();
    }

    @GameTest(template = "warehouse_empty", templateNamespace = ARGlasses.ID)
    public static void sharedLimitPersistsAndRollsOver(GameTestHelper helper) {
        var owner = java.util.UUID.randomUUID();
        var member = java.util.UUID.randomUUID();
        var allowance = new WarehouseAllowance();
        allowance.limit(20);
        allowance.consumed(member, 12, 100);
        var restored = new WarehouseAllowance();
        restored.load(allowance.save());
        helper.assertTrue(restored.remaining(member, 100) == 8 && restored.remaining(owner, 100) == 20,
                "Expected per-player spending persisted independently");
        helper.assertTrue(restored.remaining(member, 99) == 8 && restored.remaining(member, 101) == 20,
                "Expected monotonic daily rollover");
        restored.limit(6);
        helper.assertTrue(restored.remaining(member, 100) == 0, "Reducing the limit must preserve spending");
        restored.consumed(member, 2, 101);
        helper.assertTrue(restored.remaining(member, 101) == 4, "First withdrawal of the new day must be charged");
        helper.succeed();
    }

    private record Slots(Container inventory) implements InventoryTransaction.Stock {
        public int slots() { return inventory.getContainerSize(); }
        public ItemStack get(int slot) { return inventory.getItem(slot); }
        public int room(int slot,ItemStack stack) { return Math.max(0,stack.getMaxStackSize()-get(slot).getCount()); }
        public void set(int slot,ItemStack stack) { inventory.setItem(slot,stack); }
    }
}
