package dev.arglasses.arsenal;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/** 每台全息装置是有限时长的数值对象。服务器与画面使用同一套位置和阶段计算。 */
public final class ArsenalPlan {
    public static final int ENTRY = 18, STABILIZE = 9, EXIT = 22, MAX_UNITS = 12;

    public enum Type {
        LIGHT(1, .9, 22), HEAVY(2, 1.15, 16), GROUND(4, 1.65, 32), AIR(8, 2.5, 27);
        public final int bit;
        public final double scale;
        public final int cadence;
        Type(int bit, double scale, int cadence) { this.bit=bit; this.scale=scale; this.cadence=cadence; }
    }

    public enum Phase { WAITING, ENTRY, STABILIZING, EXECUTING, EXIT, DONE }
    public enum Formation { MIXED, LIGHT, HEAVY, GROUND, AIR }

    public enum Group { INDIVIDUAL, ARMOR, ARTILLERY, AIR, SPECIAL }
    public enum Motion { STATIONARY, HOVER, CROSSING }
    /** 从已审核的模型档案取得行为。未知资源不自动视为固定翼。 */
    static Motion motion(ResourceLocation id,Type type) {
        if(type!=Type.AIR) return Motion.STATIONARY;
        var host=ProjectionAirframe.find(id);
        if(host==null) return Motion.STATIONARY;
        return host.rotorcraft()?Motion.HOVER:Motion.CROSSING;
    }
    public record Content(ResourceLocation id, Type type) {
        public Group group() {
            return switch(type){case LIGHT,HEAVY->Group.INDIVIDUAL;case GROUND->Group.ARMOR;case AIR->Group.AIR;};
        }
    }

    public record Route(Vec3 anchor, List<Float> grades, float bank) {
        public static final Route EMPTY = new Route(Vec3.ZERO, List.of(), 0);
        public Route { grades = List.copyOf(grades); }
    }

    public record Unit(Type type, ResourceLocation content, float angle, float orbit, float altitude, int start, int duration,
                       int seed, Route route) {
        public Unit(Type type, ResourceLocation content, float angle, float orbit, float altitude, int start, int duration, int seed) {
            this(type, content, angle, orbit, altitude, start, duration, seed, Route.EMPTY);
        }
        Unit place(float angle, float orbit, float altitude, int start, int duration, Route route) {
            return new Unit(type, content, angle, orbit, altitude, start, duration, seed, route);
        }
        private Vec3 axis() { return new Vec3(Math.cos(angle), 0, Math.sin(angle)); }
        public double radius() {
            var profile = ProjectionAirframe.find(content);
            if (profile != null) return profile.radius();
            return type == Type.HEAVY ? 1.5 : 1.0;
        }
        public boolean rotorcraft() {
            var profile = ProjectionAirframe.find(content);
            return profile != null && profile.rotorcraft();
        }
        public int exitAt(int stopAt) { return stopAt >= 0 ? Math.min(stopAt, doneFiring()) : doneFiring(); }
        public boolean crossing() { return route!=Route.EMPTY && motion(content,type)==Motion.CROSSING; }
        public double bank(double time) {
            return crossing()?Math.sin(fraction(time)*Math.TAU)*route.bank():type==Type.GROUND?route.bank():0;
        }
        private double fraction(double time) {
            return Math.clamp((time-start)/(doneFiring()+EXIT-start),0.,1.);
        }
        /** 任务中心不变。取消只停止任务，消散时沿既有航线继续运动。 */
        public Vec3 position(double time, int stopAt) { return offset(time); }

        public int fireAt() { return start + ENTRY + STABILIZE; }
        public int doneFiring() { return fireAt() + duration; }
        public Phase phase(double time, int stopAt) {
            int exit = exitAt(stopAt);
            if (stopAt >= 0 && stopAt < start) return Phase.DONE;
            if (time >= exit) return time < exit + EXIT ? Phase.EXIT : Phase.DONE;
            if (time < start) return Phase.WAITING;
            if (time < start + ENTRY) return Phase.ENTRY;
            if (time < fireAt()) return Phase.STABILIZING;
            return Phase.EXECUTING;
        }
        public double heading(double time) { return angle; }
        public Vec3 offset(double time) {
            if(crossing()) {
                double u=fraction(time), h=2*u-1;
                return route.anchor().add(axis().scale(orbit*h)).add(0,altitude*h*h,0);
            }
            if (route != Route.EMPTY) return route.anchor();
            return axis().scale(orbit).add(0,altitude,0);
        }
        public Vec3 forward(double time) { return forward(time,-1); }
        public Vec3 forward(double time,int stopAt) {
            if(crossing()) {
                double u=fraction(time);
                return axis().scale(orbit).add(0,2*altitude*(2*u-1),0).normalize();
            }
            if(type==Type.AIR && route.anchor().lengthSqr()>1e-6)
                return route.anchor().scale(-1).normalize();
            return type==Type.GROUND ? axis() : axis().scale(-1);
        }
    }

    static List<Unit> create(RandomSource random, int budget, int length, int radius, int mask, Formation formation, List<Content> catalog) {
        int flag = formation == Formation.MIXED ? 15 : 1 << (formation.ordinal()-1);
        var available = new ArrayList<Type>();
        for (var type : Type.values()) {
            if ((type.bit & flag & mask) != 0 && catalog.stream().anyMatch(content -> content.type() == type)) available.add(type);
        }
        if (available.isEmpty() || budget <= 0) return List.of();
        // 随机起点、分批出现、独立作业时长和退场时刻。
        int count = Math.min(MAX_UNITS, budget);
        if (count > Math.max(3,available.size()) && random.nextBoolean()) count--;
        var units = new ArrayList<Unit>(count);
        double base = random.nextDouble()*Math.TAU;
        var unseen=new ArrayList<>(available);
        var used=new java.util.HashSet<ResourceLocation>();
        for (int i=0;i<count;i++) {
            Type type = unseen.isEmpty()?available.get(random.nextInt(available.size())):unseen.remove(random.nextInt(unseen.size()));
            float angle = (float)(base + Math.TAU*i/count + (random.nextFloat()-.5)*.55);
            float orbit = radius * (.66f + random.nextFloat()*.55f);
            float altitude = switch (type) {
                case LIGHT -> 3 + random.nextFloat()*2;
                case HEAVY -> 2.5f + random.nextFloat();
                case GROUND -> .53f;
                case AIR -> 9 + random.nextFloat()*2;
            };
            int start = Math.min(i/2*21 + random.nextInt(10), Math.max(0,length-75));
            int duration = Math.max(22, length-start-ENTRY-STABILIZE-EXIT-random.nextInt(24));
            var choices = catalog.stream().filter(content -> content.type() == type).toList();
            var unique = choices.stream().filter(candidate -> !used.contains(candidate.id())).toList();
            if (!unique.isEmpty()) choices = unique;
            var content = choices.get(random.nextInt(choices.size()));
            used.add(content.id());
            units.add(new Unit(type,content.id(),angle,orbit,altitude,start,duration,random.nextInt()));
        }
        return List.copyOf(units);
    }

    private ArsenalPlan() {}
}
