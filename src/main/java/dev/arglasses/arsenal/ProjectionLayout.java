package dev.arglasses.arsenal;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Bounded server-only placement. Fixed footprints are reserved before spending resources. */
final class ProjectionLayout {
    record Reservation(ArsenalPlan.Unit unit, Vec3 center, int age, int stop) {}
    private static final int TRIES = 18;


    static List<ArsenalPlan.Unit> assign(ServerPlayer owner, Vec3 center, int radius, int length,
                                         List<ArsenalPlan.Unit> roster, List<Reservation> occupied) {
        var level = owner.serverLevel();
        Vec3 eye = owner.getEyePosition();
        Vec3 view = owner.getLookAngle();
        Vec3 facing = center.subtract(eye).multiply(1, 0, 1).normalize();
        if (facing.lengthSqr() < .5) facing = view.multiply(1, 0, 1).normalize();
        double bearing = Math.atan2(facing.z, facing.x);

        var reservations = new ArrayList<>(occupied);
        // 优先为体积较大的投影留位，保留原始随机队列的进场时间与网络编号。
        var order = new ArrayList<Integer>(roster.size());
        for (int i=0;i<roster.size();i++) order.add(i);
        order.sort(java.util.Comparator.comparingDouble((Integer index)->roster.get(index).radius()).reversed());
        var slots = new ArsenalPlan.Unit[roster.size()];
        for (int index : order) {
            var unit=roster.get(index);
            var planned = locate(level, center, radius, length, unit, bearing, eye, view, reservations);
            if (planned == null) continue;
            slots[index]=planned;
            reservations.add(new Reservation(planned, center, 0, -1));
        }
        return java.util.Arrays.stream(slots).filter(java.util.Objects::nonNull).toList();
    }

    private static ArsenalPlan.Unit locate(ServerLevel level, Vec3 center, int radius, int length, ArsenalPlan.Unit unit,
                                           double bearing, Vec3 eye, Vec3 view, List<Reservation> reservations) {
        int side = (unit.seed() & 1) == 0 ? 1 : -1;
        // Both sides and several radii are tried before yielding the same lane to a later wave.
        for (int wave = 0; wave <= 1; wave++) {
            int start = unit.start() + wave * (length / 3);
            int duration = Math.min(unit.duration(), length - start - ArsenalPlan.ENTRY - ArsenalPlan.STABILIZE - ArsenalPlan.EXIT);
            if (duration < 24) break;
            for (int candidate = 0; candidate < TRIES; candidate++) {
                if (unit.type() == ArsenalPlan.Type.AIR && !unit.rotorcraft() && (candidate & 1) != 0) continue;
                int local = candidate / 2;
                double sign = (candidate % 2 == 0 ? side : -side);
                double spacing = radius * (.54 + (local % 3) * .22);
                double flank = bearing + sign * (.9 + (local / 3) * .48);
                ArsenalPlan.Unit plan = switch (unit.type()) {
                    case AIR -> air(unit, bearing, sign, local, start, duration,radius);
                    case GROUND -> ground(level, center, unit, flank, spacing, start, duration);
                    case LIGHT, HEAVY -> weapon(level, center, unit, flank, spacing, start, duration);
                };
                if (plan != null && clear(level, center, plan, eye, view, reservations)) return plan;
            }
        }
        return null;
    }

    private static ArsenalPlan.Unit air(ArsenalPlan.Unit unit, double bearing, double side, int choice,
                                        int start, int duration,int radius) {
        if(!unit.rotorcraft()) {
            // 入场侧由单元种子和提交时的水平参考方向决定。换层不反转方向。
            double sign=(unit.seed()&1)==0?1:-1;
            double course=bearing+sign*Math.PI*.5;
            var middle=axis(bearing).scale(2+choice/3*5).add(0,14+choice%3*9,0);
            return unit.place((float)course,Math.min(192,Math.min(78+radius,Math.max(48,duration))),Math.min(68,32+radius/2),start,duration,new ArsenalPlan.Route(middle,List.of(),(float)(sign*.105)));
        }
        double heading = bearing + side * (Math.PI / 2 + (choice % 3 - 1) * .21);
        double depth = 3 + choice / 3 * 4;
        Vec3 lateral = axis(bearing).scale(depth);
        float altitude = 15 + (choice % 3) * 4;
        var route = new ArsenalPlan.Route(lateral.subtract(axis(heading).scale(21)).add(0,altitude,0), List.of(), 0);
        return unit.place((float) heading, 21, altitude, start, duration, route);
    }

    private static ArsenalPlan.Unit ground(ServerLevel level, Vec3 center, ArsenalPlan.Unit unit,
                                           double flank, double spacing, int start, int duration) {
        double extent = unit.radius();
        double heading = flank + .95;

        Vec3 direction = axis(heading);
        Vec3 from = center.add(axis(flank).scale(Math.max(spacing + 5, extent + 8)));
        var profile = ProjectionAirframe.find(unit.content());
        double width = profile == null ? 1.8 : profile.halfWidth();
        Vec3 right = new Vec3(direction.z, 0, -direction.x).scale(width * .83);
        Vec3 point = from;
        double middle = surface(level, point);
        double left = surface(level, point.subtract(right));
        double rightHeight = surface(level, point.add(right));
        double front = surface(level, point.add(direction.scale(extent * .56)));
        double back = surface(level, point.subtract(direction.scale(extent * .56)));
        double max = Math.max(Math.max(middle, Math.max(left, rightHeight)), Math.max(front, back));
        double min = Math.min(Math.min(middle, Math.min(left, rightHeight)), Math.min(front, back));
        if (!Double.isFinite(max) || max - min > 1.05 || Math.abs(middle - center.y) > 7) return null;
        float grade = (float)(Math.max((front + back + middle) / 3, middle) + .14 - center.y);
        float roll=(float)Math.atan2(rightHeight-left,width*1.66);
        var route=new ArsenalPlan.Route(from.subtract(center).add(0,grade,0),List.of(grade),roll);
        return unit.place((float)heading,0,0,start,duration,route);
    }

    private static ArsenalPlan.Unit weapon(ServerLevel level, Vec3 center, ArsenalPlan.Unit unit, double flank,
                                           double spacing, int start, int duration) {
        Vec3 point = center.add(axis(flank).scale(spacing));
        double floor = surface(level, point);
        if (!Double.isFinite(floor) || Math.abs(floor - center.y) > 7) return null;
        point = new Vec3(point.x, floor + (unit.type() == ArsenalPlan.Type.HEAVY ? 2.4 : 3.15), point.z);
        return unit.place((float)flank, 0, 0, start, duration,
                new ArsenalPlan.Route(point.subtract(center), List.of(), 0));
    }

    private static boolean clear(ServerLevel level, Vec3 center, ArsenalPlan.Unit route, Vec3 eye,
                                 Vec3 view, List<Reservation> occupied) {
        int end = route.doneFiring() + ArsenalPlan.EXIT;
        var shape = ProjectionAirframe.find(route.content());
        // 仅在任务创建时检查航段。静态组合一次检查，动态相交按相同世界时间比较。
        boolean dynamic=route.crossing() || occupied.stream().anyMatch(r->r.unit.crossing());
        for(int tick=route.start();;tick=Math.min(end,tick+3)) {
            if(!clearAt(level,center,route,eye,view,occupied,shape,tick)) return false;
            if(!dynamic || tick==end) return true;
        }
    }

    private static boolean clearAt(ServerLevel level,Vec3 center,ArsenalPlan.Unit route,Vec3 eye,Vec3 view,
                                   List<Reservation> occupied,ProjectionAirframe shape,int tick) {
        Vec3 point = center.add(route.position(tick,-1));
        double clearance = route.radius();
        if (!viewClear(point, eye, view, clearance) || !terrainClear(level,point,route,shape,tick)) return false;
        // 定点占用只需比较两个活动时间区间，避免逐帧采样遗漏短时重叠。
        for (var other : occupied) {
            boolean moving=route.crossing()||other.unit.crossing();
            int from=moving?tick:route.start(),until=moving?tick+3:route.doneFiring()+ArsenalPlan.EXIT;
            if(other.age+until<=other.unit.start() || other.age+from>=other.unit.exitAt(other.stop)+ArsenalPlan.EXIT
                    || other.stop>=0 && other.stop<other.unit.start()) continue;
            Vec3 delta=point.subtract(other.center.add(other.unit.position(other.age+tick,other.stop)));
            double sum=clearance+other.unit.radius()+(moving?6:3);
            double rise=route.type()==ArsenalPlan.Type.AIR || other.unit.type()==ArsenalPlan.Type.AIR ? 6.5 : 3.5;
            if(Math.abs(delta.y)<rise && delta.horizontalDistanceSqr()<sum*sum) return false;
        }
        return true;
    }

    static boolean viewClear(Vec3 point, Vec3 eye, Vec3 view, double radius) {
        Vec3 delta = point.subtract(eye);
        double distance = delta.length();
        double nearest = Math.max(4.0, radius * 2.7 + 3);
        if (distance < nearest) return false;
        // Avoid a large apparent silhouette on the owner’s aiming axis.
        return delta.dot(view) < distance * .965 || distance > radius * 4 + 4;
    }

    private static boolean terrainClear(ServerLevel level, Vec3 point, ArsenalPlan.Unit unit,
                                        ProjectionAirframe shape, double time) {
        if (!loaded(level, point, unit.radius())) return false;
        if (shape == null) {
            var box = AABB.ofSize(point, unit.radius() * 1.55, 1.5, unit.radius() * 1.55);
            return !level.getBlockCollisions(null, box).iterator().hasNext();
        }
        Vec3 travel = unit.forward(time);
        Vec3 right = new Vec3(travel.z, 0, -travel.x).normalize();
        if (unit.type() == ArsenalPlan.Type.AIR) {
            // Footprint sample includes fuselage, wingtips, nose and tail. No forced chunk loading.
            for (Vec3 offset : List.of(Vec3.ZERO, right.scale(shape.halfWidth()), right.scale(-shape.halfWidth()),
                    travel.scale(shape.radius() * .78), travel.scale(-shape.radius() * .78))) {
                if (surface(level, point.add(offset)) > point.y - 2.3) return false;
            }
            return true;
        }
        // Use the actual occupied chassis, allowing nearby terrain under the barrel overhang.
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            Vec3 sample = point.add(right.scale(x * shape.halfWidth() * .84)).add(travel.scale(z * shape.radius() * .60));
            var box = AABB.ofSize(sample.add(0, shape.height() * .57, 0), .75, shape.height() * .76, .75);
            if (level.getBlockCollisions(null, box).iterator().hasNext()) return false;
        }
        return true;
    }

    static boolean clearToOperate(ServerLevel level, Vec3 point, ArsenalPlan.Unit unit, double time) {
        return terrainClear(level, point, unit, ProjectionAirframe.find(unit.content()), time);
    }

    private static Vec3 axis(double angle) { return new Vec3(Math.cos(angle), 0, Math.sin(angle)); }

    private static boolean loaded(ServerLevel level, Vec3 point, double width) {
        var from = BlockPos.containing(point.x - width, point.y, point.z - width);
        var to = BlockPos.containing(point.x + width, point.y + 1, point.z + width);
        if (point.y < level.getMinBuildHeight() + 1 || point.y + 6 >= level.getMaxBuildHeight()
                || !level.getWorldBorder().isWithinBounds(from) || !level.getWorldBorder().isWithinBounds(to)) return false;
        for (int x = from.getX() >> 4; x <= to.getX() >> 4; x++)
            for (int z = from.getZ() >> 4; z <= to.getZ() >> 4; z++)
                if (!level.hasChunk(x, z)) return false;
        return true;
    }

    private static double surface(ServerLevel level, Vec3 point) {
        if (!loaded(level, point, 0)) return Double.POSITIVE_INFINITY;
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                net.minecraft.util.Mth.floor(point.x), net.minecraft.util.Mth.floor(point.z));
    }

    private ProjectionLayout() {}
}
