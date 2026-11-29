package dev.arglasses.ballistic;

import java.nio.file.Files;
import dev.arglasses.projection.ProjectionSettings;
import dev.arglasses.ui.LayoutSettings;
import net.minecraft.world.phys.Vec3;
import java.util.List;

public final class PhaseFourteenChecks {
    public static void main(String[] args) throws Exception {
        float prior=0;
        for(int i=0;i<10;i++){
            float next=AimDynamics.follow(prior,30,16,1,true);
            require(next>=prior&&next<=30&&30-next<=12,"bounded non-overshooting cursor");
            prior=next;
        }
        require(AimDynamics.follow(prior,-22,16,0,false)==-22,"animation off uses current value");
        require(Math.abs(AimDynamics.follow(-20,18,16,1,true)-18)<=12,"reversal cannot produce stale long-range cursor");
        System.out.println("PASS phase14 bounded independent cursor on acceleration, reversal and animation-off");

        double drag=.99, gravity=.05;
        Vec3 a=new Vec3(1,.05,0), b=a;
        Vec3 ordinary=Vec3.ZERO, withoutGravity=Vec3.ZERO;
        for(int tick=0;tick<32;tick++){
            require(Math.abs(AimDynamics.gravityDrop(tick,gravity,drag)-(withoutGravity.y-ordinary.y))<.00001,
                    "gravity-only displacement must agree with 1.21 tick integration");
            require(Math.abs(AimDynamics.gravityDrop(tick+.5,gravity,drag)-(withoutGravity.y+b.y*.5-ordinary.y-a.y*.5))<.00001,
                    "fractional point remains on the same tick segment");
            ordinary=ordinary.add(a);withoutGravity=withoutGravity.add(b);
            a=Ballistics.stepVelocity(a,new Ballistics.Parameters(1,gravity,drag));
            b=b.scale(drag);
        }
        require(AimDynamics.gravityDrop(0,gravity,drag)==0&&AimDynamics.gravityDrop(34,0,drag)==0
                && AimDynamics.gravityDrop(Double.NaN,gravity,drag)==0,"no invalid vertical output");
        System.out.println("PASS phase14 gravity separation and fractional timestep");

        var origin=Vec3.ZERO;
        var target=new Vec3(8,1,0);
        var samples=List.of(new Vec3(4,.5,0),new Vec3(8,.2,0),new Vec3(12,-.2,0));
        var cue=FlightCue.onMovingPlane(origin,samples,3,target,t->new Vec3(t*.5+AimDynamics.accelerationTime(t)*.075,0,0));
        require(cue!=null&&cue.ticks()>2&&cue.ticks()<3,"moving plane including bounded acceleration");
        require(FlightCue.onMovingPlane(origin,samples.subList(0,1),.5,target,t->Vec3.ZERO)==null,
                "blocked trajectory does not hint valid target range");
        require(AimDynamics.accelerationTime(90)==AimDynamics.accelerationTime(3),"acceleration horizon bounded");
        System.out.println("PASS phase14 accelerated target range and cutoff before obstruction");

        var inheriting = new Ballistics.Flight(Ballistics.Mechanism.FLIGHT, new Ballistics.Parameters(1,.05,.99),32,true);
        var direction = new Vec3(1,0,0);
        require(!new Ballistics.Mount(origin,direction,inheriting).supported(), "mount inertia requires real provider data");
        var velocity = new Vec3(1,.25,-.5);
        var mount = new Ballistics.Mount(origin,direction,inheriting,velocity);
        require(mount.supported() && velocity.equals(mount.launchInheritance()), "use explicitly inherited velocity");
        System.out.println("PASS phase14 mount inertia requires explicitly provided velocity");

        var file=Files.createTempFile("arglasses-phase14",".properties");
        try {
            Files.writeString(file,"theme.motion_profile=UNKNOWN\n");
            var old=ProjectionSettings.load(file);
            require(old.motionProfile==ProjectionSettings.MotionProfile.STANDARD&&!old.expandEffects,"legacy defaults");
            old.motionProfile=ProjectionSettings.MotionProfile.LOW;
            old.expandEffects=true;
            old.save(file);
            var restored=ProjectionSettings.load(file);
            require(restored.motionProfile==ProjectionSettings.MotionProfile.LOW&&restored.expandEffects,"configuration round trip");
            require(LayoutSettings.preset(LayoutSettings.Preset.EXPLORATION).get(LayoutSettings.Element.FLIGHT_INSTRUMENTS)!=null,
                    "flight layout migrates old configurations");
        }finally{Files.deleteIfExists(file);}
        System.out.println("PASS phase14 visual profile, effect folding, and new layout migration");
    }

    private static void require(boolean result,String reason) { if(!result)throw new AssertionError(reason); }
}
