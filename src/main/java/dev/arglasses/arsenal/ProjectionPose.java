package dev.arglasses.arsenal;

import net.minecraft.world.phys.Vec3;

/** Shared assembly frame. Authoritative shell positions never depend on client model data. */
public final class ProjectionPose {
    public static final Vec3 FORWARD=new Vec3(0,0,1);
    private ProjectionPose() {}

    public static Vec3 transform(Vec3 local,Vec3 forward) {
        Vec3 right=new Vec3(forward.z,0,-forward.x).normalize();
        if (right.lengthSqr()<.001) right=new Vec3(1,0,0);
        Vec3 up=forward.cross(right).normalize();
        return right.scale(local.x).add(up.scale(local.y)).add(forward.scale(local.z));
    }

    private static Vec3 roll(Vec3 local, double angle) {
        double sin = Math.sin(angle), cos = Math.cos(angle);
        return new Vec3(local.x * cos - local.y * sin, local.x * sin + local.y * cos, local.z);
    }

    public static Vec3 chassisAim(Vec3 direction, Vec3 forward, double bank) {
        Vec3 right = new Vec3(forward.z,0,-forward.x).normalize();
        Vec3 up = forward.cross(right).normalize();
        return roll(new Vec3(direction.dot(right),direction.dot(up),direction.dot(forward)),-bank);
    }

    public static Vec3 fireDirection(ArsenalPlan.Unit unit, Vec3 body, int sequence, double bank) {
        var profile = ProjectionAirframe.find(unit.content());
        Vec3 dir = profile == null ? new Vec3(0, -.02, 1)
                : profile.directions().get(Math.floorMod(sequence, profile.directions().size()));
        return transform(roll(dir, bank), body).normalize();
    }

    public static Vec3 muzzle(ArsenalPlan.Unit unit,Vec3 base,Vec3 body,Vec3 aim) {
        return muzzle(unit, base, body, aim, 0, 0);
    }

    public static Vec3 muzzle(ArsenalPlan.Unit unit,Vec3 base,Vec3 body,Vec3 aim,int sequence,double bank) {
        var profile = ProjectionAirframe.find(unit.content());
        return switch(unit.type()) {
            case AIR -> {
                Vec3 local = profile == null ? new Vec3(.10,1.36,5.9)
                        : profile.muzzles().get(Math.floorMod(sequence, profile.muzzles().size()));
                yield base.add(transform(roll(local, bank), body));
            }
            case GROUND -> {
                Vec3 localAim = chassisAim(aim,body,bank);
                Vec3 turretYaw = new Vec3(localAim.x,0,localAim.z).normalize();
                if (turretYaw.lengthSqr()<.001) turretYaw=FORWARD;
                // Host Barrel transform is a turret-yaw mount followed by barrel pitch.
                Vec3 turret = profile == null ? new Vec3(.12,2.51,-1.159) : profile.turret();
                Vec3 barrel = profile == null ? new Vec3(-.167,.358,1.017) : profile.barrel();
                Vec3 muzzle = profile == null ? new Vec3(.287,0,2.628) : profile.muzzles().getFirst();
                Vec3 mount = turret.add(transform(barrel,turretYaw)).add(transform(muzzle,localAim));
                yield base.add(transform(roll(mount,bank),body));
            }
            default -> base.add(aim.scale(.65));
        };
    }

}
