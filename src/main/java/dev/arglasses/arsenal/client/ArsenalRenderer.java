package dev.arglasses.arsenal.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import dev.arglasses.ARGlasses;
import dev.arglasses.arsenal.ArsenalConfig;
import dev.arglasses.arsenal.ArsenalPlan;
import dev.arglasses.arsenal.ArsenalPlan.Type;

import dev.arglasses.core.scheduler.PerformanceCoordinator;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import dev.arglasses.arsenal.ArsenalNetwork;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.slf4j.LoggerFactory;

/** 世界空间共用特效缓冲，原始模型与跃迁效果由客户端帧间插值驱动。 */
@EventBusSubscriber(modid=ARGlasses.ID,value=Dist.CLIENT)
public final class ArsenalRenderer {
    private record UnitKey(UUID mission,int unit) {}
    private record Shot(long tick,Vec3 origin,Vec3 direction) {}
    private record Aim(Vec3 previous,Vec3 direction,long tick) {}
    private static final HashMap<UnitKey,Aim> AIMS=new HashMap<>();
    private static final HashMap<UnitKey,Shot> SHOTS=new HashMap<>();
    private static final ByteBufferBuilder MODEL_BUFFER=new ByteBufferBuilder(262144);
    private static final net.minecraft.client.renderer.MultiBufferSource.BufferSource MODELS=
            net.minecraft.client.renderer.MultiBufferSource.immediate(MODEL_BUFFER);
    private static final ByteBufferBuilder BUFFER = new ByteBufferBuilder(196608);
    private static final PerformanceCoordinator DETAIL=new PerformanceCoordinator();
    private static ShaderInstance shader;
    private static int extra;
    private static boolean shaderFailureLogged;

    private ArsenalRenderer() {}

    static void clear() {
        tiers.clear();previousFrame=0;pairFrame=0;
        SHOTS.clear();DigitalDissolve.clear();
        AIMS.clear();
        WarpRefraction.clear();
    }

    static void aim(ArsenalNetwork.Aim aim) {
        var level=Minecraft.getInstance().level;
        if (level==null) return;
        for (var frame:ArsenalClient.missions()) {
            var state=frame.state();
            if (!state.id().equals(aim.mission()) || aim.unit()>=state.units().size()) continue;
            var key=new UnitKey(aim.mission(),aim.unit());
            var previous=AIMS.get(key);
            var from=previous==null?state.units().get(aim.unit()).forward(frame.age(0)):
                    interpolate(previous,level.getGameTime());
            AIMS.put(key,new Aim(from,aim.direction(),level.getGameTime()));
            return;
        }
    }

    private static Vec3 interpolate(Aim aim,double tick) {
        double time=Math.clamp((tick-aim.tick)/3.6,0,1);
        double ease=time*time*(3-2*time);
        double start=Math.atan2(aim.previous.x,aim.previous.z);
        double finish=Math.atan2(aim.direction.x,aim.direction.z);
        double yaw=start+Math.IEEEremainder(finish-start,Math.TAU)*ease;
        double pitch=net.minecraft.util.Mth.lerp(ease,Math.asin(Math.clamp(aim.previous.y,-1,1)),
                Math.asin(Math.clamp(aim.direction.y,-1,1)));
        return new Vec3(Math.sin(yaw)*Math.cos(pitch),Math.sin(pitch),Math.cos(yaw)*Math.cos(pitch));
    }

    static void fire(ArsenalNetwork.Fire fire) {
        for (var frame:ArsenalClient.missions()) {
            var state=frame.state();
            if (!state.id().equals(fire.mission()) || fire.unit()>=state.units().size()) continue;
            var level=Minecraft.getInstance().level;
            if (level==null || !state.dimension().equals(level.dimension().location())) return;
            var key=new UnitKey(fire.mission(),fire.unit());
            SHOTS.put(key,new Shot(level.getGameTime(),fire.origin(),fire.direction()));
            aim(new ArsenalNetwork.Aim(fire.mission(),fire.unit(),fire.direction()));
            var unit=state.units().get(fire.unit());
            ArsenalFieldTest.fired(unit);
            if (isVehicle(unit)) SuperbProjectionModels.sound(unit.content(),fire.origin());
            else TaczProjectionModels.sound(unit.content(),fire.origin());
            return;
        }
    }

    private static boolean isVehicle(ArsenalPlan.Unit unit) {
        return unit.type()==Type.GROUND || unit.type()==Type.AIR;
    }

    @EventBusSubscriber(modid=ARGlasses.ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
    public static final class ModEvents {
        @SubscribeEvent public static void reload(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener)
                    manager->{TaczProjectionModels.invalidate();SuperbProjectionModels.invalidate();});
        }
        @SubscribeEvent public static void shaders(RegisterShadersEvent event) {
            WarpRefraction.register(event);
            ProjectionMaterial.register(event);
            shader=null;
            try {
                event.registerShader(new ShaderInstance(event.getResourceProvider(),ARGlasses.id("arsenal_projection"),
                        DefaultVertexFormat.POSITION_COLOR),value->shader=value);
            } catch (IOException | RuntimeException failure) {
                if (!shaderFailureLogged) LoggerFactory.getLogger(ArsenalRenderer.class).warn(
                        "Arsenal shader unavailable. Using standard position-color geometry.",failure);
                shaderFailureLogged=true;
            }
        }
    }

    private static long sampleStart;
    private static long previousFrame;
    private static final java.util.Map<UnitKey,Integer> tiers=new java.util.HashMap<>();
    private static int pairFrame;
    private static void capture(int id,String pass){
        if(id==0)return;
        var mc=Minecraft.getInstance();
        net.minecraft.client.Screenshot.grab(mc.gameDirectory,"pair-"+id+"-"+pass+".png",mc.getMainRenderTarget(),msg->{});
    }
    private static int frames;
    @SubscribeEvent public static void draw(RenderLevelStageEvent event) {
        if (event.getStage()!=RenderLevelStageEvent.Stage.AFTER_PARTICLES || event.getPoseStack()==null) return;
        var level=Minecraft.getInstance().level;
        if (level==null) return;
        long now=level.getGameTime();
        SHOTS.values().removeIf(shot->now-shot.tick()>16);
        var snapshots=ArsenalClient.missions();
        var preview=ArsenalClient.preview();
        if (snapshots.isEmpty()) AIMS.clear();
        else AIMS.keySet().removeIf(key->snapshots.stream().noneMatch(frame->frame.state().id().equals(key.mission)));
        AreaFilm.clean(level,now,snapshots.isEmpty() && preview==null);
        if(snapshots.isEmpty()){tiers.clear();previousFrame=0;}else tiers.keySet().removeIf(k->snapshots.stream().noneMatch(s->s.state().id().equals(k.mission())));
        DigitalDissolve.advance(now+event.getPartialTick().getGameTimeDeltaPartialTick(false),snapshots);
        if (snapshots.isEmpty() && preview==null) return;
        if(Boolean.getBoolean("arglasses.farQa") && dev.arglasses.client.camera.ReconCameraRenderer.captureTarget()==null){
            long nanos=System.nanoTime();
            if(previousFrame!=0 && nanos-previousFrame<1000000000L)com.mojang.logging.LogUtils.getLogger().info("CP5 frameUs={}",(nanos-previousFrame)/1000);previousFrame=nanos;
            if(sampleStart==0)sampleStart=nanos;
            else if(++frames==15){
                com.mojang.logging.LogUtils.getLogger().info("CP4 primary 15 frames meanMs={}",(nanos-sampleStart)/15000000.);
                frames=0;sampleStart=nanos;
            }
        }
        var cam=event.getCamera().getPosition();
        var pose=event.getPoseStack();
        boolean glitch=ArsenalConfig.GLITCH.get();
        var quality=ArsenalConfig.QUALITY.get();
        int budget=switch(quality) { case QUALITY->32; case BALANCED->20; case PERFORMANCE->9; };
        int fps=Minecraft.getInstance().getFps();
        if(fps>0 && fps<24) budget=Math.min(budget,9);
        else if(fps>0 && fps<40) budget=Math.min(budget,20);
        if (DETAIL.frameDue(System.nanoTime(),12)) extra=(int)(budget*ArsenalConfig.PARTICLES.get());
        int pair=0;
        if(Boolean.getBoolean("arglasses.arsenalFieldQa") && Boolean.getBoolean("xg.pairs") && !snapshots.isEmpty() && dev.arglasses.client.camera.ReconCameraRenderer.captureTarget()==null){
            int n=++pairFrame;if(n>=14&&n<=78&&n%4==2)pair=n;
        }
        capture(pair,"before");
        var out=new BufferBuilder(BUFFER,VertexFormat.Mode.TRIANGLES,DefaultVertexFormat.POSITION_COLOR);
        var lenses=new ArrayList<WarpRefraction.Lens>();
        double partial=event.getPartialTick().getGameTimeDeltaPartialTick(false);
        pose.pushPose();
        try {
            pose.translate(-cam.x,-cam.y,-cam.z);
            if (preview!=null) {
                AreaFilm.draw(level,preview,ArsenalClient.radius(),cam,event.getFrustum(),pose.last().pose());
            }
            for (var snap:snapshots) {
                var state=snap.state();
                var center=Vec3.atCenterOf(state.center());
                AreaFilm.draw(level,state.center(),state.radius(),cam,event.getFrustum(),pose.last().pose());
                double age=snap.age(partial);
                for (int i=0;i<state.units().size();i++) {
                    var unit=state.units().get(i);
                    var phase=unit.phase(age,state.stopAt());
                    if (phase==ArsenalPlan.Phase.WAITING || phase==ArsenalPlan.Phase.DONE) continue;
                    var point = center.add(unit.position(age, state.stopAt()));
                    double extent = unit.radius();
                    double distance = point.distanceToSqr(cam);
                    // A moving spectator or bird can enter a lane after the original reservation.
                    double minimum = 2.0 + extent * 1.9;
                    if (distance < minimum * minimum || distance > Math.pow(ArsenalConfig.MODELS.get(),2)) continue;
                    double frustumExtent = extent * (phase == ArsenalPlan.Phase.ENTRY ? 10.0 : 2.25);
                    if (!event.getFrustum().isVisible(AABB.ofSize(point, frustumExtent, frustumExtent, frustumExtent))) continue;
                    var key=new UnitKey(state.id(),i);
                    var shot=SHOTS.get(key);
                    var tracked=AIMS.get(key);
                    var aim=tracked==null?unit.forward(age,state.stopAt()):interpolate(tracked,now+partial);
                    double firingAge=shot==null?100:now-shot.tick()+partial;
                    double meters=Math.sqrt(distance);
                    var tierKey=new UnitKey(state.id(),i+(dev.arglasses.client.camera.ReconCameraRenderer.captureTarget()!=null?64:0));
                    int tier=tiers.getOrDefault(tierKey,0);
                    while(tier<3 && meters>(tier==0?64:tier==1?128:240)+6)tier++;
                    while(tier>0 && meters<(tier==1?64:tier==2?128:240)-6)tier--;
                    Integer old=tiers.put(tierKey,tier);
                    if((old==null||old!=tier)&&Boolean.getBoolean("arglasses.arsenalFieldQa")) com.mojang.logging.LogUtils.getLogger().info("CP5 {} camera={} model={} meters={} tier={} loaded={}",unit.content(),cam,point,meters,tier,level.hasChunkAt(net.minecraft.core.BlockPos.containing(point)));
                    int localBudget=Math.min(budget,switch(tier){case 0->32;case 1->9;case 2->5;default->2;});
                    if (dev.arglasses.client.camera.ReconCameraRenderer.captureTarget()!=null) localBudget = Math.min(localBudget, 20);
                    long begin=System.nanoTime();
                    model(out,lenses,pose,key,point,unit,phase,age,state.stopAt(),glitch,tier,localBudget,distance,cam,aim,shot,firingAge);
                    AreaFilm.modelNs+=System.nanoTime()-begin;AreaFilm.models++;
                }
            }
            DigitalDissolve.draw(out,pose.last().pose(),cam,new Vec3(event.getCamera().getLeftVector()),new Vec3(event.getCamera().getUpVector()));
            int lensBudget = quality==ArsenalConfig.Quality.PERFORMANCE ? 2 : dev.arglasses.client.camera.ReconCameraRenderer.captureTarget()!=null ? 4
                    : quality==ArsenalConfig.Quality.QUALITY ? 10 : 6;
            if (lenses.size()>lensBudget) {
                lenses.sort(java.util.Comparator.comparingDouble(lens->lens.center().distanceToSqr(cam)));
                lenses.subList(lensBudget,lenses.size()).clear();
            }
            WarpRefraction.draw(lenses,pose,event.getCamera(),quality);
            MODELS.endBatch();
            capture(pair,"models");
        } finally {
            pose.popPose();
        }
        var mesh=out.build();
        if (mesh==null) return;
        var prior=RenderSystem.getShader();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(()->glitch && quality!=ArsenalConfig.Quality.PERFORMANCE && shader!=null?shader:GameRenderer.getPositionColorShader());
        try { BufferUploader.drawWithShader(mesh); }
        finally {
            RenderSystem.setShader(()->prior);
            RenderSystem.enableCull();
            RenderSystem.disableBlend();
            RenderSystem.depthMask(true);
        }
    }

    private static void model(BufferBuilder out,List<WarpRefraction.Lens> lenses,PoseStack pose,UnitKey key,Vec3 point,ArsenalPlan.Unit unit,ArsenalPlan.Phase phase,
                              double age,int stop,boolean glitch,int tier,int detail,double distance,Vec3 camera,Vec3 aim,Shot shot,double firingAge) {
        var type=unit.type();
        boolean entering=phase==ArsenalPlan.Phase.ENTRY, leaving=phase==ArsenalPlan.Phase.EXIT;
        double life=entering?(age-unit.start())/ArsenalPlan.ENTRY:leaving?
                (age-(stop>=0?Math.min(stop,unit.doneFiring()):unit.doneFiring()))/ArsenalPlan.EXIT:1;
        life=Math.clamp(life,0,1);
        double wave=entering?Math.pow(Math.sin(life*Math.PI),.68):0;
        // 取消发生在入场中途时，沿用取消瞬间的显形进度，防止模型闪回完整尺寸。
        double entryProgress=entering?life:Math.clamp((unit.exitAt(stop)-unit.start())/(double)ArsenalPlan.ENTRY,0,1);

        // 压缩先于模型显形，靠近航道末端时伸长量连续归零。
        double initial=smooth(entryProgress/.18)*(1-smooth((entryProgress-.21)/.64));
        double strain=initial*.38*(leaving?1-smooth(life/.22):1);
        double scale=isVehicle(unit)?unit.radius()*.49:Math.max(type.scale*.68,TaczProjectionModels.extent(unit.content()));
        double strength=ArsenalConfig.DISTORTION.get(),trail=ArsenalConfig.TRAIL.get();
        double opacity=ArsenalConfig.OPACITY.get()*smooth((entryProgress-.12)/.12);
        var body=isVehicle(unit)?unit.forward(age,stop):aim;
        if (shot!=null && firingAge<1.9 && type!=Type.AIR) aim=shot.direction;
        if (!isVehicle(unit)) body=aim;
        var axis=isVehicle(unit)?body:unit.forward(age,stop);
        double amplitude=switch(type) { case AIR -> 3.1; case GROUND -> 1.55; case HEAVY -> 1.16; case LIGHT -> .86; };
        double stretch=1+strain*amplitude*ArsenalConfig.STRETCH.get();
        // 只淡化当前摄像机附近的投影，不移动服务器航道或其他观察者的画面。
        double near=2+unit.radius()*1.9;
        Vec3 toEye=camera.subtract(point);
        double excess=unit.radius()*(stretch-1);
        double axial=Math.clamp(toEye.dot(axis),-excess,excess);
        double clearance=toEye.subtract(axis.scale(axial)).length();
        double visibility=smooth((ArsenalConfig.MODELS.get()-Math.sqrt(distance))/16)*smooth((clearance-near)/(unit.radius()*.8+1));
        opacity*=visibility;
        opacity=Math.min(.95,opacity*(1+.32*smooth((Math.sqrt(distance)-55)/190)));
        wave*=visibility;
        var normal=Rift.normal(unit,axis);
        // 穿越位置取实际轨迹在门中央时的点。视觉位移绝不回写发射位置。
        Vec3 gate=point;boolean cutting=false;
        if((entering||leaving)&&visibility>.01&&distance<Math.pow(ArsenalConfig.WAVES.get(),2)){
            double transit=entering?unit.start()+ArsenalPlan.ENTRY*.31:unit.exitAt(stop)+ArsenalPlan.EXIT*.45;
            gate=unit.crossing()?point.add(unit.position(transit,stop).subtract(unit.position(age,stop))):
                    point.subtract(normal.scale(unit.radius()*1.09));
            double power=visibility*ArsenalConfig.WAVE.get();
            cutting=power>.005;
            Rift.draw(out,pose.last().pose(),unit,gate,normal,life,leaving,power,tier);
            if(strength>0)lenses.add(new WarpRefraction.Lens(gate,normal,(float)unit.radius(),
                (float)(strength*power*Math.sin(Math.PI*life)),(float)life));
        }
        if(leaving && life>=DigitalDissolve.BODY_END)return;
        if (opacity<.012 && wave<=0) return;
        var center = point;
        {
            double spread = -1.2*(1-entryProgress)*(1-entryProgress)*(leaving?1-smooth(life/.27):1);
            center = point.add(axis.scale(spread*strength*Math.max(1,unit.radius()*.67)));
            if(!unit.crossing()){
                // 载具沿门法线驶出。重型结构保留末段制动，枪械快速稳定；仅控制渲染坐标。
                double duration=switch(unit.type()){
                    case LIGHT -> .43;
                    case GROUND -> .74;
                    default -> .63;
                };
                // 中途取消时从取消帧的实际位置回退，避免未穿门的模型瞬间跳到作战位。
                double entered=smooth((entryProgress-.145)/duration);
                if(unit.type()==ArsenalPlan.Type.GROUND)
                    entered+=.046*Math.sin(Math.PI*entryProgress)*smooth(entryProgress/.72);
                double pull=1-entered*(leaving?1-smooth((life-.11)/.64):1);
                center=point.subtract(normal.scale(unit.radius()*2.38*pull));
            }
        }
        if (!leaving && shot!=null && firingAge<1.9 && !isVehicle(unit)) center=shot.origin.subtract(aim.scale(.65));
        if (shot!=null && firingAge<1.7 && isVehicle(unit)) {
            double flash=Math.max(0,1-firingAge/1.7);
            pulse(out,pose.last().pose(),shot.origin,shot.direction,.14+flash*.21,.05,ink(0xc9f5ff,flash*.9),10);
            ribbon(out,pose.last().pose(),shot.origin,shot.origin.add(shot.direction.scale(flash*.93)),.05,ink(0xffe9d1,flash));
        }
        if (wave > 0) {
            var m=pose.last().pose();
            if (!cutting && strength>0 && ArsenalConfig.WAVE.get()>0 && distance<Math.pow(ArsenalConfig.WAVES.get(),2)) {
                float radius=(float)Math.min(unit.radius()*(1.36+.63*wave),Math.sqrt(distance)*.245);
                lenses.add(new WarpRefraction.Lens(center.add(axis.scale(-unit.radius()*.36)),
                        axis,radius,(float)(Math.min(1,wave*strength*ArsenalConfig.WAVE.get()*(1.08+.035*unit.radius()))),(float)life));
            }
            if (glitch && detail>9 && ArsenalConfig.INTERFERENCE.get()>0) {
                Vec3 right=new Vec3(axis.z,0,-axis.x).normalize(), up=axis.cross(right);
                int count=Math.min(extra,distance>65*65?3:7);
                for (int i=0;i<count;i++) {
                    double a=unit.seed()+i*2.4, reach=scale*(.45+wave*.4);
                    Vec3 pixel=center.add(right.scale(Math.cos(a)*reach)).add(up.scale(Math.sin(a)*reach))
                            .subtract(axis.scale(strain*scale*(i%3)*.28));
                    fragment(out,m,pixel,right,up,scale*.013,ink(0x96dbed,wave*.46*ArsenalConfig.INTERFERENCE.get()));
                }
            }
        }

        var worldMatrix=pose.last().pose();
        pose.pushPose();
        try {
            pose.translate(center.x,center.y,center.z);
            // 在世界航向坐标系内进行非均匀缩放，然后还原坐标基，独立保留炮塔和武器朝向。
            if (strain>0) {
                var travel=new org.joml.Quaternionf().rotationTo(0,0,1,(float)axis.x,(float)axis.y,(float)axis.z);
                pose.mulPose(travel);
                float transverse=(float)Math.pow(stretch,-.37);
                pose.scale(transverse,transverse,(float)stretch);
                pose.mulPose(travel.conjugate());
            }
            pose.mulPose(Axis.YP.rotation((float)Math.atan2(body.x,body.z)));
            pose.mulPose(Axis.XP.rotation((float)-Math.asin(Math.clamp(body.y,-1,1))));
            if (isVehicle(unit)) pose.mulPose(Axis.ZP.rotation((float)unit.bank(age)));
            int theme=ArsenalConfig.COLOR.get();
            var level=Minecraft.getInstance().level;
            float daylight=level.getMaxLocalRawBrightness(net.minecraft.core.BlockPos.containing(point))/15f;
            float exposure=.80f+.09f*(float)smooth((Math.sqrt(distance)-64)/180)+daylight*.10f+(float)Math.max(0,1-firingAge/2)*.09f;
            float r=exposure*(.84f+(theme>>16&255)/1780f);
            float g=exposure*(.84f+(theme>>8&255)/1780f);
            float b=exposure*(.84f+(theme&255)/1780f);
            double interference=glitch?ArsenalConfig.INTERFERENCE.get():0;
            int flicker=Math.floorMod((int)age+unit.seed(),83+Math.floorMod(unit.seed(),41));
            double split=interference*Math.max(wave, flicker<4 ? Math.sin(Math.PI*flicker/4)*.38 : 0);
            if (opacity<.015) return;
            if (!cutting && strain>.10 && trail>0 && detail>9) {
                // 残影复用已缓存的宿主模型；将世界航向转入模型局部坐标。
                Vec3 local=dev.arglasses.arsenal.ProjectionPose.chassisAim(axis,body,isVehicle(unit)?unit.bank(age):0);
                int copies=detail>20?2:1;
                for(int k=copies;k>0;k--) {
                    double lag=-scale*.54*strain*trail*k;
                    pose.pushPose();
                    try {
                        pose.translate(local.x*lag,local.y*lag,local.z*lag);
                        drawHost(MODELS,pose,unit,body,aim,age,firingAge,.53f,.85f,1f,
                                (float)(opacity*strain*.24/k),false,ProjectionMaterial.parameters(unit.seed(),0),false);
                    } finally { pose.popPose(); }
                }
            }
            if (!cutting && !leaving && split>.24 && distance<52*52 && detail>9) {
                echo(pose,unit,body,aim,age,-.07*scale*split,1,.41f,.63f,(float)(opacity*.21*split));
                echo(pose,unit,body,aim,age,.065*scale*split,.47f,.78f,1,(float)(opacity*.23*split));
            }
            // 每个投影独立的放电周期，电弧和故障开关相互独立。
            double cycle=(age+Math.floorMod(unit.seed(),113))%(87+Math.floorMod(unit.seed(),37));
            double pulse=cycle<6?Math.sin(cycle*Math.PI/6)*.32:0;
            double surge=leaving?0:smooth((age-unit.start()-ArsenalPlan.ENTRY*.52)/5)*(1-smooth((age-unit.start()-ArsenalPlan.ENTRY)/8));
            double arc=Math.max(pulse,surge)*ArsenalConfig.ARC.get()*(detail<=9?.55:1);
            int overlay = ProjectionMaterial.parameters(unit.seed(), Math.max(split,surge*interference),arc);
            boolean rightMuzzle = unit.rotorcraft() && shot != null
                    && shot.origin.subtract(point).dot(new Vec3(body.z,0,-body.x)) > 0;
            var dissolve=leaving?new DigitalDissolve(MODELS,worldMatrix,key.mission(),key.unit(),unit,center,age,stop,life,tier,detail):null;
            // 穿越型飞机尾随门面退出，其他型号沿展开的逆方向回收。仅在穿门窗口内启用裁切。
            net.minecraft.client.renderer.MultiBufferSource source=leaving?dissolve:MODELS;
            if(cutting&&(leaving||unit.crossing()||life<.82)){
                var n=unit.crossing()&&leaving?normal.scale(-1):normal;
                // 先让实体完整穿过裁切面，再解除门后半空间裁切。
                double slack=unit.crossing()?0:unit.radius()*.28*(leaving?1-smooth(life/.2):smooth((life-.62)/.20));
                source=new GateSlice(source,worldMatrix,gate.subtract(n.scale(slack)),n);
            }
            boolean visible=drawHost(source,pose,unit,body,aim,age,firingAge,r,g,b,(float)opacity,!leaving,overlay,rightMuzzle,tier);
            if(visible && leaving)dissolve.finish();
            if (visible) {
                if(!leaving && arc>.035 && distance<196*196)
                    corona(out,worldMatrix,center,camera,axis,unit,age,Math.min(1,arc*opacity*1.45),detail);
                ArsenalFieldTest.rendered(unit);
                ArsenalFieldTest.warpSample(unit,phase,age,stretch);
            }
        } finally { pose.popPose(); }
    }

    private static boolean drawHost(net.minecraft.client.renderer.MultiBufferSource buffers,PoseStack pose,ArsenalPlan.Unit unit,Vec3 body,Vec3 aim,double age,
                                    double firingAge,float r,float g,float b,float opacity,boolean flash,int overlay,boolean rightMuzzle,int... lod) {
        if (isVehicle(unit)) {
            double progress = Math.clamp((age-unit.start())/(unit.doneFiring()+ArsenalPlan.EXIT-unit.start()),0,1);
            return SuperbProjectionModels.render(unit.content(),pose,buffers,body,aim,age-unit.start(),
                    progress * unit.orbit(),unit.bank(age),firingAge,lod.length==0?0:lod[0],rightMuzzle,r,g,b,opacity,overlay);
        }
        return TaczProjectionModels.render(unit.content(),pose,buffers,r,g,b,opacity,overlay,firingAge,flash);
    }

    /** 利用当前相机的投影平面生成短促分叉，直接复用现有透明批次。 */
    private static void corona(BufferBuilder out, Matrix4f m, Vec3 p, Vec3 eye, Vec3 axis,
                               ArsenalPlan.Unit u,double age,double power,int detail) {
        double size=u.radius();
        Vec3 ray=eye.subtract(p).normalize();
        Vec3 side=ray.cross(axis);
        if(side.lengthSqr()<1e-6) side=ray.cross(Math.abs(ray.y)<.9?new Vec3(0,1,0):new Vec3(1,0,0));
        side=side.normalize();
        Vec3 along=side.cross(ray).normalize();
        int count=detail<=9?1:Math.min(detail>20?5:4,2+(int)(size*.38));
        double width=Math.clamp(eye.distanceTo(p)*.0011,.008,size*.026);
        double clock=age/(2.6+Math.floorMod(u.seed(),9)*.13);
        for(int i=0;i<count;i++) {
            double t=clock+i*.37;
            var rng=new java.util.SplittableRandom(u.seed()*7919L+(long)t*379L+i*173L);
            double alpha=power*(.45+.55*Math.sin(Math.PI*(t-Math.floor(t))));
            double sign=rng.nextBoolean()?1:-1;
            Vec3 base=p.add(0,u.type()==Type.GROUND?size*.32:0,0)
                    .add(along.scale(size*rng.nextDouble(-.23,.23))).add(ray.scale(size*.13));
            Vec3 span=along.scale(size*rng.nextDouble(.17,.36)*(rng.nextBoolean()?1:-1));
            Vec3 prev=base;
            double bend=rng.nextDouble(.16,.32);
            for(int j=1;j<=10;j++) {
                double f=j*.1;
                Vec3 next=base.add(span.scale(f)).add(side.scale(sign*size*Math.sin(Math.PI*f)*(bend+rng.nextDouble(-.048,.048))));
                spark(out,m,prev,next,ray,width,alpha);
                if(j==5 && detail>9) {
                    Vec3 fork=next.add(side.scale(sign*size*.067)).subtract(span.scale(.07));
                    spark(out,m,next,fork,ray,width*.7,alpha*.8);
                    spark(out,m,fork,fork.add(side.scale(sign*size*.045)).add(span.scale(.19)),ray,width*.45,alpha*.52);
                }
                prev=next;
            }
        }
    }

    private static void spark(BufferBuilder out,Matrix4f m,Vec3 p,Vec3 q,Vec3 ray,double w,double alpha) {
        Vec3 n=q.subtract(p).cross(ray).normalize();
        for(int layer=0;layer<2;layer++) {
            Vec3 d=n.scale(w*(layer==0?2.8:.66));
            Vec3 a=p.subtract(d),b=q.subtract(d),c=q.add(d),e=p.add(d);
            quad(out,m,(float)a.x,(float)a.y,(float)a.z,(float)b.x,(float)b.y,(float)b.z,
                (float)c.x,(float)c.y,(float)c.z,(float)e.x,(float)e.y,(float)e.z,
                ink(layer==0?0x647aff:0xcafaff,alpha*(layer==0?.34:1)));
        }
    }

    private static void fragment(BufferBuilder out, Matrix4f matrix, Vec3 center, Vec3 right, Vec3 up, double size, int color) {
        Vec3 horizontal=right.scale(size*1.7), vertical=up.scale(size);
        var a=center.subtract(horizontal).subtract(vertical);
        var b=center.add(horizontal).subtract(vertical);
        var c=center.add(horizontal).add(vertical);
        var d=center.subtract(horizontal).add(vertical);
        quad(out,matrix,(float)a.x,(float)a.y,(float)a.z,(float)b.x,(float)b.y,(float)b.z,
                (float)c.x,(float)c.y,(float)c.z,(float)d.x,(float)d.y,(float)d.z,color);
    }

    private static void echo(PoseStack pose,ArsenalPlan.Unit unit,Vec3 body,Vec3 aim,double time,double shift,float r,float g,float b,float alpha) {
        pose.pushPose();
        try {
            pose.translate(shift,0,0);
            drawHost(MODELS,pose,unit,body,aim,time,100,r,g,b,alpha,false,ProjectionMaterial.parameters(unit.seed(),0),false);
        } finally { pose.popPose(); }
    }

    private static double smooth(double x) { x=Math.clamp(x,0,1); return x*x*(3-2*x); }

    private static int ink(int color,double alpha) { return (int)(Math.clamp(alpha,0,1)*255)<<24 | color&0xffffff; }

    private static void pulse(BufferBuilder out,Matrix4f matrix,Vec3 center,Vec3 axis,double radius,double width,int color,int faces) {
        Vec3 right=new Vec3(axis.z,0,-axis.x).normalize();
        if (right.lengthSqr()<.001) right=new Vec3(1,0,0);
        Vec3 up=axis.cross(right);
        for (int i=0;i<faces;i++) {
            double a=i*Math.TAU/faces,b=(i+1)*Math.TAU/faces;
            Vec3 u=right.scale(Math.cos(a)).add(up.scale(Math.sin(a)));
            Vec3 v=right.scale(Math.cos(b)).add(up.scale(Math.sin(b)));
            Vec3 p=center.add(u.scale(radius)),q=center.add(v.scale(radius));
            Vec3 s=center.add(v.scale(radius+width)),t=center.add(u.scale(radius+width));
            quad(out,matrix,(float)p.x,(float)p.y,(float)p.z,(float)q.x,(float)q.y,(float)q.z,
                    (float)s.x,(float)s.y,(float)s.z,(float)t.x,(float)t.y,(float)t.z,color);
        }
    }

    private static void ring(BufferBuilder out,Matrix4f m,Vec3 center,double r,double width,int color,int faces,boolean vertical) {
        for (int i=0;i<faces;i++) {
            double a=i*Math.TAU/faces,b=(i+1)*Math.TAU/faces;
            Vec3 d=new Vec3(Math.cos(a),vertical?Math.sin(a):0,vertical?0:Math.sin(a));
            Vec3 e=new Vec3(Math.cos(b),vertical?Math.sin(b):0,vertical?0:Math.sin(b));
            Vec3 p=center.add(d.scale(r)),q=center.add(e.scale(r)),s=center.add(e.scale(r+width)),t=center.add(d.scale(r+width));
            quad(out,m,(float)p.x,(float)p.y,(float)p.z,(float)q.x,(float)q.y,(float)q.z,
                    (float)s.x,(float)s.y,(float)s.z,(float)t.x,(float)t.y,(float)t.z,color);
        }
    }
    private static void ribbon(BufferBuilder out,Matrix4f m,Vec3 p,Vec3 q,double width,int color) {
        quad(out,m,(float)p.x,(float)p.y,(float)p.z,(float)q.x,(float)q.y,(float)q.z,
                (float)(q.x+width),(float)(q.y+width),(float)(q.z+width),
                (float)(p.x+width),(float)(p.y+width),(float)(p.z+width),color);
    }
    static void quad(BufferBuilder out,Matrix4f m,float x,float y,float z,float a,float b,float c,float d,float e,float f,float g,float h,float i,int color) {
        triangle(out,m,x,y,z,a,b,c,d,e,f,color);
        triangle(out,m,d,e,f,g,h,i,x,y,z,color);
    }
    private static void triangle(BufferBuilder out,Matrix4f m,float x,float y,float z,float a,float b,float c,float d,float e,float f,int color) {
        out.addVertex(m,x,y,z).setColor(color);out.addVertex(m,a,b,c).setColor(color);out.addVertex(m,d,e,f).setColor(color);
    }
}
