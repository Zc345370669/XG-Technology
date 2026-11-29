package dev.arglasses.ballistic;

import dev.arglasses.api.MovingPlatformPhysics;
import dev.arglasses.ui.backpack.EquipmentRig;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public final class RealtimeInterceptChecks {
    private static final Vec3 ORIGIN=new Vec3(0,10,0), FWD=new Vec3(0,0,1);
    private static final RealtimeIntercept.Flight CANNON=new RealtimeIntercept.Flight(20,.03,1,0,50,256);
    public static void main(String[] args) {
        var fixed=motion(0,10,180,Vec3.ZERO,Vec3.ZERO);
        check(CANNON,Vec3.ZERO,fixed);
        check(new RealtimeIntercept.Flight(24,0,1,0,60,256),Vec3.ZERO,
                motion(0,10,25,new Vec3(1,0,0),Vec3.ZERO));
        System.out.println("PASS phase18.4 stationary and lateral targets, different range, muzzle speed and gravity");
        check(CANNON,Vec3.ZERO,motion(4,12,180,new Vec3(2,0,0),new Vec3(.1,0,0)));
        check(CANNON,Vec3.ZERO,motion(4,12,180,new Vec3(2,0,0),new Vec3(-.1,0,0)));
        check(CANNON,Vec3.ZERO,motion(4,12,180,new Vec3(2,0,0),new Vec3(-.1,0,.18)));
        System.out.println("PASS phase18.4 target acceleration, deceleration, turning and independent projectile stepping");
        check(new RealtimeIntercept.Flight(3.2,.048,.99,.025,100,256),new Vec3(.35,.07,1.25),
                motion(12,17,120,new Vec3(-.45,0,.22),new Vec3(-.02,0,0)));
        System.out.println("PASS phase18.4 drag, axial thrust and inherited shooter and platform velocity");
        require(RealtimeIntercept.solve(launch(CANNON,Vec3.ZERO),motion(0,10,300,Vec3.ZERO,Vec3.ZERO)).isEmpty());
        require(RealtimeIntercept.solve(launch(CANNON,Vec3.ZERO),motion(0,10,180,new Vec3(0,0,35),Vec3.ZERO)).isEmpty());
        require(RealtimeIntercept.solve(launch(CANNON,Vec3.ZERO),motion(Double.NaN,10,180,Vec3.ZERO,Vec3.ZERO)).isEmpty());
        require(RealtimeIntercept.trajectory(launch(CANNON,Vec3.ZERO),FWD,Double.NaN).isEmpty());
        double a=RealtimeIntercept.solve(launch(CANNON,Vec3.ZERO),fixed).orElseThrow().ticks();
        double b=RealtimeIntercept.solve(launch(new RealtimeIntercept.Flight(15,.03,1,0,50,256),Vec3.ZERO),fixed).orElseThrow().ticks();
        require(b>a);
        System.out.println("PASS phase18.4 range, fast receding target, invalid data and ammunition model changes");
        var pose=new MovingPlatformPhysics.Pose(Level.OVERWORLD,new Vec3(10,20,30),FWD,new Vec3(0,1,0),
                new Vec3(-1,0,0),new Vec3(1,0,0),new Vec3(0,1,0));
        Vec3 local=new Vec3(3,0,0);
        require(pose.position(local).equals(new Vec3(10,20,33)));
        var point=new MovingPlatformPhysics.Hardpoint(pose,local,FWD,MovingPlatformPhysics.Inheritance.AT_MUZZLE);
        require(point.direction().equals(new Vec3(-1,0,0)) && point.inheritedVelocity().equals(new Vec3(4,0,0)));
        require(new MovingPlatformPhysics.Hardpoint(pose,local,FWD,MovingPlatformPhysics.Inheritance.NONE).inheritedVelocity().equals(Vec3.ZERO));
        System.out.println("PASS phase18.4 local/world hardpoint rotation and explicit inheritance");
        for(int i=0;i<9;i++)require(EquipmentRig.visibleJoint(36+i,117,i)==EquipmentRig.Joint.MAIN_HAND);
        require(EquipmentRig.visibleJoint(37,117,0)==null);
        require(EquipmentRig.visibleJoint(45,117,0)==EquipmentRig.Joint.HAND);
        require(EquipmentRig.visibleJoint(5,117,0)==EquipmentRig.Joint.HELMET);
        System.out.println("PASS phase18.4 selected hand and off-hand anchors keep original slot IDs");
    }

    private static RealtimeIntercept.Launch launch(RealtimeIntercept.Flight f,Vec3 inherited) {
        return new RealtimeIntercept.Launch(ORIGIN,FWD,inherited,f);
    }
    private static RealtimeIntercept.Motion motion(double x,double y,double z,Vec3 velocity,Vec3 acceleration){
        return new RealtimeIntercept.Motion(new Vec3(x,y,z),velocity,acceleration,3);
    }
    private static void check(RealtimeIntercept.Flight f,Vec3 inherited,RealtimeIntercept.Motion target) {
        var launch=launch(f,inherited);
        var solution=RealtimeIntercept.solve(launch,target).orElseThrow();
        Vec3 position=launch.origin();
        Vec3 velocity=solution.direction().scale(f.speed()).add(inherited);
        for (int tick=0;tick<solution.ticks();tick++){
            position=position.add(velocity.scale(Math.min(1,solution.ticks()-tick)));
            velocity=velocity.scale(f.retention()).add(solution.direction().scale(f.forwardAcceleration())).subtract(0,f.gravity(),0);
        }
        require(position.distanceTo(target.at(solution.ticks()))<.001);
        var path=RealtimeIntercept.trajectory(launch,solution.direction(),solution.ticks());
        require(path.getLast().distanceTo(position)<.001);
    }
    private static void require(boolean value){if(!value) throw new IllegalStateException("Prediction regression");}
}
