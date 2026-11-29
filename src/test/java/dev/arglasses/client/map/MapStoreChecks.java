package dev.arglasses.client.map;

import java.nio.file.Files;
import java.util.List;
import net.minecraft.core.BlockPos;

/** 独立临时目录覆盖负坐标、地形及航点往返、维度隔离及损坏文件保留。 */
public final class MapStoreChecks {
    public static void main(String[] args) throws Exception {
        var dir=Files.createTempDirectory("arglasses-map-check");
        var overworld=dir.resolve("overworld.armp");
        var nether=dir.resolve("nether.armp");
        var tiles=List.of(new MapAtlas.Tile(-4,12,103,MapAtlas.WATER,MapAtlas.PLAYER),
                new MapAtlas.Tile(0,12,91,MapAtlas.STRUCTURE,MapAtlas.BIRD));
        var point=new MapAtlas.Mark(new BlockPos(-1,102,15),"矿洞入口",4);
        var snapshot=new MapStore.Snapshot(tiles,List.of(point),.4,1.2,1.7,.8,7,false);
        MapStore.save(overworld,snapshot);
        var first=MapStore.load(overworld).join();
        require(first.writable() && first.snapshot().equals(snapshot),"terrain, UTF-8 waypoint and view");
        require(MapStore.load(nether).join().snapshot().tiles().isEmpty(),"separate dimension");
        require(MapAtlas.align(-1)==-4 && MapAtlas.key(-4,12)!=MapAtlas.key(0,12),"signed cell");
        byte[] invalid={5,3,1,4};
        Files.write(nether,invalid);
        require(!MapStore.load(nether).join().writable(),"corrupt file must be protected");
        require(java.util.Arrays.equals(invalid,Files.readAllBytes(nether)),"preserve corrupt bytes");
        Files.delete(overworld);
        Files.delete(nether);
        Files.delete(dir);
        System.out.println("PASS map height, discovery source, waypoint, view, dimension and damaged-file isolation");
    }

    private static void require(boolean valid,String check) {
        if (!valid) throw new AssertionError(check);
    }
}
