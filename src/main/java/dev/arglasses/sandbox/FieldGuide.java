package dev.arglasses.sandbox;

import java.util.*;
import java.nio.file.*;
import java.util.concurrent.RejectedExecutionException;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.*;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import dev.arglasses.ui.*;
import static java.lang.Math.*;
import static dev.arglasses.sandbox.TableScene.*;

/**
 * 眼镜的本地探索会话。导航和脱困共用 Trail，切换任务先撤销旧的采集锁。
 * 历史足迹只提供候选航点，任何一段均须经过当前碰撞快照复核。
 */
public final class FieldGuide extends Screen {
    static boolean tracingExit;
    static boolean checkNearby;
    static boolean hidden,layer=true,escape,collect,dirty,underground,assist,paused;
    static int policy,alarm,choice,check,stamp;
    static Trail.Snapshot seeking;
    static java.util.concurrent.Future<Trail.Result> exitJob;
    static boolean searched,extended,probeChanged,probeMounted;
    static float probeWidth,probeHeight;
    static int retry;
    static int pinTick=-1;
    static List<Pin> pinned=List.of();
    static final List<Vec3> hostiles=new ArrayList<>();
    static final List<BlockPos> danger=new ArrayList<>();
    static final Deque<BlockPos> trace=new ArrayDeque<>(),exits=new ArrayDeque<>(),safe=new ArrayDeque<>(),back=new ArrayDeque<>();
    static final Deque<String> scans=new ArrayDeque<>();
    static BlockPos base,bed,portal,advice,tracked,planned;
    static Path file;
    static Findings.Hit lock;
    static String warning="";
    static final String[] policies={"安全优先","距离优先","价值优先"};
    static final String[] routes={"返回地表","原路返回","地下入口","返回基地","已知安全点","死亡地点"};
    static final String[] travel={"自动","步行","水下","飞行"};
    record Pin(Vec3 pos,int rgb){}
    static List<Pin> mapPins(){
        if(pinTick==ticks)return pinned;
        pinTick=ticks;var pins=new ArrayList<Pin>();
        for(var g:Findings.groups)pins.add(new Pin(g.near().pos(),g.near().rgb()));
        for(var p:danger)pins.add(new Pin(Vec3.atCenterOf(p),0xff4444));
        for(var p:exits)pins.add(new Pin(Vec3.atCenterOf(p),0x69ffbc));
        int i=0;for(var p:trace)if(++i%max(1,trace.size()/96)==0)pins.add(new Pin(Vec3.atCenterOf(p),0x5d99a8));
        return pinned=pins;
    }
    public static void open(boolean rescue){if(Trail.equipped())mc.setScreen(new FieldGuide(rescue));}
    public static boolean hidden(){return hidden;}
    public static void hide(){hidden=!hidden;show(hidden?"辅助投影已隐藏":"辅助投影已恢复");}
    static void show(String s){if(mc.player!=null)mc.player.displayClientMessage(OpticText.face(Component.literal(s)),true);}
    static boolean locked(Findings.Hit h){return lock!=null&&h.id().equals(lock.id())&&(h.item()!=null||h.block().equals(lock.block()));}
    static boolean bad(BlockState s){
        return s.getFluidState().is(FluidTags.LAVA)||s.is(BlockTags.FIRE)||s.is(Blocks.MAGMA_BLOCK)||s.is(Blocks.CACTUS)
            ||s.is(Blocks.POWDER_SNOW)||s.is(Blocks.SWEET_BERRY_BUSH)||s.is(Blocks.WITHER_ROSE)
            ||s.is(Blocks.CAMPFIRE)||s.is(Blocks.SOUL_CAMPFIRE);
    }
    static void resetTask(){
        checkNearby=false;escape=collect=assist=paused=searched=tracingExit=false;lock=null;back.clear();advice=tracked=planned=null;
        seeking=null;if(exitJob!=null)exitJob.cancel(true);exitJob=null;
    }
    static void clear(){
        write();pinTick=-1;pinned=List.of();file=null;trace.clear();exits.clear();safe.clear();scans.clear();danger.clear();hostiles.clear();
        base=bed=portal=null;warning="";alarm=0;underground=dirty=false;resetTask();Findings.clear();hidden=false;
    }
    static void add(Deque<BlockPos> list,BlockPos p,int max){
        if(p==null||p.equals(list.peekLast()))return;
        if(list.size()>=max)list.removeFirst();list.addLast(p);dirty=true;
    }
    static void attach(){
        if(Trail.store==null||file!=null)return;
        file=Trail.store.resolveSibling("explore.v1");
        Findings.reload();
        try{
            if(!Files.exists(file)){
                show(Controls.tr("intro").getString());dirty=true;return;
            }
            if(Files.size(file)>130000)return;
            for(var row:Files.readAllLines(file)){
                if(row.length()<2)continue;
                if(row.startsWith("S")){if(scans.size()<24)scans.add(row.substring(1));continue;}
                var p=BlockPos.of(Long.parseLong(row.substring(1)));
                if(level.isOutsideBuildHeight(p)||!level.getWorldBorder().isWithinBounds(p))continue;
                switch(row.charAt(0)){
                    case 'B'->base=p;case 'D'->bed=p;case 'P'->portal=p;
                    case 'T'->add(trace,p,4096);case 'E'->add(exits,p,48);case 'A'->add(safe,p,48);
                }
            }
            dirty=false;
        }catch(Exception bad){com.mojang.logging.LogUtils.getLogger().warn("探索存档异常，忽略无效记录",bad);}
    }
    /** 在主线程截取不可变文本，交给地图的单线程写队列。临时文件必须与目标同目录。 */
    static void write(){
        if(file==null||!dirty)return;
        var lines=new ArrayList<String>();
        if(base!=null)lines.add("B"+base.asLong());
        if(bed!=null)lines.add("D"+bed.asLong());
        if(portal!=null)lines.add("P"+portal.asLong());
        for(var p:trace)lines.add("T"+p.asLong());
        for(var p:exits)lines.add("E"+p.asLong());
        for(var p:safe)lines.add("A"+p.asLong());
        for(var line:scans)lines.add("S"+line);
        var target=file;
        try{
            Archive.io.execute(()->{
                try{
                    Files.createDirectories(target.getParent());
                    var tmp=target.resolveSibling("explore.v1.part");
                    Files.write(tmp,lines);
                    try{Files.move(tmp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
                    catch(AtomicMoveNotSupportedException ex){Files.move(tmp,target,StandardCopyOption.REPLACE_EXISTING);}
                }catch(Exception ex){com.mojang.logging.LogUtils.getLogger().warn("探索记录未写入",ex);}
            });dirty=false;
        }catch(RejectedExecutionException busy){dirty=true;}
    }
    /**
     * 验证露天出口的平台，排除能直视天空的井底。仅在本线程访问已加载区块。
     * 两个不同方向都要有连续落脚面，不能隔墙把高处的地表算进来。
     * 狭窄山脊可能被保守拒绝，手动航点与原路回退仍可使用。
     */
    static boolean exterior(BlockPos p){
        if(!level.dimensionType().hasSkyLight()||!safeFloor(p)||!level.canSeeSky(p))return false;
        // 井底露天不能单独证明存在出口。至少两个方向可走三步，且一个方向连续露天延伸九步，避免从井壁对角误判。
        int count=0;
        boolean open=false;
        for(Direction d:Direction.Plane.HORIZONTAL){
            BlockPos q=p;
            for(int step=0;step<9;step++){
                q=q.relative(d);
                if(!safeFloor(q)){
                    if(safeFloor(q.above())&&level.getBlockState(q.relative(d.getOpposite()).above(2)).isAir())q=q.above();
                    else if(safeFloor(q.below())&&level.getBlockState(q.above()).isAir())q=q.below();
                    else break;
                }
                if(!level.canSeeSky(q))break;
                if(step==2)count++;
                if(step==8)open=true;
                if(count>=2&&open)return true;
            }
        }
        return false;
    }
    /** 出口附近仍可能隔着一层顶板。返回地表的最后一段要以角色脚下实际状态验收。 */
    static boolean permitsArrival(BlockPos feet){
        if(!escape||choice!=0||tracingExit&&!back.isEmpty())return true;
        var body=mc.player.getVehicle()==null?mc.player:mc.player.getVehicle();
        return body.onGround()&&level.hasChunkAt(feet)&&level.canSeeSky(feet)&&safeFloor(feet);
    }
    static boolean safeFloor(BlockPos p){
        if(!level.hasChunkAt(p))return false;
        var floor=level.getBlockState(p.below());
        if(bad(floor)||!floor.isFaceSturdy(level,p.below(),Direction.UP))return false;
        for(int h=0;h<2;h++){
            var q=p.above(h);var state=level.getBlockState(q);
            if(bad(state)||!state.getFluidState().isEmpty()||!state.getCollisionShape(level,q).isEmpty())return false;
        }
        return true;
    }
    /** 仅对近处已知环境告警，敌对生物还要通过视线检查。音效冷却与显示刷新互相独立。 */
    static void surroundings(){
        var player=mc.player;var p=player.blockPosition();
        danger.clear();hostiles.clear();
        for(var e:level.getEntities(player,player.getBoundingBox().inflate(11),e->e instanceof Enemy&&e.isAlive()))
            if(!e.isInvisibleTo(player)&&player.hasLineOfSight(e)&&hostiles.size()<8)hostiles.add(e.position());
        for(var raw:BlockPos.betweenClosed(p.offset(-3,-2,-3),p.offset(3,2,3))){
            if(!level.hasChunkAt(raw))continue;
            var s=level.getBlockState(raw);
            if((bad(s)||s.is(BlockTags.BEDS)||s.is(Blocks.NETHER_PORTAL)||s.is(Blocks.END_PORTAL))&&
                Findings.visible(player.getEyePosition(),Vec3.atCenterOf(raw),raw)){
                if(bad(s)){if(danger.size()<12)danger.add(raw.immutable());}
                else if(s.is(BlockTags.BEDS)){if(!raw.equals(bed)){bed=raw.immutable();dirty=true;}}
                else if(!raw.equals(portal)){portal=raw.immutable();dirty=true;}
            }
        }
        boolean pit=false;
        if(player.onGround()&&!player.isPassenger()){
            var dir=player.getLookAngle().multiply(1,0,1).normalize();
            var q=player.position().add(dir.scale(1.45));
            if(level.hasChunkAt(BlockPos.containing(q))&&level.noCollision(player,AABB.ofSize(q.add(0,-1.38,0),.32,3.2,.32))){
                pit=true;danger.add(BlockPos.containing(q));
            }
        }
        warning=player.isUnderWater()&&player.getAirSupply()<90?"氧气不足":pit?"前方落差":!danger.isEmpty()?"危险方块":!hostiles.isEmpty()?"敌对生物":"";
        if(!warning.isEmpty()&&ticks>=alarm&&!hidden){
            alarm=ticks+70;show("§c⚠ "+warning);
            dev.arglasses.ui.OpticAudio.play("danger");
        }
        if(!escape&&safeFloor(p)&&warning.isEmpty()&&player.onGround()){
            if(safe.isEmpty()||safe.getLast().distSqr(p)>144)add(safe,p,48);
        }
    }
    static void updateSession(){
        if(!Trail.equipped()){
            if(seeking!=null||exitJob!=null)resetTask();
            if(file!=null)write();
            if(Findings.wave!=null||!Findings.groups.isEmpty()||!Findings.ore.isEmpty())Findings.clear();
            return;
        }
        attach();
        var p=mc.player.blockPosition();
        if(ticks%5==0)surroundings();
        if(!escape&&file!=null&&mc.player.isAlive()&&!mc.player.isSpectator()){
            boolean below=!level.canSeeSky(p.above());
            // 投影边界可能是树冠。仅记录实际经过、上方露天且有安全支撑的上一站。
            if(below&&!underground&&!trace.isEmpty()&&trace.getLast().distSqr(p)<9
                &&exterior(trace.getLast()))
                add(exits,trace.getLast(),48);
            underground=below;
            if(mc.player.onGround()||mc.player.isInWater()||mc.player.onClimbable())add(trace,p,4096);
        }
        if(ticks%100==0)write();
        var wave=Findings.wave;
        Findings.tick();
        if(wave!=null&&wave!=Findings.wave){
            if(scans.size()>=24)scans.removeFirst();
            scans.addLast(System.currentTimeMillis()+" "+BlockPos.containing(wave.origin).toShortString()+" R"+round(wave.maxRange())+" 已识别 "+Findings.ore.values().stream().filter(Findings.Hit::scan).count());
            dirty=true;
        }
        if(paused||Trail.preview)return;
        if((escape||collect)&&Trail.goal!=null&&!Trail.goal.equals(planned)){resetTask();return;}
        if(escape&&choice==0&&Trail.goal==null&&assist&&ticks>=retry&&!searched)probeExit();
        if(seeking!=null||exitJob!=null){pollExit();return;}
        if(collect&&lock!=null&&ticks-stamp>=5){
            if(lock.item()!=null){
                if(lock.item().isRemoved()){advance();return;}
                if(!lock.item().blockPosition().equals(tracked)){tracked=lock.item().blockPosition();guide(tracked);}
            }else if(level.hasChunkAt(lock.block())&&!Findings.ore.containsKey(lock.block())){advance();return;}
        }
        if(escape&&Trail.goal==null&&!assist){
            if((choice==1||tracingExit)&&!back.isEmpty())nextBack();
            else if(choice==0&&(planned==null||!exterior(planned))){probeExit();}
            else{if(choice==0&&planned!=null&&exterior(planned))add(exits,planned,48);
                resetTask();show("已到达记录点，请确认周围安全");}return;
        }
        if((escape||collect)&&Trail.goal!=null&&Trail.partial&&Trail.job==null&&Trail.reading==null){
            if(Trail.deadEnd||Trail.path.isEmpty()||Trail.path.getLast().distanceToSqr(mc.player.position())<3){
                if(!assist&&escape&&choice!=1&&!tracingExit&&nextExit())return;
                // 局部路段断开后撤销旧终点，由当前碰撞快照重新确认，绝不把候选当历史入口。
                if(escape&&choice==0){checkNearby=false;probeExit();return;}
                assist=true;advice=tracked==null?planned:tracked;
                if(ticks>=check){show("§6未找到通路 · 仅建议方向 · 未知风险，勿直挖");check=ticks+65;}
            }else assist=false;
        }else if(Trail.goal!=null&&!Trail.partial)assist=false;
    }
    /** 已知入口缺失或全部受阻时，在已加载的局部碰撞体内寻找露天出口。 */
    static void probeExit(){
        beginProbe(false);
    }
    /** 第一圈失败只说明近邻无路。第二圈仍须有完整碰撞链，不能直接把露天坐标当终点。 */
    private static void beginProbe(boolean expand){
        extended=expand;probeChanged=false;
        tracingExit=false;
        if(!checkNearby)back.clear();
        guide(null);searched=true;
        var p=mc.player;var body=p.getVehicle()==null?p:p.getVehicle();
        probeMounted=p.isPassenger();probeWidth=body.getBbWidth();probeHeight=body.getBbHeight();
        seeking=new Trail.Snapshot(body.position(),null,0,body.getBbWidth(),body.getBbHeight(),Desk.tier(p),expand);
        show(expand?"近处未发现通路，正在检查相邻区块":"正在验证附近的露天出口");
    }
    static void pollExit(){
        if(seeking!=null&&seeking.sample()){
            var snapshot=seeking;seeking=null;exitJob=Trail.pool.submit(snapshot::search);
        }
        if(exitJob==null||!exitJob.isDone())return;
        try{
            var r=exitJob.get();
            if(r.full()&&!r.nodes().isEmpty()){
                var exit=BlockPos.containing(r.nodes().getLast());
                if(exterior(exit)){
                    checkNearby=false;back.clear();
                    guide(exit);
                    // 快照生成期间发生位移、方块变化或载具切换时，交由常规管线重新规划。
                    var player=mc.player;
                    if(!probeChanged&&!player.isPassenger()&&!player.getAbilities().flying&&!player.isFallFlying()
                            &&!r.rows().isEmpty()&&player.position().distanceToSqr(r.nodes().getFirst())<.36
                            &&!probeMounted&&probeWidth==player.getBbWidth()&&probeHeight==player.getBbHeight()){
                        Trail.bodyWidth=probeWidth;Trail.bodyHeight=probeHeight;Trail.style=0;
                        Road.install(r.rows());Trail.path=r.nodes();Trail.status="";
                        Trail.changedAt=Trail.clock;Trail.next=Trail.clock+140;
                    }
                    return;
                }
            }
        }catch(Exception ex){com.mojang.logging.LogUtils.getLogger().warn("局部出口校验中断",ex);}
        finally{exitJob=null;}
        if(!extended&&escape&&choice==0){beginProbe(true);return;}
        if(checkNearby){
            checkNearby=false;
            if(nextExit())return;
        }
        assist=true;advice=exits.peekLast();retry=ticks+80;
        show("附近没有已验证出口，请留意岩浆和落差");
    }
    static void environmentChanged(BlockPos pos){
        if(seeking!=null&&seeking.contains(pos)||exitJob!=null)probeChanged=true;
        if(escape&&assist&&choice==0&&mc.player!=null&&pos.closerToCenterThan(mc.player.position(),24))searched=false;
    }
    static void guide(BlockPos p){
        planned=p;assist=false;Trail.queue.clear();Trail.select(p,false);
    }
    static void nextBack(){
        var here=mc.player.position();
        while(back.size()>1&&back.getFirst().closerToCenterThan(here,1.55))back.removeFirst();
        guide(back.pollFirst());
    }
    static boolean nextExit(){
        if(back.isEmpty())return false;
        guide(back.removeFirst());return true;
    }
    /**
     * 选取最近一次进入地下之前的有序脚印，按三维距离分段。长跳变视为断链。
     * 每一段仍经 Trail 校验，受阻时只从当前位置探测出口，不跳过中间的墙。
     */
    private static boolean corridor(BlockPos p){
        var it=trace.descendingIterator();
        var last=p;var anchor=p;
        while(it.hasNext()){
            var q=it.next();
            if(q.distSqr(last)>20)return false;
            last=q;
            if(exits.contains(q)&&!q.equals(p)){
                if(choice==0?!exterior(q):level.hasChunkAt(q)&&!safeFloor(q))continue;
                back.addLast(q);tracingExit=true;return true;
            }
            if(q.distSqr(anchor)>=81||Math.abs(q.getY()-anchor.getY())>=5){
                back.addLast(q);anchor=q;
            }
        }
        return false;
    }
    /** 先沿最近一段真实脚印逆序回退。直线距离只排序候选出口，不授予通行性。 */
    static void rescue(int which){
        resetTask();choice=which;escape=true;Trail.mode=0;
        var p=mc.player.blockPosition();
        if(which==0||which==2){
            if(corridor(p)){nextBack();return;}
            back.clear();
        }
        if(which==1){
            var it=trace.descendingIterator();var last=p;
            while(it.hasNext()){
                var q=it.next();
                if(q.distSqr(last)>20)break;
                if(q.distSqr(last)>=5||!it.hasNext()){back.add(q);last=q;}
                if(exits.contains(q)){if(!q.equals(back.peekLast()))back.add(q);break;}
            }
        }else{
            var candidates=new LinkedHashSet<BlockPos>();
            if(which==0||which==2){
                if(which==2&&exits.peekLast()!=null)candidates.add(exits.getLast());
                if(which==0){
                    for(var v:exits)if(exterior(v))candidates.add(v);
                    for(var v:safe)if(exterior(v))candidates.add(v);
                    for(var v:trace)if(v.distSqr(p)<1600&&exterior(v))candidates.add(v);
                }
            }
            if(which==3){if(base!=null)candidates.add(base);else if(bed!=null)candidates.add(bed);}
            if(which==4)candidates.addAll(safe);
            if(which==5)for(var death:MapPrivacyScreen.deaths())if(death.dimension().equals(level.dimension().location())){candidates.add(death.position());break;}
            candidates.stream().filter(v->v.distSqr(p)>2).sorted(Comparator.comparingDouble(p::distSqr)).limit(12).forEach(back::add);
            if(which!=0&&which!=4&&back.size()>1){var first=back.getFirst();back.clear();back.add(first);}
        }
        // 轨迹不连续时，先找当前楼层真实连通的出口。远处历史点只作后备，
        // 垂直跨层超出本地快照的普通脚印不作为地表锚点，避免在井底反复追逐楼顶。
        if(which==0){
            back.removeIf(q->(Math.abs(q.getY()-p.getY())>16&&!exits.contains(q))
                    ||q.distSqr(p)<144);
            checkNearby=true;
            probeExit();return;
        }
        if(back.isEmpty()){
            guide(null);assist=true;advice=exits.peekLast();
            show("无可验证的目标 · 灰色为未知风险，禁止直挖");return;
        }
        if(which==1)nextBack();else nextExit();
    }
    /**
     * 锁定掉落物或资源。优先在矿石六邻域中找可站立点，随后由导航核验连通性。
     * @param h 当前聚合组的代表观测，不能由客户端据此推断其他未发现方块
     */
    static void target(Findings.Hit h){
        if(h!=null)dev.arglasses.ui.OpticAudio.play("lock");
        resetTask();collect=true;stamp=ticks;lock=h;tracked=h.block();
        var goal=tracked;
        if(h.item()==null){
            goal=Arrays.stream(Direction.values()).map(tracked::relative).filter(FieldGuide::safeFloor)
                .min(Comparator.comparingDouble(v->v.distSqr(mc.player.blockPosition()))).orElse(tracked);
        }
        guide(goal);
    }
    static void advance(){
        var old=lock;resetTask();guide(null);
        if(policy==2)for(var g:Findings.groups)if(!old.equals(g.near())&&
            (g.near().item()==null?Findings.ore.containsKey(g.near().block()):!g.near().item().isRemoved())){target(g.near());break;}
    }
    static void draw(RenderLevelStageEvent e){
        if(Trail.equipped()&&ClientEvents.visible())GuideInk.render(e);
    }

    final boolean rescuePage;
    int focus;
    FieldGuide(boolean rescuePage){super(Component.literal("XG"));this.rescuePage=rescuePage;}
    void button(int row,int col,String name,Runnable action){
        int w=min(158,(width-20)/2);
        addRenderableWidget(Button.builder(Component.literal(name),b->action.run()).bounds(width/2-w+col*w+1,height/2-67+row*20,w-2,18).build());
    }
    void refresh(){rebuildWidgets();}
    @Override protected void init(){
        if(rescuePage){
            for(int i=0;i<routes.length;i++){int k=i;button(i/2,i%2,routes[i],()->{onClose();rescue(k);});}
            button(3,0,"标记当前位置为基地",()->{base=mc.player.blockPosition();dirty=true;write();onClose();show("基地已保存");});
            button(3,1,"资源识别",()->open(false));
            button(4,0,"已知传送门",()->{if(portal!=null){resetTask();guide(portal);onClose();}else show("暂无记录");});
            button(4,1,"记录安全点",()->{if(safeFloor(mc.player.blockPosition())&&warning.isEmpty())add(safe,mc.player.blockPosition(),48);onClose();});
        }else{
            button(0,0,"识别 "+(Findings.enabled?"开":"关"),()->{if(collect){resetTask();guide(null);}Findings.enabled=!Findings.enabled;Findings.clear();refresh();});
            button(0,1,"扫描 R"+dev.arglasses.scan.SurfaceSweep.range(mc)+" · 需授权",()->{onClose();dev.arglasses.scan.Targets.start(mc,ClientEvents.projection(),false);});
            button(1,0,"筛选 · "+Findings.filters[Findings.preset],()->{Findings.preset=(Findings.preset+1)%5;Findings.group();focus=0;refresh();});
            button(1,1,"重载价值配置",()->{if(collect){resetTask();guide(null);}Findings.reload();refresh();});
            button(2,0,"下一目标",()->{focus=(focus+1)%max(1,Findings.groups.size());refresh();});
            button(2,1,"锁定并采集导航",()->{var g=selected();if(g!=null){onClose();target(g.near());}});
            button(3,0,"沙盘图层 "+(layer?"开":"关"),()->{layer=!layer;refresh();});
            button(3,1,"紧急脱困",()->open(true));
            button(4,0,"策略 · "+policies[policy],()->{policy=(policy+1)%3;Trail.dirty=true;refresh();});
            button(4,1,"移动 · "+travel[Trail.mode],()->{Trail.mode=(Trail.mode+1)%4;Trail.dirty=true;Trail.save();refresh();});
        }
        button(5,0,paused?"恢复导航":"暂停导航",()->{
            paused=!paused;
            if(paused){planned=Trail.goal;Trail.select(null,false);}else guide(planned);
            onClose();
        });
        button(5,1,"结束导航",()->{resetTask();guide(null);onClose();});
        button(6,0,"隐藏或恢复辅助投影",()->{hide();onClose();});
        button(6,1,"返回游戏",this::onClose);
    }
    Findings.Group selected(){var list=Findings.groups;return list.isEmpty()?null:list.get(focus%list.size());}
    @Override public boolean isPauseScreen(){return false;}
    @Override public void render(GuiGraphics g,int x,int y,float pt){
        g.fill(width/2-165,height/2-96,width/2+165,height/2+94,0xdf071622);
        g.drawCenteredString(font,rescuePage?"紧急脱困   /   仅采用已知路径":"AR   /   智能探索",width/2,height/2-91,0xff5ce8ff);
        var h=selected();
        String info=rescuePage?"足迹 "+trace.size()+"    入口 "+exits.size()+"    安全点 "+safe.size():
            h==null?"暂无已确认目标":h.near().name()+" ×"+h.count()+"   "+round(h.near().distance())+" m    "+Findings.names[h.near().value()];
        g.drawCenteredString(font,info,width/2,height/2-79,0xffe2ffff);
        g.drawCenteredString(font,scans.isEmpty()?"未知区域不代表可通行":"最近扫描 "+scans.getLast(),width/2,height/2+78,0xffa3becf);
        super.render(g,x,y,pt);
    }
    @Override public void renderBackground(GuiGraphics g,int x,int y,float t){}
}
