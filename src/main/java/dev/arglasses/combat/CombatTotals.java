package dev.arglasses.combat;

import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;

/** 仅在服务端线程访问。每个玩家按目标 UUID 保留最近一分钟的交战会话，
 * 每次有效命中延长会话。视距外不发送位置或伤害情报，不申请区块票。 */
final class CombatTotals {
    private static final class Row {
        double sum, tickLoss;
        long hit;
        boolean dirty,visible;
    }
    private record Book(ServerLevel world,LinkedHashMap<UUID,Row> rows){}
    private static final Map<ServerPlayer,Book> books=new WeakHashMap<>();
    private static long serial;
    static long next(){return ++serial;}
    static void clear(){books.clear();serial=0;}

    static void record(ServerPlayer p,LivingEntity target,float healthLost){
        if(target instanceof Player||p.level()!=target.level()||!(healthLost>0)||!Float.isFinite(healthLost))return;
        Book b=books.get(p);
        if(b==null||b.world!=p.level()){
            b=new Book(p.serverLevel(),new LinkedHashMap<>());
            books.put(p,b);
        }
        Row r=b.rows.remove(target.getUUID());
        long now=b.world.getGameTime();
        if(r==null||now-r.hit>1200)r=new Row();
        if(r.hit!=now)r.tickLoss=0;
        r.tickLoss+=healthLost;
        r.sum+=healthLost;r.dirty=true;r.hit=now;
        b.rows.put(target.getUUID(),r);
        if(b.rows.size()>256)b.rows.pollFirstEntry();
    }

    /** 每 tick 合并同一目标的所有武装命中。超出预算的行保留脏标记，卸载则作废。 */
    static void flush(){
        books.entrySet().removeIf(entry->{
            var p=entry.getKey();var b=entry.getValue();
            if(p==null||p.isRemoved()||!p.isAlive()||p.level()!=b.world)return true;
            long now=b.world.getGameTime();
            boolean ready=CombatEvents.eligible(p);
            int budget=16;
            var it=b.rows.entrySet().iterator();
            while(it.hasNext()){
                var row=it.next();var id=row.getKey();var r=row.getValue();
                if(now-r.hit>1200||!(b.world.getEntity(id) instanceof LivingEntity mob)||mob.isRemoved()){
                    it.remove();continue;
                }
                if(!ready||p.distanceToSqr(mob)>576)r.visible=false;
                else if(r.dirty||!r.visible||((now+id.hashCode())&3)==0){
                    if(!CombatEvents.visible(p,mob)||!b.world.getChunkSource().chunkMap.getPlayersWatching(mob).contains(p))r.visible=false;
                    else if((r.dirty||!r.visible)&&budget>0){
                        PacketDistributor.sendToPlayer(p,CombatSignal.identified(mob,CombatSignal.TOTAL,
                                r.hit==now?(float)r.tickLoss:0,r.sum,next()));
                        r.visible=true;r.dirty=false;budget--;
                    }
                }
                if(!mob.isAlive())it.remove();
            }
            return b.rows.isEmpty();
        });
    }
}
