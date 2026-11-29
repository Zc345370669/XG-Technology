package dev.arglasses.scan;

import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.ui.LayoutSettings;
import dev.arglasses.upgrade.ScanTiers;
import dev.arglasses.upgrade.UpgradeModule;
import java.nio.file.Files;

/** 以确定性游戏刻验证升级、完整停留时长及旧布局迁移。 */
public final class PhaseSeventeenChecks {
    public static void main(String[] args) throws Exception {
        int[] distances = {16,24,32,48,64,80}, counts = {2,4,6,8,12,16};
        for (int tier = 1; tier <= 6; tier++) {
            check(ScanTiers.distance(tier) == distances[tier-1], "扫描距离 " + tier);
            check(ScanTiers.capacity(tier) == counts[tier-1], "情报容量 " + tier);
        }
        check(UpgradeModule.SCAN_DISTANCE.nextLevel(0)==2 && UpgradeModule.SCAN_CAPACITY.nextLevel(0)==2
                && UpgradeModule.SCAN_CAPACITY.nextLevel(6)==6,"旧眼镜与满级");
        check(UpgradeModule.PROJECTION_ENHANCEMENT.ordinal()==5,"旧升级网络索引");
        System.out.println("PASS phase17 scan distance and capacity levels, legacy defaults and packet indices");
        int[] holds = {100,90,80,70,60,50};
        for (int i=0;i<counts.length;i++) {
            int hold = ScanTiers.hold(counts[i],false);
            check(hold==holds[i],"停留时间");
            check(IntelMotion.at(7+hold,7,7+hold,3,5,true).text()==1,"完整停留后才能渐隐");
            check(IntelMotion.at(7+hold+8,7,7+hold,3,5,true).width()==0,"最终收拢");
        }
        check(ScanTiers.hold(16,true)==100 && ScanTiers.hold(13,false)==50,"优先目标完整五秒");
        check(ScanTiers.scale(15,15,.55f)==1 && ScanTiers.scale(30,15,.55f)==.85f
                && ScanTiers.scale(50,15,.55f)==.70f && ScanTiers.scale(80,15,.55f)==.55f
                && ScanTiers.scale(81,15,.55f)==.55f,"情报卡距离边界");
        for (int i=0;i<100;i++) {
            float a=ScanTiers.scale(i,15,.55f), b=ScanTiers.scale(i+1,15,.55f);
            check(a>=b && a-b<.011f,"缩放连续");
        }
        check(OutlineBudget.limit(16,16)==16,"轮廓预算支持 16");
        System.out.println("PASS phase17 intel scale, hold windows and focus, 16 outlines");
        var layout=LayoutSettings.importLayout("#AR Glasses first-person layout\nhealth.x=22\n");
        var health=LayoutSettings.Element.HEALTH;
        check(layout.get(health).x()==22 && layout.legacyVitals().contains(health),"旧偏移");
        check(!layout.reset(health).legacyVitals().contains(health),"重置单项切换锚点");
        check(LayoutSettings.importLayout(LayoutSettings.exportLayout(layout)).legacyVitals().equals(layout.legacyVitals()),"锚点回写");
        var settings=new ProjectionSettings();
        var path=Files.createTempFile("arglasses-v17", ".properties");
        try {
            settings.scanHalo=false;
            settings.intelDistanceScale=false;
            settings.scanHaloStrength=.4f;
            settings.vitalsGap=5;
            settings.save(path);
            var loaded=ProjectionSettings.load(path);
            check(!loaded.scanHalo && !loaded.intelDistanceScale && loaded.scanHaloStrength==.4f && loaded.vitalsGap==5,"设置回写");
        } finally {
            Files.deleteIfExists(path);
        }
        System.out.println("PASS phase17 per-component HUD anchor migration and scan settings");
    }

    private static void check(boolean result, String description) {
        if (!result) throw new AssertionError(description);
    }
}
