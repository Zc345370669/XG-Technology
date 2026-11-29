package dev.arglasses.client.map;

import dev.arglasses.core.scheduler.MapLoadController;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

public final class MapDetailChecks {
    public static void main(String[] args) throws Exception {
        migrate();
        mesh();
        controller();
        for (int side:new int[]{256,512,1024,2048}) benchmark(side);
    }

    private static MapAtlas.Tile tile(int x,int z,int height) {
        return new MapAtlas.Tile(x,z,height,2,3,false,"minecraft:stone_bricks",0x454545,0,0,0,42,
                List.of(new MapAtlas.Facade(height-1,1,0x555555)));
    }

    private static void migrate() throws Exception {
        var dir=Files.createTempDirectory("arglasses-atlas-v2");
        var atlas=dir.resolve("world.armp");
        var backup=dir.resolve("world.armp.v1.bak");
        var pos=new BlockPos(-3,-41,17);
        try {
            try (var stream=new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(atlas)))) {
                stream.writeInt(MapStore.MAGIC); stream.writeInt(1); stream.writeInt(1);
                stream.writeInt(-4); stream.writeInt(16); stream.writeInt(-42); stream.writeByte(1); stream.writeByte(2);
                stream.writeInt(1); stream.writeLong(pos.asLong()); stream.writeUTF("桥"); stream.writeByte(5);
                stream.writeDouble(.5); stream.writeDouble(1); stream.writeDouble(2); stream.writeDouble(.8);
                stream.writeInt(17); stream.writeBoolean(false);
            }
            byte[] original=Files.readAllBytes(atlas);
            var historic=MapStore.load(atlas).join();
            require(historic.writable() && historic.snapshot().tiles().size()==1,"genuine v1");
            require(historic.snapshot().tiles().getFirst().legacy() && historic.snapshot().marks().getFirst().pos().equals(pos),
                    "legacy source flag and retained three-dimensional waypoint");
            var reference=historic.snapshot();
            var source=new MapGrid();
            source.put(reference.tiles().getFirst(),10);
            source.put(tile(-3,16,-44),10);
            require(source.exact(-4,16)==null && source.exact(-3,16).y()==-44,"historic coordinate unsupported by exact lookup");
            var bird=UUID.fromString("3759ff01-77bd-4c70-b408-da6384cd9e17");
            var v2=new MapStore.Snapshot(source.diskSnapshot(),reference.marks(),reference.yaw(),reference.pitch(),reference.zoom(),
                    reference.height(),reference.layers(),reference.follow(),bird,List.of(new Vec3(-4.6,-18.1,7.125)));
            MapStore.save(atlas,v2);
            var output=MapStore.load(atlas).join();
            require(output.writable() && output.snapshot().equals(v2),"full v2 round trip");
            require(Arrays.equals(original,Files.readAllBytes(backup)),"byte-for-byte v1 backup");
            byte[] future={1,2,3,4,5};
            Files.write(atlas,future);
            require(!MapStore.load(atlas).join().writable() && Arrays.equals(future,Files.readAllBytes(atlas)),"keep unreadable file");
        } finally {
            Files.deleteIfExists(backup); Files.deleteIfExists(atlas); Files.delete(dir);
        }
        System.out.println("PASS real v1 GZIP migration, exact and historic coexistence, waypoint, UUID, flight track, protected file");
    }

    private static void mesh() {
        var grid=new MapGrid();
        for (int z=0;z<16;z++) for (int x=-16;x<0;x++)
            grid.put(tile(x,z,z%3-62),512);
        var full=MapMeshes.build(-1,0,grid.chunk(-1,0));
        int[] expected={256,64,16,4,1};
        for (int i=0;i<5;i++) {
            require(full.level(i).size()==expected[i],"five LOD sizes");
            for (var cell:full.level(i))
                require(cell.step()==1<<i && cell.x()>=-16 && cell.x()+cell.step()<=0,"signed chunk boundaries");
        }
        var partial=new MapGrid();
        partial.put(tile(0,0,64),20);
        partial.put(tile(1,0,65),20);
        partial.put(new MapAtlas.Tile(4,4,68,1,1),20);
        var view=MapMeshes.build(0,0,partial.chunk(0,0));
        for (int i=0;i<5;i++) {
            int area=0, legacy=0;
            for (var cell:view.level(i)) {
                if (cell.legacy()) legacy+=cell.step()*cell.step();
                else area+=cell.step()*cell.step();
            }
            require(area==2 && legacy==16,"observed coverage independent of display LOD");
        }
        var frozen=grid.chunk(-1,0);
        grid.put(tile(-16,0,128),512);
        require(frozen.exact(0,0).y()==-62 && grid.exact(-16,0).y()==128 && grid.chunk(-1,0).revision()>frozen.revision(),
                "frozen worker input and local invalidation");
        System.out.println("PASS five LODs, exact height, negative chunks, no fog expansion, unchanged worker snapshot");
    }

    private static void controller() {
        var budget=new MapLoadController();
        require(budget.update(90,16.67,8,33)==0,"single frame spike");
        for (int i=0;i<55;i++) budget.update(50,16.67,14,31);
        int stage=budget.stage();
        require(stage>2 && stage<=8,"ordered sustained overload");
        for (int i=0;i<11;i++) budget.update(11,16.67,1,0);
        require(budget.stage()==stage,"recovery hold");
        for (int i=0;i<120;i++) budget.update(11,16.67,1,0);
        require(budget.stage()==0,"quality recovery");
        System.out.println("PASS adaptive step-down and gradual recovery");
    }

    private static void benchmark(int side) {
        var grid=new MapGrid();
        for (int z=0;z<16;z++) for (int x=0;x<16;x++) grid.put(tile(x,z,64+(x+z)/5),256);
        var frozen=grid.chunk(0,0);
        int chunks=(side/16)*(side/16);
        long exact=0,coarse=0,start=System.nanoTime();
        for (int i=0;i<chunks;i++) {
            var levels=MapMeshes.build(i%(side/16),i/(side/16),frozen);
            exact+=levels.level(0).size();
            coarse+=levels.level(3).size();
        }
        System.out.printf(java.util.Locale.ROOT,"MAP_MESH_CPU extent=%d chunks=%d exact=%d lod3=%d allFiveLodMs=%.2f%n",
                side,chunks,exact,coarse,(System.nanoTime()-start)/1e6);
    }

    private static void require(boolean result,String message) {
        if (!result) throw new AssertionError(message);
    }
}
