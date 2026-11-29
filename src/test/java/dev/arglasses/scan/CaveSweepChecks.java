package dev.arglasses.scan;

import static dev.arglasses.scan.TerrainFront.Material.*;

/** 封闭岩室、连通拐角和实时升级范围的确定性路径检查。 */
public final class CaveSweepChecks {
    public static void main(String[] args) {
        var origin=new TerrainFront.Point(1.25,0,1.25);
        var root=new TerrainFront.Face(new TerrainFront.Cell(2,-1,2),TerrainFront.Axis.UP);
        TerrainFront.Volume rooms=c -> {
            boolean chamber=c.x()>=0 && c.x()<12 && c.z()>=0 && c.z()<12 && c.y()>=0 && c.y()<8;
            boolean separate=c.x()>=0 && c.x()<12 && c.z()>=0 && c.z()<12 && c.y()>=11 && c.y()<19;
            return chamber || separate ? AIR : SOLID;
        };
        var cave=new TerrainFront(origin,80,root,rooms);
        cave.range(16);
        cave.advance(16,1);
        check(cave.tiles().size()==1,"预算限制单刻处理量");
        cave.advance(16,20000);
        check(cave.tiles().stream().anyMatch(n->n.face().normal()==TerrainFront.Axis.DOWN),"岩壁连到真实洞顶");
        check(cave.tiles().stream().noneMatch(n->n.face().y()>=5.5),"厚岩层隔绝第二洞穴");
        check(!Double.isFinite(cave.arrival(1.25,5.5,1.25)),"封闭洞穴实体不进入扫描");
        check(cave.tiles().stream().anyMatch(n->n.face().normal()==TerrainFront.Axis.EAST),"波前包含岩壁");
        var floor=new TerrainFront(origin,80,root,c->c.y()<0?SOLID:AIR);
        floor.range(16); floor.advance(80,100000);
        check(!Double.isFinite(floor.arrival(20.25,0,1.25)),"一级限制为十六米");
        floor.range(24); floor.advance(80,100000);
        check(Math.abs(floor.arrival(20.25,0,1.25)-19)<.001,"活跃波前可升级扩展");
        floor.range(16);
        check(!Double.isFinite(floor.arrival(20.25,0,1.25)),"降级立即使已处理远点失效");
        System.out.println("PASS phase17.1 cave floor, walls, ceiling, solid isolation, tick budget and live range");
    }

    private static void check(boolean result,String label) {
        if (!result) throw new AssertionError(label);
    }
}
