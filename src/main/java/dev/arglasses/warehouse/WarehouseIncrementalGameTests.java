package dev.arglasses.warehouse;

import dev.arglasses.client.map.SurveyProfile;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.equipment.GlassesKind;
import dev.arglasses.storage.BackpackMenu;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** 第39阶段本轮定向用例，只在指定 GameTest 命名空间时选中。 */
@GameTestHolder(WarehouseIncrementalGameTests.NAMESPACE)
@PrefixGameTestTemplate(false)
public final class WarehouseIncrementalGameTests {
    public static final String NAMESPACE = "arglasses_incremental";
    private WarehouseIncrementalGameTests() {}

    @GameTest(template = "warehouse_empty", templateNamespace = NAMESPACE)
    public static void batchMoveAndPartialSuccess(GameTestHelper helper) {
        var owner = wearer(helper, 1);
        var outsider = wearer(helper, 2);
        var store = WarehouseStore.of(owner);
        var from = store.defaultNetwork(owner);
        var target = store.create(owner, "Test destination", "storage.arglasses.general");
        var storage = barrel(helper, owner, from, new BlockPos(1, 1, 1));
        var other = barrel(helper, outsider, store.defaultNetwork(outsider), new BlockPos(2, 1, 1));
        storage.container.setItem(1, new ItemStack(Items.COBBLESTONE, 7));
        send(owner, WarehouseNetwork.Action.BATCH, target.id().toString(),
                "move " + storage.binding.id() + " " + other.binding.id() + " " + storage.binding.id());
        helper.assertTrue(store.binding(storage.binding.id()).network().equals(target.id()), "Owned binding did not move");
        helper.assertTrue(store.binding(other.binding.id()).equals(other.binding), "Unowned binding moved");
        send(owner, WarehouseNetwork.Action.BATCH, target.id().toString(), "sort " + storage.binding.id());
        helper.assertTrue(storage.container.getItem(0).getCount() == 7 && storage.container.getItem(1).isEmpty(), "Sort lost items");
        send(owner, WarehouseNetwork.Action.BATCH, target.id().toString(), "take minecraft:cobblestone=3 minecraft:air=8");
        helper.assertTrue(storage.container.getItem(0).getCount() == 4 && owner.getInventory().getItem(0).getCount() == 3, "Partial batch take lost items");
        send(owner, WarehouseNetwork.Action.BATCH, target.id().toString(), "put minecraft:cobblestone=2");
        helper.assertTrue(storage.container.getItem(0).getCount() == 6 && owner.getInventory().getItem(0).getCount() == 1, "Batch put lost items");
        helper.succeed();
    }

    @GameTest(template = "warehouse_empty", templateNamespace = NAMESPACE)
    public static void redstoneAndFiltersOnRealBarrel(GameTestHelper helper) {
        var owner = wearer(helper, 1);
        var store = WarehouseStore.of(owner);
        var target = store.create(owner, "Logistics target", "storage.arglasses.general");
        String network = target.id().toString();
        var storage = barrel(helper, owner, target, new BlockPos(1, 1, 1));
        send(owner, WarehouseNetwork.Action.AUTOMATION, network, "target");
        send(owner, WarehouseNetwork.Action.AUTOMATION, network, "allow minecraft:cobblestone");
        send(owner, WarehouseNetwork.Action.AUTOMATION, network, "allow minecraft:iron_ingot");
        send(owner, WarehouseNetwork.Action.AUTOMATION, network, "deny minecraft:iron_ingot");
        send(owner, WarehouseNetwork.Action.AUTOMATION, network, "signal high " + storage.binding.id());
        var settings = WarehouseSettings.of(owner).player(owner.getUUID());
        helper.assertTrue(settings.logistics.target.equals(target.id()), "Selected network was not saved");
        helper.assertTrue(!WarehouseService.logisticsPowered(owner, settings.logistics), "No signal should pause automation");
        helper.setBlock(new BlockPos(2, 1, 1), Blocks.REDSTONE_BLOCK);
        helper.assertTrue(WarehouseService.logisticsPowered(owner, settings.logistics), "Actual redstone power was not detected");
        owner.getInventory().setItem(9, new ItemStack(Items.COBBLESTONE, 3));
        owner.getInventory().setItem(10, new ItemStack(Items.IRON_INGOT, 4));
        owner.getInventory().setItem(11, new ItemStack(Items.GOLD_INGOT, 6));
        helper.assertTrue(WarehouseService.autoDeposit(owner, settings, 0, 5) == 3, "Only allowed items must move");
        helper.assertTrue(storage.container.getItem(0).is(Items.COBBLESTONE) && storage.container.getItem(0).getCount() == 3
                && owner.getInventory().getItem(10).getCount() == 4 && owner.getInventory().getItem(11).getCount() == 6,
                "Logistics filter or target inventory was wrong");
        send(owner, WarehouseNetwork.Action.AUTOMATION, network, "signal low " + storage.binding.id());
        helper.assertTrue(!WarehouseService.logisticsPowered(owner, settings.logistics), "Low signal ignored redstone power");
        helper.setBlock(new BlockPos(2, 1, 1), Blocks.AIR);
        helper.assertTrue(WarehouseService.logisticsPowered(owner, settings.logistics), "Low signal did not resume");
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.AIR);
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.BARREL);
        helper.assertTrue(!WarehouseService.logisticsPowered(owner, settings.logistics), "Unauthenticated replacement enabled low signal");
        helper.succeed();
    }

    @GameTest(template = "warehouse_empty", templateNamespace = NAMESPACE)
    public static void competingCraftPlansAndRevocation(GameTestHelper helper) {
        var owner = wearer(helper, 1);
        var first = wearer(helper, 2);
        var second = wearer(helper, 3);
        var store = WarehouseStore.of(owner);
        var shared = store.defaultNetwork(owner);
        helper.assertTrue(store.share(owner, shared.id(), first.getUUID(), WarehouseStore.Access.MEMBER), "First member access failed");
        helper.assertTrue(store.share(owner, shared.id(), second.getUUID(), WarehouseStore.Access.MEMBER), "Second member access failed");
        helper.assertTrue(store.setDailyLimit(shared, owner.getUUID(), 6), "Setting allowance failed");
        var storage = barrel(helper, owner, shared, new BlockPos(1, 1, 1));
        storage.container.setItem(0, new ItemStack(Items.COBBLESTONE, 9));
        BackpackMenu.open(first);
        BackpackMenu.open(second);
        helper.assertTrue(first.containerMenu instanceof BackpackMenu && second.containerMenu instanceof BackpackMenu, "Holographic menus did not open");
        var menuA = (BackpackMenu)first.containerMenu;
        var menuB = (BackpackMenu)second.containerMenu;
        var ingredient = List.of(Ingredient.of(Items.COBBLESTONE));
        var a = WarehouseService.findCraftMaterials(first, ingredient, shared.id().toString());
        var b = WarehouseService.findCraftMaterials(second, ingredient, shared.id().toString());
        helper.assertTrue(a.stacks().size() == 1 && a.stacks().getFirst().getCount() == 6, "Craft preview exceeded allowance");
        int slotA = menuA.craftSlot(0), slotB = menuB.craftSlot(0);
        var material = new ItemStack(Items.COBBLESTONE, 4);
        var remainder = new ItemStack[]{material.copyWithCount(2)};
        helper.assertTrue(!WarehouseService.commitCraftPlan(first, menuA,
                List.of(new WarehouseService.LocalSlotEdit(slotA,ItemStack.EMPTY,material.copyWithCount(5))),a,remainder),
                "Unbalanced craft transfer accepted");
        helper.assertTrue(!WarehouseService.commitCraftPlan(first, menuA,
                List.of(new WarehouseService.LocalSlotEdit(slotA,ItemStack.EMPTY,material.copyWithCount(65))),a,remainder),
                "Overflowing craft slot accepted");
        helper.assertTrue(WarehouseService.commitCraftPlan(first, menuA,
                List.of(new WarehouseService.LocalSlotEdit(slotA, ItemStack.EMPTY, material)), a, remainder), "Authorized plan refused");
        helper.assertTrue(!WarehouseService.commitCraftPlan(second, menuB,
                List.of(new WarehouseService.LocalSlotEdit(slotB, ItemStack.EMPTY, material)), b, remainder), "Stale competing plan succeeded");
        helper.assertTrue(menuA.getSlot(slotA).getItem().getCount() == 4 && menuB.getSlot(slotB).getItem().isEmpty()
                && storage.container.getItem(0).getCount() == 5, "Inventory changed after rejected competing plan");
        var fresh = WarehouseService.findCraftMaterials(second, ingredient, shared.id().toString());
        helper.assertTrue(store.share(owner, shared.id(), second.getUUID(), null), "Could not revoke access");
        helper.assertTrue(!WarehouseService.commitCraftPlan(second, menuB,
                List.of(new WarehouseService.LocalSlotEdit(slotB, ItemStack.EMPTY, material)), fresh,
                new ItemStack[]{material.copyWithCount(1)}), "Revoked authorization was accepted");
        helper.assertTrue(store.withdrawalRemaining(shared, first.getUUID(), WarehouseAllowance.currentDay()) == 2,
                "Committed materials did not consume the exact allowance");
        helper.succeed();
    }

    @GameTest(template = "warehouse_empty", templateNamespace = NAMESPACE)
    public static void actualRecipeWithRemoteMaterials(GameTestHelper helper) {
        var owner = wearer(helper, 1);
        var store = WarehouseStore.of(owner);
        var network = store.defaultNetwork(owner);
        var storage = barrel(helper, owner, network, new BlockPos(1, 1, 1));
        storage.container.setItem(0, new ItemStack(Items.OAK_PLANKS, 6));
        BackpackMenu.open(owner);
        var menu = (BackpackMenu) owner.containerMenu;
        var value = helper.getLevel().getRecipeManager().byKey(ResourceLocation.withDefaultNamespace("crafting_table")).orElseThrow();
        var recipe = (net.minecraft.world.item.crafting.CraftingRecipe)value.value();
        var remote = network.id().toString();
        var preview = dev.arglasses.craft.CraftInventory.inspect(owner, menu, recipe, 1, false, remote);
        helper.assertTrue(preview.status() == dev.arglasses.craft.CraftInventory.Status.READY
                && storage.container.getItem(0).getCount() == 6, "Recipe preview changed barrel inventory");
        var filled = dev.arglasses.craft.CraftInventory.inspect(owner, menu, recipe, 1, true, remote);
        helper.assertTrue(filled.status() == dev.arglasses.craft.CraftInventory.Status.READY
                && storage.container.getItem(0).getCount() == 2, "Remote recipe did not take exactly four planks");
        ItemStack crafted = menu.takeToInventory(owner, null);
        helper.assertTrue(crafted.is(Items.CRAFTING_TABLE) && crafted.getCount() == 1
                && menu.getSlot(0).getItem().isEmpty()
                && menu.takeToInventory(owner, null).isEmpty(), "Result slot or repeated take violated the recipe");
        helper.succeed();
    }

    @GameTest(template = "warehouse_empty", templateNamespace = NAMESPACE)
    public static void transactionRollbackAndRecoveryGuard(GameTestHelper helper) throws java.io.IOException {
        var owner = wearer(helper, 1);
        var first = new BlockPos(1, 1, 1);
        var second = new BlockPos(2, 1, 1);
        helper.setBlock(first, Blocks.BARREL);
        helper.setBlock(second, Blocks.BARREL);
        var source = new TestStock((Container) helper.getLevel().getBlockEntity(helper.absolutePos(first)), false);
        var target = new TestStock((Container) helper.getLevel().getBlockEntity(helper.absolutePos(second)), true);
        var sample = new ItemStack(Items.COBBLESTONE, 9);
        source.set(0, sample);
        var sourceSlot = new InventoryTransaction.Slot(source, 0);
        var targetSlot = new InventoryTransaction.Slot(target, 0);
        var temp = Files.createTempDirectory("xg-test-recovery");
        try {
            var path = temp.resolve("pending");
            var before = new WarehouseRecovery.State(path);
            helper.assertTrue(InventoryTransaction.move(List.of(sourceSlot), List.of(targetSlot), sample, 4, () -> true,
                    before.journal(helper.getLevel().registryAccess(),"GameTest " + owner.getUUID()), before::failed) == 0, "Rejected slot allowed a transfer");
            helper.assertTrue(source.get(0).getCount() == 9 && target.get(0).isEmpty(), "Real source inventory was not restored");
            String journal = Files.readString(path);
            helper.assertTrue(journal.contains("PREPARED ") && journal.contains("READY ") && journal.contains("ROLLED_BACK "),
                    "Transaction intent or rollback phase was not persisted");
            var restarted = new WarehouseRecovery.State(path);
            helper.assertTrue(!restarted.blocked() && !Files.exists(path),"Verified rollback did not reconcile");
            Files.writeString(path,journal.stripTrailing());
            restarted=new WarehouseRecovery.State(path);
            helper.assertTrue(restarted.blocked() && !restarted.arm("write"), "Truncated journal not quarantined");
            helper.assertTrue(restarted.acknowledge() && restarted.arm("next"), "Review did not reopen writes");
            var writable = new InventoryTransaction.Slot(new TestStock(target.container(),false),0);
            helper.assertTrue(InventoryTransaction.move(List.of(sourceSlot),List.of(writable),sample,4,()->true,
                    restarted.journal(helper.getLevel().registryAccess(),"committed test"),restarted::failed)==4,
                    "Journaled transfer did not commit");
            var secondRestart = new WarehouseRecovery.State(path);
            helper.assertTrue(secondRestart.blocked() && !secondRestart.arm("repeat") &&
                    source.get(0).getCount()==5 && target.get(0).getCount()==4,
                    "Recovery reopened a completed in-memory transfer or replayed inventory");
            helper.assertTrue(Files.readString(path).contains("APPLIED "), "Missing applied phase");
            helper.assertTrue(restarted.clear() && !Files.exists(path), "Normal close did not remove marker");
            try (var history = Files.list(temp)) {
                helper.assertTrue(history.anyMatch(saved -> saved.getFileName().toString().startsWith("pending.reviewed-")),
                        "Review lost the transaction evidence");
            }
        } finally {
            try (var files = Files.list(temp)) { for (var saved : files.toList()) Files.deleteIfExists(saved); }
            Files.deleteIfExists(temp);
        }
        var pool = new CraftReservations();
        var key = new CraftReservations.Key(UUID.randomUUID(), 0);
        var different = new CraftReservations.Key(key.binding(), 1);
        try (var claim = pool.reserve(List.of(key))) {
            helper.assertTrue(pool.reserve(List.of(different, key)) == null && !pool.holds(different), "Partial reservation leaked");
        }
        try (var again = pool.reserve(List.of(key, different))) {
            helper.assertTrue(again != null, "Reservation not released");
        }
        helper.succeed();
    }

    /** 在真实木桶写入之后让日志路径不可用，验证不回执成功，并检查首段、轮换段和重启。 */
    @GameTest(template = "warehouse_empty", templateNamespace = NAMESPACE)
    public static void resultFailureAndRotation(GameTestHelper helper) throws java.io.IOException {
        var temp=Files.createTempDirectory("xg-journal-test");
        try {
            var owner=wearer(helper,1);
            var network=WarehouseStore.of(owner).defaultNetwork(owner);
            var a=barrel(helper,owner,network,new BlockPos(1,1,1)).container();
            var b=barrel(helper,owner,network,new BlockPos(2,1,1)).container();
            var src=new InventoryTransaction.Slot(new TestStock(a,false),0);
            var dst=new InventoryTransaction.Slot(new TestStock(b,false),0);
            var sample=new ItemStack(Items.OAK_PLANKS,32);
            a.setItem(0,sample.copy());
            var file=temp.resolve("pending");
            var state=new WarehouseRecovery.State(file);
            var journal=state.journal(helper.getLevel().registryAccess(),"result failure");
            var fault=new InventoryTransaction.Journal() {
                public boolean prepare(List<InventoryTransaction.Snapshot> edits) { return journal.prepare(edits); }
                public boolean outcome(boolean applied,boolean rollback) {
                    try {
                        if (applied) {
                            helper.assertTrue(dst.get().getCount()==4,"Failure injected too early");
                            Files.move(file,temp.resolve("backup"));
                            Files.createDirectory(file);
                        }
                    } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
                    return journal.outcome(applied,rollback);
                }
            };
            int moved=InventoryTransaction.move(List.of(src),List.of(dst),sample,4,()->true,fault,state::failed);
            helper.assertTrue(moved==0 && state.blocked() && src.get().getCount()==32 && dst.get().isEmpty(),
                    "Failed outcome acknowledged, unlocked, or mutated inventory");
            Files.delete(file);
            Files.move(temp.resolve("backup"),file);
            var interrupted=new WarehouseRecovery.State(file);
            helper.assertTrue(interrupted.blocked() && interrupted.acknowledge(),"READY without result must be reviewed");
            var active=new WarehouseRecovery.State(file,1024);
            for (int i=0;i<12;i++) {
                var recorder=active.journal(helper.getLevel().registryAccess(),"rotate "+i);
                helper.assertTrue(InventoryTransaction.move(List.of(src),List.of(dst),sample,1,()->true,recorder,active::failed)==1,
                        "Rotation interrupted a transfer");
            }
            helper.assertTrue(Files.exists(temp.resolve("pending.part-00000001")),"Journal did not rotate");
            var again=new WarehouseRecovery.State(file);
            helper.assertTrue(again.blocked() && new WarehouseRecovery.State(file).blocked()
                    && src.get().getCount()==20 && dst.get().getCount()==12,"Repeat recovery replayed stock");
            helper.assertTrue(again.acknowledge() && !new WarehouseRecovery.State(file).blocked(),"Review missed segments");
        } finally {
            try (var paths=Files.list(temp)) { for (var path:paths.toList()) Files.deleteIfExists(path); }
            Files.deleteIfExists(temp);
        }
        helper.succeed();
    }

    @GameTest(template = "warehouse_empty", templateNamespace = NAMESPACE)
    public static void scopedInterruptedJournal(GameTestHelper helper) throws java.io.IOException {
        var temp=Files.createTempDirectory("xg-journal-scope");
        try {
            var a=UUID.randomUUID();
            var b=UUID.randomUUID();
            var first=UUID.randomUUID();
            var second=UUID.randomUUID();
            String left="binding "+UUID.randomUUID()+" minecraft:overworld 1 minecraft:chest:54|"+first+"|2|"+second;
            String right="binding "+UUID.randomUUID()+" minecraft:overworld 2 minecraft:chest:27|"+UUID.randomUUID()+"|";
            String free="binding "+UUID.randomUUID()+" minecraft:overworld 3 minecraft:barrel:27|"+UUID.randomUUID()+"|";
            var marker=temp.resolve("pending");
            var initial=new WarehouseRecovery.State(marker,1024);
            var registries=helper.getLevel().registryAccess();
            var before=new ItemStack(Items.STICK,2);
            var after=new ItemStack(Items.STICK,1);
            var journal=initial.journal(registries,"withdraw "+a+" "+UUID.randomUUID());
            helper.assertTrue(journal.prepare(List.of(new InventoryTransaction.Snapshot(left,0,before,after))),
                    "Fixture failed to write a READY intent");
            // 不调用 outcome，模拟进程未记录结果即结束。
            var restarted=new WarehouseRecovery.State(marker);
            helper.assertTrue(!restarted.blocked() && restarted.needsReview() && restarted.playerBlocked(a) &&
                    !restarted.playerBlocked(b) && restarted.stockBlocked(left) && restarted.stockBlocked(right) &&
                    !restarted.stockBlocked(free), "Crash did not isolate only affected stock and double chest partner");
            var again=new WarehouseRecovery.State(marker);
            helper.assertTrue(again.playerBlocked(a) && !again.playerBlocked(b) && again.stockBlocked(right),
                    "Restart lost quarantine");
            var safe=again.journal(registries,"sort "+b+" safe");
            helper.assertTrue(safe.prepare(List.of(new InventoryTransaction.Snapshot(free,0,before,after)))
                    && safe.outcome(true,false), "Unrelated stock transaction rejected");
            helper.assertTrue(!again.journal(registries,"sort "+b+" shared")
                    .prepare(List.of(new InventoryTransaction.Snapshot(right,0,before,after))),"Aliased stock was writable");
            helper.assertTrue(again.acknowledge() && Files.exists(marker) && !again.needsReview(),
                    "Acknowledging old quarantine discarded active journal");
            helper.assertTrue(again.clear(),"Could not archive new normal run");
            helper.assertTrue(!new WarehouseRecovery.State(marker).needsReview(),"Cleared scope was reintroduced");
        } finally {
            try (var files=Files.list(temp)) { for (var file:files.toList()) Files.deleteIfExists(file); }
            Files.deleteIfExists(temp);
        }
        helper.succeed();
    }

    @GameTest(template = "warehouse_empty", templateNamespace = NAMESPACE)
    public static void logisticsMigrationAndTechProfiles(GameTestHelper helper) {
        helper.assertTrue(WarehouseAutomation.serviceInterval(100,0)==100
                && WarehouseAutomation.serviceInterval(100,4)==60
                && WarehouseAutomation.serviceInterval(40,4)==20,"Logistics cadence invalid");
        var owner = UUID.randomUUID();
        var legacy = new net.minecraft.nbt.CompoundTag();
        legacy.putInt("version", 1);
        var list = new net.minecraft.nbt.ListTag();
        var row = new net.minecraft.nbt.CompoundTag();
        row.putUUID("id", owner);
        row.putBoolean("auto_deposit", true);
        row.putBoolean("auto_sort", true);
        list.add(row);
        legacy.put("players", list);
        var settings = WarehouseSettings.load(legacy, helper.getLevel().registryAccess());
        var player = settings.player(owner);
        helper.assertTrue(player.autoDeposit() && !player.autoSort(), "Legacy intent not preserved or unused sort migrated enabled");
        var key = ResourceLocation.withDefaultNamespace("cobblestone");
        player.logistics.filter(key, true, true);
        player.logistics.source = UUID.randomUUID();
        var saved = WarehouseSettings.load(settings.save(new net.minecraft.nbt.CompoundTag(), helper.getLevel().registryAccess()),
                helper.getLevel().registryAccess()).player(owner);
        helper.assertTrue(saved.logistics.accepts(key) && !saved.logistics.accepts(ResourceLocation.withDefaultNamespace("iron_ingot"))
                && saved.logistics.source.equals(player.logistics.source), "Logistics v2 policy did not round-trip");
        var zero = new SurveyProfile(0);
        var enhanced = new SurveyProfile(5);
        helper.assertTrue(zero.radius(false) == 24 && zero.columns(true, true) == 43
                && enhanced.radius(true) > zero.radius(true) && enhanced.showsTerrainDetails()
                && enhanced.markerInterval(true) == zero.markerInterval(true)
                && zero.sampleInterval(5)==5 && enhanced.sampleInterval(5)==3
                && enhanced.sampleInterval(2)==2
                && WarehouseAutomation.budget(5, 5) > WarehouseAutomation.budget(0, 5), "Technology profiles regressed");
        helper.succeed();
    }

    @GameTest(template = "warehouse_empty", templateNamespace = NAMESPACE)
    public static void snapshotGroupsComponentsAndChecksNetworkScope(GameTestHelper helper) {
        var received = new java.util.concurrent.atomic.AtomicReference<WarehouseNetwork.Snapshot>();
        var owner = wearer(helper, 1, received::set);
        var store = WarehouseStore.of(owner);
        var personal = store.defaultNetwork(owner);
        var privateNetwork = store.create(owner, "Snapshot sorting fixture", "storage.arglasses.general");
        var first = barrel(helper, owner, personal, new BlockPos(1, 1, 1));
        var second = barrel(helper, owner, privateNetwork, new BlockPos(2, 1, 1));
        var stone = new ItemStack(Items.COBBLESTONE, 2);
        first.container.setItem(0, stone);
        first.container.setItem(1, stone.copyWithCount(5));
        second.container.setItem(0, stone.copyWithCount(12));
        var modified = stone.copyWithCount(3);
        modified.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("Fixture"));
        second.container.setItem(1, modified);

        send(owner, WarehouseNetwork.Action.OPEN, "", "");
        var all = received.get();
        helper.assertTrue(all.containersOnline() == 2 && all.slots() == 54 && all.used() == 4
                && all.items().size() == 2, "Snapshot lost online, occupied or distinct totals");
        var normal = all.items().stream().filter(item -> !item.stack().has(net.minecraft.core.component.DataComponents.CUSTOM_NAME))
                .findFirst().orElseThrow();
        helper.assertTrue(normal.count() == 19 && normal.sources().size() == 2
                && normal.sources().stream().anyMatch(source -> source.container().equals(first.binding.id().toString()) && source.count() == 7),
                "Same item and components did not merge with exact source count");
        send(owner, WarehouseNetwork.Action.OPEN, personal.id().toString(), "");
        var scoped = received.get();
        helper.assertTrue(scoped.containersTotal() == 1 && scoped.used() == 2 && scoped.items().size() == 1
                && scoped.items().getFirst().count() == 7, "Selected network leaked other stock");
        helper.assertTrue(scoped.networks().stream().anyMatch(net -> net.id().equals(privateNetwork.id().toString())
                && net.online() == 1 && net.items() == 0), "Unselected connection summary was lost");

        helper.setBlock(new BlockPos(1, 1, 1), Blocks.AIR);
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.BARREL);
        send(owner, WarehouseNetwork.Action.OPEN, personal.id().toString(), "");
        var replacement = received.get();
        helper.assertTrue(replacement.items().isEmpty() && replacement.containersOnline() == 0
                && replacement.containers().getFirst().link() == WarehouseNetwork.Link.IDENTITY_CHANGED,
                "Replacement barrel bypassed the original identity");
        helper.succeed();
    }

    private static ServerPlayer wearer(GameTestHelper helper, int x) {
        return wearer(helper, x, ignored -> {});
    }

    private static ServerPlayer wearer(GameTestHelper helper, int x,
                                      java.util.function.Consumer<WarehouseNetwork.Snapshot> receive) {
        var level = helper.getLevel();
        var profile = new com.mojang.authlib.GameProfile(UUID.randomUUID(), "XGStorageGameTest");
        var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        // GameTest 的原版模拟登录没有 NeoForge 通道。留在真实服务端，只替换出站网络。
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new net.minecraft.server.network.ServerGamePacketListenerImpl(level.getServer(), connection, player, cookie) {
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet,
                                       net.minecraft.network.PacketSendListener listener) {
                if (packet instanceof net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket custom
                        && custom.payload() instanceof WarehouseNetwork.Snapshot snapshot) {
                    var bytes = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), level.registryAccess());
                    try {
                        WarehouseNetwork.Snapshot.CODEC.encode(bytes, snapshot);
                        var decoded = WarehouseNetwork.Snapshot.CODEC.decode(bytes);
                        helper.assertTrue(decoded.revision() == snapshot.revision() && !bytes.isReadable()
                                && decoded.automation().equals(snapshot.automation()), "Snapshot codec did not round-trip");
                        receive.accept(decoded);
                    } finally {
                        bytes.release();
                    }
                }
            }
        };
        var position = helper.absolutePos(new BlockPos(x, 1, 2));
        player.setPos(position.getX() + .5, position.getY(), position.getZ() + .5);
        player.setData(Equipment.WORN, Equipment.stack(GlassesKind.LEFT));
        return player;
    }

    private static void send(ServerPlayer player, WarehouseNetwork.Action action, String network, String text) {
        WarehouseService.handle(player, new WarehouseNetwork.Request(action, network, 0, ItemStack.EMPTY, 0, text));
    }

    private static Bound barrel(GameTestHelper helper, ServerPlayer owner, WarehouseStore.Network network, BlockPos relative) {
        helper.setBlock(relative, Blocks.BARREL);
        var pos = helper.absolutePos(relative);
        var view = ContainerIdentity.view(helper.getLevel(), pos);
        var binding = WarehouseStore.of(owner).bind(owner, network, helper.getLevel().dimension(), pos, null,
                "block.minecraft.barrel", "storage.arglasses.general", 50, true, true, view.fingerprint(true));
        helper.assertTrue(binding != null, "Barrel could not be bound");
        return new Bound(binding, view.container());
    }

    private record Bound(WarehouseStore.Binding binding, Container container) {}

    private record TestStock(Container container, boolean rejectWrites) implements InventoryTransaction.Stock {
        public int slots() { return container.getContainerSize(); }
        public ItemStack get(int index) { return container.getItem(index); }
        public int room(int index, ItemStack stack) { return stack.getMaxStackSize() - get(index).getCount(); }
        public void set(int index, ItemStack stack) {
            if (rejectWrites && !stack.isEmpty()) throw new IllegalStateException("Deliberately reject GameTest destination write");
            container.setItem(index, stack);
        }
    }
}
