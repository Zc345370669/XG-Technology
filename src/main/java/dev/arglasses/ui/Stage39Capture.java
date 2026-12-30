package dev.arglasses.ui;

import com.mojang.logging.LogUtils;
import dev.arglasses.ARGlasses;
import dev.arglasses.client.camera.ReconWindow;
import dev.arglasses.core.config.FusionConfig;
import dev.arglasses.core.smart.PlayerTech;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.equipment.GlassesKind;
import dev.arglasses.reconbird.client.BirdCameraView;
import dev.arglasses.reconbird.network.WheelCommandPayload;
import dev.arglasses.reconbird.registry.BirdItems;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** 实机验收夹具。仅当明确打开 JVM 属性并进入本地测试世界后才布置物品和场景。 */
@EventBusSubscriber(modid = ARGlasses.ID, value = Dist.CLIENT)
public final class Stage39Capture {
    private static final String SCENE = System.getProperty("arglasses.fieldQa", "");
    private static int stage, ticks, frames, roundsBefore;
    private static boolean done;

    private Stage39Capture() {}

    @SubscribeEvent
    public static void postTick(ClientTickEvent.Post event) {
        if (SCENE.isEmpty() || done) return;
        var client = Minecraft.getInstance();
        if (client.player == null || client.getSingleplayerServer() == null) return;
        var actor = client.getSingleplayerServer().getPlayerList().getPlayer(client.player.getUUID());
        if (actor == null) return;
        if (stage == 0) {
            actor.server.execute(() -> prepare(actor));
            next(60);
            return;
        }
        if (ticks-- > 0) return;
        if (SCENE.equals("windows-autonomy")) autonomy(client, actor);
        else if (SCENE.startsWith("windows")) windows(client);
        else if (SCENE.equals("bird")) bird(client);
        else if (SCENE.equals("tacz")) tacz(client, actor);
        else if (SCENE.equals("attachment")) attachment(client, actor);
        else if (SCENE.equals("addon-laser")) addonLaser(client,actor);
        else if (SCENE.equals("recon-contacts")) reconContacts(client);
        else if (SCENE.equals("recipe-bridges")) recipeBridges(client);
        else if (SCENE.equals("ysm")) ysm(client);
        else if (SCENE.startsWith("audit-bag")) auditBag(client);
        else if (SCENE.equals("vanilla")) vanilla(client);
        else if (SCENE.startsWith("sbw")) vehicle(client);
        else finish(client);
    }

    private static void prepare(ServerPlayer player) {
        if (SCENE.startsWith("audit-bag") || SCENE.equals("tacz")) player.setGameMode(SCENE.endsWith("creative") ? net.minecraft.world.level.GameType.CREATIVE : net.minecraft.world.level.GameType.SURVIVAL);
        Equipment.setWorn(player, Equipment.stack(GlassesKind.LEFT));
        var origin = player.blockPosition();
        for (int side = -2; side <= 2; side++) {
            for (int step = 1; step <= 42; step++) {
                var pos = origin.offset(side, -1, step);
                if (!player.level().hasChunkAt(pos)) continue;
                var marker = step % 6 == 0 ? Blocks.LIGHT_BLUE_WOOL : Blocks.STONE;
                player.serverLevel().setBlockAndUpdate(pos, (side == 0 ? marker : Blocks.SMOOTH_STONE).defaultBlockState());
            }
        }
        if (SCENE.startsWith("sbw")) {
            String fixture = SCENE.equals("sbw-air") ? "a_10a" : "lav_150";
            var kind = BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.fromNamespaceAndPath("superbwarfare", fixture));
            var vehicle = kind.create(player.serverLevel());
            if (vehicle != null) {
                vehicle.moveTo(player.getX(), player.getY(), player.getZ() + 4, 0, 0);
                player.serverLevel().addFreshEntity(vehicle);
                player.startRiding(vehicle);
            }
        }
        if (SCENE.equals("recipe-bridges"))
            player.getInventory().setItem(9, new ItemStack(net.minecraft.world.item.Items.WHEAT, 6));
        if (SCENE.equals("vanilla")) player.getInventory().setItem(0, new ItemStack(net.minecraft.world.item.Items.SNOWBALL, 12));
        if (SCENE.equals("bird") || SCENE.equals("recon-contacts") || SCENE.startsWith("windows"))
            player.getInventory().setItem(0, new ItemStack(BirdItems.RECON_BIRD.get()));
        if (SCENE.equals("tacz") || SCENE.equals("attachment") || SCENE.equals("addon-laser")) {
            try {
                var loader = Stage39Capture.class.getClassLoader();
                var gunType = Class.forName("com.tacz.guns.api.item.IGun", false, loader);
                var gun = new ItemStack(BuiltInRegistries.ITEM.get(id("modern_kinetic_gun")));
                gunType.getMethod("setGunId", ItemStack.class, ResourceLocation.class).invoke(gun.getItem(), gun, id(SCENE.equals("addon-laser") ? "m4a1" : "ak47"));
                gunType.getMethod("setCurrentAmmoCount", ItemStack.class, int.class).invoke(gun.getItem(), gun, 24);
                gunType.getMethod("setBulletInBarrel", ItemStack.class, boolean.class).invoke(gun.getItem(), gun, true);
                var mode = Class.forName("com.tacz.guns.api.item.gun.FireMode", false, loader);
                var auto = mode.getField("AUTO").get(null);
                gunType.getMethod("setFireMode", ItemStack.class, mode).invoke(gun.getItem(), gun, auto);
                var ammo = new ItemStack(BuiltInRegistries.ITEM.get(id("ammo")), 52);
                Class.forName("com.tacz.guns.api.item.IAmmo", false, loader)
                        .getMethod("setAmmoId", ItemStack.class, ResourceLocation.class).invoke(ammo.getItem(), ammo, id(SCENE.equals("addon-laser") ? "556x45" : "762x39"));
                player.getInventory().setItem(0, gun);
                player.getInventory().setItem(1, ammo);
            } catch (ReflectiveOperationException failure) {
                LogUtils.getLogger().error("FIELD_QA TaCZ fixture could not create actual items", failure);
            }
        }
        player.getInventory().selected = 0;
        player.getInventory().setChanged();
        player.inventoryMenu.broadcastChanges();
    }

    private static ResourceLocation id(String name) { return ResourceLocation.fromNamespaceAndPath("tacz", name); }
    private static void next(int delay) { stage++; ticks = delay; frames = 0; }

    private static List<Vec3> qaRoute;
    private static Vec3 qaManualStart;
    private static volatile boolean qaRouteReady;

    /** 使用实际世界、服务端实体及 GLFW 输入验证控制权交接和一次性任务推进。 */
    private static void autonomy(Minecraft mc, ServerPlayer actor) {
        var bird = BirdCameraView.ownedBird(mc);
        var map = mc.screen instanceof dev.arglasses.reconbird.client.HologramMapScreen m ? m : null;
        switch (stage) {
            case 1 -> {
                mc.player.setYRot(0); mc.player.setXRot(-10);
                LogUtils.getLogger().info("FIELD_QA ready bird-throw");
                next(0);
            }
            case 2 -> {
                if (bird == null) { require(++frames < 320, "Deployed bird not found"); return; }
                var id = bird.getUUID();
                actor.server.execute(() -> {
                    if (!(actor.serverLevel().getEntity(id) instanceof dev.arglasses.reconbird.entity.ReconBirdEntity entity)) return;
                    var start = actor.position().add(0, 16, 0);
                    qaRoute = List.of(start.add(16,0,14), start.add(20,0,14));
                    qaRouteReady = dev.arglasses.reconbird.module.navigation.BirdCommandService.patrol(actor, entity, qaRoute, false);
                });
                LogUtils.getLogger().info("FIELD_QA ready F8");
                next(0);
            }
            case 3 -> {
                var point = ReconWindow.testPoint("feed",true);
                if (!qaRouteReady || map == null || point == null || bird == null || bird.telemetryWaypointIndex() != 0) {
                    require(++frames < 420, "Active patrol and map feed not available"); return;
                }
                mapSession = map;
                shot(mc, "cp11-map-patrol");
                var bounds = map.testMap();
                map.mouseClicked(bounds[9]-40,bounds[6]+8,0);
                shot(mc, "cp11-map-command-panel");
                double sx=mc.getWindow().getScreenWidth()/(double)map.width;
                double sy=mc.getWindow().getScreenHeight()/(double)map.height;
                LogUtils.getLogger().info("FIELD_QA double-click {} {}",Math.round(point.x()*sx),Math.round(point.y()*sy));
                next(0);
            }
            case 4 -> {
                if (bird == null || !BirdCameraView.controlsBird(mc) || (bird.telemetryFlags() & 4)==0) {
                    require(++frames < 180, "Double click did not start neutral manual lease"); return;
                }
                qaManualStart = bird.position();
                LogUtils.getLogger().info("FIELD_QA ready first-fly");
                next(15);
            }
            case 5 -> {
                require(bird != null && bird.telemetryWaypointIndex() == 0 && bird.telemetryWaypointCount() == 2
                        && bird.trackedPatrolRoute().equals(qaRoute), "Remote input changed or advanced queued waypoints");
                if (bird.position().distanceToSqr(qaManualStart) < .6) {
                    require(++frames < 150,"W did not move the live bird"); return;
                }
                shot(mc, "cp11-manual-patrol-preserved");
                LogUtils.getLogger().info("FIELD_QA waypoint preserved during active manual flight");
                LogUtils.getLogger().info("FIELD_QA ready first-escape");
                next(0);
            }
            case 6 -> {
                if (mc.screen != mapSession || bird == null || (bird.telemetryFlags() & 4)!=0) {
                    require(++frames < 160,"Esc did not restore map/AI ownership"); return;
                }
                require(mc.getCameraEntity()==mc.player && !mc.mouseHandler.isMouseGrabbed()
                        && bird.telemetryWaypointIndex()==0 && bird.trackedPatrolRoute().equals(qaRoute), "Esc did not resume original patrol");
                shot(mc, "cp11-patrol-resumed");
                var point = ReconWindow.testPoint("feed",true);
                if (point == null) { require(++frames < 160, "Feed did not restore"); return; }
                map.mouseClicked(point.x(),point.y(),1);
                next(12);
            }
            case 7 -> {
                require(BirdCameraView.hasBirdCamera(mc) && !BirdCameraView.controlsBird(mc), "Observation acquired controls");
                if (bird == null || bird.telemetryWaypointIndex() != 1) {
                    require(++frames < 500,"Patrol did not advance to the next waypoint during observation"); return;
                }
                shot(mc, "cp11-observe-next-waypoint");
                LogUtils.getLogger().info("FIELD_QA observation advanced the real queued route");
                next(0);
            }
            case 8 -> {
                if (bird == null || !bird.telemetryTask().startsWith("ORBIT")) {
                    require(++frames < 420, "Finished route did not select autonomous follow/patrol"); return;
                }
                require((bird.telemetryFlags() & 4)==0,"Observation began remote flight");
                shot(mc, "cp11-idle-autonomy");
                LogUtils.getLogger().info("FIELD_QA finished windows autonomy");
                finish(mc);
            }
            default -> throw new IllegalStateException("Unexpected autonomy test phase");
        }
    }

    private static net.minecraft.client.gui.screens.Screen mapSession;
    private static void windows(Minecraft mc) {
        var map=mc.screen instanceof dev.arglasses.reconbird.client.HologramMapScreen m ? m : null;
        switch(stage) {
            case 1 -> {
                if (SCENE.equals("windows-reload")) {
                    require(!FusionConfig.MAP_IMMERSIVE.get() && FusionConfig.MAP_WINDOW_Y.get()>0
                            && FusionConfig.MAP_INSET_X.get()<0 && FusionConfig.MAP_INSET_SCALE.get()>1,
                            "Persisted window settings not loaded");
                    LogUtils.getLogger().info("FIELD_QA persisted map and inset settings loaded");
                    FusionConfig.MAP_IMMERSIVE.set(true);
                    FusionConfig.MAP_WINDOW_X.set(0d);FusionConfig.MAP_WINDOW_Y.set(0d);
                    FusionConfig.MAP_INSET_X.set(0d);FusionConfig.MAP_INSET_Y.set(0d);
                    FusionConfig.MAP_INSET_SCALE.set(1d);
                    FusionConfig.MAP_WINDOW_WIDTH.set(1d);FusionConfig.MAP_WINDOW_HEIGHT.set(1d);
                }
                mc.player.setYRot(0);mc.player.setXRot(-10);
                LogUtils.getLogger().info("FIELD_QA ready bird-throw"); next(0);
            }
            case 2 -> {
                if (ReconWindow.selected(mc)==null) { require(++frames<320,"Bird lease missing");return; }
                LogUtils.getLogger().info("FIELD_QA ready F8"); next(0);
            }
            case 3 -> {
                if (map==null || map.testMap()==null || map.testMap()[12]==0 || ReconWindow.testPoint("feed",true)==null) {
                    require(++frames<450,"Map or live feed did not render");return;
                }
                mapSession=map;
                var a=map.testMap();
                require(a[3]/map.width>.72 && a[4]/map.height>.85,"Default map too small");
                shot(mc,"map-immersive");
                double x=a[10],y=a[11];
                for (int press=0;press<2;press++) { map.mouseClicked(x,y,0);map.mouseReleased(x,y,0); }
                var focused=map.testMap();
                require(Math.abs(focused[0]-Math.floor(focused[0])-.5)<1e-9 &&
                        Math.abs(focused[1]-Math.floor(focused[1])-.5)<1e-9,"Ground double-click did not focus a tile");
                map.mouseScrolled(x,y,0,2);
                require(map.testMap()[2]>a[2],"Map wheel did not zoom");
                map.mouseClicked(x,y,0);map.mouseDragged(x+25,y,0,25,0);map.mouseReleased(x+25,y,0);
                require(Math.abs(map.testMap()[0]-a[0])+Math.abs(map.testMap()[1]-a[1])>.5,"Map pan did not move");
                map.mouseClicked(a[9]-56,a[6]+8,0);
                require(map.testMap()[0]==mc.player.getX(),"Player focus missed");
                var after=map.testMap();
                map.mouseClicked(after[9]-40,after[6]+8,0);
                require(!map.testMap().equals(a) && Math.abs(map.testMap()[0]-ReconWindow.selected(mc).getX())<3,"Bird focus missed");
                map.mouseClicked(a[9]-24,a[6]+8,0);
                require(map.testMap()[3]<a[3],"Normal map toggle missed");
                LogUtils.getLogger().info("FIELD_QA map window {}x{} / {}x{}",a[3],a[4],map.width,map.height);
                next(12);
            }
            case 4 -> {
                require(map!=null,"Map closed during resize test");
                var a=map.testMap();
                shot(mc,"map-normal");
                map.mouseClicked(a[5]+8,a[6]+8,0);map.mouseDragged(a[5]+18,a[6]+22,0,10,14);
                map.mouseReleased(a[5]+18,a[6]+22,0);
                require(map.testMap()[6]>a[6],"Map window drag missed");
                var moved=map.testMap();
                double edgeX=moved[9]-4,edgeY=moved[6]+moved[4]-4;
                map.mouseClicked(edgeX,edgeY,0);map.mouseDragged(edgeX-12,edgeY-8,0,-12,-8);
                map.mouseReleased(edgeX-12,edgeY-8,0);
                require(map.testMap()[3]<moved[3] && map.testMap()[4]<moved[4],"Map window resize missed");
                var p=ReconWindow.testPoint("minimize",true);
                require(p!=null && map.mouseClicked(p.x(),p.y(),0),"Minimize hit missed");
                require(FusionConfig.CAMERA_MINIMIZED.get(),"Minimize did not persist");
                next(10);
            }
            case 5 -> {
                var p=ReconWindow.testPoint("title",true);
                require(p!=null && map.mouseClicked(p.x(),p.y(),0),"Restore hit missed");
                require(!FusionConfig.CAMERA_MINIMIZED.get(),"Restore did not unminimize");
                next(20);
            }
            case 6 -> {
                var p=ReconWindow.testPoint("grip",true);
                require(p!=null && map.mouseClicked(p.x(),p.y(),0),"Feed resize missed");
                require(map.mouseDragged(p.x()+16,p.y()+5,0,16,5),"Resize drag ignored");
                map.mouseReleased(p.x()+16,p.y()+5,0);
                require(FusionConfig.MAP_INSET_SCALE.get()>1,"Feed resize missing from config");
                var title=ReconWindow.testPoint("title",true);
                map.mouseClicked(title.x(),title.y(),0);
                map.mouseDragged(title.x()-20,title.y()-10,0,-20,-10);
                map.mouseReleased(title.x()-20,title.y()-10,0);
                require(FusionConfig.MAP_INSET_X.get()<0 && FusionConfig.MAP_INSET_Y.get()<0,"Feed drag not persisted");
                next(12);
            }
            case 7 -> {
                var p=ReconWindow.testPoint("feed",true);
                if (p==null) {require(++frames<120,"Feed did not resume");return;}
                shot(mc,"map-adjusted");
                double sx=mc.getWindow().getScreenWidth()/(double)map.width;
                double sy=mc.getWindow().getScreenHeight()/(double)map.height;
                LogUtils.getLogger().info("FIELD_QA double-click {} {}",Math.round(p.x()*sx),Math.round(p.y()*sy));
                next(0);
            }
            case 8 -> {
                if (!BirdCameraView.controlsBird(mc)) {require(++frames<180,"Double-click did not enter flight control");return;}
                shot(mc,"bird-control");
                LogUtils.getLogger().info("FIELD_QA ready first-fly");
                stage=40;ticks=0;frames=0;
            }
            case 40 -> {
                var bird=BirdCameraView.ownedBird(mc);
                if (bird==null || (bird.telemetryFlags() & dev.arglasses.reconbird.module.control.BirdTelemetry.REMOTE)==0) {
                    require(++frames<150,"Actual flight input did not reach server");return;
                }
                LogUtils.getLogger().info("FIELD_QA server flight telemetry confirmed");
                LogUtils.getLogger().info("FIELD_QA ready first-escape");
                stage=9;ticks=0;frames=0;
            }
            case 9 -> {
                if (mc.screen!=mapSession) {require(++frames<150,"Esc did not restore map");return;}
                require(mc.getCameraEntity()==mc.player && !BirdCameraView.controlsBird(mc) && !mc.mouseHandler.isMouseGrabbed(),
                        "Escape camera/input restore");
                var p=ReconWindow.testPoint("feed",true);
                if (p==null) {require(++frames<180,"Feed missing after escape");return;}
                shot(mc,"map-restored");
                map.mouseClicked(p.x(),p.y(),1);next(16);
            }
            case 10 -> {
                require(BirdCameraView.hasBirdCamera(mc) && !BirdCameraView.controlsBird(mc),"Observation took control");
                shot(mc,"bird-observe");
                LogUtils.getLogger().info("FIELD_QA ready observer-key");
                stage=41;ticks=17;frames=0;
            }
            case 41 -> {
                var bird=BirdCameraView.ownedBird(mc);
                require(bird!=null && (bird.telemetryFlags() & dev.arglasses.reconbird.module.control.BirdTelemetry.REMOTE)==0,
                        "Observing generated flight input");
                LogUtils.getLogger().info("FIELD_QA observation sent no flight");
                LogUtils.getLogger().info("FIELD_QA ready second-escape");
                stage=11;ticks=0;frames=0;
            }
            case 11 -> {
                if (mc.screen!=mapSession) {require(++frames<150,"Esc did not restore after observation");return;}
                mc.screen.onClose();
                require(mc.getCameraEntity()==mc.player && mc.mouseHandler.isMouseGrabbed(),"Gameplay input did not restore");
                LogUtils.getLogger().info("FIELD_QA ready Alt");
                next(10);
            }
            case 12 -> {
                var p=ReconWindow.testPoint("feed",false);
                if (p==null) {require(++frames<180,"Alt world pointer or live feed missing");return;}
                shot(mc,"world-pointer");
                int gw=mc.getWindow().getGuiScaledWidth(),gh=mc.getWindow().getGuiScaledHeight();
                LogUtils.getLogger().info("FIELD_QA world-click {} {}",Math.round(p.x()*mc.getWindow().getScreenWidth()/gw),
                        Math.round(p.y()*mc.getWindow().getScreenHeight()/gh));
                next(0);
            }
            case 13 -> {
                if (!BirdCameraView.controlsBird(mc)) {require(++frames<160,"HUD double-click did not enter control");return;}
                LogUtils.getLogger().info("FIELD_QA ready third-escape");next(0);
            }
            case 14 -> {
                if (BirdCameraView.hasBirdCamera(mc)) {require(++frames<160,"World escape did not exit");return;}
                require(mc.screen==null && mc.getCameraEntity()==mc.player && mc.mouseHandler.isMouseGrabbed(),
                        "World camera or mouse not restored");
                if (frames++<12) return;
                shot(mc,"player-restored");
                next(6);
            }
            case 15 -> {
                finish(mc);
            }
            default -> throw new IllegalStateException("Unexpected window test phase");
        }
    }

    private static void bird(Minecraft mc) {
        var bird = BirdCameraView.ownedBird(mc);
        switch (stage) {
            case 1 -> {
                mc.player.setYRot(0);
                mc.player.setXRot(2);
                LogUtils.getLogger().info("FIELD_QA ready bird-throw");
                next(0);
            }
            case 2 -> {
                if (bird == null) { require(++frames < 320, "real bird entity did not deploy"); return; }
                next(40);
            }
            case 3 -> {
                BirdCameraView.command(mc, WheelCommandPayload.FOLLOW);
                next(20);
            }
            case 4 -> {
                require(bird != null && (bird.telemetryFlags() & 1) != 0, "follow state not synchronized");
                shot(mc, "bird-window-before-walk");
                LogUtils.getLogger().info("FIELD_QA ready bird-follow-walk {}", ReconWindow.diagnostics(mc));
                next(4);
            }
            case 5 -> {
                shot(mc, String.format(Locale.ROOT, "bird-window-movement-%02d", frames));
                if (++frames < 10) { ticks=6; return; }
                next(25);
            }
            case 6 -> {
                shot(mc, "bird-window-after-stop");
                require(BirdCameraView.observeOwned(mc), "bird fullscreen did not open");
                next(20);
            }
            case 7 -> {
                require(BirdCameraView.hasBirdCamera(mc), "bird fullscreen closed");
                shot(mc, "bird-fullscreen-smart");
                FusionConfig.LENS_MOTION.set(FusionConfig.LensMotion.OFF);
                next(20);
            }
            case 8 -> {
                shot(mc, "bird-fullscreen-stable");
                FusionConfig.LENS_MOTION.set(FusionConfig.LensMotion.STRONG);
                next(20);
            }
            case 9 -> {
                shot(mc, "bird-fullscreen-immersive");
                FusionConfig.LENS_MOTION.set(FusionConfig.LensMotion.DEFAULT);
                BirdCameraView.cameraToggle(mc);
                finish(mc);
            }
            default -> finish(mc);
        }
    }

    /** 仅复测本轮共用邻域和 UUID 索引，使用玩家实际部署且已加载的机械鸟。 */
    private static void reconContacts(Minecraft mc) {
        switch (stage) {
            case 1 -> {
                mc.player.setYRot(0);
                mc.player.setXRot(2);
                LogUtils.getLogger().info("FIELD_QA ready bird-throw");
                next(0);
            }
            case 2 -> {
                var bird = BirdCameraView.ownedBird(mc);
                if (bird == null) {
                    require(++frames < 260, "real bird entity did not deploy");
                    return;
                }
                var indexed = dev.arglasses.client.camera.ReconContacts.loaded(mc.level, bird.getUUID());
                require(indexed == bird, "client UUID lookup missed real bird");
                var first = dev.arglasses.client.camera.ReconContacts.nearby(mc, bird, 33);
                require(first == dev.arglasses.client.camera.ReconContacts.nearby(mc, bird, 33)
                        && first.contains(bird), "same-tick cast did not reuse the real neighbor query");
                LogUtils.getLogger().info("FIELD_QA live bird UUID indexed and same-tick neighborhood reused");
                next(35);
            }
            case 3 -> {
                require(BirdCameraView.observeOwned(mc), "could not open bird camera");
                next(30);
            }
            case 4 -> {
                require(BirdCameraView.hasBirdCamera(mc), "bird camera session closed");
                shot(mc, "recon-shared-contacts");
                BirdCameraView.cameraToggle(mc);
                finish(mc);
            }
            default -> finish(mc);
        }
    }

    /** 安装两个真实浏览器，验证共用适配层发出的两种实际服务端合成请求。 */
    private static void recipeBridges(Minecraft mc) {
        switch (stage) {
            case 1 -> {
                SpaceBackpack.requestCraft(mc);
                next(24);
            }
            case 2 -> {
                require(mc.screen instanceof BackpackScreen, "real backpack did not open");
                var bag = (BackpackScreen) mc.screen;
                dev.arglasses.compat.crafting.RecipeViewerFixture.submitBread(mc, bag.getMenu(), false);
                next(24);
            }
            case 3 -> {
                var bag = (BackpackScreen) mc.screen;
                var bread = net.minecraft.world.item.Items.BREAD;
                require(bag.getMenu().getSlot(0).getItem().is(bread), "JEI route did not fill the real bread recipe");
                shot(mc, "recipe-bridge-fill");
                require(bag.captureTakeCraftResult(), "could not collect the projected result");
                next(20);
            }
            case 4 -> {
                var bag = (BackpackScreen) mc.screen;
                require(count(mc, net.minecraft.world.item.Items.BREAD) == 1
                        && count(mc, net.minecraft.world.item.Items.WHEAT) == 3, "First recipe output or consumed count wrong");
                dev.arglasses.compat.crafting.RecipeViewerFixture.submitBread(mc, bag.getMenu(), true);
                next(24);
            }
            case 5 -> {
                require(count(mc, net.minecraft.world.item.Items.BREAD) == 2
                        && count(mc, net.minecraft.world.item.Items.WHEAT) == 0, "EMI route did not commit to the inventory");
                shot(mc, "recipe-bridge-inventory");
                LogUtils.getLogger().info("FIELD_QA real FILL then BATCH consumed 6 wheat and produced 2 bread");
                finish(mc);
            }
            default -> finish(mc);
        }
    }

    private static int count(Minecraft mc, net.minecraft.world.item.Item item) {
        return mc.player.getInventory().items.stream().filter(stack -> stack.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    private static void tacz(Minecraft mc, ServerPlayer actor) {
        var reading = TaczAmmoHud.captureReading();
        switch (stage) {
            case 1 -> {
                if (reading == null || !TaczAmmoHud.captureCommitted()) {
                    require(++frames < 260, "TaCZ ammo and status never committed");
                    return;
                }
                require(PlayerTech.level(mc.player, PlayerTech.Module.OPTICS) == 0 && reading.reserve() == 52, "unexpected real TaCZ reserve or Lv.0");
                roundsBefore = reading.current();
                shot(mc, "tacz-before-shot-lv0");
                LogUtils.getLogger().info("FIELD_QA ready tacz-shoot rounds={} reserve={} mode={}", reading.current(), reading.reserve(), reading.mode());
                next(0);
            }
            case 2 -> {
                if (reading == null || reading.current() >= roundsBefore) { require(++frames < 220, "real TaCZ firing not observed"); return; }
                shot(mc, "tacz-shot-ammo-update");
                LogUtils.getLogger().info("FIELD_QA ready tacz-reload rounds={}", reading.current());
                next(0);
            }
            case 3 -> {
                if (reading == null || reading.reloadStage() == null) { require(++frames < 240, "real TaCZ reload not observed"); return; }
                next(12);
            }
            case 4 -> {
                shot(mc, "tacz-reload-reserve");
                LogUtils.getLogger().info("FIELD_QA TaCZ reload state {}", reading == null ? "unavailable" : reading.reloadStage());
                next(30);
            }
            case 5 -> {
                require(reading != null && reading.reloadStage() == null && reading.current() >= roundsBefore, "real TaCZ reload did not finish");
                shot(mc, "tacz-reloaded");
                ClientEvents.projection().weapon.expanded = false;
                next(22);
            }
            case 6 -> {
                require(TaczAmmoHud.captureNumbers() && !TaczAmmoHud.captureStatus(), "TaCZ digits-only fallback failed");
                shot(mc, "tacz-digits-only");
                ClientEvents.projection().weapon.expanded = true;
                ClientEvents.projection().ammoNumbers = false;
                next(20);
            }
            case 7 -> {
                require(!TaczAmmoHud.captureNumbers() && TaczAmmoHud.captureStatus(), "TaCZ information-only fallback failed");
                shot(mc, "tacz-status-only");
                ClientEvents.projection().ammoNumbers = true;
                actor.server.execute(() -> Equipment.setWorn(actor, ItemStack.EMPTY));
                next(25);
            }
            case 8 -> {
                require(!TaczAmmoHud.captureCommitted(), "host TaCZ HUD did not regain ownership");
                shot(mc, "tacz-host-restored");
                finish(mc);
            }
            default -> finish(mc);
        }
    }

    /** 只观察由窗口实际键盘事件打开的界面，等待服务端菜单到达。 */
    private static void attachment(Minecraft mc, ServerPlayer actor) {
        var reading=TaczAmmoHud.captureReading();
        if (reading==null) { require(++frames<220,"missing gun"); return; }
        boolean listed=reading.identity().attachments().stream().anyMatch(name ->
                name.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents text
                        && text.getKey().contains("sight_552"));
        if (stage==2 && !listed || stage==3 && listed) {
            require(++frames<220,"scope change did not reach HUD");
            return;
        }
        if (stage==3) { shot(mc,"scope-removed"); finish(mc); return; }
        boolean install=stage==1;
        if (!install) shot(mc,"scope-installed");
        actor.server.execute(() -> {
            try {
                var gun=actor.getMainHandItem();
                var api=Class.forName("com.tacz.guns.api.item.IGun");
                var scope=new ItemStack(BuiltInRegistries.ITEM.get(id("attachment")));
                var extra=Class.forName("com.tacz.guns.api.item.IAttachment");
                extra.getMethod("setAttachmentId",ItemStack.class,ResourceLocation.class)
                        .invoke(scope.getItem(),scope,id("sight_552"));
                var kind=extra.getMethod("getType",ItemStack.class);
                if (install) api.getMethod("installAttachment",net.minecraft.core.HolderLookup.Provider.class,ItemStack.class,ItemStack.class)
                        .invoke(gun.getItem(),actor.registryAccess(),gun,scope);
                else api.getMethod("unloadAttachment",net.minecraft.core.HolderLookup.Provider.class,ItemStack.class,kind.getReturnType())
                        .invoke(gun.getItem(),actor.registryAccess(),gun,kind.invoke(scope.getItem(),scope));
                actor.inventoryMenu.broadcastChanges();
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        });
        next(24);
    }

    private static void addonLaser(Minecraft mc, ServerPlayer actor) {
        var reading = TaczAmmoHud.captureReading();
        var expected = switch (stage) {
            case 2 -> dev.arglasses.compat.TaczAddonLaser.Status.ON;
            case 3 -> dev.arglasses.compat.TaczAddonLaser.Status.OFF;
            default -> dev.arglasses.compat.TaczAddonLaser.Status.NONE;
        };
        if (reading==null || reading.laser()!=expected || !TaczAmmoHud.captureCommitted()) {
            require(++frames<250,"TaCZ Additions laser state did not reach the equipped HUD: "+expected);
            return;
        }
        shot(mc,"tacz-additions-"+expected.name().toLowerCase(java.util.Locale.ROOT)+"-"+stage);
        if (stage==4) { finish(mc); return; }
        int action=stage;
        actor.server.execute(() -> {
            try {
                var gun=actor.getMainHandItem();
                var api=Class.forName("com.tacz.guns.api.item.IGun");
                var laser=new ItemStack(BuiltInRegistries.ITEM.get(id("attachment")));
                var attachment=Class.forName("com.tacz.guns.api.item.IAttachment");
                attachment.getMethod("setAttachmentId",ItemStack.class,ResourceLocation.class)
                        .invoke(laser.getItem(),laser,id("laser_peq15"));
                var kind=attachment.getMethod("getType",ItemStack.class);
                if (action==1) api.getMethod("installAttachment",net.minecraft.core.HolderLookup.Provider.class,
                            ItemStack.class,ItemStack.class).invoke(gun.getItem(),actor.registryAccess(),gun,laser);
                else if (action==2) Class.forName("com.raiiiden.taczadditions.util.LaserToggleData")
                        .getMethod("setEnabled",ItemStack.class,boolean.class).invoke(null,gun,false);
                else api.getMethod("unloadAttachment",net.minecraft.core.HolderLookup.Provider.class,
                            ItemStack.class,kind.getReturnType()).invoke(gun.getItem(),actor.registryAccess(),gun,kind.invoke(laser.getItem(),laser));
                actor.inventoryMenu.broadcastChanges();
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        });
        next(14);
    }

    private static boolean jeiTest() { return SCENE.startsWith("audit-bag-jei"); }
    private static boolean jeiCheatTest() { return SCENE.startsWith("audit-bag-jei-cheat"); }
    private static int jeiCount(Minecraft mc) {
        var item=net.minecraft.world.item.Items.CRAFTING_TABLE;
        var carried=mc.player.containerMenu.getCarried();
        return mc.player.getInventory().countItem(item) + (carried.is(item) ? carried.getCount() : 0);
    }

    private static void auditBag(Minecraft mc) {
        switch (stage) {
            case 1 -> { LogUtils.getLogger().info("FIELD_QA ready inventory key"); next(0); }
            case 2 -> {
                if (!SpaceBackpack.observing() || mc.screen != null) { require(++frames < 220,"inventory did not open in world"); return; }
                next(20);
            }
            case 3 -> { shot(mc,SCENE+"-world"); LogUtils.getLogger().info("FIELD_QA ready alt"); next(0); }
            case 4 -> {
                if (!(mc.screen instanceof BackpackScreen)) { require(++frames < 220,"Alt did not acquire server menu"); return; }
                next(20);
            }
            case 60,61,62,63,64,65,66,67,68 -> workshopWindows(mc);
            case 5 -> {
                if (SCENE.equals("audit-bag-jei-cp11")) {
                    stage=60;
                    return;
                }
                if (jeiTest()) {
                    var bag=(BackpackScreen)mc.screen;
                    require(bag.ingredientProjectionVisible(),"JEI projection missing");
                    if (jeiCheatTest()) require(jeiCount(mc)==0,"fixture already has crafting tables");
                    shot(mc,"jei-catalog");
                    if (SCENE.equals("audit-bag-jei-cp9-creative")) {
                        require(bag.ingredients.visibleRows()>=8,"Creative catalog has too few rows");
                        roundsBefore=bag.ingredients.visibleRows();
                        var mode=bag.ingredients.modePoint();
                        bag.mouseClicked(mode.x(),mode.y(),1);
                        stage=30; ticks=12; return;
                    }
                    if (SCENE.equals("audit-bag-jei-cheat-cp8-creative")) {
                        var field=bag.ingredients.searchPoint();
                        bag.mouseClicked(field.x(),field.y(),1);
                        for (char c:"@minecraft crafting table".toCharArray()) require(bag.charTyped(c,0),"JEI mod query");
                        LogUtils.getLogger().info("FIELD_QA creative JEI columns={} gui={}x{}",bag.ingredients.visibleColumns(),bag.width,bag.height);
                        next(15); return;
                    }
                    if (SCENE.equals("audit-bag-jei-cp8")) {
                        int columns=bag.ingredients.visibleColumns();
                        require(columns>=4,"JEI dock too narrow");
                        var cell=bag.ingredients.firstPoint();
                        require(bag.mouseScrolled(cell.x(),cell.y(),0,-1),"JEI wheel rejected");
                        LogUtils.getLogger().info("FIELD_QA JEI columns={} gui={}x{}",columns,bag.width,bag.height);
                        stage=20; ticks=12; return;
                    }
                    var pos=bag.ingredients.searchPoint();
                    require(bag.mouseClicked(pos.x(),pos.y(),0),"JEI filter click missed");
                    for (char c:"crafting table".toCharArray()) require(bag.charTyped(c,0),"JEI filter input missed");
                    next(15);
                    return;
                }
                shot(mc,SCENE+"-slots"); mc.setScreen(new LayoutEditor(ClientEvents.layout())); next(20); }
            case 30,31,32 -> {
                var bag=(BackpackScreen)mc.screen;
                var panel=bag.ingredients;
                var mode=panel.modePoint();
                if (stage==30) {
                    require(panel.visibleRows()<roundsBefore,"Normal catalog stayed expanded");
                    shot(mc,"cp9-normal");
                } else {
                    require(panel.visibleRows()==roundsBefore,"Expanded catalog failed to restore");
                    if (stage==32) {
                        LogUtils.getLogger().info("FIELD_QA projected {} columns x {} rows at GUI {}x{}",
                                panel.visibleColumns(),panel.visibleRows(),bag.width,bag.height);
                        var star=panel.filterPoint(true);
                        bag.mouseClicked(star.x(),star.y(),0);
                        next(12);
                        return;
                    }
                }
                bag.mouseClicked(mode.x(),mode.y(),1);
                next(12);
            }
            case 33 -> {
                var bag=(BackpackScreen)mc.screen;
                var cell=bag.ingredients.firstPoint();
                require(bag.projectedIngredientAt(cell.x(),cell.y()).is(net.minecraft.world.item.Items.CRAFTING_TABLE),
                        "Persisted recipe bookmark not projected");
                shot(mc,"cp9-recipe-bookmark");
                bag.mouseClicked(cell.x(),cell.y(),0);
                next(16);
            }
            case 34 -> {
                require(mc.screen!=null && mc.screen.getClass().getName().startsWith("mezz.jei."),
                        "Projected native recipe bookmark did not open");
                shot(mc,"cp9-bookmarked-recipe");
                mc.screen.onClose();
                next(14);
            }
            case 35 -> {
                require(mc.screen instanceof BackpackScreen,"JEI did not return to backpack");
                var bag=(BackpackScreen)mc.screen;
                var handle=bag.ingredients.gripPoint();
                require(bag.mouseClicked(handle.x(),handle.y(),1),"Resize grip missed");
                require(bag.mouseDragged(handle.x()-18,handle.y()-18,1,-18,-18),"Resize drag missed");
                require(bag.mouseReleased(handle.x()-18,handle.y()-18,1),"Resize release missed");
                next(10);
            }
            case 36 -> {
                var bag=(BackpackScreen)mc.screen;
                var element=LayoutSettings.Element.JEI;
                var layout=ClientEvents.backpackLayout(SpaceBackpack.third(mc));
                require(layout.sizes().containsKey(element),"Custom catalog size not stored");
                var old=layout.get(element);
                var handle=bag.ingredients.gripPoint();
                require(bag.mouseClicked(handle.x(),handle.y(),0),"Move grip missed");
                require(bag.mouseDragged(handle.x()-12,handle.y()+6,0,-12,6),"Move drag missed");
                require(bag.mouseReleased(handle.x()-12,handle.y()+6,0),"Move release missed");
                var now=ClientEvents.backpackLayout(SpaceBackpack.third(mc)).get(element);
                require(now.x()==old.x()-12 && now.y()==old.y()+6,"Move did not save custom position");
                next(10);
            }
            case 37 -> {
                shot(mc,"cp9-custom");
                finish(mc);
            }
            case 20,21,22,23,24 -> {
                var bag=(BackpackScreen)mc.screen;
                var panel=bag.ingredients;
                var cell=panel.firstPoint();
                var category=panel.filterPoint(false);
                var star=panel.filterPoint(true);
                if (stage==20) {
                    require(panel.rowOffset()==panel.visibleColumns(),"JEI row scroll");
                    bag.mouseClicked(category.x(),category.y(),0);
                } else if (stage==21) {
                    require(bag.projectedIngredientAt(cell.x(),cell.y()).getItem() instanceof net.minecraft.world.item.BlockItem,"JEI category");
                    bag.mouseClicked(cell.x(),cell.y(),2);
                    bag.mouseClicked(star.x(),star.y(),0);
                } else if (stage==22) {
                    require(!bag.projectedIngredientAt(cell.x(),cell.y()).isEmpty(),"JEI bookmark missing");
                    shot(mc,"jei-favorite");
                    bag.mouseClicked(cell.x(),cell.y(),2);
                } else if (stage==23) {
                    require(bag.projectedIngredientAt(cell.x(),cell.y()).isEmpty(),"JEI bookmark not removed");
                    bag.mouseClicked(star.x(),star.y(),0);
                    bag.mouseClicked(category.x(),category.y(),1);
                } else {
                    var pos=panel.searchPoint();
                    require(bag.mouseClicked(pos.x(),pos.y(),0),"JEI search");
                    for (char c:"crafting table".toCharArray()) require(bag.charTyped(c,0),"JEI search input");
                    stage=6; ticks=15; return;
                }
                next(12);
            }
            case 6 -> {
                if (jeiTest()) {
                    var bag=(BackpackScreen)mc.screen;
                    shot(mc,"jei-filtered");
                    if (jeiCheatTest()) {
                        if (SCENE.equals("audit-bag-jei-cheat-cp8-creative")) {
                            var first=bag.ingredients.firstPoint();
                            require(bag.projectedIngredientAt(first.x(),first.y()).is(net.minecraft.world.item.Items.CRAFTING_TABLE),
                                    "JEI mod search mismatch");
                            bag.mouseClicked(first.x(),first.y(),2);
                        }
                        var toggle=bag.ingredients.cheatPoint();
                        require(bag.mouseClicked(toggle.x(),toggle.y(),0),"JEI cheat toggle missed");
                        next(25);
                        return;
                    }
                    var pos=bag.ingredients.firstPoint();
                    require(bag.mouseClicked(pos.x(),pos.y(),0),"JEI ingredient missed");
                    next(15);
                    return;
                }
                shot(mc,SCENE+"-editor");
                var editor=(LayoutEditor)mc.screen;
                int x=editor.left+8,y=editor.top+21;
                require(editor.mouseClicked(x,y,0),"category header missed");
                require(editor.mouseScrolled(x,y,0,-1),"sidebar scroll missed");
                require(!editor.mouseScrolled(x,editor.top+editor.panelHeight-10,0,-1),"footer intercepted scroll");
                next(12);
            }
            case 7, 8, 9 -> {
                if (!jeiCheatTest()) {
                    if (jeiTest()) {
                        require(mc.screen!=null && mc.screen.getClass().getName().startsWith("mezz.jei."),"JEI recipes did not open");
                        shot(mc,"jei-recipes");
                    } else shot(mc,SCENE+"-editor-scrolled");
                    finish(mc);
                    return;
                }
                boolean creative=SCENE.endsWith("creative");
                if (!creative && stage==8) {
                    require(jeiCount(mc)==0 && !(mc.screen instanceof BackpackScreen),
                            "JEI server did not reject survival item request");
                    LogUtils.getLogger().info("FIELD_QA native JEI closed the denied menu without granting items");
                    finish(mc);
                    return;
                }
                var bag=(BackpackScreen)mc.screen;
                var pos=bag.ingredients.firstPoint();
                require(bag.projectedIngredientAt(pos.x(),pos.y()).is(net.minecraft.world.item.Items.CRAFTING_TABLE),
                        "JEI cheat fixture filter did not find crafting tables");
                if (stage==7) {
                    require(bag.ingredients.cheatActive(),"JEI cheat mode did not activate");
                    require(bag.mouseClicked(pos.x(),pos.y(),1),"JEI single item click missed");
                    next(25);
                } else if (stage==8) {
                    require(jeiCount(mc)==1,"Creative single item missing");
                    require(bag.mouseClicked(pos.x(),pos.y(),0),"JEI stack click missed");
                    next(25);
                } else {
                    require(jeiCount(mc)==64,"Creative full stack missing");
                    shot(mc,"jei-authorized-stack");
                    finish(mc);
                }
            }
            default -> {
                if (jeiTest()) {
                    require(mc.screen!=null && mc.screen.getClass().getName().startsWith("mezz.jei."),"JEI recipes did not open");
                    shot(mc,"jei-recipes");
                } else shot(mc,SCENE+"-editor-scrolled");
                finish(mc);
            }
        }
    }

    private static void workshopWindows(Minecraft mc) {
        if (stage>=65) {
            var terminal=(TechTerminal)mc.screen;
            if (stage==65) {
                shot(mc,"cp11-tech-window");
                var handle=terminal.dragPoint();
                terminal.mouseClicked(handle.x(),handle.y(),0);
                terminal.mouseDragged(handle.x()-12,handle.y()+10,0,-12,10);
                terminal.mouseReleased(handle.x()-12,handle.y()+10,0);
                require(FusionConfig.TECH_WINDOW_X.get()<0,"Technology window position was not persisted");
                var min=terminal.titlePoint(0);
                require(terminal.mouseClicked(min.x(),min.y(),0),"Technology minimize failed");
            } else if (stage==66) {
                shot(mc,"cp11-tech-minimized");
                var restore=terminal.titlePoint(1);
                require(terminal.mouseClicked(restore.x(),restore.y(),0),"Technology restore failed");
            } else if (stage==67) {
                var maximize=terminal.titlePoint(1);
                require(terminal.mouseClicked(maximize.x(),maximize.y(),0),"Technology maximize failed");
            } else {
                shot(mc,"cp11-tech-restored");
                var close=terminal.titlePoint(2);
                require(terminal.mouseClicked(close.x(),close.y(),0) && mc.screen==null,"Technology close failed");
                finish(mc);
                return;
            }
            next(10);
            return;
        }
        var bag=(BackpackScreen)mc.screen;
        var window=bag.ingredients;
        if (stage==60) {
            if (!window.visible()) { require(++frames<240,"JEI did not take over"); return; }
            shot(mc,"cp11-jei-inventory");
            var button=window.chromePoint(0);
            require(bag.mouseClicked(button.x(),button.y(),0),"JEI minimize hit missed");
        } else if (stage==61) {
            var restore=window.restorePoint();
            require(!window.visible() && restore!=null,"Minimized JEI still captured the catalog");
            require(bag.ownsIngredientCatalog(),"Minimized JEI released the host catalog");
            shot(mc,"cp11-jei-minimized");
            require(bag.mouseClicked(restore.x(),restore.y(),0),"JEI restore failed");
        } else if (stage==62) {
            require(window.visible(),"JEI did not restore");
            var button=window.chromePoint(1);
            int rows=window.visibleRows();
            require(bag.mouseClicked(button.x(),button.y(),0),"JEI maximize hit missed");
            roundsBefore=rows;
            bag.warehouse().show();
        } else if (stage==63) {
            require(window.visible() && window.visibleRows()>=roundsBefore && bag.warehouse().open(),
                    "Projected inventory and warehouse did not retain independent usable regions");
            shot(mc,"cp11-jei-warehouse");
            var handle=window.titlePoint();
            require(bag.mouseClicked(handle.x(),handle.y(),0)
                    && bag.mouseDragged(handle.x()-11,handle.y()-6,0,-11,-6)
                    && bag.mouseReleased(handle.x()-11,handle.y()-6,0),"JEI title drag failed");
            require(ClientEvents.backpackLayout(SpaceBackpack.third(mc)).get(LayoutSettings.Element.JEI).x()<0,
                    "JEI position was not persisted");
        } else if (stage==64) {
            var button=window.chromePoint(2);
            require(bag.mouseClicked(button.x(),button.y(),0) && !window.visible(),"JEI close did not release the projection");
            bag.onClose();
            mc.setScreen(new TechTerminal());
        }
        next(10);
    }

    private static void vanilla(Minecraft mc) {
        if (stage == 1) {
            mc.player.setYRot(0);
            mc.player.setXRot(13);
            require(PlayerTech.level(mc.player, PlayerTech.Module.OPTICS) == 0
                    && dev.arglasses.ballistic.VanillaTrajectory.ready(mc), "Lv.0 vanilla trajectory not available");
            LogUtils.getLogger().info("FIELD_QA Lv.0 vanilla trajectory available from {}", dev.arglasses.ballistic.VanillaTrajectory.source(mc));
            next(40);
        } else {
            shot(mc, "vanilla-trajectory-lv0");
            finish(mc);
        }
    }

    private static void vehicle(Minecraft mc) {
        if (stage == 1) {
            var ride = mc.player.getVehicle();
            if (ride == null) {
                require(++frames < 240, "Superb vehicle did not mount");
                return;
            }
            var reading = dev.arglasses.vehicle.VehicleAdapters.read(mc.player, ride);
            boolean aircraft = SCENE.equals("sbw-air");
            var expected = aircraft ? dev.arglasses.vehicle.VehicleReading.Kind.PLANE : dev.arglasses.vehicle.VehicleReading.Kind.GROUND;
            require(reading != null && reading.kind() == expected
                    && reading == dev.arglasses.vehicle.VehicleAdapters.read(mc.player, ride),
                    "Superb mounted HUD or shared reading unavailable");
            if (aircraft) {
                var fallback = dev.arglasses.display.MountedReadout.read(mc);
                require(fallback != null && fallback.roll() != null
                        && Math.abs(fallback.speed() - reading.speed()) < 1e-5,
                        "Superb aircraft instrumentation lost its shared telemetry");
            }
            LogUtils.getLogger().info("FIELD_QA mounted {} with type {} and seat {}", ride.getType(), reading.kind(), reading.seat());
            shot(mc, aircraft ? "superb-aircraft-shared" : "superb-lav150-mounted");
            next(45);
        } else {
            shot(mc, SCENE.equals("sbw-air") ? "superb-aircraft-hud" : "superb-lav150-vehicle-hud");
            finish(mc);
        }
    }

    private static void ysm(Minecraft mc) {
        if (stage == 1) {
            mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
            next(32);
        } else if (stage == 2) {
            shot(mc, "ysm-third-person");
            mc.setScreen(new YsmCalibrationScreen(null));
            next(32);
        } else {
            shot(mc, "ysm-calibration");
            finish(mc);
        }
    }

    private static void require(boolean condition, String reason) {
        if (!condition) throw new IllegalStateException("FIELD_QA " + reason);
    }

    private static void shot(Minecraft mc, String stem) {
        Screenshot.grab(mc.gameDirectory, stem + ".png", mc.getMainRenderTarget(), message -> {});
    }

    private static void finish(Minecraft mc) {
        done = true;
        LogUtils.getLogger().info("FIELD_QA finished {}", SCENE);
        mc.stop();
    }
}
