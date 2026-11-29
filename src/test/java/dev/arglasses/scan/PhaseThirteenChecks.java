package dev.arglasses.scan;

import java.util.function.IntToDoubleFunction;

public final class PhaseThirteenChecks {
    private static final double EPS=.001;
    private PhaseThirteenChecks() {}

    public static void main(String[] args) {
        gesture();
        terrain();
        bounds();
        lifecycle();
        cooldown();
    }

    private static void gesture() {
        var press=new ScanGesture();
        press.press(1000,true);
        press.press(1200,true);
        require(press.release(1349,350,true)==ScanGesture.Action.FEET,"press repeat cannot reset clock");
        press.press(1500,true);
        press.update(1850,350,true,true);
        require(press.mode()==ScanGesture.Mode.AIMING,"350 ms starts aiming");
        require(press.release(1900,350,true)==ScanGesture.Action.RAY,"remote release");
        press.press(2200,true);
        require(press.release(2550,350,true)==ScanGesture.Action.RAY,"release after long press without rendered frame");
        press.press(3000,true);
        press.update(3420,350,true,false);
        require(press.release(3500,350,true)==ScanGesture.Action.NONE,"losing focus cancels; no fallback");
        press.press(3600,true);
        press.update(3700,350,false,true);
        require(press.release(3710,350,true)==ScanGesture.Action.NONE,"lost release is never synthesized");
        System.out.println("PASS phase13 gesture thresholds, repeat, cancelled focus and lost release");
    }

    private static TerrainFront model(double x,double z,double range,IntToDoubleFunction heights) {
        TerrainFront.Volume volume=cell -> cell.y()<heights.applyAsDouble(cell.x())*2
                ? TerrainFront.Material.SOLID : TerrainFront.Material.AIR;
        int a=TerrainFront.cell(x), b=TerrainFront.cell(z);
        double height=heights.applyAsDouble(a);
        var base=new TerrainFront.Face(new TerrainFront.Cell(a,TerrainFront.cell(height)-1,b),TerrainFront.Axis.UP);
        return new TerrainFront(new TerrainFront.Point(x,height,z),range,base,volume);
    }

    private static void terrain() {
        IntToDoubleFunction mound=x -> x < 2 ? 0 : x < 4 ? .5 : x < 6 ? 1.5 : x < 9 ? 2 : x < 11 ? 1 : 0;
        var scan=model(.25,.25,16,mound);
        scan.advance(1,4000);
        require(!Double.isFinite(scan.arrival(4.25,2,.25)), "no pre-activation on summit");
        scan.advance(16,10000);
        double foot=scan.arrival(.75,0,.25);
        double incline=scan.arrival(2.25,1.5,.25);
        double crest=scan.arrival(3.75,2,.25);
        double downhill=scan.arrival(4.75,1,.25);
        double after=scan.arrival(6.25,0,.25);
        require(foot<incline&&incline<crest&&crest<downhill&&downhill<after,"ordered climb, crest and descent");
        require(Math.abs(after-10.0)<EPS,"surface path includes a rise and fall, not a diagonal through the solid");
        var trench=model(.25,.25,16,x -> x == 4 ? Double.NaN : 0);
        trench.advance(16,10000);
        require(!Double.isFinite(trench.arrival(3.5,0,.25)),"no floating bridge over trench");
        var wall=model(.25,.25,16,x -> x == 4 ? 4 : 0);
        wall.advance(16,10000);
        require(wall.arrival(3.5,0,.25)>8,"solid high wall requires a surface detour");
        require(!Double.isFinite(scan.arrival(.75,2,.25)), "air target is outside ground contact");
        System.out.println("PASS phase13 incremental terrain travel through steps, crest, descent, trench and wall");
    }

    private static void bounds() {
        for(int range:new int[]{8,16,24,32}){
            for(double origin:new double[]{.25,26.25}){
                var scan=model(origin,.25,range,x -> 0);
                scan.advance(range,50000);
                require(scan.origin().x()==origin,"uses supplied focus, preserves world position");
                require(scan.inside(origin+range,0,.25)&&!scan.inside(origin+range+.001,0,.25),"hard spatial radius");
                require(!Double.isFinite(scan.arrival(origin+range+.1,0,.25)),"hit must be inside spatial radius");
                for(var tile:scan.tiles()){
                    var surface=tile.face();
                    require(tile.path()<=range+EPS&&scan.inside(surface.x(),surface.y(),surface.z()),"all graph nodes bounded");
                }
            }
        }
        System.out.println("PASS phase13 both scan centers and 8/16/24/32 path and spatial bounds");
    }

    private static void lifecycle() {
        require(ScanVisuals.grid(-.01,30)==0,"unvisited ground is transparent");
        require(ScanVisuals.grid(2,30)>ScanVisuals.grid(15,30)&&ScanVisuals.grid(30,30)==0,"grid independent fade");
        require(ScanVisuals.waveFade(30,30,8)==1&&ScanVisuals.waveFade(34,30,8)<1
                && ScanVisuals.waveFade(38,30,8)==0,"terminal animation fades");
        require(ScanVisuals.outline(2)>ScanVisuals.outline(0)&&ScanVisuals.outline(8.5)>ScanVisuals.outline(4)
                && ScanVisuals.outline(22)==0,"outline activation, pulse, and afterglow");
        require(ScanVisuals.panel(200,200,6)==1&&ScanVisuals.panel(203,200,6)<1
                && ScanVisuals.shrink(ScanVisuals.panel(203,200,6))<1&&ScanVisuals.panel(206,200,6)==0,"panel fades and shrinks");
        System.out.println("PASS phase13 mesh, wave, silhouette and panel lifetimes");
    }

    private static void cooldown() {
        var clock=new ScanTimeline();
        require(clock.ready(5,false),"an invalid release does not reserve a pulse");
        require(clock.ready(6,false),"another press can immediately find valid ground");
        clock.started(6,20);
        require(!clock.ready(25,false)&&clock.ready(26,false)&&!clock.ready(40,true),"cooldown and pending fading pulse gate");
        double previous=ScanTimeline.distance(10,.75,8), current=ScanTimeline.distance(11,.75,8);
        require(ScanTimeline.crossed(8,previous,current,0)&&!ScanTimeline.crossed(8.001,previous,current,.2)
                && !ScanTimeline.crossed(8,8,8,.2),"hard limit and no additional hits during fade");
        System.out.println("PASS phase13 invalid attempts, cooldown, concurrent gate and terminal hit window");
    }

    private static void require(boolean ok,String message) {
        if(!ok)throw new AssertionError(message);
    }
}
