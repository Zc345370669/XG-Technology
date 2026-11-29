package dev.arglasses.client.map;

import com.mojang.logging.LogUtils;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** 压缩地图的后台顺序 IO。迁移失败或发现未知版本时保留原文件，禁止写回。 */
final class MapStore {
    static final int MAX_CELLS = 1_048_576;
    static final int MAX_MARKS = 32, MAX_TRAIL = 192;
    static final int MAGIC = 0x41524D50, VERSION = 2;
    private static final java.util.concurrent.ExecutorService IO = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "ARGlasses map storage");
        thread.setDaemon(true);
        return thread;
    });

    record Snapshot(List<MapAtlas.Tile> tiles, List<MapAtlas.Mark> marks, double yaw, double pitch,
                    double zoom, double height, int layers, boolean follow, UUID bird, List<Vec3> history) {
        Snapshot(List<MapAtlas.Tile> tiles, List<MapAtlas.Mark> marks,double yaw,double pitch,double zoom,
                 double height,int layers,boolean follow) {
            this(tiles,marks,yaw,pitch,zoom,height,layers,follow,null,List.of());
        }
        static Snapshot empty() { return new Snapshot(List.of(), List.of(), .66, .78, 1, 1, 31, true); }
    }
    record Loaded(Snapshot snapshot, boolean writable) {}

    static CompletableFuture<Loaded> load(Path path) {
        return CompletableFuture.supplyAsync(() -> {
            if (!Files.exists(path)) return new Loaded(Snapshot.empty(), true);
            try (var in = reader(path)) {
                if (in.readInt() != MAGIC) throw new IOException("invalid map magic");
                int version = in.readInt();
                if (version != 1 && version != VERSION) throw new IOException("unsupported map format " + version);
                int count = checked(in.readInt(), version == 1 ? 8192 : MAX_CELLS);
                var tiles = new ArrayList<MapAtlas.Tile>(Math.min(count,65_536));
                var unique = new HashSet<Long>();
                for (int i=0; i<count; i++) {
                    var tile = readTile(in, version);
                    // x/z 限于 Minecraft 世界边界，高位精度标志与坐标互不重叠。
                    long key = ((long)(tile.x()+30_000_000) << 27) | ((long)(tile.z()+30_000_000) << 1)
                            | (tile.legacy() ? 1 : 0);
                    if (!unique.add(key)) throw new IOException("duplicate map cell");
                    tiles.add(tile);
                }
                var marks = new ArrayList<MapAtlas.Mark>();
                int markCount = checked(in.readInt(), MAX_MARKS);
                for (int i=0; i<markCount; i++) {
                    var pos = version == 1 ? BlockPos.of(in.readLong()) : new BlockPos(in.readInt(),in.readInt(),in.readInt());
                    var label = in.readUTF();
                    int style = in.readUnsignedByte();
                    if (label.length()>48 || style>5 || !column(pos.getX(),pos.getZ()) || !height(pos.getY()))
                        throw new IOException("invalid waypoint");
                    marks.add(new MapAtlas.Mark(pos,label,style));
                }
                double yaw = bound(in.readDouble(),-Math.PI,Math.PI,.66), pitch = bound(in.readDouble(),.16,Math.PI/2,.78);
                double zoom = bound(in.readDouble(),.22,6,1), scale = bound(in.readDouble(),.3,2.6,1);
                int layers = in.readInt() & 31;
                boolean follow = in.readBoolean();
                UUID bird = null;
                var points = new ArrayList<Vec3>();
                if (version >= 2) {
                    if (in.readBoolean()) bird = new UUID(in.readLong(),in.readLong());
                    int length = checked(in.readUnsignedShort(),MAX_TRAIL);
                    for (int i=0; i<length; i++) {
                        var point = new Vec3(in.readDouble(),in.readDouble(),in.readDouble());
                        if (!Double.isFinite(point.x) || !Double.isFinite(point.y) || !Double.isFinite(point.z)
                                || Math.abs(point.x)>30_000_000 || Math.abs(point.z)>30_000_000 || Math.abs(point.y)>32767)
                            throw new IOException("invalid trail");
                        points.add(point);
                    }
                }
                if (in.read() != -1) throw new IOException("unexpected map data");
                return new Loaded(new Snapshot(List.copyOf(tiles),List.copyOf(marks),yaw,pitch,zoom,scale,layers,follow,
                        bird,List.copyOf(points)),true);
            } catch (IOException e) {
                LogUtils.getLogger().warn("ARGlasses map data kept read-only: {}",path,e);
                return new Loaded(Snapshot.empty(),false);
            }
        },IO);
    }

    private static MapAtlas.Tile readTile(DataInputStream in,int version) throws IOException {
        int x=in.readInt(), z=in.readInt(), y=in.readInt(), material=in.readUnsignedByte(), discovery=in.readUnsignedByte();
        boolean legacy = version == 1 || in.readBoolean();
        if (!column(x,z) || !height(y) || material>3 || discovery<1 || discovery>3
                || legacy && ((x & 3) != 0 || (z & 3) != 0)) throw new IOException("invalid map cell");
        if (legacy) return new MapAtlas.Tile(x,z,y,material,discovery);
        String block = in.readUTF();
        int color = in.readInt(), biome = in.readInt(), water = in.readUnsignedByte(), waterY = in.readInt();
        long seen = in.readLong();
        if (block.isEmpty() || block.length()>160 || water>3 || !height(waterY) || seen<0)
            throw new IOException("invalid surface details");
        int amount = checked(in.readUnsignedByte(),32);
        var exterior = new ArrayList<MapAtlas.Facade>(amount);
        for (int i=0; i<amount; i++) {
            int fy = in.readInt(), direction = in.readUnsignedByte(), rgb = in.readInt();
            if (!height(fy) || direction>4 || fy>=y || fy<y-8) throw new IOException("invalid facade");
            exterior.add(new MapAtlas.Facade(fy,direction,rgb));
        }
        return new MapAtlas.Tile(x,z,y,material,discovery,false,block,color,biome,water,waterY,seen,exterior);
    }

    static void save(Path target,Snapshot snapshot) {
        IO.execute(() -> {
            Path temporary = target.resolveSibling(target.getFileName()+".tmp");
            try {
                Files.createDirectories(target.getParent());
                backupLegacy(target);
                try (var out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(temporary))))) {
                    out.writeInt(MAGIC);
                    out.writeInt(VERSION);
                    out.writeInt(snapshot.tiles().size());
                    for (var tile:snapshot.tiles()) writeTile(out,tile);
                    out.writeInt(snapshot.marks().size());
                    for (var mark:snapshot.marks()) {
                        out.writeInt(mark.pos().getX()); out.writeInt(mark.pos().getY()); out.writeInt(mark.pos().getZ());
                        out.writeUTF(mark.name()); out.writeByte(mark.style());
                    }
                    out.writeDouble(snapshot.yaw()); out.writeDouble(snapshot.pitch()); out.writeDouble(snapshot.zoom());
                    out.writeDouble(snapshot.height()); out.writeInt(snapshot.layers()); out.writeBoolean(snapshot.follow());
                    var bird = snapshot.bird();
                    out.writeBoolean(bird!=null);
                    if (bird!=null) { out.writeLong(bird.getMostSignificantBits()); out.writeLong(bird.getLeastSignificantBits()); }
                    out.writeShort(snapshot.history().size());
                    for (var point:snapshot.history()) {
                        out.writeDouble(point.x); out.writeDouble(point.y); out.writeDouble(point.z);
                    }
                }
                move(temporary,target);
            } catch (IOException e) {
                LogUtils.getLogger().warn("ARGlasses failed to save map {}",target,e);
                try { Files.deleteIfExists(temporary); }
                catch (IOException cleanup) { e.addSuppressed(cleanup); }
            }
        });
    }

    private static void writeTile(DataOutputStream out,MapAtlas.Tile tile) throws IOException {
        out.writeInt(tile.x()); out.writeInt(tile.z()); out.writeInt(tile.y());
        out.writeByte(tile.material()); out.writeByte(tile.discovery()); out.writeBoolean(tile.legacy());
        if (tile.legacy()) return;
        out.writeUTF(tile.block()); out.writeInt(tile.color()); out.writeInt(tile.biomeColor());
        out.writeByte(tile.waterType()); out.writeInt(tile.waterY()); out.writeLong(tile.seen());
        out.writeByte(tile.exterior().size());
        for (var face:tile.exterior()) {
            out.writeInt(face.y()); out.writeByte(face.direction()); out.writeInt(face.color());
        }
    }

    private static void backupLegacy(Path path) throws IOException {
        if (!Files.exists(path)) return;
        Path backup = path.resolveSibling(path.getFileName()+".v1.bak");
        if (Files.exists(backup)) return;
        try (var in = reader(path)) {
            if (in.readInt()!=MAGIC || in.readInt()!=1) return;
        }
        Path partial = path.resolveSibling(path.getFileName()+".v1.bak.tmp");
        Files.copy(path,partial,StandardCopyOption.REPLACE_EXISTING);
        move(partial,backup);
    }

    private static void move(Path source,Path dest) throws IOException {
        try { Files.move(source,dest,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
        catch (AtomicMoveNotSupportedException ignored) { Files.move(source,dest,StandardCopyOption.REPLACE_EXISTING); }
    }

    private static DataInputStream reader(Path file) throws IOException {
        var input = Files.newInputStream(file);
        try { return new DataInputStream(new BufferedInputStream(new GZIPInputStream(input))); }
        catch (IOException ex) { input.close(); throw ex; }
    }

    static void erase(Path target) {
        IO.execute(() -> {
            try { Files.deleteIfExists(target); }
            catch (IOException e) { LogUtils.getLogger().warn("ARGlasses failed to clear map {}",target,e); }
        });
    }

    private static boolean column(int x,int z) {
        return Math.abs((long)x)<=30_000_000 && Math.abs((long)z)<=30_000_000;
    }
    private static boolean height(int n) { return n >= -32768 && n <= 32767; }
    private static int checked(int count,int max) throws IOException {
        if (count<0 || count>max) throw new IOException("map count exceeds capacity");
        return count;
    }
    private static double bound(double value,double min,double max,double fallback) {
        return Double.isFinite(value) ? Math.clamp(value,min,max) : fallback;
    }
}
