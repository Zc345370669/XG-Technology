package dev.arglasses.scan;

import dev.arglasses.display.AmmoActivity;
import dev.arglasses.projection.ProjectionSettings;
import java.nio.file.Files;

public final class PhaseFifteenChecks {
    public static void main(String[] args) throws Exception {
        var start=IntelMotion.at(0,7,100,3,5,true);
        var halfway=IntelMotion.at(4,7,100,3,5,true);
        var settled=IntelMotion.at(8,7,100,3,5,true);
        require(start.width()==0 && start.beam()>0 && start.text()==0,"beam before body");
        require(halfway.width()>0 && halfway.width()<1 && halfway.text()==0,"symmetric reveal interval");
        require(settled.width()==1 && settled.text()==1 && settled.health()==1 && settled.state()==1,"fully revealed body");
        require(IntelMotion.at(101,7,100,3,5,true).width()==1,"fade content before shrink");
        var closing=IntelMotion.at(106,7,100,3,5,true);
        require(closing.text()==0 && closing.width()>0 && closing.width()<1,"closing from each edge");
        require(IntelMotion.at(108,7,100,3,5,true).width()==0,"expired");
        require(IntelMotion.at(1,7,100,3,5,false).width()==1,"no animation");
        require(Targets.markLifetime(140,100,3,5)==140 && Targets.markLifetime(22,100,3,5)==108,"independent lifetimes");
        System.out.println("PASS phase15 centered intel reveal, staggered content, automatic collapse and independent outline lifetime");

        var ammo=new AmmoActivity();
        ammo.sample(25,false,false,1000);
        require(ammo.alpha(1010)==0,"idle");
        ammo.sample(24,true,false,1050);
        require(ammo.alpha(1050)==1 && ammo.alpha(4030)<.2 && ammo.alpha(4050)==0,"shot TTL and decay");
        ammo.sample(24,false,true,5050);
        require(ammo.alpha(5050)==1,"reload without firing");
        ammo.sample(26,false,true,5100);
        require(ammo.alpha(5200)==1,"incremental reload");
        ammo.sample(26,false,false,5250);
        require(ammo.alpha(5250)==0,"interruption removes reserves and does not fake trigger");
        require(AmmoActivity.warning(16,30)==0 && AmmoActivity.warning(15,30)==1
                && AmmoActivity.warning(9,30)==2 && AmmoActivity.warning(4,30)==3
                && AmmoActivity.warning(1,30)==4 && AmmoActivity.warning(0,30)==5,"warning thresholds");
        System.out.println("PASS phase15 genuine ammo transitions, reserve lifecycle and warning thresholds");

        var path=Files.createTempFile("arglasses-phase15",".properties");
        try {
            var settings=ProjectionSettings.load(path);
            require(settings.scanThroughWalls && settings.leadLength==84 && settings.scanIntelHold==100,"fresh defaults");
            settings.scanThroughWalls=false;
            settings.opticCompact=false;
            settings.opticFocus=false;
            settings.ammoNumbers=false;
            settings.scanIntelContentFade=9;
            settings.scanIntelOpen=12;
            settings.scanIntelHold=90;
            settings.scanOutlineLife=200;
            settings.save(path);
            var restored=ProjectionSettings.load(path);
            require(!restored.scanThroughWalls && !restored.opticCompact && !restored.opticFocus && !restored.ammoNumbers
                    && restored.scanIntelContentFade==9 && restored.scanIntelOpen==12
                    && restored.scanIntelHold==90 && restored.scanOutlineLife==200,"reloaded scan and HUD options");
        } finally { Files.deleteIfExists(path); }
        System.out.println("PASS phase15 settings round trip and fresh defaults");
    }

    private static void require(boolean condition, String check) {
        if (!condition) throw new AssertionError(check);
    }
}
