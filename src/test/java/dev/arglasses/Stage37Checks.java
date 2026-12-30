package dev.arglasses;

import dev.arglasses.core.scheduler.PerformanceCoordinator;
import dev.arglasses.display.HudSpace.Rectangle;
import dev.arglasses.display.SpatialAvoidance;
import dev.arglasses.display.SpatialAvoidance.Solver;
import dev.arglasses.ui.backpack.BackpackInput;

public final class Stage37Checks {
    private Stage37Checks() {}
    private static void check(boolean result,String caseName) {
        if(!result) throw new AssertionError(caseName);
    }

    public static void main(String[] args) {
        var cadence=new PerformanceCoordinator();
        long start=1_000_000_000L;
        check(cadence.frameDue(start,20),"initial live frame");
        cadence.account(start,start+70_000_000,.14);
        check(!cadence.frameDue(start+100_000_000,20),"keep CPU budget after expensive capture");
        check(cadence.frameDue(start+166_000_000,20),"bounded wait for real live frame");
        cadence.reset();
        check(cadence.frameDue(start+170_000_000,20),"release resets camera schedule");

        var solver=new Solver();
        var panel=new Rectangle(86,87,20,15);
        var bounds=new Rectangle[]{new Rectangle(86,87,22,12)};
        var displaced=solver.resolve(panel,bounds,1,300,220,72,SpatialAvoidance.CLEAR,false,true);
        check(displaced.x()!=0 || displaced.y()!=0,"avoid real overlap");
        bounds[0]=new Rectangle(86.05f,87.03f,22,12);
        check(solver.resolve(panel,bounds,1,300,220,72,SpatialAvoidance.CLEAR,false,true)==displaced,"noise reuses layout");
        var clear=solver.resolve(panel,bounds,0,300,220,72,displaced,false,true);
        check(clear.equals(SpatialAvoidance.CLEAR),"restore after obstacle leaves");
        var grid=BackpackInput.grid(178,170,135,12);
        check(grid.firstRow()==grid.maxScroll() && grid.end()==135,"full-size inventory reaches final row");
        System.out.println("PASS stage37 bounded live cadence, geometry cache invalidation, layout restoration and final storage row");
    }
}
