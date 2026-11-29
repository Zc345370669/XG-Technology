package dev.arglasses.client.camera;

import static dev.arglasses.client.camera.IdentificationTrack.Phase.*;
import dev.arglasses.compat.entity.EntityRelations.Relation;
import dev.arglasses.core.config.IdentificationConfig;

/** 用独立的时间线检查帧率独立性、遮挡和关系切换。 */
public final class IdentificationChecks {
    public static void main(String[] args) {
        var timing=new IdentificationTrack.Timing(ms(400),ms(500),ms(300),ms(420),ms(2500));
        var track=new IdentificationTrack();
        check(track.frame(0,timing,true,true,true).phase()==UNSEEN,"unseen");
        track.observe(0,Relation.HOSTILE,timing.cache());
        check(track.frame(ms(180),timing,true,true,true).phase()==SCAN,"cyan scan");
        check(track.frame(ms(550),timing,true,true,true).phase()==ALERT,"yellow alert");
        check(track.frame(ms(1210),timing,true,true,true).phase()==HOSTILE,"red confirmed");
        check(track.frame(ms(1210),timing,true,false,true).phase()==OCCLUDED,"occlusion");
        track.observe(ms(1350),Relation.HOSTILE,timing.cache());
        check(track.frame(ms(1390),timing,true,true,true).phase()==HOSTILE,"resume after occlusion");
        track.observe(ms(1600),Relation.NEUTRAL,timing.cache());
        check(track.frame(ms(1650),timing,false,true,true).phase()==ALERT,"reassess changed relation");
        check(track.frame(ms(2190),timing,true,true,true).phase()==NEUTRAL,"neutral after warning");
        check(track.frame(ms(2680),timing,false,true,true).phase()==FADE,"neutral fades by default");
        track.observe(ms(3000),Relation.FRIEND,timing.cache());
        check(track.frame(ms(3520),timing,true,true,true).phase()==FRIEND,"friendly stays when opted in");
        check(track.frame(ms(3710),timing,true,true,false).phase()==INVALID,"removed contact");
        var unknown=new IdentificationTrack();
        unknown.observe(0,Relation.UNKNOWN,timing.cache());
        var faded=unknown.frame(ms(1750),timing,false,true,true);
        check(faded.phase()==FADE && faded.progress()==1,"unknown expires visually");
        check(unknown.frame(ms(2501),timing,false,true,true).phase()==INVALID,"history expires");
        check(IdentificationConfig.parse("#B9DCE5")==0xB9DCE5,"HEX");
        check(IdentificationConfig.parse("234, 179, 8")==0xEAB308,"RGB");
        check(IdentificationConfig.parse("300,0,0")==-1 && IdentificationConfig.parse("#BAD")==-1,"reject invalid colors");
        System.out.println("PASS XG three-stage time, persistent options, unknown, occlusion, changing relations and palettes");
    }
    private static long ms(long value) { return value*1_000_000L; }
    private static void check(boolean ok,String rule) { if(!ok) throw new AssertionError(rule); }
}
