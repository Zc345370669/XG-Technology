package dev.arglasses.arsenal;

import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import static dev.arglasses.arsenal.ArsenalPlan.Type.*;

/** Calibrated bounds and weapon mounts from the corresponding Superb Warfare assets. */
public record ProjectionAirframe(ResourceLocation id, ArsenalPlan.Type type, double radius, double halfWidth,
                                 double height, boolean rotorcraft, Vec3 turret, Vec3 barrel,
                                 List<Vec3> muzzles, List<Vec3> directions, String sound) {
    private static final List<ProjectionAirframe> HOSTS = List.of(
        ground("bradley", 5.5, 2.0, 3.5, new Vec3(-.152,2.236,-.128),new Vec3(0,.437,.601),
                new Vec3(.287,0,2.628),"bradley_cannon_fire_3p"),
        ground("lav_25", 5.2, 1.9, 3.3, new Vec3(.12, 2.51, -1.159), new Vec3(-.167, .358, 1.017),
                new Vec3(.287, 0, 2.628), "bradley_cannon_fire_3p"),
        ground("lav_150", 4.7, 1.6, 3.3, new Vec3(0, 2.4003, 0), new Vec3(.0234375, .33795, .825),
                new Vec3(.02, .0517, 3.2), "lav_150_cannon_fire_3p"),
        ground("bmp_2", 5.3, 2.0, 3.4, new Vec3(0, 2.025, -.633), new Vec3(.326, .264, 1.063),
                new Vec3(-.405, .36, 2.88), "bmp_2_cannon_fire_3p"),
        air("a_10a", 9.2, 8.8, 4.6, false, List.of(new Vec3(.10, 1.36, 5.9)),
                List.of(new Vec3(0, -.02, 1)), "a_10a_fire"),
        air("ah_6", 5.8, 4.9, 3.8, true, List.of(new Vec3(-.863, .465, .6), new Vec3(.863, .465, .6)),
                List.of(new Vec3(.003, .025, 1), new Vec3(-.003, .025, 1)), "ah_6_cannon_fire_3p")
    );

    private static ProjectionAirframe ground(String id, double radius, double width, double height, Vec3 turret,
                                             Vec3 barrel, Vec3 muzzle, String sound) {
        return new ProjectionAirframe(ResourceLocation.fromNamespaceAndPath("superbwarfare", id), GROUND,
                radius, width, height, false, turret, barrel, List.of(muzzle), List.of(), sound);
    }

    private static ProjectionAirframe air(String id, double radius, double width, double height, boolean rotors,
                                         List<Vec3> muzzles, List<Vec3> directions, String sound) {
        return new ProjectionAirframe(ResourceLocation.fromNamespaceAndPath("superbwarfare", id), AIR,
                radius, width, height, rotors, Vec3.ZERO, Vec3.ZERO, muzzles, directions, sound);
    }

    public static List<ProjectionAirframe> hosts() { return HOSTS; }

    public static ProjectionAirframe find(ResourceLocation id) {
        for (var profile : HOSTS) if (profile.id.equals(id)) return profile;
        return null;
    }
}
