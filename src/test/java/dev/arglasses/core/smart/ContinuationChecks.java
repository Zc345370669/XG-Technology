package dev.arglasses.core.smart;

import com.mojang.serialization.JsonOps;
import dev.arglasses.projection.SpatialPlane;
import dev.arglasses.ui.backpack.CraftBlockProjection;
import dev.arglasses.ui.backpack.CraftFlip;
import java.util.Map;

/** 新增账本及立体操作面的无需图形环境回归。 */
public final class ContinuationChecks {
    public static void main(String[] args) {
        var ledger=new TechLedger(0,0,0,0,Map.of(),Map.of());
        ledger=ledger.observe(30,true);
        check(ledger.available()==30,"TP initial XP");
        check(ledger==ledger.observe(27,true) && ledger==ledger.observe(30,true),"TP no repeat");
        check(ledger.observe(31,true).total()==31,"TP above historical max");
        var allocated=ledger.withLevels(false,TechLedger.set(ledger.survival(),PlayerTech.Module.STORAGE,1));
        check(allocated.available()==29 && allocated.total()==30,"TP allocation invariant");
        var creative=allocated.withLevels(true,Map.of("storage",5)).observe(35,false);
        check(creative.available()==29 && creative.highest()==35 && creative.total()==30,"creative isolation");
        var reset=creative.withLevels(false,Map.of());
        check(reset.available()==30 && reset.creative().get("storage")==5,"full reset only affects active profile");
        var saved=TechLedger.CODEC.encodeStart(JsonOps.INSTANCE,reset).getOrThrow();
        check(reset.equals(TechLedger.CODEC.parse(JsonOps.INSTANCE,saved).getOrThrow()),"TP save roundtrip");

        var flip=new CraftFlip();
        flip.observe(true,42,1000,400);
        flip.observe(true,42,1050,400);
        check(flip.moving(1100) && flip.result(1500),"automatic flip after real supply");
        flip.edit(42,1550,400);
        flip.observe(true,42,2000,400);
        check(!flip.result(2000) && !flip.moving(2000),"manual editing holds current material pattern");
        flip.observe(true,43,2050,400);
        check(flip.result(2500),"material change restores automatic result");
        flip.observe(false,43,2600,400);
        flip.observe(true,43,2650,400);
        check(flip.result(2775) && !flip.moving(2775),"brief empty result does not flip");
        flip.observe(false,43,2800,400);
        flip.observe(false,43,2950,400);
        check(!flip.result(3400),"empty recipe flips back");

        var plane=SpatialPlane.create(100,80,0,1,5,-4,0,300,180);
        var front=CraftBlockProjection.face(plane,96,0,0);
        var back=CraftBlockProjection.face(plane,96,1,2);
        check(front.visible() && back.visible(),"settled faces point at viewer");
        var p=front.plane().project(51,17);
        var q=back.plane().project(51,17);
        check(Math.hypot(p.x()-q.x(),p.y()-q.y())<.001,"both visible faces share hit coordinates");
        var side=CraftBlockProjection.face(plane,96,.25f,3);
        var material=CraftBlockProjection.face(plane,96,.25f,0);
        var edgeA=side.plane().project(0,12);
        var edgeB=material.plane().project(96,12);
        check(Math.hypot(edgeA.x()-edgeB.x(),edgeA.y()-edgeB.y())<.002,"two cube faces share the same world edge");
        System.out.println("Continuation checks passed: TP ledger/repeat/creative/NBT, automatic and manual flip, shared solid edge and hit geometry");
    }

    private static void check(boolean flag,String message) {
        if (!flag) throw new AssertionError(message);
    }
}
