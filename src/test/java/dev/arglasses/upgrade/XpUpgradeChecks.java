package dev.arglasses.upgrade;

import com.mojang.serialization.JsonOps;
import com.google.gson.JsonParser;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** 旧组件迁移及世界级收据在保存、退款与重复请求过程中的回归检查。 */
public final class XpUpgradeChecks {
    public static void main(String[] args) {
        var old=ModuleLevels.CODEC.parse(JsonOps.INSTANCE,JsonParser.parseString("{\"scan_distance\":6,\"scan_capacity\":4,\"storage_expansion\":13}"))
                .result().orElseThrow();
        check(old.level(UpgradeModule.SCAN_DISTANCE)==6 && ScanTiers.distance(6)==80,"旧距离保留");
        check(old.level(UpgradeModule.SCAN_CAPACITY)==4 && ScanTiers.capacity(4)==8,"旧数量保留");
        check(old.level(UpgradeModule.STORAGE_EXPANSION)==13,"旧仓储保留");
        for(var module:new UpgradeModule[]{UpgradeModule.SCAN_CAPACITY,UpgradeModule.SCAN_DISTANCE})
            for(int current=1;current<6;current++) check(module.costForNextLevel(current)==current+1,"升级消耗曲线");
        System.out.println("PASS phase17.1 old component migration and five upgrade costs");

        for(int level=6;level<100;level++) {
            for(int cost=2;cost<=6;cost++) {
                for(float progress:new float[]{0,.12f,.5f,.98f}) {
                    long initial=XpLevels.total(level,progress), after=XpLevels.total(level-cost,progress);
                    long paid=initial-after;
                    check(XpLevels.refund(level-cost,progress,cost,paid)==paid,"相同等级准确返还");
                    check(XpLevels.refund(level+50,progress,cost,paid)<=paid,"更高等级不会增加经验价值");
                    var target=XpLevels.position(initial);
                    check(target.level()==level && target.progress()<XpLevels.needed(level),"经验分段反算");
                }
            }
        }
        System.out.println("PASS phase17.1 XP level and point conservation across level thresholds");

        var owner=UUID.randomUUID();
        var other=UUID.randomUUID();
        var ledger=new UpgradeLedger();
        var id=ledger.issue(owner,"scan_distance/4",4,528L);
        var saved=UpgradeLedger.load(ledger.save(new CompoundTag(),null),null);
        check(saved.take(id,other,"scan_distance/4")==null,"换持有人不能返还");
        check(saved.take(id,owner,"scan_capacity/4")==null,"收据不能换模块");
        var actual=saved.take(id,owner,"scan_distance/4");
        check(actual!=null && actual.levels()==4 && actual.points()==528L,"收据持久化");
        saved.returned(3,460L);
        var nbt=saved.save(new CompoundTag(),null);
        check(nbt.getLong("returned_points")==460 && nbt.getLong("returned_levels")==3,"返还审计记录");
        check(UpgradeLedger.load(nbt,null).take(id,owner,"scan_distance/4")==null,"复制或重进不能重兑");
        System.out.println("PASS phase17.1 world ledger reload, owner and tier validation, single redemption");
    }

    private static void check(boolean result,String label) {
        if(!result) throw new AssertionError(label);
    }
}
