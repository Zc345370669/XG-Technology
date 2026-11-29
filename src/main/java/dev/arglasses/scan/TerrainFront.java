package dev.arglasses.scan;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/** 半方块表面的增量最短路径。单元必须共享边，且边外空气连续，才允许传播。 */
public final class TerrainFront {
    public static final double STEP = .5;
    private static final double DIAGONAL = STEP * Math.sqrt(2);
    private static final double EPS = 1e-6;
    public record Point(double x, double y, double z) {}
    public record Cell(int x, int y, int z) {
        Cell move(Axis axis) { return new Cell(x + axis.x, y + axis.y, z + axis.z); }
    }
    public enum Axis {
        EAST(1,0,0), WEST(-1,0,0), UP(0,1,0), DOWN(0,-1,0), SOUTH(0,0,1), NORTH(0,0,-1);
        final int x,y,z;
        Axis(int x,int y,int z) { this.x=x; this.y=y; this.z=z; }
        Axis opposite() { return AXES[ordinal() ^ 1]; }
        boolean perpendicular(Axis a) { return x*a.x + y*a.y + z*a.z == 0; }
    }
    private static final Axis[] AXES = Axis.values();
    public record Face(Cell solid, Axis normal) {
        double x() { return (solid.x+.5+normal.x*.5)*STEP; }
        double y() { return (solid.y+.5+normal.y*.5)*STEP; }
        double z() { return (solid.z+.5+normal.z*.5)*STEP; }

    }
    public record Node(Face face, double path, Node parent) {}
    public enum Material { AIR, SOLID, UNKNOWN }
    @FunctionalInterface public interface Volume { Material at(Cell cell); }

    private final Point origin;
    private final Volume volume;
    private final Map<Face, Node> settled = new HashMap<>(), pending = new HashMap<>();
    private final PriorityQueue<Node> queue = new PriorityQueue<>(Comparator.comparingDouble(Node::path));
    private final List<Node> tiles = new ArrayList<>();
    private double extent;
    private final double ceiling;
    private double range;

    public TerrainFront(Point origin, double ceiling, Face root, Volume volume) {
        this.origin = origin;
        this.ceiling = range = ceiling;
        this.volume = volume;
        if (exposed(root)) offer(root, length(root.x()-origin.x,root.y()-origin.y,root.z()-origin.z), null);
    }

    public void range(double next) { range=Math.min(ceiling,next); }
    public Point origin() { return origin; }
    public List<Node> tiles() { return tiles; }
    public double extent() { return extent; }
    public boolean exhausted() { return queue.isEmpty() || queue.peek().path > range + EPS; }
    public static int cell(double coord) { return (int)Math.floor(coord / STEP); }

    /** 波前只推进到已处理的邻域，避免复杂洞穴中画面先于判定。 */
    double covered(double requested) {
        return exhausted() ? requested : Math.min(requested,Math.max(0,queue.peek().path-DIAGONAL*.5));
    }

    public boolean inside(double x, double y, double z) {
        double dx=x-origin.x, dy=y-origin.y, dz=z-origin.z;
        return dx*dx+dy*dy+dz*dz <= range*range+EPS;
    }

    private boolean exposed(Face face) {
        return volume.at(face.solid)==Material.SOLID && volume.at(face.solid.move(face.normal))==Material.AIR;
    }

    public void advance(double ahead, int budget) {
        while (budget-- > 0 && !queue.isEmpty() && queue.peek().path <= Math.min(ahead,range) + EPS) {
            var node=queue.remove();
            if (pending.remove(node.face,node)) {
                settled.put(node.face,node);
                tiles.add(node);
                extent=node.path;
                expand(node);
            }
        }
    }

    private void expand(Node node) {
        Face face=node.face;
        for (Axis direction : AXES) {
            if (!face.normal.perpendicular(direction)) continue;
            Cell side=face.solid.move(direction);
            Material diagonal=volume.at(side.move(face.normal));
            if (diagonal==Material.UNKNOWN) continue;
            Face next;
            if (diagonal==Material.SOLID) {
                // 凹角共用同一个空气单元；不会跨到岩石另一面的洞穴。
                next=new Face(side.move(face.normal),direction.opposite());
            } else if (volume.at(side)==Material.SOLID) {
                next=new Face(side,face.normal);
            } else if (volume.at(side)==Material.AIR) {
                next=new Face(face.solid,direction);
            } else continue;
            offer(next,node.path+STEP,node);
            if (next.normal!=face.normal) continue;
            for (Axis second : AXES) {
                if (second.ordinal() <= direction.ordinal() || !face.normal.perpendicular(second)
                        || !direction.perpendicular(second) || !exposed(new Face(face.solid.move(second),face.normal))) continue;
                // 对角加速仅用于四格均为共面外表的连续区域。
                offer(new Face(side.move(second),face.normal),node.path+DIAGONAL,node);
            }
        }
    }

    private void offer(Face face,double path,Node parent) {
        if(path > ceiling+EPS || settled.containsKey(face) || !exposed(face)) return;
        var existing=pending.get(face);
        if(existing!=null && existing.path<=path) return;
        var next=new Node(face,path,parent);
        pending.put(face,next);
        queue.add(next);
    }

    /** 生物脚边只接受本层已到达的上表面，不能从另一层或墙体另一面获取命中。 */
    public double arrival(double x, double y, double z) {
        if (!inside(x,y,z)) return Double.POSITIVE_INFINITY;
        int vx=cell(x), vz=cell(z), vy=cell(y-EPS);
        for (int beneath=0;beneath<=1;beneath++) {
            var node=settled.get(new Face(new Cell(vx,vy-beneath,vz),Axis.UP));
            if (node!=null && y>=node.face.y()-.13 && y<=node.face.y()+.55) {
                double distance=distance(node,x,y,z);
                if (distance<=range+EPS) return distance;
            }
        }
        // 碰撞盒的半方块离散化可能略高于实体实际脚底。
        var next=settled.get(new Face(new Cell(vx,vy+1,vz),Axis.UP));
        if (next!=null && y>=next.face.y()-.49 && y<=next.face.y()+.13 && next.path<=range)
            return distance(next,x,y,z);
        return Double.POSITIVE_INFINITY;
    }

    public double distance(Node node,double x,double y,double z) {
        if (node.parent==null) return length(x-origin.x,y-origin.y,z-origin.z);
        var a=node.face;
        var b=node.parent.face;
        double dx=a.normal.x==0?a.x()-b.x():0;
        double dy=a.normal.y==0?a.y()-b.y():0;
        double dz=a.normal.z==0?a.z()-b.z():0;
        return Math.max(0,node.path+((x-a.x())*dx+(y-a.y())*dy+(z-a.z())*dz)/Math.max(EPS,length(dx,dy,dz)));
    }

    private static double length(double x,double y,double z) { return Math.sqrt(x*x+y*y+z*z); }
}
