package dev.arglasses.sandbox;

import java.util.*;
import java.nio.file.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.*;
import dev.arglasses.scan.*;
import static dev.arglasses.sandbox.TableScene.*;
import static java.lang.Math.*;

/**
 * 客户端识别索引。普通观察和机械鸟必须命中首个可见面。深层识别还须本次服务端
 * 批准深度、区域已收到、波前已到达。记录没有区块票据，也不能用来修改世界。
 */
final class Findings {
    record Hit(BlockPos block,ItemEntity item,String id,String name,int value,int count,int first,int last,boolean scan){
        Vec3 pos(){return item==null?Vec3.atCenterOf(block):item.position();}
        double distance(){return pos().distanceTo(mc.player.position());}
        int rgb(){return colors[value];}
    }
    record Group(Hit near,List<Hit> members,int count){}
    static final int[] colors={0xffffff,0x39eaff,0xffd253,0xc888ff,0xff6638,0x80ff81};
    static final String[] names={"普通","实用","珍贵","稀有","极稀有","指定"};
    static final Map<BlockPos,Hit> ore=new LinkedHashMap<>();
    static final List<Hit> drops=new ArrayList<>();
    static final Map<BlockState,Integer> classification=new HashMap<>();
    static final Properties rules=new Properties();
    static List<Group> groups=List.of();
    static int cursor,pulseIndex,deepIndex,preset;
    static SurfaceSweep wave;
    private static long[] ordered=new long[0];
    /** 每次授权只排列局部偏移，不提前查询区块。高位是相对实际起点的距离，低位是格索引。 */
    private static long[] shells(SurfaceSweep s){
        if(s==null||s.mineralDepth<=0)return new long[0];
        int r=min(8,(int)s.maxRange()),w=2*r+1;
        var keys=new long[w*w*min(6,s.mineralDepth)];
        var center=BlockPos.containing(s.origin);
        for(int c=0;c<keys.length;c++){
            var p=center.offset(c%w-r,-1-c/(w*w),c/w%w-r);
            keys[c]=((long)(p.distToCenterSqr(s.origin)*1048576)<<16)|c;
        }
        java.util.Arrays.sort(keys);
        return keys;
    }
    static boolean enabled=true;
    static double opacity=.24,gain=1,motion=1;
    static int range=22;
    static final String[] filters={"全部","珍贵以上","指定","掉落物","仅锁定"};
    static void clear(){
        ore.clear();drops.clear();groups=List.of();wave=null;ordered=new long[0];classification.clear();cursor=pulseIndex=deepIndex=0;
    }
    static double number(String key,double fallback,double low,double high){
        try{double n=Double.parseDouble(rules.getProperty(key));if(Double.isFinite(n))return clamp(n,low,high);}catch(Exception ignored){}
        return fallback;
    }
    /** 配置文件采用 UTF-8。精确 ID 优先于命名空间和标签，-1 表示排除。 */
    static void reload(){
        clear();rules.clear();
        var file=mc.gameDirectory.toPath().resolve("config/arglasses-resources.properties");
        try{
            Files.createDirectories(file.getParent());
            if(!Files.exists(file))Files.writeString(file,"""
                # block.注册名 / item.注册名 / mod.命名空间 / tag.标签，不含 #。-1 禁用，0..5 指定价值。
                block.minecraft:diamond_ore=4
                block.minecraft:deepslate_diamond_ore=4
                block.minecraft:ancient_debris=4
                tag.c:ores/gold=2
                tag.c:ores/emerald=3
                tag.c:ores/diamond=4
                # item.minecraft:elytra=5
                color.0=ffffff
                color.1=39eaff
                color.2=ffd253
                color.3=c888ff
                color.4=ff6638
                color.5=80ff81
                opacity=0.24
                brightness=1
                motion=1
                range=22
                minCount=1
                minDurability=0
                enchantedOnly=false
                nameContains=
                whitelistOnly=false
                """.replace(":","\\:"));
            try(var in=Files.newBufferedReader(file)){rules.load(in);}
        }catch(Exception ex){com.mojang.logging.LogUtils.getLogger().warn("资源规则读取失败",ex);}
        for(int i=0;i<colors.length;i++)try{colors[i]=Integer.parseInt(rules.getProperty("color."+i),16)&0xffffff;}catch(Exception ignored){}
        opacity=number("opacity",.24,0,.65);gain=number("brightness",1,0,1.6);motion=number("motion",1,0,3);range=(int)number("range",22,4,48);
    }
    /**
     * 精确 ID 优先于模组和标签。对标签排序避免注册顺序改变分类。
     * @param type 规则前缀，取 block 或 item
     * @param id 含命名空间的注册名
     * @param name 当前语言的显示名称
     * @param tags 来自已注册对象的标签，不带井号
     * @param base 未命中规则的默认分类
     * @return -1 表示跳过，0 到 5 为价值档
     */
    static int classify(String type,String id,String name,java.util.stream.Stream<String> tags,int base){
        var match=rules.getProperty(type+"."+id,rules.getProperty("mod."+id.split(":")[0]));
        if(match==null)match=tags.sorted().map(s->rules.getProperty("tag."+s)).filter(Objects::nonNull).findFirst().orElse(null);
        if(!name.toLowerCase(Locale.ROOT).contains(rules.getProperty("nameContains","").toLowerCase(Locale.ROOT)))return -1;
        if(match==null)return Boolean.parseBoolean(rules.getProperty("whitelistOnly"))?-1:base;
        try{return clamp(Integer.parseInt(match),-1,5);}catch(NumberFormatException ex){return -1;}
    }
    static int classify(BlockState state){
        String id=BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        boolean ore=id.endsWith("_ore")||id.endsWith(":ancient_debris")||state.getTags().anyMatch(t->t.location().getPath().equals("ores")||t.location().getPath().startsWith("ores/"));
        return classify("block",id,state.getBlock().getName().getString(),state.getTags().map(t->t.location().toString()),ore?1:-1);
    }
    static int item(ItemStack s){
        if(s.getCount()<number("minCount",1,1,999)||s.isDamageableItem()&&s.getMaxDamage()-s.getDamageValue()<number("minDurability",0,0,1000000)
            ||Boolean.parseBoolean(rules.getProperty("enchantedOnly"))&&!s.isEnchanted())return -1;
        int v=max(s.getRarity().ordinal(),s.isEnchanted()?3:s.isDamageableItem()?2:s.getCount()>=16?1:0);
        return classify("item",BuiltInRegistries.ITEM.getKey(s.getItem()).toString(),s.getHoverName().getString(),s.getTags().map(t->t.location().toString()),v);
    }
    static boolean visible(Vec3 eye,Vec3 target,BlockPos p){
        if(eye.distanceToSqr(target)>range*range)return false;
        var delta=target.subtract(eye);
        int steps=(int)ceil(delta.length());
        for(int i=1;i<=steps;i++)if(!level.hasChunkAt(BlockPos.containing(eye.lerp(target,(double)i/steps))))return false;
        var hit=level.clip(new ClipContext(eye,target,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,mc.player));
        return hit.getType()==HitResult.Type.MISS||hit.getBlockPos().equals(p);
    }
    static void inspect(BlockPos pos,Vec3 eye,boolean deep,boolean scanned){
        if(!level.hasChunkAt(pos))return;
        var state=level.getBlockState(pos);if(state.isAir())return;
        int v=classification.computeIfAbsent(state,Findings::classify);
        if(v<0||!deep&&!visible(eye,Vec3.atCenterOf(pos),pos))return;
        var prev=ore.get(pos);if(prev==null&&ore.size()>=384)ore.remove(ore.keySet().iterator().next());
        ore.put(pos,new Hit(pos,null,BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(),state.getBlock().getName().getString(),v,1,
                prev==null||scanned&&!prev.scan?ticks:prev.first,ticks,scanned||prev!=null&&prev.scan));
    }
    static void tick(){
        if(!enabled)return;
        Vec3 eye=mc.player.getEyePosition();
        // 近场分批读取，视线和鸟眼射线仅查询第一处交点。
        var bird=dev.arglasses.reconbird.client.BirdCameraView.ownedBird(mc);
        for(int i=0;i<120;i++){
            int c=cursor++%2025;
            inspect(mc.player.blockPosition().offset(c%15-7,c/225-4,c/15%15-7),eye,false,false);
        }
        for(int j=0;j<12;j++){
            Vec3 from=j>=9&&bird!=null?bird.getEyePosition():eye;
            var dir=from==eye?mc.player.getLookAngle():new Vec3(0,-1,0);
            if(j>0)dir=dir.add(sin(cursor+j*13)*.63,cos(cursor+j*7)*.47,sin(cursor+j*5)*.63).normalize();
            var hit=level.clip(new ClipContext(from,from.add(dir.scale(range)),ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,mc.player));
            if(hit.getType()==HitResult.Type.BLOCK)inspect(hit.getBlockPos(),from,false,false);
        }
        var s=Targets.sweep();
        if(s!=wave){wave=s;ordered=shells(s);pulseIndex=deepIndex=0;}
        if(s!=null&&s.elapsed(0)>24){
            var list=s.front.tiles();
            int limit=min(list.size(),pulseIndex+1250);
            while(pulseIndex<limit){
                var n=list.get(pulseIndex);if(n.path()>s.visibleRadius(0))break;
                var b=n.face().solid();pulseIndex++;
                if(n.face().normal()==TerrainFront.Axis.UP||(pulseIndex&3)==0)
                    inspect(new BlockPos(b.x()>>1,b.y()>>1,b.z()>>1),eye,false,true);
            }
            if(s.mineralDepth>0){
                // 严格限定在服务端允许的深度和当前已扫描半径，仅读客户端已收到的数据。
                int r=min(8,(int)s.maxRange()),w=r*2+1;
                double reached=min(s.maxRange(),s.visibleRadius(0));
                var origin=BlockPos.containing(s.origin);
                for(int i=0;i<180&&deepIndex<ordered.length;i++){
                    int c=(int)(ordered[deepIndex]&65535);
                    var p=origin.offset(c%w-r,-1-c/(w*w),c/w%w-r);
                    if(!p.closerToCenterThan(s.origin,reached))break;
                    deepIndex++;
                    if(level.hasChunkAt(p))inspect(p,eye,true,true);
                }
            }
        }
        if(ticks%4!=0)return;
        ore.values().removeIf(h->ticks-h.last>1200||!level.hasChunkAt(h.block)||
            !BuiltInRegistries.BLOCK.getKey(level.getBlockState(h.block).getBlock()).toString().equals(h.id));
        drops.clear();
        for(var it:level.getEntitiesOfClass(ItemEntity.class,mc.player.getBoundingBox().inflate(range))){
            int value=item(it.getItem());if(value<0||!visible(eye,it.position().add(0,.13,0),null))continue;
            drops.add(new Hit(it.blockPosition(),it,it.getUUID().toString(),it.getItem().getHoverName().getString(),value,it.getItem().getCount(),ticks-6,ticks,false));
            if(drops.size()>=96)break;
        }
        group();
    }
    /** 六邻接聚合，只统计已观察到的方块，不外推未暴露矿石数量。 */
    static void group(){
        var result=new ArrayList<Group>();var rest=new HashMap<>(ore);
        var q=new ArrayDeque<Hit>();
        while(!rest.isEmpty()){
            var seed=rest.remove(rest.keySet().iterator().next());q.add(seed);
            var members=new ArrayList<Hit>();
            while(!q.isEmpty()){
                var h=q.remove();members.add(h);
                for(var d:Direction.values()){
                    var n=rest.get(h.block.relative(d));
                    if(n!=null&&n.id.equals(h.id)){rest.remove(n.block);q.add(n);}
                }
            }
            members.sort(Comparator.comparingDouble(Hit::distance));
            result.add(new Group(members.getFirst(),members,members.size()));
        }
        for(var h:drops)result.add(new Group(h,List.of(h),h.count));
        result.removeIf(g->g.near.distance()>range||switch(preset){
            case 1->g.near.value<2;case 2->g.near.value!=5;case 3->g.near.item==null;
            case 4->!FieldGuide.locked(g.near);default->false;
        });
        result.sort(Comparator.comparingDouble(g->g.near.distance()-(FieldGuide.policy==2?48:4)*g.near.value-(FieldGuide.locked(g.near)?400:0)));
        groups=result;
    }
}
