package dev.arglasses.sandbox;

import java.util.*;
import com.mojang.blaze3d.vertex.*;
import com.mojang.blaze3d.systems.RenderSystem;
import org.joml.Matrix4f;
import net.minecraft.client.renderer.GameRenderer;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import java.util.concurrent.*;
import java.nio.file.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.*;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.tags.FluidTags;
import dev.arglasses.client.map.MapAtlas;
import dev.arglasses.ui.ClientEvents;
import dev.arglasses.arsenal.ArsenalConfig;
import net.minecraft.network.chat.Component;
import static dev.arglasses.sandbox.TableScene.*;
import static java.lang.Math.*;

/** 可取消的分段导航。主线程限时采样，工作线程只持有只读碰撞数据，禁止访问世界。 */
public final class Trail {
    static final ExecutorService pool=new ThreadPoolExecutor(1,1,15,TimeUnit.SECONDS,new ArrayBlockingQueue<>(2),
        r->{Thread t=new Thread(r,"XG path");t.setDaemon(true);return t;},(incoming,executor)->{
            // DiscardOldestPolicy 只丢节点，不结束 Future，导致等待方永久卡在 isDone。
            if(executor.isShutdown()){if(incoming instanceof Future<?> future)future.cancel(false);return;}
            Runnable dropped=executor.getQueue().poll();
            if(dropped instanceof Future<?> future)future.cancel(false);
            executor.execute(incoming);
        });
    static final ArrayDeque<BlockPos> queue=new ArrayDeque<>();
    static List<BlockPos> savedQueue=List.of();
    static int savedMode;
    static double bodyWidth,bodyHeight;
    static BlockPos goal; static boolean preview,partial,dirty,arrived,deadEnd;
    static int mode,clock,next,style,changedAt;
    static List<Vec3> path=List.of();
    static Snapshot reading; static Future<Result> job;
    static Path store;static String status="";
    static boolean equipped(){return mc.player!=null&&dev.arglasses.equipment.Equipment.kind(dev.arglasses.equipment.Equipment.worn(mc.player))!=null;}
    static void cancelJob(){reading=null;if(job!=null)job.cancel(true);job=null;}
    static void clear(){Road.clear();cancelJob();savedQueue=List.of();mode=0;notice=0;queue.clear();goal=null;path=List.of();preview=false;arrived=false;store=null;status="";next=0;}
    static void select(BlockPos p,boolean draft){
        if(draft&&!preview){savedQueue=List.copyOf(queue);savedMode=mode;}
        if(!draft)savedQueue=List.of();
        Road.retire();cancelJob();goal=p;deadEnd=false;preview=draft;path=List.of();next=0;arrived=false;partial=false;dirty=false;
        status=p==null?"":"planning";
        if(!draft){ClientEvents.selectMapWaypoint(p);save();}
    }
    static void save(){
        if(store==null||preview)return;
        Path dest=store;
        List<String> lines=new ArrayList<>();
        if(goal!=null){lines.add("mode="+mode);lines.add(""+goal.asLong());for(var p:queue)lines.add(""+p.asLong());}
        try{Archive.io.execute(()->{
            try{
                Files.createDirectories(dest.getParent());
                Path tmp=dest.resolveSibling("route.tmp");
                Files.write(tmp,lines);
                try{Files.move(tmp,dest,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
                catch(AtomicMoveNotSupportedException unsupported){Files.move(tmp,dest,StandardCopyOption.REPLACE_EXISTING);}
            }catch(Exception ex){com.mojang.logging.LogUtils.getLogger().warn("Cannot save local waypoints",ex);}
        });}catch(RejectedExecutionException ignored){}
    }
    static void restore(){
        var a=MapAtlas.current();if(!MapAtlas.attachedTo(level,mc.player.getUUID())||!a.ready()||!a.writable()||store!=null)return;
        store=a.tableFolder().resolve("route.v1");
        if(goal!=null||ClientEvents.destination()!=null){if(goal!=null)save();return;}
        try{
            if(!Files.exists(store)||Files.size(store)>1024)return;
            for(String l:Files.readAllLines(store)){
                if(l.startsWith("mode=")){mode=Math.clamp(Integer.parseInt(l.substring(5)),0,3);continue;}
                if(queue.size()>=17)throw new IllegalArgumentException();
                var p=BlockPos.of(Long.parseLong(l));
                if(level.isOutsideBuildHeight(p)||!level.getWorldBorder().isWithinBounds(p))throw new IllegalArgumentException();
                queue.add(p);
            }
            if(!queue.isEmpty())select(queue.remove(),false);
        }catch(Exception bad){queue.clear();mode=0;}
    }
    static void abandon(){
        if(!preview)return;
        Road.retire();preview=false;goal=ClientEvents.destination();queue.clear();queue.addAll(savedQueue);savedQueue=List.of();mode=savedMode;path=List.of();status="";cancelJob();next=0;
    }
    static void changed(BlockPos p){
        if(goal==null)return;
        if(reading!=null&&reading.contains(p)||job!=null&&mc.player!=null&&p.closerToCenterThan(mc.player.position(),48)){
            dirty=true;return;
        }
        for(var v:path)if(p.closerToCenterThan(v,2.6)){dirty=true;break;}
    }
    static void tick(){
        clock++;Road.tick();
        if(!equipped()){Road.clear();cancelJob();path=List.of();next=0;return;}
        restore();
        if(!preview&&!Objects.equals(goal,ClientEvents.destination())){queue.clear();select(ClientEvents.destination(),false);}
        if(goal==null){if(arrived&&clock-changedAt>15){path=List.of();Road.clear();}return;}
        var p=mc.player;var body=p.getVehicle()==null?p:p.getVehicle();var feet=body.position();
        // 露天搜索使用混合通行快照。仅因出发点涉水就切换成纯游泳会丢失岸上的后半段。
        boolean swim=p.isInWater()&&!FieldGuide.escape&&p.level().hasChunkAt(goal)
            &&p.level().getFluidState(goal).is(net.minecraft.tags.FluidTags.WATER);
        int kind=mode==0?(p.isFallFlying()||p.getAbilities().flying?2:swim?1:0):mode-1;
        if(style!=kind||bodyWidth!=body.getBbWidth()||bodyHeight!=body.getBbHeight()){
            style=kind;bodyWidth=body.getBbWidth();bodyHeight=body.getBbHeight();dirty=true;
        }
        if(!preview&&feet.distanceTo(Vec3.atBottomCenterOf(goal))<1.65&&abs(feet.y-goal.getY())<1.15
                && FieldGuide.permitsArrival(body.blockPosition())
                && (!FieldGuide.escape&&!FieldGuide.collect||!partial&&!path.isEmpty()||goal.equals(p.blockPosition()))){
            if(!queue.isEmpty())select(queue.remove(),false);
            else{var old=path;var road=Road.active;Road.active=null;select(null,false);Road.active=road;arrived=true;path=old;changedAt=clock;}
            return;
        }
        if(dirty){partial=deadEnd=false;Road.clear();cancelJob();path=List.of();dirty=false;next=clock+2;}
        if(job!=null&&job.isDone()){
            try{
                var r=job.get(); partial=!r.full;deadEnd=r.deadEnd;
                if(path.isEmpty())changedAt=clock;
                if(FieldGuide.escape&&FieldGuide.choice==0&&partial&&deadEnd){
                    Road.clear();path=List.of();
                }else{Road.install(r.rows);path=r.nodes;}
                status=r.unknown?"unknown":path.size()<2?"blocked":partial?"partial":"";
                if(!status.isEmpty()&&clock>=notice){p.displayClientMessage(Controls.tr(status),true);notice=clock+60;}
                next=clock+(partial?50:140);
            }catch(Exception e){com.mojang.logging.LogUtils.getLogger().warn("路线生成异常",e);next=clock+20;}
            job=null;
        }
        if(reading==null&&job==null){
            if(!path.isEmpty()){
                int best=0;for(int i=1;i<path.size();i++)if(path.get(i).distanceToSqr(feet)<path.get(best).distanceToSqr(feet))best=i;
                if(best>1&&path.get(best).distanceToSqr(feet)<2)path=path.subList(best-1,path.size());
                if(path.get(0).distanceToSqr(feet)>5)next=clock;
                else if(partial&&best>1&&path.getLast().distanceToSqr(feet)<36)next=clock;
                else if(path.size()>1&&clock<next)return;
            }
            if(clock<next)return;
            reading=new Snapshot(feet,goal,kind,body.getBbWidth(),body.getBbHeight(),Desk.tier(p));
        }
        if(reading!=null&&reading.sample()){
            var snapshot=reading;reading=null;job=pool.submit(snapshot::search);
        }
    }
    static String summary(){
        double d=0;
        for(int i=1;i<path.size();i++){
            var a=path.get(i-1);var b=path.get(i);
            d+=a.distanceTo(b);
        }
        return path.isEmpty()?"":round(d)+" m   ΔY "+round(path.getLast().y-path.getFirst().y)+"   "+(deadEnd?"⚠":partial?"…":"✓");
    }
    static int notice;
    record Cell(List<AABB> boxes,boolean wet,boolean ladder){}
    record Result(List<Vec3> nodes,boolean full,boolean unknown,boolean deadEnd,List<Road.Row> rows){}
    record Entry(Vec3 point,double weight,double priority){}
    static final Cell EMPTY=new Cell(List.of(),false,false);
    /**
     * 单次任务的碰撞快照。空单元表示未加载、危险或求形失败，EMPTY 才是已知空气。
     * 玩家尺寸、骑乘、呼吸和威胁信息必须在提交工作线程前冻结。
     */
    static final class Snapshot {
        final Vec3 start,end;final int x0,y0,z0,w,h,d,kind,budget;
        final double half,height,ribbon,widthLimit;
        final Set<Vec3> jumps=new HashSet<>();
        final int preference=FieldGuide.policy;
        final List<Vec3> hostiles=List.copyOf(FieldGuide.hostiles);
        final boolean breathe=mc.player.canBreatheUnderwater()||mc.player.hasEffect(net.minecraft.world.effect.MobEffects.WATER_BREATHING);
        final double mcAirPenalty=mc.player.getAirSupply()<80?16:1.5;
        final boolean mounted=mc.player.isPassenger();
        boolean unknown;
        final Vec3 segment;
        final boolean daylight;
        final Set<BlockPos> sky=new HashSet<>();
        final Cell[] cells;int index;
        Snapshot(Vec3 from,BlockPos goal,int kind,double width,double height,int tier){
            this(from,goal,kind,width,height,tier,false);
        }
        /** 仅在小窗口穷尽后扩大一次出口搜索。保留逐刻采样时限，绝不扩展正常导航段。 */
        Snapshot(Vec3 from,BlockPos goal,int kind,double width,double height,int tier,boolean extended){
            daylight=goal==null;this.kind=kind;this.height=height;half=width*.5-.001;
            budget=(4500+tier*1400)*(extended&&daylight?2:1);
            widthLimit=max(mounted?max(half*1.32,.75):0,ArsenalConfig.NAV_WIDTH.get()); 
            ribbon=min(.15,half*.75);
            start=from;end=daylight?from.add(0,extended?32:16,0):Vec3.atBottomCenterOf(goal);
            Vec3 delta=end.subtract(from);var b=from.add(delta.normalize().scale(min(delta.length(),22+4*tier)));
            // 扩圈找出口时，目标高度是采样上界，不能套用普通道路的分段距离。
            if(daylight&&extended)b=end;
            segment=b;
            int margin=daylight?(extended?24+min(4,tier):12):7;
            x0=(int)floor(min(from.x,b.x))-margin;z0=(int)floor(min(from.z,b.z))-margin;
            y0=(int)floor(min(from.y,b.y))-(daylight&&extended?10:6);
            w=(int)ceil(max(from.x,b.x))-x0+margin+1;d=(int)ceil(max(from.z,b.z))-z0+margin+1;
            h=(int)ceil(max(from.y,b.y))-y0+10;cells=new Cell[w*h*d];
        }
        boolean contains(BlockPos p){return p.getX()>=x0&&p.getX()<x0+w&&p.getZ()>=z0&&p.getZ()<z0+d&&p.getY()>=y0&&p.getY()<y0+h;}
        /**
         * 在客户端分批读取当前世界。每批受格数和时间双重限制。
         * @return 所有单元均已尝试读取时为真，未知格依然不可通行
         */
        boolean sample(){
            long until=System.nanoTime()+1350000;
            BlockPos.MutableBlockPos p=new BlockPos.MutableBlockPos();
            for(int count=0;index<cells.length&&count<4800;index++,count++){
                if(count%128==0&&System.nanoTime()>until)break;
                int x=index%w+x0,y=index/(w*d)+y0,z=index/w%d+z0;
                p.set(x,y,z);
                if(level.isOutsideBuildHeight(p))continue;
                if(!level.hasChunkAt(p)){unknown=true;continue;}
                var state=level.getBlockState(p);
                // 矮草与花没有碰撞体，也能作为出口。实际脚下和头顶仍由 exterior 复核。
                if(daylight&&level.canSeeSky(p)&&FieldGuide.exterior(p))sky.add(p.immutable());
                if(state.isAir()){
                    cells[index]=EMPTY;
                    continue;
                }
                FluidState f=state.getFluidState();
                if(FieldGuide.bad(state))continue;
                try{
                    var boxes=state.getCollisionShape(level,p,net.minecraft.world.phys.shapes.CollisionContext.of(mc.player)).move(x,y,z).toAabbs();
                    cells[index]=new Cell(List.copyOf(boxes),f.is(FluidTags.WATER),state.is(net.minecraft.tags.BlockTags.CLIMBABLE));
                }catch(RuntimeException invalid){cells[index]=null;}
            }
            return index==cells.length;
        }
        Cell at(int x,int y,int z){
            x-=x0;y-=y0;z-=z0;
            return x<0||x>=w||y<0||y>=h||z<0||z>=d?null:cells[(y*d+z)*w+x];
        }
        boolean clear(double x,double y,double z,double x2,double top,double z2){
            for(int i=(int)floor(x);i<=floor(x2);i++)for(int k=(int)floor(z);k<=floor(z2);k++)
                for(int j=(int)floor(y)-1;j<=floor(top);j++){
                    Cell c=at(i,j,k);if(c==null)return false;
                    for(var b:c.boxes)if(b.intersects(x,y,z,x2,top,z2))return false;
                }
            return true;
        }
        boolean sweep(Vec3 a,Vec3 b){
            double y=max(a.y,b.y);
            Vec3 lower=a.y<b.y?a:b;
            return clear(lower.x-half,lower.y+.001,lower.z-half,lower.x+half,y+height-.001,lower.z+half)
                &&clear(min(a.x,b.x)-half,y+.001,min(a.z,b.z)-half,max(a.x,b.x)+half,y+height-.001,max(a.z,b.z)+half);
        }
        Vec3 floorAt(double x,double y,double z){
            double best=-1e7;
            for(int i=(int)floor(x-half);i<=floor(x+half);i++)for(int k=(int)floor(z-half);k<=floor(z+half);k++)
                for(int j=(int)floor(y)-2;j<=floor(y+1);j++){
                    var c=at(i,j,k);if(c==null)continue;
                    for(var b:c.boxes)if(b.maxY<=y+1.01&&b.maxY>best&&b.maxX>x-half&&b.minX<x+half&&b.maxZ>z-half&&b.minZ<z+half)best=b.maxY;
                }
            if(best<y-1.26)return null;
            Vec3 p=new Vec3(x,best,z);return sweep(p,p)?p:null;
        }
        /**
         * 在半格格点上展开可达邻居。普通目标使用加权启发式，出口探测按已走代价
         * 展开，不以垂直高度代替连通性。未到终点的路径只能用于显示已走通的部分。
         * @return 路径、终点状态、未知区标志、受阻标志与对应的已采样路面
         */
        Result search(){
            Vec3 root=new Vec3(round(start.x*2)*.5,start.y,round(start.z*2)*.5);
            if(kind==0&&!climb(root)&&!wet(root))root=floorAt(root.x,root.y,root.z);
            if(root==null||!sweep(start,root)||kind==1&&(!wet(start)||!wet(root)))return new Result(List.of(),false,unknown,true,List.of());
            var open=new PriorityQueue<Entry>(Comparator.comparingDouble(Entry::priority));
            var prev=new HashMap<Vec3,Vec3>();var scores=new HashMap<Vec3,Double>();
            open.add(new Entry(root,0,0));scores.put(root,0d);
            Vec3 best=root;boolean full=false;
            for(int i=0;i<budget&&!open.isEmpty()&&!Thread.currentThread().isInterrupted();i++){
                var e=open.poll();var a=e.point;if(e.weight>scores.get(a))continue;
                if(a.distanceToSqr(end)<best.distanceToSqr(end))best=a;
                if(daylight&&sky.contains(BlockPos.containing(a))&&!wet(a)&&!climb(a)
                        &&a.x-floor(a.x)==.5&&a.z-floor(a.z)==.5){
                    best=a;full=true;break;
                }
                if(!daylight&&hypot(a.x-end.x,a.z-end.z)<.52&&abs(a.y-end.y)<1.1
                        &&(!climb(a)||abs(a.y-end.y)<.25)){best=a;full=true;break;}
                if(!daylight&&end.distanceToSqr(segment)>.01&&a.distanceToSqr(segment)<.42){best=a;break;}
                boolean vertical=kind==0&&!mounted&&(climb(a)||wet(a));
                for(int j=0;j<(kind==0&&!vertical?9:27);j++){
                    int dx=j%3-1,dz=j/3%3-1,dy=j<9?0:j<18?1:-1;
                    if(dx==0&&dy==0&&dz==0)continue;
                    double x=a.x+dx*.5,z=a.z+dz*.5;
                    Vec3 b=new Vec3(x,a.y+dy*.5,z);
                    if(kind==0){
                        if(dy!=0){
                            if(!vertical||(!climb(b)&&!wet(b)&&!(dy>0&&climb(a)&&climb(b.add(0,-.49,0)))))continue;
                        }else if(mounted||(!wet(b)&&!climb(b)))b=floorAt(x,a.y,z);
                    }
                    if(b==null||!sweep(a,b))continue;
                    // 井口边缘不能按斜线插值，先竖直升至平台高，再水平离梯。
                    if(kind==0&&(dx!=0||dz!=0)&&abs(b.y-a.y)>.001&&(climb(a)||climb(b)))continue;
                    if(kind==0&&dx!=0&&dz!=0&&!wet(a)&&!wet(b)){
                        var mid=floorAt((a.x+x)*.5,a.y,(a.z+z)*.5);
                        if(mid==null||!sweep(a,mid)||!sweep(mid,b))continue;
                    }
                    if(kind!=0&&dy!=0&&!volume(a,b))continue;
                    if(kind==1&&(!wet(b)||!wet(a.lerp(b,.5))))continue;
                    // 上一格台阶需要跳起，按抛物线最高点保留头部余量。
                    if(kind==0&&!vertical&&b.y-a.y>.62&&(mounted||!clear(a.x-half,a.y+.001,a.z-half,a.x+half,a.y+height+1.25,a.z+half)))continue;
                    double cost=0;
                    if(wet(b)&&!breathe)cost+=mcAirPenalty;
                    if(preference!=1)for(var mob:hostiles)if(mob.distanceToSqr(b)<16)cost+=2;
                    // 在全高台阶上偏向正面起跳，减少拐角处擦墙和对角跳失败。
                    if(daylight&&dx!=0&&dz!=0&&abs(b.y-a.y)>.6)cost+=.8;
                    double wt=e.weight+a.distanceTo(b)+cost;
                    if(wt>=scores.getOrDefault(b,Double.MAX_VALUE))continue;
                    scores.put(b,wt);prev.put(b,a);open.add(new Entry(b,wt,wt+(daylight?0:1.24*b.distanceTo(end))));
                }
            }
            List<Vec3> result=new ArrayList<>();
            for(Vec3 p=best;p!=null;p=prev.get(p))result.add(p);
            Collections.reverse(result);
            // 保留通往地表的原始路径。重新围绕起终点采样会丢失绕出包围盒的弯道。
            if(daylight&&(!full||result.size()==1))
                return new Result(full?List.of(best):List.of(),full,unknown,!full,List.of());
            List<Vec3> smooth=shape(result);
            boolean intact=!smooth.isEmpty()&&smooth.getLast().distanceToSqr(best)<.31;
            if(daylight&&!intact)return new Result(List.of(best),true,unknown,false,List.of());
            full=full&&intact;
            return new Result(smooth,full,!full&&unknown&&best.distanceToSqr(segment)>.42,!full&&(end.distanceToSqr(segment)<.01||best.distanceToSqr(segment)>.42),Road.build(this,smooth));
        }
        boolean volume(Vec3 a,Vec3 b){
            return clear(min(a.x,b.x)-half,min(a.y,b.y)+.001,min(a.z,b.z)-half,
                    max(a.x,b.x)+half,max(a.y,b.y)+height-.001,max(a.z,b.z)+half);
        }
        boolean climb(Vec3 p){
            var c=at((int)floor(p.x),(int)floor(p.y+.04),(int)floor(p.z));
            if(c==null)return false;
            if(c.ladder)return true;
            // 脚刚到梯顶时，重心仍在井口上方。允许这一步跨到旁边平台，
            // 不把下面整格当成悬空支撑，也不放宽身体扫掠检查。
            var lip=at((int)floor(p.x),(int)floor(p.y-.04),(int)floor(p.z));
            return lip!=null&&lip.ladder;
        }
        boolean wet(Vec3 p){
            var c=at((int)floor(p.x),(int)floor(p.y+.1),(int)floor(p.z));
            return c!=null&&c.wet;
        }
        // 只接受整段包围体都可通过的圆角，失败时保留原折点。
        List<Vec3> shape(List<Vec3> raw){
            if(raw.size()<2)return List.of();
            // 先对同层折线松弛，只有前后两段都能容纳实际身体时才采纳。
            for(int pass=0;pass<4;pass++){
                var copy=new ArrayList<>(raw);
                for(int i=1;i+1<raw.size();i++){
                    var a=copy.get(i-1);var b=raw.get(i);var c=raw.get(i+1);
                    if(b.y!=a.y||b.y!=c.y||climb(b)||wet(b))continue;
                    var v=b.lerp(a.lerp(c,.5),.48);
                    if(kind==0){
                        var q=floorAt(v.x,v.y,v.z);if(q==null||abs(q.y-v.y)>.001)continue;
                    }
                    if(volume(a,v)&&volume(v,c))copy.set(i,v);
                }
                raw=copy;
            }
            var knots=new ArrayList<Vec3>();knots.add(raw.getFirst());
            for(int i=1;i<raw.size()-1;i++){
                Vec3 a=raw.get(i-1),b=raw.get(i),c=raw.get(i+1);
                if((kind==0&&(climb(a)||climb(b)||climb(c)||b.y!=a.y||b.y!=c.y))||b.subtract(a).normalize().dot(c.subtract(b).normalize())>.999){
                    knots.add(b);continue;
                }
                Vec3 from=b.lerp(a,.45),to=b.lerp(c,.45),last=from;
                var bend=new ArrayList<Vec3>();bend.add(from);
                for(int j=1;j<=6;j++){
                    double u=j/6.;
                    var p=from.lerp(b,u).lerp(b.lerp(to,u),u);
                    if(!volume(last,p)||(kind==1&&!wet(p)))break;
                    if(kind==0){
                        var support=floorAt(p.x,p.y,p.z);
                        if(support==null||abs(support.y-p.y)>.001)break;
                    }
                    bend.add(p);last=p;
                }
                if(bend.size()==7)knots.addAll(bend);else knots.add(b);
            }
            knots.add(raw.getLast());
            if(kind!=0)return List.copyOf(knots);
            // 对道路中心单独采样，防止把玩家身体边缘碰到的台阶当成中心支撑。
            var samples=new ArrayList<Vec3>();
            var chain=new ArrayList<Double>();
            double distance=0;
            for(int i=1;i<knots.size();i++){
                Vec3 a=knots.get(i-1),b=knots.get(i);
                boolean free=climb(a)||climb(b)||wet(a)||wet(b);
                double length=free?a.distanceTo(b):hypot(b.x-a.x,b.z-a.z);
                int steps=max(1,(int)ceil(length*16));
                for(int j=i==1?0:1;j<=steps;j++){
                    double u=(double)j/steps;var p=a.lerp(b,u);
                    double y=free?p.y:touch(p,max(a.y,b.y),.034);
                    if(!Double.isFinite(y))return List.of();
                    samples.add(new Vec3(p.x,y,p.z));chain.add(distance+length*u);
                }
                distance+=length;
            }
            var smooth=new ArrayList<Vec3>();
            for(int i=0;i<samples.size();i++){
                Vec3 v=samples.get(i);
                double y=v.y;
                for(int sign=-1;sign<=1;sign+=2)for(int j=i+sign;j>=0&&j<samples.size();j+=sign){
                    double d=abs(chain.get(j)-chain.get(i));
                    if(d>.40)break;
                    double rise=samples.get(j).y-v.y;
                    if(rise>.62&&!climb(v)&&!wet(v)&&d<.4){
                        double u=1-clamp((d-.07)/.33,0.,1.);
                        y=max(y,v.y+rise*u+1.31*u*(1-u));
                    }else if(rise>0&&!climb(v)&&!wet(v)){
                        y=max(y,v.y+rise*(1-ease((d-.055)/(rise>.53?.61:.43))));
                    }
                }
                var p=new Vec3(v.x,y,v.z);
                if(!smooth.isEmpty()){
                    Vec3 q=smooth.getLast();
                    if(!clear(min(q.x,p.x)-.012,min(q.y,p.y)+.008,min(q.z,p.z)-.012,
                            max(q.x,p.x)+.012,max(q.y,p.y)+.09,max(q.z,p.z)+.012))break;
                    if((y>v.y+.60||abs(v.y-samples.get(i-1).y)>.65)&&!climb(v))jumps.add(p);
                }
                smooth.add(p);
            }
            return List.copyOf(smooth);
        }
        double touch(Vec3 p,double top,double ribbon){
            double y=Double.NEGATIVE_INFINITY;
            for(int i=(int)floor(p.x-ribbon);i<=floor(p.x+ribbon);i++)
                for(int k=(int)floor(p.z-ribbon);k<=floor(p.z+ribbon);k++)
                    for(int j=(int)floor(top)-2;j<=floor(top);j++){
                        var c=at(i,j,k);if(c==null)continue;
                        for(var box:c.boxes)if(box.maxY<=top+.001&&box.maxY>=top-1.26&&box.maxY>y
                            &&box.maxX>p.x-ribbon&&box.minX<p.x+ribbon&&box.maxZ>p.z-ribbon&&box.minZ<p.z+ribbon)y=box.maxY;
                    }
            return y;
        }
    }
    static void quad(BufferBuilder out,Matrix4f m,Vec3 a,Vec3 b,Vec3 c,Vec3 d,int rgb,double alpha){
        int color=rgb&0xffffff|((int)(255*clamp(alpha,0,1))<<24);
        for(Vec3 p:new Vec3[]{a,b,c,d})out.addVertex(m,(float)p.x,(float)p.y,(float)p.z).setColor(color);
    }
    static void ring(BufferBuilder b, Matrix4f m,Vec3 p,Vec3 x,Vec3 z,double radius,double opacity){
        for(int j=0;j<40;j++){
            double a=j*PI/20,c=a+PI/20;
            Vec3 l=x.scale(cos(a)).add(z.scale(sin(a))),r=x.scale(cos(c)).add(z.scale(sin(c)));
            quad(b,m,p.add(l.scale(radius)),p.add(r.scale(radius)),p.add(r.scale(radius+.04)),p.add(l.scale(radius+.04)),ArsenalConfig.NAV_RGB.get(),opacity);
        }
    }
    static Vec3 side(int i,Vec3 fallback){
        Vec3 tangent=path.get(min(i+1,path.size()-1)).subtract(path.get(max(0,i-1)));
        Vec3 side=new Vec3(-tangent.z,0,tangent.x).normalize();
        return side.lengthSqr()<.01?fallback:side;
    }
    static final net.minecraft.client.renderer.MultiBufferSource.BufferSource text=
        net.minecraft.client.renderer.MultiBufferSource.immediate(new ByteBufferBuilder(4096));
    static void label(RenderLevelStageEvent event,Vec3 at,String value){
        var styled=dev.arglasses.ui.OpticText.face(net.minecraft.network.chat.Component.literal(value));
        dev.arglasses.projection.HologramRenderer.world(event.getPoseStack(),event.getCamera(),at,.017f,()->
            mc.font.drawInBatch(styled,-mc.font.width(styled)*.5f,0,0xe4caffff,false,event.getPoseStack().last().pose(),text,
                net.minecraft.client.gui.Font.DisplayMode.NORMAL,0x60112833,net.minecraft.client.renderer.LightTexture.FULL_BRIGHT));
        text.endBatch();
    }
    static void draw(RenderLevelStageEvent e){
        if(preview||!ClientEvents.visible()||!ClientEvents.allows(dev.arglasses.projection.ProjectionSettings.Feature.NAVIGATION))return;
        Vec3 eye=e.getCamera().getPosition();
        double t=clock+e.getPartialTick().getGameTimeDeltaPartialTick(false);
        Road.draw(e,t);if(path.isEmpty())return;
        double a=.85*(arrived?1-ease((t-changedAt)/15):1);
        var out=Tesselator.getInstance().begin(VertexFormat.Mode.QUADS,DefaultVertexFormat.POSITION_COLOR);
        Matrix4f m=e.getPoseStack().last().pose();
        int color=ArsenalConfig.NAV_RGB.get(),range=ArsenalConfig.NAV_RANGE.get();
        double speed=ArsenalConfig.NAV_SPEED.get();
        Vec3 up=new Vec3(0,1,0);
        double length=0,nextArrow=.67,nextGate=2.6,limit=max(.1,(t-changedAt)*2.2);
        int count=1;
        Vec3 left=side(0,new Vec3(1,0,0));
        int hint=-1; String turn="";
        for(int i=1;i<path.size()&&length<limit;i++){
            count=i+1;
            Vec3 p=path.get(i-1).subtract(eye).add(0,.042,0),q=path.get(i).subtract(eye).add(0,.042,0);
            Vec3 right=side(i,left);
            double segment=p.distanceTo(q);length+=segment;
            if(p.lengthSqr()>range*range||segment<1.e-5){left=right;continue;}
            Vec3 f=q.subtract(p).scale(1/segment);
            boolean climb=style==0&&abs(f.y)>.28;
            if(style==0&&abs(f.y)>.78&&length>=nextGate){
                nextGate=length+1.35;
                ring(out,m,q,right,right.cross(f).normalize(),.24,a*.5);
            }
            if(style==2&&length>=nextGate){
                nextGate=length+3.7;ring(out,m,q,right,right.cross(f).normalize(),.49,a*.53);
            }
            if(hint<0&&length>2.4&&length<15&&i+3<path.size()){
                var dir=path.get(i+3).subtract(path.get(i)).normalize();
                double cross=dir.cross(f).y;
                if(climb||abs(cross)>.52){hint=i;turn=climb?(f.y>0?"↑":"↓"):cross>0?"→":"←";}
            }
            left=right;
        }
        if(count==path.size()&&!partial){
            var p=path.getLast().subtract(eye).add(0,.064,0);
            if(p.lengthSqr()<=range*range){
                ring(out,m,p,new Vec3(1,0,0),new Vec3(0,0,1),.39+.06*sin(t*.2*speed),a);
                ring(out,m,p.add(0,.63+.06*sin(t*.1),0),new Vec3(e.getCamera().getLeftVector()),up,.13,a);
            }
        }
        var mesh=out.build();if(mesh!=null){
        var old=RenderSystem.getShader();
        try{
            RenderSystem.enableDepthTest();RenderSystem.depthMask(false);RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();
            RenderSystem.disableCull();RenderSystem.setShader(GameRenderer::getPositionColorShader);BufferUploader.drawWithShader(mesh);
        }finally{RenderSystem.depthMask(true);RenderSystem.enableCull();RenderSystem.disableBlend();RenderSystem.setShader(()->old);}
        }
        if(!arrived&&a>.2){
            if(hint>=0)label(e,path.get(hint).add(0,.32,0),turn+" "+round(mc.player.position().distanceTo(path.get(hint)))+" m");
            if(!partial&&count==path.size()&&path.getLast().distanceToSqr(eye)<min(40,range)*min(40,range))
                label(e,path.getLast().add(0,.96,0),round(length)+" m   ΔY "+round(path.getLast().y-mc.player.getY()));
        }
    }
}
