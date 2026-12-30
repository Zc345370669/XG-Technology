package dev.arglasses.ui;

import dev.arglasses.ARGlasses;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.equipment.GlassesKind;
import dev.arglasses.projection.HudStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * 仅用于本地开发验收的自动截图夹具，默认不运行。
 *
 * <p>启动参数 `-Darglasses.capture=true` 时，依次给玩家装备眼镜、切换两套 HUD、
 * 打开全息背包预览、进入仓储标签并保存真实 framebuffer 截图。正常发行启动
 * 没有该属性，不会改变任何游戏行为。</p>
 */
@EventBusSubscriber(modid = ARGlasses.ID, value = Dist.CLIENT)
public final class DevCapture {
    private static int state;
    private static int delay;
    private static boolean done;
    private static boolean keys() { return Boolean.getBoolean("arglasses.captureKeys"); }
    private static long keyUntil;
    private static void awaitKey(String name) {
        com.mojang.logging.LogUtils.getLogger().info("KEY_QA ready {}",name);
        keyUntil=net.minecraft.Util.getMillis()+16000;
    }
    private static boolean awaitFrame() {
        if (net.minecraft.Util.getMillis()>keyUntil) throw new IllegalStateException("KEY_QA timed out");
        return true;
    }
    private static boolean continuation() { return Boolean.getBoolean("arglasses.continuationQa"); }
    private static ServerPlayer serverPlayer(Minecraft mc) {
        return mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
    }
    private static int originalCobblestone, originalPlayerCobblestone;
    private static BlockPos qaChestBase;
    private static net.minecraft.world.phys.Vec3 beforeWalk;
    private static float beforeLook;
    private static java.util.List<dev.arglasses.ui.backpack.BackpackLayout.Point> panelPositions;
    private DevCapture() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (done || !Boolean.getBoolean("arglasses.capture")) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null) return;
        if (state == 0) {
            ServerPlayer server = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
            if (server == null) return;
            server.server.execute(() -> {
                Equipment.setWorn(server, Equipment.stack(GlassesKind.LEFT));
                if (continuation()) server.setInvulnerable(true);
            });
            state = 1;
            delay = 50;
            return;
        }
        if (delay-- > 0) return;
        switch (state) {
            case 1 -> {
                ClientEvents.projection().hudStyle = HudStyle.PURE;
                grab(mc, "xg-hud-pure");
                state = 2;
                delay = 25;
            }
            case 2 -> {
                ClientEvents.projection().hudStyle = HudStyle.ARMOR;
                grab(mc, "xg-hud-armor");
                state = continuation()?20:3;
                delay = 25;
            }
            case 20 -> {
                var config=ClientEvents.projection();
                config.scanCooldown=20;
                if (keys()) awaitKey("V-short");
                else if (dev.arglasses.scan.Targets.start(mc,config,false)!=dev.arglasses.scan.Targets.Start.STARTED)
                    throw new IllegalStateException("PULSE_QA range request not sent");
                state=21;
                delay=12;
            }
            case 21 -> {
                var wave=dev.arglasses.scan.Targets.sweep();
                if (keys() && (wave==null || wave.currentRadius()<6) && awaitFrame()) return;
                if (wave==null) throw new IllegalStateException("PULSE_QA range sweep missing");
                grab(mc,"pulse-range-lv0");
                mc.player.setXRot(32);
                state=22;
                delay=138;
            }
            case 22 -> {
                if (keys()) awaitKey("V-long");
                else if (dev.arglasses.scan.Targets.start(mc,ClientEvents.projection(),true)!=dev.arglasses.scan.Targets.Start.STARTED)
                    throw new IllegalStateException("PULSE_QA aimed request not sent");
                state=23;
                delay=12;
            }
            case 23 -> {
                var wave=dev.arglasses.scan.Targets.sweep();
                boolean aimed=wave!=null && wave.origin.distanceToSqr(mc.player.position())>=2;
                if (keys() && (!aimed || wave.currentRadius()<6) && awaitFrame()) return;
                if (!aimed) throw new IllegalStateException("PULSE_QA directed sweep missing");
                grab(mc,"pulse-directed-lv0");
                mc.player.setXRot(0);
                state=3;
                delay=10;
            }
            case 3 -> {
                ServerPlayer server = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
                if (server != null) server.server.execute(() -> setupChests(server));
                state = 30;
                delay = 20;
            }
            case 30 -> {
                ServerPlayer server = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
                if (server != null) server.server.execute(() -> {
                    bindChests(server);
                    if (Boolean.getBoolean("arglasses.warehouseQa")) verifyWarehouse(server);
                    if (Boolean.getBoolean("arglasses.gravityQa")) verifyProjectileGravity(server);
                });
                state = 31;
                delay = 30;
            }
            case 31 -> {
                SpaceBackpack.toggle(mc);
                state = 4;
                delay = 45;
            }
            case 4 -> {
                grab(mc, "xg-backpack-preview");
                if (SpaceBackpack.active()) SpaceBackpack.toggle(mc);
                state = 5;
                delay = 25;
            }
            case 5 -> {
                ServerPlayer server = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
                if (server != null) server.server.execute(() -> {
                    if (continuation()) verifyTechnology(server);
                    server.giveExperienceLevels(5);
                    var module = dev.arglasses.core.smart.PlayerTech.Module.STORAGE;
                    int current = dev.arglasses.core.smart.PlayerTech.level(server, module);
                    int before = server.experienceLevel;
                    var tech = dev.arglasses.core.smart.PlayerTech.Action.QUERY;
                    dev.arglasses.core.smart.PlayerTech.apply(server, tech, -1, 0);
                    long version = dev.arglasses.core.smart.PlayerTech.revision(server);
                    var upgrade = dev.arglasses.core.smart.PlayerTech.Action.UPGRADE;
                    int result = dev.arglasses.core.smart.PlayerTech.apply(server, upgrade, module.ordinal(), version);
                    if (Boolean.getBoolean("arglasses.warehouseQa")) {
                        check(result == 5 && server.experienceLevel == before
                                && dev.arglasses.core.smart.PlayerTech.level(server, module) == current + 1,
                                "technology purchase left vanilla experience untouched");
                        check(dev.arglasses.core.smart.PlayerTech.apply(server, upgrade, module.ordinal(), version) == 2
                                && server.experienceLevel == before, "stale technology request consumed nothing");
                        dev.arglasses.core.smart.PlayerTech.sync(server, 0);
                    }
                });
                mc.setScreen(new TechTerminal());
                state = 6;
                delay = 50;
            }
            case 6 -> {
                grab(mc, "xg-tech");
                state = 7;
                delay = 25;
            }
            case 7 -> {
                mc.setScreen(new dev.arglasses.reconbird.client.HologramMapScreen(
                        dev.arglasses.reconbird.client.HologramMapScreen.Command.OPEN));
                state = 8;
                delay = 100;
            }
            case 8 -> {
                grab(mc, "xg-map");
                mc.setScreen(null);
                if (continuation()) {
                    var server=serverPlayer(mc);
                    server.server.execute(() -> dev.arglasses.core.smart.PlayerTech.apply(server,
                            dev.arglasses.core.smart.PlayerTech.Action.RESET,-1,dev.arglasses.core.smart.PlayerTech.revision(server)));
                }
                state = keys()?32:9;
                delay = 20;
            }
            case 32 -> {
                awaitKey("G");
                state=33;
                delay=10;
            }
            case 33 -> {
                if (!(mc.screen instanceof RadialMenu) && awaitFrame()) return;
                grab(mc,"radial-g");
                awaitKey("G-tech");
                state=34;
                delay=10;
            }
            case 34 -> {
                if (!(mc.screen instanceof TechTerminal) && awaitFrame()) return;
                com.mojang.logging.LogUtils.getLogger().info("KEY_QA G directly entered TechTerminal");
                mc.setScreen(null);
                state=9;
                delay=18;
            }
            case 9 -> {
                mc.player.setYRot(0);
                mc.player.setXRot(8);
                if (keys()) awaitKey("E");
                else if (continuation()) {
                    mc.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                } else {
                    SpaceBackpack.requestCraft(mc);
                }
                if (keys() || continuation()) state=90;
                else state=10;
                delay = 24;
            }
            case 90 -> {
                if (mc.screen != null || !SpaceBackpack.observing()) {
                    if (keys() && awaitFrame()) return;
                    throw new IllegalStateException("BACKPACK_QA no immersive observation after E");
                }
                grab(mc, "e-observe-before");
                beforeWalk = mc.player.position();
                beforeLook = mc.player.getYRot();
                if (keys()) awaitKey("E-walk");
                else SpaceBackpack.requestCraft(mc);
                state = keys() ? 91 : 10;
                delay = 14;
            }
            case 91 -> {
                if (mc.screen != null || !SpaceBackpack.observing()) throw new IllegalStateException("BACKPACK_QA observation released world input");
                double travelled = mc.player.position().distanceTo(beforeWalk);
                if (travelled < 1 && awaitFrame()) return;
                com.mojang.logging.LogUtils.getLogger().info("BACKPACK_QA world movement while E active: distance={} noScreen=true", travelled);
                grab(mc, "e-observe-after-walk");
                beforeLook = mc.player.getYRot();
                awaitKey("E-look");
                state = 95;
                delay = 10;
            }
            case 95 -> {
                if (mc.screen != null || !SpaceBackpack.observing()) throw new IllegalStateException("BACKPACK_QA lost observation when looking");
                float yaw = Math.abs(net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot() - beforeLook));
                if (yaw < 5 && awaitFrame()) return;
                com.mojang.logging.LogUtils.getLogger().info("BACKPACK_QA camera control while E active: yaw={} noScreen=true", yaw);
                grab(mc, "e-observe-after-look");
                awaitKey("Alt-open-bag");
                state = 10;
                delay = 12;
            }
            case 10 -> {
                // 服务端菜单可能因集成服务端卡顿晚到；只在真实 BackpackScreen 到达后截图。
                if (mc.screen instanceof BackpackScreen bag) {
                    if (continuation()) {
                        if (bag.getMenu().getGridWidth()!=3 ||
                                dev.arglasses.core.smart.PlayerTech.level(mc.player,dev.arglasses.core.smart.PlayerTech.Module.STORAGE)!=0)
                            throw new IllegalStateException("CRAFT_QA expected 3×3 at Lv.0");
                        ClientEvents.projection().hudStyle=HudStyle.PURE;
                        grab(mc,"personal-pure-material");
                        ServerPlayer actor=serverPlayer(mc);
                        actor.server.execute(() -> {
                            if (actor.containerMenu instanceof dev.arglasses.storage.BackpackMenu menu) {
                                menu.getSlot(menu.craftSlot(4)).set(new ItemStack(Items.OAK_LOG));
                                menu.broadcastChanges();
                            }
                        });
                        state=24;
                        delay=0;
                    } else {
                        bag.warehouse().show();
                        state=11;
                        delay=80;
                    }
                } else {
                    if (keys()) awaitFrame();
                    delay = 10;
                }
            }
            case 24 -> {
                if (mc.screen instanceof BackpackScreen bag && bag.captureCraftTurn()>.12f && bag.captureCraftTurn()<.9f) {
                    grab(mc,"craft-cube-rotation");
                    state=25;
                    delay=12;
                } else if (mc.screen instanceof BackpackScreen bag && bag.captureCraftTurn()>=.99f) {
                    state=25;
                    delay=4;
                }
            }
            case 25 -> {
                if (!(mc.screen instanceof BackpackScreen bag)) throw new IllegalStateException("CRAFT_QA menu closed");
                if (!bag.getMenu().getSlot(0).getItem().is(Items.OAK_PLANKS)) throw new IllegalStateException("CRAFT_QA result unexpected");
                grab(mc,"craft-cube-result");
                if (!bag.captureTakeCraftResult()) throw new IllegalStateException("CRAFT_QA projected result hit failed");
                state=26;
                delay=22;
            }
            case 26 -> {
                if (!(mc.screen instanceof BackpackScreen bag) || bag.captureCraftTurn()>.01f
                        || bag.getMenu().getSlot(0).hasItem())
                    throw new IllegalStateException("CRAFT_QA result did not return to material side");
                if (mc.player.getInventory().countItem(Items.OAK_PLANKS)!=4)
                    throw new IllegalStateException("CRAFT_QA expected four actual planks");
                com.mojang.logging.LogUtils.getLogger().info("CRAFT_QA Lv.0 3x3, real recipe, projected result hit, 4 output and return to materials passed");
                grab(mc,"craft-cube-return");
                ClientEvents.projection().hudStyle=HudStyle.ARMOR;
                panelPositions = bag.captureCompanionPanels();
                if (keys()) {
                    var center = bag.captureStorageTab();
                    var window = mc.getWindow();
                    int x = (int)(center.x() * window.getScreenWidth() / window.getGuiScaledWidth());
                    int y = (int)(center.y() * window.getScreenHeight() / window.getGuiScaledHeight());
                    com.mojang.logging.LogUtils.getLogger().info("KEY_QA storage click {} {}", x, y);
                    awaitKey("warehouse-local-tab");
                } else bag.warehouse().show();
                state=92;
                delay=25;
            }
            case 92 -> {
                var bag = (BackpackScreen)mc.screen;
                if (!bag.warehouse().open() && keys() && awaitFrame()) return;
                if (!panelPositions.equals(bag.captureCompanionPanels()))
                    throw new IllegalStateException("BACKPACK_QA equipment/craft/avatar moved after switching local tab");
                com.mojang.logging.LogUtils.getLogger().info("BACKPACK_QA local warehouse tab preserved three companion panel projections");
                grab(mc,"e-local-warehouse");
                bag.warehouse().show(dev.arglasses.warehouse.client.WarehousePanel.Page.NETWORK);
                state=27;
                delay=25;
            }
            case 27 -> {
                if (!(mc.screen instanceof BackpackScreen bag)) throw new IllegalStateException("WAREHOUSE_QA unified screen closed");
                grab(mc,"storage-network-armor");
                bag.warehouse().show(dev.arglasses.warehouse.client.WarehousePanel.Page.AUTOMATION);
                state=28;
                delay=20;
            }
            case 28 -> {
                if (!(mc.screen instanceof BackpackScreen bag)) throw new IllegalStateException("WAREHOUSE_QA unified screen closed");
                grab(mc,"storage-automation-armor");
                bag.warehouse().show();
                ClientEvents.projection().skinChoice(HudStyle.Part.STORAGE,HudStyle.Choice.PURE);
                state=11;
                delay=20;
            }
            case 11 -> {
                grab(mc, "xg-storage");
                state = 12;
                delay = 40;
            }
            case 12 -> {
                if (Boolean.getBoolean("arglasses.warehouseQa") && mc.screen instanceof BackpackScreen bag) {
                    bag.warehouse().replayWithdrawalInCapture(new ItemStack(Items.COBBLESTONE), 16);
                    state = 13;
                    delay = 60;
                    return;
                }
                ServerPlayer server = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
                if (server != null) server.server.execute(() -> {
                    var network = dev.arglasses.warehouse.WarehouseStore.of(server).defaultNetwork(server);
                    dev.arglasses.warehouse.WarehouseService.handle(server,
                            new dev.arglasses.warehouse.WarehouseNetwork.Request(
                                    dev.arglasses.warehouse.WarehouseNetwork.Action.WITHDRAW, network.id().toString(),
                                    0, new ItemStack(Items.COBBLESTONE), 16, ""));
                });
                state = 13;
                delay = 60;
            }
            case 13 -> {
                grab(mc, "xg-storage-withdraw");
                ServerPlayer server = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
                if (server != null) server.server.execute(() -> {
                    var network = dev.arglasses.warehouse.WarehouseStore.of(server).defaultNetwork(server);
                    if (Boolean.getBoolean("arglasses.warehouseQa")) {
                        var chest = (ChestBlockEntity)server.serverLevel().getBlockEntity(qaChestBase);
                        check(chest.getItem(0).getCount() == originalCobblestone - 16
                                && countCobblestone(server) == originalPlayerCobblestone + 16,
                                "duplicate payload moved exactly one batch");
                    }
                    dev.arglasses.warehouse.WarehouseService.handle(server,
                            new dev.arglasses.warehouse.WarehouseNetwork.Request(
                                    dev.arglasses.warehouse.WarehouseNetwork.Action.DEPOSIT, network.id().toString(),
                                    0, new ItemStack(Items.COBBLESTONE), 16, ""));
                });
                state = 14;
                delay = 60;
            }
            case 14 -> {
                grab(mc, "xg-storage-deposit");
                if (keys()) awaitKey("Alt-return-observation");
                state = keys() ? 93 : 15;
                delay = 14;
            }
            case 93 -> {
                if ((mc.screen != null || !SpaceBackpack.observing()) && awaitFrame()) return;
                grab(mc, "e-alt-return-to-world");
                com.mojang.logging.LogUtils.getLogger().info("BACKPACK_QA Alt returned warehouse to world observation");
                awaitKey("E-close");
                state=94;
                delay=10;
            }
            case 94 -> {
                if ((mc.screen!=null || SpaceBackpack.active()) && awaitFrame()) return;
                com.mojang.logging.LogUtils.getLogger().info("BACKPACK_QA E closed observation without opening vanilla inventory");
                state = 15;
            }
            default -> {
                done = true;
                mc.stop();
            }
        }
    }

    private static void verifyTechnology(ServerPlayer server) {
        var upgrade=dev.arglasses.core.smart.PlayerTech.Action.UPGRADE;
        var downgrade=dev.arglasses.core.smart.PlayerTech.Action.DOWNGRADE;
        var reset=dev.arglasses.core.smart.PlayerTech.Action.RESET;
        var query=dev.arglasses.core.smart.PlayerTech.Action.QUERY;
        int storage=dev.arglasses.core.smart.PlayerTech.Module.STORAGE.ordinal();
        server.giveExperienceLevels(4);
        dev.arglasses.core.smart.PlayerTech.apply(server,query,-1,0);
        var snapshot=dev.arglasses.core.smart.PlayerTech.snapshot(server,0);
        if (snapshot.total()!=4 || snapshot.available()!=4) throw new IllegalStateException("TP_QA historical grant failed");
        long revision=snapshot.revision();
        if (dev.arglasses.core.smart.PlayerTech.apply(server,upgrade,storage,revision)!=5 || server.experienceLevel!=4)
            throw new IllegalStateException("TP_QA upgrade changed XP");
        if (dev.arglasses.core.smart.PlayerTech.apply(server,upgrade,storage,revision)!=2)
            throw new IllegalStateException("TP_QA replay changed state");
        var saved=dev.arglasses.storage.Storage.insert(server,0,new ItemStack(Items.STICK),false);
        if (!saved.isEmpty() || dev.arglasses.core.smart.PlayerTech.apply(server,reset,-1,
                dev.arglasses.core.smart.PlayerTech.revision(server))!=6)
            throw new IllegalStateException("TP_QA occupied shrink was allowed");
        if (!dev.arglasses.storage.Storage.extract(server,0,1,false).is(Items.STICK)
                || dev.arglasses.core.smart.PlayerTech.apply(server,downgrade,storage,dev.arglasses.core.smart.PlayerTech.revision(server))!=5
                || dev.arglasses.core.smart.PlayerTech.snapshot(server,0).available()!=4)
            throw new IllegalStateException("TP_QA downgrade failed");
        server.giveExperienceLevels(-2);
        dev.arglasses.core.smart.PlayerTech.apply(server,query,-1,0);
        server.giveExperienceLevels(2);
        dev.arglasses.core.smart.PlayerTech.apply(server,query,-1,0);
        if (dev.arglasses.core.smart.PlayerTech.snapshot(server,0).total()!=4)
            throw new IllegalStateException("TP_QA repeated XP credited");
        server.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        server.giveExperienceLevels(2);
        if (dev.arglasses.core.smart.PlayerTech.apply(server,dev.arglasses.core.smart.PlayerTech.Action.MAX_CREATIVE,-1,
                dev.arglasses.core.smart.PlayerTech.revision(server))!=2)
            throw new IllegalStateException("TP_QA creative stale revision passed");
        if (dev.arglasses.core.smart.PlayerTech.apply(server,dev.arglasses.core.smart.PlayerTech.Action.MAX_CREATIVE,-1,
                dev.arglasses.core.smart.PlayerTech.revision(server))!=5 || dev.arglasses.storage.Storage.accessible(server)!=5)
            throw new IllegalStateException("TP_QA creative max failed");
        server.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        var survival=dev.arglasses.core.smart.PlayerTech.snapshot(server,0);
        if (survival.available()!=4 || survival.allocated()!=0 || dev.arglasses.storage.Storage.accessible(server)!=0)
            throw new IllegalStateException("TP_QA creative progression leaked to survival");
        com.mojang.logging.LogUtils.getLogger().info("TP_QA XP high-water, no XP spend, occupied rollback, refund, replay and creative isolation passed");
    }

    private static void setupChests(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        var road = player.blockPosition().below();
        for (int z = 0; z < 42; z++) {
            for (int x = -2; x <= 2; x++) {
                var pos = road.offset(x, 0, z);
                if (level.hasChunkAt(pos))
                    level.setBlockAndUpdate(pos, (x == 0 && z % 5 == 0 ? Blocks.LIGHT_BLUE_WOOL : Blocks.SMOOTH_STONE).defaultBlockState());
            }
        }
        BlockPos base = qaChestBase = player.blockPosition().offset(3, 0, 0);
        for (int i = 0; i < 2; i++) {
            BlockPos pos = base.offset(i * 2, 0, 0);
            level.setBlockAndUpdate(pos, Blocks.CHEST.defaultBlockState());
            if (level.getBlockEntity(pos) instanceof ChestBlockEntity chest) {
                if (i == 0) {
                    chest.setItem(0, new ItemStack(Items.COBBLESTONE, 64));
                    chest.setItem(1, new ItemStack(Items.OAK_PLANKS, 64));
                    chest.setItem(2, new ItemStack(Items.TORCH, 64));
                    chest.setItem(3, new ItemStack(Items.IRON_INGOT, 48));
                } else {
                    chest.setItem(0, new ItemStack(Items.DIAMOND, 32));
                    chest.setItem(1, new ItemStack(Items.GOLDEN_APPLE, 16));
                    chest.setItem(2, new ItemStack(Items.ARROW, 64));
                }
                chest.setChanged();
            }
        }
    }

    private static void bindChests(ServerPlayer player) {
        BlockPos base = qaChestBase;
        for (int i = 0; i < 2; i++) {
            BlockPos pos = base.offset(i * 2, 0, 0);
            dev.arglasses.warehouse.WarehouseService.handle(player,
                    new dev.arglasses.warehouse.WarehouseNetwork.Request(
                            dev.arglasses.warehouse.WarehouseNetwork.Action.BIND, "", pos.asLong(),
                            ItemStack.EMPTY, 0, ""));
        }
    }

    /** 仅在隔离的实机测试存档使用原版容器。通过服务端库存读取验证写入前后差量。 */
    private static void verifyWarehouse(ServerPlayer player) {
        var level = player.serverLevel();
        var store = dev.arglasses.warehouse.WarehouseStore.of(player);
        var network = store.defaultNetwork(player);
        BlockPos target = qaChestBase;
        var chest = (ChestBlockEntity) level.getBlockEntity(target);
        int original = chest.getItem(0).getCount();
        int playerBefore = countCobblestone(player);
        originalCobblestone = original;
        originalPlayerCobblestone = playerBefore;
        requestInventory(player, network.id().toString(), dev.arglasses.warehouse.WarehouseNetwork.Action.WITHDRAW);
        check(original == chest.getItem(0).getCount() + 16 && countCobblestone(player) == playerBefore + 16,
                "withdraw moved exactly 16 from a vanilla chest");
        requestInventory(player, network.id().toString(), dev.arglasses.warehouse.WarehouseNetwork.Action.DEPOSIT);
        check(chest.getItem(0).getCount() == original && countCobblestone(player) == playerBefore,
                "deposit restored original totals");

        var previous = player.position();
        int range = dev.arglasses.warehouse.WarehouseService.range(player);
        player.teleportTo(previous.x - range - 4, previous.y, previous.z);
        check(level.hasChunkAt(target), "range fixture kept the original chest chunk loaded");
        requestInventory(player, network.id().toString(), dev.arglasses.warehouse.WarehouseNetwork.Action.WITHDRAW);
        check(chest.getItem(0).getCount() == original && countCobblestone(player) == playerBefore,
                "out-of-range withdrawal rejected while the chest remained loaded");
        player.teleportTo(previous.x, previous.y, previous.z);

        // 在实际旧坐标换成同类原版箱子，保留原绑定再尝试一次取出。
        chest.clearContent();
        level.setBlockAndUpdate(target, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(target, Blocks.CHEST.defaultBlockState());
        var replacement = (ChestBlockEntity) level.getBlockEntity(target);
        replacement.setItem(0, new ItemStack(Items.COBBLESTONE, original));
        requestInventory(player, network.id().toString(), dev.arglasses.warehouse.WarehouseNetwork.Action.WITHDRAW);
        check(replacement.getItem(0).getCount() == original && countCobblestone(player) == playerBefore,
                "replacement chest rejected");
        var binding = store.bindings(player,network.id()).stream().filter(candidate -> candidate.pos().equals(target)).findFirst().orElseThrow();
        dev.arglasses.warehouse.WarehouseService.handle(player, new dev.arglasses.warehouse.WarehouseNetwork.Request(
                dev.arglasses.warehouse.WarehouseNetwork.Action.UNBIND, network.id().toString(), 0,
                ItemStack.EMPTY, 0, binding.id().toString()));
        bindChests(player);
    }

    /** 用真实 NeoForge 箭实体的一刻更新校验预测速度，测试箭不加入实体列表。 */
    private static void verifyProjectileGravity(ServerPlayer player) {
        var end = player.server.getLevel(net.minecraft.world.level.Level.END);
        if (end == null) throw new IllegalStateException("GRAVITY_QA End was not loaded");
        var origin = new net.minecraft.world.phys.Vec3(.5, 140, .5);
        end.getChunkAt(BlockPos.containing(origin));
        var arrow = new net.minecraft.world.entity.projectile.Arrow(net.minecraft.world.entity.EntityType.ARROW, end);
        arrow.setPos(origin);
        var velocity = new net.minecraft.world.phys.Vec3(.5, .15, 0);
        arrow.setDeltaMovement(velocity);
        var base = new dev.arglasses.ballistic.Ballistics.Parameters(1, arrow.getGravity(), .99f);
        var context = new dev.arglasses.physics.PhysicsEnvironmentAdapter.Context(end,
                dev.arglasses.physics.BallisticPredictor.Source.VANILLA,
                net.minecraft.world.entity.EntityType.getKey(net.minecraft.world.entity.EntityType.ARROW), origin);
        dev.arglasses.physics.GravityMode previous = dev.arglasses.physics.GravityMode.active();
        try {
            dev.arglasses.physics.GravityMode.active(dev.arglasses.physics.GravityMode.DYNAMIC);
            var forces = dev.arglasses.physics.BallisticPredictor.gravityAndDrag(context, base, 48).orElseThrow();
            arrow.tick();
            var predicted = dev.arglasses.ballistic.Ballistics.stepVelocity(velocity, forces);
            var actual = arrow.getDeltaMovement();
            if (Math.abs(forces.gravity() - base.gravity()) < .001 || predicted.distanceToSqr(actual) >= 1e-9)
                throw new IllegalStateException("GRAVITY_QA mismatch: " + predicted + " versus " + actual);
            com.mojang.logging.LogUtils.getLogger().info(
                    "GRAVITY_QA passed: modded End arrow gravity={}, vanilla={}, measured delta={}, predicted delta={}",
                    forces.gravity(), base.gravity(), actual, predicted);
        } finally {
            dev.arglasses.physics.GravityMode.active(previous);
        }
    }

    private static void requestInventory(ServerPlayer player, String network, dev.arglasses.warehouse.WarehouseNetwork.Action action) {
        dev.arglasses.warehouse.WarehouseService.handle(player, new dev.arglasses.warehouse.WarehouseNetwork.Request(
                action, network, 0, new ItemStack(Items.COBBLESTONE), 16, ""));
    }

    private static int countCobblestone(ServerPlayer player) {
        int total = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(Items.COBBLESTONE)) total += stack.getCount();
        }
        return total;
    }

    private static void check(boolean correct, String caseName) {
        if (!correct) throw new IllegalStateException("WAREHOUSE_QA failed: " + caseName);
        com.mojang.logging.LogUtils.getLogger().info("WAREHOUSE_QA passed: {}", caseName);
    }

    private static void grab(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), message -> {});
    }
}
