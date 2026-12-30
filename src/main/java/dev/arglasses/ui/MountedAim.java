package dev.arglasses.ui;

import dev.arglasses.ballistic.RealtimeIntercept;
import dev.arglasses.projection.HologramPalette;
import dev.arglasses.projection.HologramRenderer;
import dev.arglasses.projection.SpatialPlane;
import dev.arglasses.vehicle.SuperbVehicleAdapter;
import dev.arglasses.vehicle.VehicleReading;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** 只在客户端 tick 选择目标和解算。当前主摄像机矩阵用于渲染和近裁剪。 */
final class MountedAim {
    private static final boolean PROFILE=Boolean.getBoolean("arglasses.aimProfile");
    private static long reportTick=Long.MIN_VALUE;
    private static final Matrix4f MATRIX=new Matrix4f();
    private static final Vector4f POINT=new Vector4f();
    private static Vec3 camera=Vec3.ZERO;
    private static Entity mount, target;
    private static int seat = -1, weaponSlot = -1;
    private static VehicleReading.Role role;
    private static Vec3 lastVelocity=Vec3.ZERO;
    private static Vec3 lastTargetPosition;
    private static SuperbVehicleAdapter.MountedShot shot;
    private static Vec3 borePoint, previousBore, leadPoint, previousLead;
    private static Vec3 impact;
    private static RealtimeIntercept.Launch impactLaunch;
    private static double impactTicks;
    private static long impactTick = Long.MIN_VALUE;
    private static RealtimeIntercept.Solution solution;
    private static boolean air, matrixReady, analysis;
    private static java.util.List<Vec3> analysisPath=java.util.List.of();
    private static long lastLeadTick, solveTick;
    private static float screenX,screenY;

    private MountedAim() {}

    /** 仅在真实载具炮口数据有效时接管弹道辅助层；不接管宿主准心。 */
    static boolean ownsBallisticOverlay(Minecraft mc) {
        return mc != null && mc.player != null && mc.level != null
                && !dev.arglasses.reconbird.client.BirdCameraView.hasBirdCamera(mc)
                && mount != null && mc.player.getVehicle() == mount && mount.isAlive() && !mount.isRemoved()
                && shot != null && shot.launch() != null && shot.launch().valid();
    }

    static void frame(){matrixReady=false;}

    static void toggleAnalysis(){
        if(mount!=null && shot!=null) analysis=!analysis;
    }

    static void camera(RenderLevelStageEvent event){
        if(mount==null)return;
        camera=event.getCamera().getPosition();
        MATRIX.set(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
        matrixReady=true;
    }

    static void tick(Minecraft mc,Entity vehicle,VehicleReading data){
        if(vehicle==null || data==null || mc.level==null || mc.player==null || data.role()==VehicleReading.Role.PASSENGER
                || dev.arglasses.reconbird.client.BirdCameraView.hasBirdCamera(mc)){
            reset();
            return;
        }
        if (mount != vehicle || seat != data.seat() || weaponSlot != data.selected() || role != data.role()) {
            reset();
            mount = vehicle;
            seat = data.seat();
            weaponSlot = data.selected();
            role = data.role();
        }
        var now=SuperbVehicleAdapter.mountedShot(mc.player,vehicle,data);
        if (now != null) {
            var resolved = dev.arglasses.physics.BallisticPredictor.mounted(mc.level, mc.player, vehicle,
                    now.weapon(), now.projectile(), now.launch()).orElse(null);
            now = resolved == null ? null : new SuperbVehicleAdapter.MountedShot(now.weapon(), now.projectile(), resolved);
        }
        boolean changed=shot==null ? now!=null : now==null || !shot.weapon().equals(now.weapon())
                || !shot.projectile().equals(now.projectile());
        shot=now;
        if(PROFILE && changed) com.mojang.logging.LogUtils.getLogger().info("AR QA mounted launch vehicle={} shot={}",
                vehicle.getType(),shot);
        if(changed){
            borePoint=previousBore=leadPoint=previousLead=null;
            solution=null;
            impact=null; impactLaunch=null;
            impactTick=Long.MIN_VALUE;
            target=null;
            lastTargetPosition=null;
        }
        if(shot==null) {analysisPath=java.util.List.of();return;}
        var launch=shot.launch();
        air=isAircraft(data.kind());
        previousBore=borePoint;
        Vec3 end=launch.origin().add(launch.bore().normalize().scale(launch.flight().range()));
        var boreHit=mc.level.clip(new ClipContext(launch.origin(),end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,vehicle));
        borePoint=boreHit.getLocation();
        long time=mc.level.getGameTime();
        updateImpact(mc, vehicle, launch, time);
        Vec3 view=mc.gameRenderer.getMainCamera().getPosition();
        if(target==null || !validTarget(mc,target,vehicle,view) || time%4==0) {
            Entity selected=select(mc,vehicle,view,launch.flight().range());
            if(selected!=target){
                target=selected;
                lastTargetPosition=null;
                lastVelocity=Vec3.ZERO;
                leadPoint=previousLead=null;
                solution=null;
            }
        }
        if(target==null || !validTarget(mc,target,vehicle,view)){
            target=null;
            lastTargetPosition=null;
            leadPoint = previousLead = null;
            solution=null;
            updateAnalysis(mc,vehicle,launch);
            return;
        }
        if (!ClientEvents.allows(dev.arglasses.projection.ProjectionSettings.Feature.LEAD)) {
            leadPoint = previousLead = null;
            solution = null;
            updateAnalysis(mc, vehicle, launch);
            return;
        }
        var observed = dev.arglasses.scan.Targets.ballisticMotion(target).orElse(null);
        if (observed != null) {
            lastTargetPosition = null;
            lastVelocity = Vec3.ZERO;
        }
        var motion = observed != null ? observed : localMotion(target);
        var next = motion==null ? null : dev.arglasses.physics.BallisticPredictor.intercept(launch, motion).orElse(null);
        if(next!=null && pathClear(mc,vehicle,launch,next)) {
            previousLead=leadPoint;
            leadPoint=launch.origin().add(next.direction().scale(launch.origin().distanceTo(next.intercept())));
            lastLeadTick=time;
            solution=next;
        } else {
            solution = null;
            leadPoint = previousLead = null;
        }
        solveTick=time;
        updateAnalysis(mc,vehicle,launch);
    }

    private static RealtimeIntercept.Motion localMotion(Entity target) {
        Vec3 p=target.getBoundingBox().getCenter();
        Vec3 v=target.getDeltaMovement();
        if (lastTargetPosition!=null) {
            Vec3 moved=p.subtract(lastTargetPosition);
            // 位置跳变时等到下一次可靠采样，不把传送或更换追踪对象当成加速。
            if (!dev.arglasses.ballistic.Ballistics.finite(moved) || moved.lengthSqr()>=100) {
                lastTargetPosition=p;
                lastVelocity=Vec3.ZERO;
                return null;
            }
            if (moved.lengthSqr()>.0001) v=moved;
        }
        if (!dev.arglasses.ballistic.Ballistics.finite(v)) return null;
        Vec3 change=lastTargetPosition==null?Vec3.ZERO:v.subtract(lastVelocity);
        if(change.lengthSqr()>.09) change=change.normalize().scale(.3);
        lastVelocity=v;
        lastTargetPosition=p;
        return new RealtimeIntercept.Motion(p, v, change, 3);
    }

    private static void updateImpact(Minecraft mc, Entity vehicle, RealtimeIntercept.Launch launch, long tick) {
        if (!ClientEvents.allows(dev.arglasses.projection.ProjectionSettings.Feature.BALLISTIC)
                || !ClientEvents.componentVisible(LayoutSettings.Element.BALLISTIC)) {
            impact = null;
            impactLaunch = null;
            return;
        }
        Vec3 direction = launch.bore().normalize();
        // 只有静止炮口与完全相同的弹道参数才可跨刻复用。
        if (tick - impactTick == 1 && launch.equals(impactLaunch)) return;
        impact = null;
        impactLaunch = launch;
        impactTick = tick;
        Vec3 point = launch.origin();
        Vec3 velocity = direction.scale(launch.flight().speed()).add(launch.inherited());
        // 只报告已加载世界中的实测碰撞形状；无碰撞的预测终点不能充作弹着点。
        var cell = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int step = 0; step < Math.min(96, launch.flight().lifetime()); step++) {
            Vec3 next = point.add(velocity);
            if (next.distanceToSqr(launch.origin()) > launch.flight().range() * launch.flight().range()
                    || !mc.level.hasChunkAt(cell.set(next.x, next.y, next.z))) return;
            var hit = mc.level.clip(new ClipContext(point, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, vehicle));
            if (hit.getType() != HitResult.Type.MISS) {
                if (!mc.level.getFluidState(hit.getBlockPos()).isEmpty()) return;
                impact = hit.getLocation();
                impactTicks = step + point.distanceTo(impact) / Math.max(.00001, velocity.length());
                return;
            }
            point = next;
            velocity = RealtimeIntercept.advanceVelocity(launch.flight(), direction, velocity);
        }
    }

    private static void updateAnalysis(Minecraft mc,Entity vehicle,RealtimeIntercept.Launch launch){
        if(!analysis) return;
        var aim=solution==null?launch.bore():solution.direction();
        var ticks=solution==null?launch.flight().lifetime():solution.ticks();
        var path=RealtimeIntercept.trajectory(launch,aim,ticks);
        int end=1;
        for(;end<path.size();end++) {
            if(mc.level.clip(new ClipContext(path.get(end-1),path.get(end),ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.ANY,vehicle)).getType()!=HitResult.Type.MISS) break;
        }
        analysisPath=path.isEmpty()?path:path.subList(0,end);
    }

    private static Entity select(Minecraft mc, Entity vehicle,Vec3 view,double range){
        Vec3 look=mc.player.getLookAngle();
        Vec3 end=view.add(look.scale(range));
        var bounds=new AABB(view,end).inflate(24);
        Entity best=null;
        double score=-1;
        int inspected=0;
        for(Entity candidate:mc.level.getEntities(vehicle,bounds,Entity::isAlive)){
            if(++inspected>96)break;
            Vec3 offset=candidate.getBoundingBox().getCenter().subtract(view);
            double squared=offset.lengthSqr();
            if(squared>range*range || squared<4)continue;
            double alignment=look.dot(offset)/Math.sqrt(squared);
            if(alignment<.975) continue;
            double priority=alignment-(squared/(range*range))*.03+(candidate==target?.012:0);
            if(priority>score && (air || candidate instanceof LivingEntity
                    || SuperbVehicleAdapter.kind(candidate)!=VehicleReading.Kind.UNKNOWN)
                    && validTarget(mc,candidate,vehicle,view)){best=candidate;score=priority;}
        }
        return best;
    }

    private static boolean validTarget(Minecraft mc,Entity e,Entity vehicle,Vec3 view){
        if(!e.isAlive() || e.isRemoved() || e.isInvisible() || e==mc.player || e.getRootVehicle()==vehicle
                || (air && !isAircraft(SuperbVehicleAdapter.kind(e))))return false;
        var trace=mc.level.clip(new ClipContext(view,e.getBoundingBox().getCenter(),ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,vehicle));
        return trace.getType()==HitResult.Type.MISS;
    }

    private static boolean isAircraft(VehicleReading.Kind kind){
        return kind==VehicleReading.Kind.PLANE || kind==VehicleReading.Kind.HELICOPTER;
    }

    private static boolean pathClear(Minecraft mc,Entity vehicle,RealtimeIntercept.Launch launch,RealtimeIntercept.Solution prediction){
        Vec3 current=launch.origin();
        Vec3 direction=prediction.direction();
        Vec3 velocity=direction.scale(launch.flight().speed()).add(launch.inherited());
        for(int i=0;i<prediction.ticks();i++){
            Vec3 next=current.add(velocity.scale(Math.min(1,prediction.ticks()-i)));
            if(mc.level.clip(new ClipContext(current,next,ClipContext.Block.COLLIDER,ClipContext.Fluid.ANY,vehicle))
                    .getType()!=HitResult.Type.MISS) return false;
            current=next;
            velocity=RealtimeIntercept.advanceVelocity(launch.flight(),direction,velocity);
        }
        return true;
    }

    static void draw(GuiGraphics g,Minecraft mc,float partial){
        if(PROFILE && mount!=null && mc.level.getGameTime()%40==0 && reportTick!=mc.level.getGameTime()){
            reportTick=mc.level.getGameTime();
            com.mojang.logging.LogUtils.getLogger().info("AR QA aim camera={} shot={} target={} solution={}",
                    matrixReady,shot==null?null:shot.weapon(),target==null?null:target.getType(),solution);
        }
        if(!matrixReady || mount==null || shot==null || mc.player.getVehicle()!=mount || !mount.isAlive())return;
        float fade=Math.clamp(1-(mc.level.getGameTime()-lastLeadTick+partial)/6f,0,1);
        if(analysis && ClientEvents.allows(dev.arglasses.projection.ProjectionSettings.Feature.BALLISTIC)
                && ClientEvents.componentVisible(LayoutSettings.Element.BALLISTIC)) drawAnalysis(g);
        int cyan=HologramPalette.color(HologramPalette.CYAN,.85f);
        Vec3 bore=interpolate(previousBore,borePoint,partial);
        if (analysis && project(bore,g)) mark(g,screenX,screenY,6,cyan,false);
        if (impact != null && project(impact,g)) {
            float x=screenX, y=screenY;
            // 青蓝加号是无散布的地形基线；原装武器准星和锁定提示继续独立出现。
            line(g,x-4,y,x+4,y,cyan);
            line(g,x,y-4,x,y+4,cyan);
            if (solution == null && x+56<g.guiWidth() && y+16<g.guiHeight())
                g.drawString(mc.font,String.format(Locale.ROOT,"%.2f s", impactTicks*.05),
                        Math.round(x+9),Math.round(y+7),cyan);
        }
        if(air && target!=null && target.isAlive() && !target.isRemoved()
                && !ClientEvents.scannerShows(target.getId())){
            var bounds=target.getBoundingBox().move(target.getPosition(partial).subtract(target.position()));
            if(project(bounds.getCenter(),g)){
                float x=screenX,y=screenY;
                float r=9;
                if(project(new Vec3(bounds.getCenter().x,bounds.maxY,bounds.getCenter().z),g))
                    r=Math.clamp(Math.abs(y-screenY)+5,9,37);
                mark(g,x,y,r,cyan,true);
                if(x>=20 && x<g.guiWidth()-20 && y+r+9<g.guiHeight())
                    g.drawCenteredString(mc.font,Component.translatable("vehicle.arglasses.target_distance",
                            Math.round(camera.distanceTo(bounds.getCenter()))),Math.round(x),Math.round(y+r+2),cyan);
            }
        }
        if(ClientEvents.allows(dev.arglasses.projection.ProjectionSettings.Feature.LEAD)
                && target != null && target.isAlive() && !target.isRemoved()
                && ClientEvents.componentVisible(LayoutSettings.Element.LEAD) && fade>0 && leadPoint!=null && project(interpolate(previousLead,leadPoint,partial),g)){
            float x=screenX,y=screenY;
            int ink=HologramPalette.color(0x9ffee4,.90f*fade);
            mark(g,x,y,5,ink,false,true);
            if(solution!=null && mc.level.getGameTime()-solveTick<=1 && y+18<g.guiHeight())
                g.drawString(mc.font,Component.translatable("vehicle.arglasses.intercept",
                        String.format(Locale.ROOT,"%.2f",solution.ticks()/20),
                        String.format(Locale.ROOT,"%.2f",solution.gravitationalDrop())),
                        Math.round(x+9),Math.round(y-4),ink);
        }
    }

    private static void drawAnalysis(GuiGraphics g){
        int color=HologramPalette.color(HologramPalette.CYAN,.50f);
        float x=0,y=0;
        boolean connected=false;
        for(var point:analysisPath){
            if(project(point,g)){
                if(connected)line(g,x,y,screenX,screenY,color);
                x=screenX;y=screenY;connected=true;
            }else connected=false;
        }
    }

    private static Vec3 interpolate(Vec3 a,Vec3 b,float t){return a==null||b==null?b:a.lerp(b,t);}

    private static boolean project(Vec3 position,GuiGraphics g){
        if(position==null)return false;
        var p=position.subtract(camera);
        MATRIX.transform(POINT.set((float)p.x,(float)p.y,(float)p.z,1));
        if(!(POINT.w>.001f)||!Float.isFinite(POINT.w))return false;
        POINT.div(POINT.w);
        if(!(Math.abs(POINT.x)<.97f && Math.abs(POINT.y)<.96f && Math.abs(POINT.z)<=1.001f))return false;
        screenX=(.5f+.5f*POINT.x)*g.guiWidth();
        screenY=(.5f-.5f*POINT.y)*g.guiHeight();
        return true;
    }

    private static void mark(GuiGraphics g,float x,float y,float r,int color,boolean box){
        mark(g,x,y,r,color,box,false);
    }

    private static void mark(GuiGraphics g,float x,float y,float r,int color,boolean box,boolean diamond){
        var plane=SpatialPlane.create(x,y,0,1,2,-6,0,450,50);
        HologramRenderer.projectLocal(g,plane,1,0,()->{
            drawShape(g,r,color,box,diamond);
        });
    }

    private static void drawShape(GuiGraphics g,float r,int color,boolean box,boolean diamond){
        if(diamond){
            line(g,-r,0,0,-r,color);line(g,0,-r,r,0,color);
            line(g,r,0,0,r,color);line(g,0,r,-r,0,color);
        }else if(box){
            for(int i=-1;i<=1;i+=2)for(int j=-1;j<=1;j+=2){
                line(g,i*r,j*r,i*r*.53f,j*r,color);
                line(g,i*r,j*r,i*r,j*r*.53f,color);
            }
        }else {
            for(int i=-1;i<=1;i+=2){
                line(g,i*r,-2,i*r,2,color);line(g,-2,i*r,2,i*r,color);
            }
        }
    }
    private static void line(GuiGraphics g,float a,float b,float c,float d,int color){
        HologramRenderer.linkStroke(g,a,b,c,d,.9f,color,.18f);
    }
    /** Drop cached aiming presentation when the viewing context changes. */
    static void clearPresentation() { reset(); }

    private static void reset(){
        seat = weaponSlot = -1;
        role = null;
        mount=target=null;shot=null; solution=null;lastTargetPosition=null;
        lastVelocity=Vec3.ZERO;borePoint=previousBore=leadPoint=previousLead=null;matrixReady=false;
        analysis=false;analysisPath=java.util.List.of();
        impact=null; impactLaunch=null;impactTick=Long.MIN_VALUE;
    }
}
