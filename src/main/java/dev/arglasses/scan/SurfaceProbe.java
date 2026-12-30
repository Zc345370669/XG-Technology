package dev.arglasses.scan;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** 按碰撞盒缓存每个已加载方块的八个子格，避免沿扫描边重复查询区块。 */
final class SurfaceProbe implements TerrainFront.Volume {
    record Seed(Vec3 point, TerrainFront.Face face) {}
    private static final double EPS=1e-5;
    private final Map<Long,Integer> masks=new HashMap<>();
    private final ClientLevel level;
    final java.util.Set<Long> submerged=new java.util.HashSet<>();
    // Visual-only water patches encountered by the existing, authorized collision traversal.
    final java.util.ArrayList<Vec3> water=new java.util.ArrayList<>();

    SurfaceProbe(ClientLevel level) { this.level=level; }

    static BlockHitResult ray(ClientLevel level, Entity player, Vec3 from, Vec3 end) {
        return level.clip(new ClipContext(from,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
    }

    Seed seed(BlockHitResult hit) {
        if (hit.getType()!=HitResult.Type.BLOCK || !level.hasChunkAt(hit.getBlockPos())) return null;
        var n=TerrainFront.Axis.valueOf(hit.getDirection().name());
        var p=hit.getLocation();
        var block=hit.getBlockPos();
        int x=TerrainFront.cell(Math.clamp(p.x-n.x*EPS,block.getX()+EPS,block.getX()+1-EPS));
        int y=TerrainFront.cell(Math.clamp(p.y-n.y*EPS,block.getY()+EPS,block.getY()+1-EPS));
        int z=TerrainFront.cell(Math.clamp(p.z-n.z*EPS,block.getZ()+EPS,block.getZ()+1-EPS));
        var solid=new TerrainFront.Cell(x,y,z);
        var face=new TerrainFront.Face(solid,n);
        if (at(solid)!=TerrainFront.Material.SOLID || at(solid.move(n))!=TerrainFront.Material.AIR) return null;
        // 射线坐标保留给锁定和范围判定。视觉以当前碰撞网格的外表面为准。
        return new Seed(p,face);
    }

    @Override
    public TerrainFront.Material at(TerrainFront.Cell cell) {
        int bx=cell.x()>>1, by=cell.y()>>1, bz=cell.z()>>1;
        int mask=masks.computeIfAbsent(BlockPos.asLong(bx,by,bz),key->sample(BlockPos.of(key)));
        if(mask<0) return TerrainFront.Material.UNKNOWN;
        int bit=((cell.x()&1)<<2)|((cell.y()&1)<<1)|(cell.z()&1);
        return (mask & (1<<bit))!=0 ? TerrainFront.Material.SOLID : TerrainFront.Material.AIR;
    }

    private int sample(BlockPos pos) {
        if(!level.hasChunkAt(pos)) return -1;
        var state=level.getBlockState(pos);
        var shape=state.getCollisionShape(level,pos,CollisionContext.empty());
        var fluid=state.getFluidState();
        if(submerged.size()<16384&&fluid.is(net.minecraft.tags.FluidTags.WATER))submerged.add(pos.asLong());
        if(water.size()<1536&&shape.isEmpty()&&fluid.is(net.minecraft.tags.FluidTags.WATER)
                &&level.hasChunkAt(pos.above())&&level.getFluidState(pos.above()).isEmpty()){
            water.add(new Vec3(pos.getX()+.5,pos.getY()+fluid.getHeight(level,pos)+.012,pos.getZ()+.5));
        }
        if(shape.isEmpty()) return 0;
        int mask=0;
        for(var box:shape.toAabbs()) for(int bit=0;bit<8;bit++) {
            double x=(bit>>2)*.5, y=((bit>>1)&1)*.5, z=(bit&1)*.5;
            if(box.maxX>x+EPS && box.minX<x+.5-EPS && box.maxY>y+EPS && box.minY<y+.5-EPS
                    && box.maxZ>z+EPS && box.minZ<z+.5-EPS) mask|=1<<bit;
        }
        return mask;
    }
}
