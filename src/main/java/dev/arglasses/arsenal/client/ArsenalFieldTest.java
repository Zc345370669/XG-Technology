package dev.arglasses.arsenal.client;

import com.mojang.logging.LogUtils;
import dev.arglasses.ARGlasses;
import dev.arglasses.arsenal.ArsenalPlan;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.equipment.GlassesKind;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** 仅在显式开启的开发世界中运行，使用真实客户端输入和集成服状态检查。 */
@EventBusSubscriber(modid=ARGlasses.ID,value=Dist.CLIENT)
public final class ArsenalFieldTest {
    private static final boolean BIRD_CASE=Boolean.getBoolean("arglasses.arsenalBirdQa");
    private static final boolean MAP_CASE=Boolean.getBoolean("arglasses.arsenalMapQa");
    private static final boolean ENABLED=Boolean.getBoolean("arglasses.arsenalFieldQa");
    private static final List<UUID> TARGETS=new ArrayList<>();
    private static int step, elapsed, nativeFrame;
    private static UUID reviewObject;
    private static int tailFrames;
    private static volatile boolean denyNow;

    /** Client QA only, restricted to a disposable integrated test world. */
    @SubscribeEvent
    public static void denyProbe(dev.arglasses.arsenal.ArsenalPermission event) {
        if(ENABLED && Boolean.getBoolean("xg.denyHost") && denyNow &&
                event.check()==dev.arglasses.arsenal.ArsenalPermission.Check.IMPACT && !event.owner().server.isDedicatedServer())
            event.setCanceled(true);
    }
    private static void reviewHost(Minecraft mc){
        boolean seen=false;
        for(var e:mc.level.entitiesForRendering()){
            if(!e.getClass().getName().equals("com.atsuishio.superbwarfare.entity.projectile.Mk82Entity"))continue;
            if(reviewObject==null) {
                reviewObject=e.getUUID();
                denyNow=true;
                LogUtils.getLogger().info("CP8 client uuid={} renderer={}",reviewObject,mc.getEntityRenderDispatcher().getRenderer(e).getClass().getName());
            }
            if(!reviewObject.equals(e.getUUID()))continue;
            seen=true;
            if(Boolean.getBoolean("xg.nativeClose")){
                var delta=e.position().subtract(mc.player.getEyePosition());
                mc.options.fov().set(30);
                mc.player.setYRot((float)Math.toDegrees(Math.atan2(-delta.x,delta.z)));
                mc.player.setXRot((float)-Math.toDegrees(Math.atan2(delta.y,delta.horizontalDistance())));
            }
            break;
        }
        if(reviewObject!=null && (seen || tailFrames++<10) && nativeFrame<100) {
            nativeFrame++;
            if(nativeFrame%2==1)screenshot(mc,"cp8-review-"+nativeFrame);
        }
    }
    private static volatile int damaged,liveShots,foreignEntities;
    private static int warpFrame;
    /** 仅录制专用，固定玩家位置跟拍飞行，不切换机位或改变任务。 */
    private static final boolean FLIGHT_REEL=Boolean.getBoolean("arglasses.arsenalFlightReelQa");
    private static final boolean WARP_CLOSEUP=Boolean.getBoolean("arglasses.arsenalWarpCloseupQa");
    private static final java.util.Set<String> WARP_SAMPLES=new java.util.HashSet<>();

    /** 只记录实际进入主画面模型绘制调用的样本，避免把图传或计划中的模型计作主画面。 */
    static void warpSample(ArsenalPlan.Unit unit, ArsenalPlan.Phase phase, double age, double stretch) {
        if (!ENABLED || !WARP_CLOSEUP || dev.arglasses.client.camera.ReconCameraRenderer.captureTarget()!=null) return;
        String bucket=phase.name() + (stretch>2?"-elongated":stretch>1.05?"-partial":"-native");
        if (WARP_SAMPLES.add(unit.content()+"/"+bucket))
            LogUtils.getLogger().info("STAGE40 visible warp {} {} age={} axialScale={}",unit.content(),bucket,age,stretch);
    }
    private static int fpsMin = Integer.MAX_VALUE, fpsTotal, fpsCount;
    private static int reviewView;
    private static boolean viewPending;
    private static volatile boolean fixtureReady, probeReady;
    private static boolean firstK,focusedMap;
    private static final java.util.Set<ArsenalPlan.Type> RENDERED=java.util.EnumSet.noneOf(ArsenalPlan.Type.class);
    private static final java.util.Map<ArsenalPlan.Type,Integer> FIRED=new java.util.EnumMap<>(ArsenalPlan.Type.class);
    private static final boolean MIXED_VEHICLES=Boolean.getBoolean("arglasses.arsenalVehicleQa");

    private static final java.util.Set<String> MODELS_RENDERED = new java.util.TreeSet<>();
    private static final java.util.Set<String> MODELS_FIRED = new java.util.TreeSet<>();

    static void rendered(ArsenalPlan.Unit unit) {
        if (!ENABLED) return;
        RENDERED.add(unit.type());
        if (MODELS_RENDERED.add(unit.content().toString())) LogUtils.getLogger().info("STAGE40 first render {} {}",unit.type(),unit.content());
    }

    static void fired(ArsenalPlan.Unit unit) {
        if (!ENABLED) return;
        FIRED.merge(unit.type(),1,Integer::sum);
        if (MODELS_FIRED.add(unit.content().toString())) LogUtils.getLogger().info("STAGE40 first native volley {} {}",unit.type(),unit.content());
    }

    /** Restricts a single-player QA run to real host entries selected for that recording. */
    static void selectFixtureModels(List<net.minecraft.resources.ResourceLocation> models) {
        if (!ENABLED || Minecraft.getInstance().getSingleplayerServer() == null) return;
        var requested = System.getProperty("arglasses.arsenalQaVehicles");
        if (requested == null || requested.isBlank()) return;
        var paths = java.util.Arrays.asList(requested.split(","));
        if(Boolean.getBoolean("arglasses.airOnlyQa")) models.removeIf(id->!id.getNamespace().equals("superbwarfare"));
        models.removeIf(id -> id.getNamespace().equals("superbwarfare") && !paths.contains(id.getPath()));
    }

    private ArsenalFieldTest() {}

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || step<0) return;
        var mc=Minecraft.getInstance();
        if (mc.player==null || mc.level==null || mc.getSingleplayerServer()==null) return;
        var actor=mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
        if (actor==null) return;
        if(step>=4) reviewHost(mc);
        if (++elapsed>440) throw new AssertionError("Stage40 field check timed out at phase "+step
                +" visible "+RENDERED+" native volleys "+FIRED);
        if (Boolean.getBoolean("arglasses.arsenalTrackFlightQa") && (step==4 || step==6 || step==5 && reviewView==0 && !viewPending))
            trackFlight(mc);
        if ((step==4 || step==5 || step==6) && elapsed%20==1 && mc.getFps()>0) {
            LogUtils.getLogger().info("CP4 fps={} heapUsedMiB={}",mc.getFps(),(Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory())>>20);
            fpsMin=Math.min(fpsMin,mc.getFps());
            fpsTotal+=mc.getFps();fpsCount++;
        }
        if(Boolean.getBoolean("xg.layerQa") && step==2){
            if(elapsed==22)screenshot(mc,"film-before");
            if(elapsed==32)actor.server.execute(()->{
                var q=actor.blockPosition().offset(-4,-5,19);
                for(int i=0;i<8;i++)for(int j=0;j<3;j++)actor.serverLevel().setBlockAndUpdate(q.offset(i,0,j),(j==1?Blocks.STONE_STAIRS:Blocks.STONE_SLAB).defaultBlockState());
            });
            if(elapsed==57)screenshot(mc,"film-after");
            if(elapsed==65){LogUtils.getLogger().info("CP5 layer center={} observed changes={}",ArsenalClient.preview(),AreaFilm.changes);mc.stop();step=-1;}
            return;
        }
        if(Boolean.getBoolean("arglasses.highQa") && step==2 && elapsed==36)actor.server.execute(()->{var q=actor.blockPosition().offset(-7,-28,73);for(int dx=0;dx<5;dx++)for(int dz=0;dz<5;dz++)actor.serverLevel().setBlockAndUpdate(q.offset(dx,0,dz),Blocks.STONE_SLAB.defaultBlockState());});
        if (step==0) {
            actor.server.execute(()->prepare(actor));
            next();
        } else if (step==1 && fixtureReady && elapsed>(Integer.getInteger("xg.range",0)>410?240:Integer.getInteger("xg.rise",28)>100?140:35)) {
            mc.player.setYRot(0);
            if(Boolean.getBoolean("arglasses.farQa")) ArsenalClient.qaArea();
            if(Integer.getInteger("xg.range",0)>0){dev.arglasses.arsenal.ArsenalConfig.MODELS.set(2048);dev.arglasses.arsenal.ArsenalConfig.WAVES.set(2048);dev.arglasses.arsenal.ArsenalConfig.MARKERS.set(2048);}
            mc.player.setXRot(MIXED_VEHICLES && !MAP_CASE && !BIRD_CASE ? 3.1f : 7.2f);
            if(Boolean.getBoolean("arglasses.farQa")) mc.player.setXRot(1.14f);
            if(Boolean.getBoolean("xg.layerQa"))mc.player.setXRot(14.65f);
            if(Boolean.getBoolean("arglasses.highQa"))mc.player.setXRot(20.1f);
            if(Integer.getInteger("xg.range",0)>0)mc.player.setXRot((float)Math.toDegrees(Math.atan2(Integer.getInteger("xg.rise",28)+1.62,Integer.getInteger("xg.range"))));
            mc.options.fov().set(Boolean.getBoolean("arglasses.airOnlyQa")?93:Boolean.getBoolean("arglasses.arsenalWarpCloseupQa") ? 48 : MIXED_VEHICLES ? 100 : 94);
            if(Integer.getInteger("xg.range",0)>0)mc.options.fov().set(48);
            LogUtils.getLogger().info(MAP_CASE || BIRD_CASE?"STAGE40 key-map":"STAGE40 key-select");
            next();
        } else if (BIRD_CASE) {
            bird(mc);
        } else if (MAP_CASE) {
            map(mc);
        } else if (step==2 && ArsenalClient.preview()!=null) {
            if (!firstK) {
                firstK=true;
                LogUtils.getLogger().info("STAGE40 wheel");
            }
            if (ArsenalClient.radius()<=8 || elapsed<(Boolean.getBoolean("arglasses.farQa")?65:14)) return;
            if(Boolean.getBoolean("arglasses.farQa")) LogUtils.getLogger().info("CP4 area {} squaredDistance {}",ArsenalClient.preview(),mc.player.distanceToSqr(Vec3.atCenterOf(ArsenalClient.preview())));
            screenshot(mc,"arsenal-selection");
            LogUtils.getLogger().info("STAGE40 key-confirm");
            next();
        } else if (step==3 && ArsenalClient.own()!=null) {
            var snapshot=ArsenalClient.own();
            LogUtils.getLogger().info("CP5 observer={} center={} loaded={}",mc.player.position(),snapshot.state().center(),mc.level.hasChunkAt(snapshot.state().center()));
            if (!FLIGHT_REEL && snapshot.age(0)<4) return;
            if (snapshot.state().units().stream().anyMatch(unit->unit.content().getNamespace().equals("arglasses")))
                throw new AssertionError("Synthetic projection selected");
            if (MIXED_VEHICLES && !WARP_CLOSEUP && snapshot.state().units().stream().map(ArsenalPlan.Unit::type).distinct().count()!=4)
                throw new AssertionError("Both vehicle models and both gun families must join the catalog");
            for(var u:snapshot.state().units()) LogUtils.getLogger().info("CP3 motion {} start={} anchor={} first={} last={}",u.content(),u.start(),u.route().anchor(),u.offset(u.start()),u.offset(u.doneFiring()+ArsenalPlan.EXIT));
            mc.player.setXRot(-11);
            if(Boolean.getBoolean("arglasses.highQa"))mc.player.setXRot(17);
            if(Integer.getInteger("xg.range",0)>0)mc.player.setXRot((float)Math.toDegrees(Math.atan2(Integer.getInteger("xg.rise",28)-18,Integer.getInteger("xg.range"))));
            LogUtils.getLogger().info("STAGE40 selected native models {}",snapshot.state().units().stream().map(ArsenalPlan.Unit::content).toList());
            screenshot(mc,"arsenal-warp-first-wave");
            LogUtils.getLogger().info("STAGE40 confirmed radius={} units={}",snapshot.state().radius(),snapshot.state().units().size());
            next();
        } else if (step==4 && ArsenalClient.own()!=null) {
            if (elapsed%(FLIGHT_REEL?2:5)==1 && warpFrame<(FLIGHT_REEL?20:8)) screenshot(mc,"arsenal-entry-"+(++warpFrame));
            if (ArsenalClient.own().age(0)>=41) {
                screenshot(mc,"arsenal-mixed-native-guns");
                next();
            }
        } else if (step==5) {
            if (elapsed%5==1) actor.server.execute(()->sample(actor));
            if(elapsed%2==1 && elapsed<30 && reviewObject==null) screenshot(mc,"cp8-host-"+elapsed);
            if (!Boolean.getBoolean("arglasses.visualPassQa") && (!probeReady || damaged==0 || elapsed<(MIXED_VEHICLES?32:16) || ArsenalClient.debugNativeVolleys()==0)) return;
            if(Boolean.getBoolean("xg.abortHost")) {
                if (reviewObject==null && elapsed<75)return;
                LogUtils.getLogger().info("STAGE40 key-cancel");
                next();return;
            }
            if (elapsed<18) return;
            if (MIXED_VEHICLES && !WARP_CLOSEUP && !RENDERED.containsAll(java.util.EnumSet.allOf(ArsenalPlan.Type.class))) return;
            if (MIXED_VEHICLES && !WARP_CLOSEUP && (!FIRED.containsKey(ArsenalPlan.Type.GROUND) || !FIRED.containsKey(ArsenalPlan.Type.AIR))) return;
            if (!FLIGHT_REEL && MIXED_VEHICLES && reviewView<3 && ArsenalClient.own()!=null && ArsenalClient.own().state().units().stream().anyMatch(unit->unit.type()==ArsenalPlan.Type.GROUND)) {
                if (!viewPending) {
                    var frame=ArsenalClient.own();
                    var ground=frame.state().units().stream().filter(unit->unit.type()==ArsenalPlan.Type.GROUND).findFirst().orElseThrow();
                    var body=ground.forward(frame.age(0));
                    var center=Vec3.atCenterOf(frame.state().center()).add(ground.offset(frame.age(0))).add(0,1.65,0);
                    var eyeOffset=switch(reviewView) {
                        case 0 -> body.scale(16).add(0,3,0);
                        case 1 -> new Vec3(body.z,0,-body.x).scale(15).add(0,5.5,0);
                        default -> body.scale(-16).add(0,8,0);
                    };
                    var eye=center.add(eyeOffset);
                    float yaw=(float)Math.toDegrees(Math.atan2(eyeOffset.x,-eyeOffset.z));
                    float pitch=(float)Math.toDegrees(Math.atan2(eyeOffset.y,eyeOffset.horizontalDistance()));
                    actor.server.execute(()->{
                        actor.getAbilities().flying=true;
                        actor.onUpdateAbilities();
                        actor.connection.teleport(eye.x,eye.y-actor.getEyeHeight(),eye.z,yaw,pitch);
                    });
                    viewPending=true;
                    return;
                }
                // Allow the in-game view and client camera to apply the teleport packet.
                if (elapsed%5!=4) return;
                screenshot(mc,"arsenal-review-"+(++reviewView));
                viewPending=false;
                return;
            }
            LogUtils.getLogger().info("STAGE40 visible types={} native volleys by type={}",RENDERED,FIRED);
            if (foreignEntities!=0) throw new AssertionError("Spawned a projection as an entity");
            screenshot(mc,"arsenal-live-support");
            LogUtils.getLogger().info("STAGE40 sample damaged targets={} active-projectiles={} confirmed-volleys={} projection-entities=0",damaged,liveShots,ArsenalClient.debugNativeVolleys());
            if (Boolean.getBoolean("arglasses.arsenalNaturalQa")) {
                next();
                return;
            }
            LogUtils.getLogger().info("STAGE40 key-cancel");
            next();
        } else if (step==6 && Boolean.getBoolean("arglasses.arsenalNaturalQa")) {
            var frame = ArsenalClient.own();
            if (frame == null) {
                next();
                return;
            }
            if (elapsed % 2 == 1 && (frame.state().stopAt() >= 0
                    || frame.state().units().stream().anyMatch(unit -> unit.phase(frame.age(0),frame.state().stopAt()) == ArsenalPlan.Phase.EXIT)))
                screenshot(mc,"arsenal-natural-exit-"+elapsed);
        } else if (step==6 && ArsenalClient.own()!=null && ArsenalClient.own().state().stopAt()>=0) {
            if (elapsed<7) return;
            screenshot(mc,"arsenal-cancel-dissolve");
            next();
        } else if (step==7 && ArsenalClient.own()==null && elapsed>25) {
            if (elapsed%5==1) actor.server.execute(()->sample(actor));
            if(elapsed%2==1 && elapsed<30 && reviewObject==null) screenshot(mc,"cp8-host-"+elapsed);
            if (liveShots!=0) return;
            LogUtils.getLogger().info("STAGE40 cleaned active missions and native projectiles");
            if (fpsCount>0) LogUtils.getLogger().info("STAGE40 graphics FPS samples={} min={} mean={}",fpsCount,fpsMin,
                    fpsTotal/(double)fpsCount);
            LogUtils.getLogger().info("STAGE40 passed");
            step=-1;
            mc.stop();
        }
    }

    /** Uses the player's live camera for a second recording of the full flight arc. */
    private static void trackFlight(Minecraft mc) {
        var snap = ArsenalClient.own();
        if (snap == null) return;
        var state = snap.state();
        double age = snap.age(0);
        var subject=System.getProperty("arglasses.visualSubject","AIR");
        var aircraft = state.units().stream().filter(unit -> unit.type().name().equals(subject)).findFirst().orElse(null);
        if (aircraft == null || age+6<aircraft.start() || aircraft.phase(age,state.stopAt())==ArsenalPlan.Phase.DONE) return;
        var point = Vec3.atCenterOf(state.center()).add(aircraft.position(age+2,state.stopAt()));
        if(aircraft.type()==ArsenalPlan.Type.GROUND) point=point.add(0,1.35,0);
        if(Boolean.getBoolean("xg.closeReel") || aircraft.type()==ArsenalPlan.Type.LIGHT) mc.options.fov().set(30);
        var delta = point.subtract(mc.player.getEyePosition());
        float yaw = (float)Math.toDegrees(Math.atan2(-delta.x,delta.z));
        float pitch = (float)Math.toDegrees(-Math.atan2(delta.y,delta.horizontalDistance()));
        mc.player.setYRot(mc.player.getYRot()+net.minecraft.util.Mth.wrapDegrees(yaw-mc.player.getYRot())*.43f);
        mc.player.setXRot(net.minecraft.util.Mth.lerp(.43f,mc.player.getXRot(),pitch));
        if (step==6 && elapsed%8==1) screenshot(mc,"arsenal-cross-"+elapsed);
        if (step==6 && elapsed%(FLIGHT_REEL?2:5)==1) {
            if (!FLIGHT_REEL) mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
            if (aircraft.phase(age,state.stopAt())==ArsenalPlan.Phase.EXIT)
                screenshot(mc,"arsenal-flight-exit-"+elapsed);
        }
    }

    private static void bird(Minecraft mc) {
        var bird=dev.arglasses.client.camera.ReconWindow.selected(mc);
        var frame=dev.arglasses.client.camera.ReconCameraRenderer.frame();
        var map=mc.screen instanceof dev.arglasses.reconbird.client.HologramMapScreen screen?screen:null;
        if (step==2) {
            if (bird==null || map==null || frame==null) return;
            dev.arglasses.client.camera.BirdLensRig.center(bird);
            dev.arglasses.client.camera.BirdLensRig.look(bird,0,385);
            next();
        } else if (step==3) {
            if (bird==null || map==null || frame==null || frame.centerAim()==null) return;
            var point=dev.arglasses.client.camera.ReconWindow.testPoint("feed",true);
            if (point==null || elapsed<8) return;
            double sx=mc.getWindow().getScreenWidth()/(double)map.width;
            double sy=mc.getWindow().getScreenHeight()/(double)map.height;
            LogUtils.getLogger().info("STAGE40 feed-aim {} {}",Math.round(point.x()*sx),Math.round(point.y()*sy));
            next();
        } else if (step==4 && ArsenalClient.preview()!=null && map!=null) {
            if (mc.getCameraEntity()!=mc.player) throw new AssertionError("Feed selection changed the primary camera");
            screenshot(mc,"arsenal-bird-feed-selection");
            var point=dev.arglasses.client.camera.ReconWindow.testPoint("feed",true);
            if (point==null) return;
            double sx=mc.getWindow().getScreenWidth()/(double)map.width;
            double sy=mc.getWindow().getScreenHeight()/(double)map.height;
            LogUtils.getLogger().info("STAGE40 feed-confirm {} {}",Math.round(point.x()*sx),Math.round(point.y()*sy));
            next();
        } else if (step==5 && ArsenalClient.own()!=null) {
            if (mc.getCameraEntity()!=mc.player || dev.arglasses.reconbird.client.BirdCameraView.controlsBird(mc))
                throw new AssertionError("Arsenal took control of the bird");
            if (!dev.arglasses.reconbird.client.BirdCameraView.observeOwned(mc)) return;
            dev.arglasses.arsenal.ArsenalConfig.QUALITY.set(dev.arglasses.arsenal.ArsenalConfig.Quality.QUALITY);
            next();
        } else if (step==6 && ArsenalClient.own()!=null && elapsed>11) {
            if (mc.getCameraEntity()==mc.player || dev.arglasses.reconbird.client.BirdCameraView.controlsBird(mc))
                throw new AssertionError("Observation did not remain read-only during Arsenal");
            screenshot(mc,"arsenal-bird-observe-quality");
            dev.arglasses.arsenal.ArsenalConfig.QUALITY.set(dev.arglasses.arsenal.ArsenalConfig.Quality.PERFORMANCE);
            next();
        } else if (step==7 && ArsenalClient.own()!=null && elapsed>11) {
            screenshot(mc,"arsenal-bird-observe-performance");
            if (!dev.arglasses.reconbird.client.BirdCameraView.exitWithEscape(mc)) return;
            if (bird==null || !dev.arglasses.reconbird.client.BirdCameraView.enter(mc,bird,true)) return;
            dev.arglasses.arsenal.ArsenalConfig.QUALITY.set(dev.arglasses.arsenal.ArsenalConfig.Quality.BALANCED);
            next();
        } else if (step==8 && elapsed>8) {
            if(Boolean.getBoolean("xg.waitExit") && ArsenalClient.own()!=null){
                var snap=ArsenalClient.own();
                if(elapsed%3==0 && snap.state().units().stream().anyMatch(u->u.phase(snap.age(0),snap.state().stopAt())==ArsenalPlan.Phase.EXIT))screenshot(mc,"bird-exit-"+elapsed);
                return;
            }
            if (!dev.arglasses.reconbird.client.BirdCameraView.controlsBird(mc))
                throw new AssertionError("Bird did not enter active control");
            if (!Boolean.getBoolean("xg.waitExit") && ArsenalClient.own()==null) throw new AssertionError("Camera change stopped the running mission");
            screenshot(mc,"arsenal-bird-active");
            LogUtils.getLogger().info("STAGE40 bird-key-escape");
            next();
        } else if (step==9 && mc.getCameraEntity()==mc.player) {
            if (dev.arglasses.reconbird.client.BirdCameraView.controlsBird(mc))
                throw new AssertionError("Escape did not return control to the bird");
            LogUtils.getLogger().info("STAGE40 passed bird feed, read-only, active control, and Escape restoration");
            step=-1;mc.stop();
        }
    }

    private static void map(Minecraft mc) {
        var map=mc.screen instanceof dev.arglasses.reconbird.client.HologramMapScreen screen?screen:null;
        if (step==2) {
            if (map==null || map.testMap()==null || map.testMap()[12]==0 || elapsed<20) return;
            var view=map.testMap();
            if (!focusedMap) {
                map.mouseClicked(view[9]-56,view[6]+8,0);
                focusedMap=true;elapsed=0;return;
            }
            if (!ArsenalClient.beginMap()) throw new AssertionError("Map selection unavailable");
            if (!map.mouseClicked(view[7],view[8],0) || !map.mouseReleased(view[7],view[8],0)
                    || ArsenalClient.preview()==null) throw new AssertionError("Map surface gesture did not choose a region");
            if (!map.mouseScrolled(view[7],view[8],0,1) || ArsenalClient.radius()!=9)
                throw new AssertionError("Map preview did not reserve the wheel");
            LogUtils.getLogger().info("STAGE40 map picked {} at player {}",ArsenalClient.preview(),mc.player.blockPosition());
            next();
        } else if (step==3 && elapsed>7) {
            screenshot(mc,"arsenal-map-selection");
            if (!ArsenalClient.beginMap()) throw new AssertionError("Map confirmation unavailable");
            next();
        } else if (step==4 && ArsenalClient.own()!=null && ArsenalClient.own().age(0)>33) {
            screenshot(mc,"arsenal-map-active");
            LogUtils.getLogger().info("STAGE40 F8 selected actual terrain and rendered a live mission");
            next();
        } else if (step==5 && ArsenalClient.own()==null && elapsed>(Integer.getInteger("xg.range",0)>410?240:Integer.getInteger("xg.rise",28)>100?140:35)) {
            LogUtils.getLogger().info("STAGE40 passed map natural end");
            step=-1;mc.stop();
        }
    }

    private static void next() { step++;elapsed=0; }

    private static void prepare(ServerPlayer actor) {
        actor.setGameMode(GameType.CREATIVE);
        dev.arglasses.arsenal.ArsenalConfig.COOLDOWN.set(40);
        Equipment.setWorn(actor,Equipment.stack(GlassesKind.LEFT));
        var level=actor.serverLevel();
        if(Integer.getInteger("xg.range",0)>0)dev.arglasses.arsenal.ArsenalConfig.WORLD_RANGE.set(1024);
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false,actor.server);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,actor.server);
        level.setDayTime(Boolean.getBoolean("arglasses.arsenalNightQa")?13500:5000);
        var origin=actor.blockPosition();
        if(Boolean.getBoolean("arglasses.highQa")){
            actor.getAbilities().flying=true;actor.onUpdateAbilities();
            actor.connection.teleport(actor.getX(),actor.getY()+Integer.getInteger("xg.rise",28),actor.getZ(),0,20);
            for(int x=-23;x<-12;x++)for(int z=63;z<102;z++)for(int y=-1;y>=-3;y--)level.setBlock(origin.offset(x,y,z),y==-3?Blocks.WATER.defaultBlockState():Blocks.AIR.defaultBlockState(),2);
        }
        if(Boolean.getBoolean("arglasses.farQa"))for(int x=5;x<31;x++)for(int z=56;z<106;z++){var q=origin.offset(x,0,z);if(level.hasChunkAt(q))for(int y=0;y<Math.min(8,(x-4)/2);y++)level.setBlock(q.above(y),Blocks.STONE_BRICKS.defaultBlockState(),2);}
        // 仅显式实机验收时在一次性存档布置背景，用砖缝观察折射位移。
        if(Boolean.getBoolean("arglasses.refractionWallQa")) {
            for(int side:new int[]{-1,1}) for(int z=-5;z<54;z++) for(int y=0;y<51;y++){
                var pos=origin.offset(side*51,y,z);
                if(level.hasChunkAt(pos)) level.setBlock(pos,(y%6==0?Blocks.QUARTZ_BRICKS:z%7==0?Blocks.SEA_LANTERN:Blocks.STONE_BRICKS).defaultBlockState(),2);
            }
        }
        if(Boolean.getBoolean("xg.layerQa")){
            actor.getAbilities().flying=true;actor.onUpdateAbilities();actor.connection.teleport(actor.getX(),actor.getY()+5,actor.getZ(),0,14.65f);
            for(int x=-16;x<=16;x++)for(int z=10;z<=42;z++){
                level.setBlock(origin.offset(x,9,z),Blocks.STONE_BRICKS.defaultBlockState(),2);
                level.setBlock(origin.offset(x,14,z),Blocks.STONE_BRICKS.defaultBlockState(),2);
                if(x%6==0&&z%6==0)level.setBlock(origin.offset(x,8,z),Blocks.SEA_LANTERN.defaultBlockState(),2);
            }
        }
        var oldFixtures=level.getEntitiesOfClass(LivingEntity.class,AABB.ofSize(actor.position(),98,56,98),
                entity->entity.getTags().contains("xg-stage40-fixture"));
        oldFixtures.forEach(net.minecraft.world.entity.Entity::discard);
        for (int x=-14;x<=14;x++) for (int z=5;z<(MIXED_VEHICLES?43:31);z++) {
            var base=origin.offset(x,-1,z);
            if (level.hasChunkAt(base)) {
                level.setBlockAndUpdate(base, (z%5==0?Blocks.SMOOTH_STONE:Blocks.POLISHED_ANDESITE).defaultBlockState());
                if (z>7) level.setBlockAndUpdate(base.above(),Blocks.AIR.defaultBlockState());
            }
        }
        for (int x=-6;x<=6;x+=2) for (int row=0;row<(MIXED_VEHICLES?3:1);row++) {
            var zombie=EntityType.HUSK.create(level);
            if (zombie==null) continue;
            zombie.setNoAi(true);
            zombie.addTag("xg-stage40-fixture");
            zombie.setPersistenceRequired();
            var max=zombie.getAttribute(Attributes.MAX_HEALTH);
            if (max!=null) max.setBaseValue(120);
            zombie.setHealth(zombie.getMaxHealth());
            int baseDistance = Boolean.getBoolean("arglasses.farQa")?80:MIXED_VEHICLES && !MAP_CASE && !BIRD_CASE ? 25 : 12;
            zombie.setPos(Vec3.atBottomCenterOf(origin.offset(x,0,baseDistance+row*3+Math.abs(x)%3)));
            if (level.addFreshEntity(zombie)) TARGETS.add(zombie.getUUID());
        }
        fixtureReady=true;
    }

    private static void sample(ServerPlayer actor) {
        var level=actor.serverLevel();
        damaged=0;
        for (UUID id:TARGETS) if (level.getEntity(id) instanceof LivingEntity living && living.getHealth()<living.getMaxHealth()) damaged++;
        var box=AABB.ofSize(actor.position(),420,280,420);
        var projectiles=level.getEntities(actor,box,e->e.getPersistentData().hasUUID("XGArsenalMission"));
        liveShots=projectiles.size();
        if (projectiles.stream().anyMatch(e->!e.getClass().getName().equals("com.tacz.guns.entity.EntityKineticBullet")
                && !e.getClass().getName().equals("com.atsuishio.superbwarfare.entity.projectile.Mk82Entity") && !e.getClass().getName().equals("com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity"))) {
            throw new AssertionError("Used a fallback projectile");
        }
        foreignEntities=level.getEntities(actor,box,e->{
            String host=e.getType().builtInRegistryHolder().key().location().getNamespace();
            return (host.equals("tacz") || host.equals("superbwarfare") || host.equals("arglasses"))
                    && !(e instanceof net.minecraft.world.entity.projectile.Projectile)
                    && !(e instanceof dev.arglasses.reconbird.entity.ReconBirdEntity);
        }).size();
        probeReady=true;
        if (level.getGameTime()%20<5 && step==5)
            LogUtils.getLogger().info("STAGE40 server sample fixtures={} damaged={} active projectiles={}",TARGETS.size(),damaged,liveShots);
    }

    private static void screenshot(Minecraft mc,String name) {
        Screenshot.grab(mc.gameDirectory,name+".png",mc.getMainRenderTarget(),message->{});
    }
}
