package dev.arglasses.client.map;

import dev.arglasses.ARGlasses;
import dev.arglasses.equipment.Equipment;
import dev.arglasses.reconbird.client.BirdCameraView;
import dev.arglasses.reconbird.entity.ReconBirdEntity;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** 客户端已发现图集。世界只在客户端刻读取，只采样观察者附近的本地可见地表。 */
@EventBusSubscriber(modid = ARGlasses.ID, value = Dist.CLIENT)
public final class MapAtlas {
    public static final int LEGACY_STEP = 4, PLAYER = 1, BIRD = 2, WATER = 1, STRUCTURE = 2, PATH = 3;
    /** 外墙采样只记录已见外表面，方向顺序为北、东、南、西、底。 */
    public record Facade(int y,int direction,int color) {}
    public record Tile(int x, int z, int y, int material, int discovery, boolean legacy,
                       String block, int color, int biomeColor, int waterType, int waterY,
                       long seen, List<Facade> exterior) {
        public Tile { exterior = List.copyOf(exterior); }
        public Tile(int x,int z,int y,int material,int discovery) {
            this(x,z,y,material,discovery,true,"",0,0,0,0,0,List.of());
        }
        public long key() { return MapAtlas.key(x,z); }
        public boolean sameSurface(Tile old) {
            return y==old.y && material==old.material && discovery==old.discovery && legacy==old.legacy
                    && color==old.color && biomeColor==old.biomeColor && waterY==old.waterY && exterior.equals(old.exterior);
        }
    }
    public record Mark(BlockPos pos, String name, int style) {}
    public record Unit(UUID id,int entityId,Vec3 previous,Vec3 position,
                       net.minecraft.network.chat.Component label,int color,long sampled,long blend) {
        public Vec3 at(long now) { return previous.lerp(position,Math.clamp((now-sampled)/(double)blend,0,1)); }
    }
    public record View(double yaw, double pitch, double zoom, double height, int layers, boolean follow) {}
    private static final View DEFAULT = new View(.66,.78,1,1,31,true);
    private static final int PLAYER_SPIRAL_LIMIT = 34, BIRD_SPIRAL_LIMIT = 48;
    private static final List<BlockPos> PLAYER_SPIRAL = spiral(PLAYER_SPIRAL_LIMIT), BIRD_SPIRAL = spiral(BIRD_SPIRAL_LIMIT);
    private static final int[] PLAYER_COLUMNS = columnCounts(PLAYER_SPIRAL, PLAYER_SPIRAL_LIMIT);
    private static final int[] BIRD_COLUMNS = columnCounts(BIRD_SPIRAL, BIRD_SPIRAL_LIMIT);
    private static ClientLevel world;
    private static UUID profile;
    private static MapAtlas current;
    private static int ticks;
    private final Path path;
    private final MapGrid tiles = new MapGrid();
    private final MapMeshes meshes = new MapMeshes(tiles);
    private final ArrayList<Mark> marks = new ArrayList<>();
    private final ArrayDeque<Vec3> history = new ArrayDeque<>();
    private List<Vec3> renderTrail;
    private List<Mark> renderMarks;
    private java.util.concurrent.CompletableFuture<MapStore.Loaded> loading;
    private View view = DEFAULT;
    private int playerCursor, birdCursor, changes;
    private boolean writable;
    private UUID birdId;
    private List<Unit> units=List.of();
    public List<Unit> units() { return units; }

    private MapAtlas(Path path) { this.path = path; loading = MapStore.load(path); }
    public static MapAtlas current() { return current; }
    public static boolean attachedTo(ClientLevel level,UUID id){return current!=null&&level==world&&id.equals(profile);}
    public static int align(int coord) { return Math.floorDiv(coord, LEGACY_STEP) * LEGACY_STEP; }
    public static long key(int x,int z) { return (long)x << 32 | (z & 0xffffffffL); }
    public Tile tile(int x,int z) { return tiles.exact(x,z); }
    public MapMeshes meshes() { return meshes; }
    public java.util.Set<Long> observedChunks(){return tiles.knownKeys();}
    public Path tableFolder(){return path.resolveSibling(path.getFileName()+".tables");}
    public int observedCount() { return tiles.size(); }
    public int chunkCount() { return tiles.chunks(); }
    public List<Mark> marks() {
        if(renderMarks==null) renderMarks=List.copyOf(marks);
        return renderMarks;
    }
    public List<Vec3> history() {
        if(renderTrail==null) renderTrail=List.copyOf(history);
        return renderTrail;
    }
    public View view() { return view; }
    public boolean ready() { return loading == null; }
    public boolean writable() { return writable; }

    public void setView(View view) { this.view = view; changes++; }

    public boolean putMark(Mark mark,int index) {
        if (!ready() || !writable || index < -1 || index >= marks.size()
                || index < 0 && marks.size() >= MapStore.MAX_MARKS) return false;
        if (index < 0) marks.add(mark);
        else marks.set(index,mark);
        renderMarks=null;
        changes++;
        return true;
    }
    public void removeMark(int index) {
        if (index >= 0 && index < marks.size() && writable) {
            marks.remove(index);
            renderMarks=null;
            changes++;
        }
    }
    public void clear() {
        if (!ready()) return;
        if (!writable) return;
        tiles.clear();
        meshes.clear();
        marks.clear();
        history.clear();
        renderMarks=null;
        renderTrail=null;
        birdId = null;
        writable = true;
        changes = 0;
        MapStore.erase(path);
    }
    public void flush() {
        if (!ready() || !writable || changes == 0) return;
        var v = view;
        MapStore.save(path, new MapStore.Snapshot(tiles.diskSnapshot(), marks(), v.yaw(),v.pitch(),
                v.zoom(),v.height(),v.layers(),v.follow(), birdId,
                dev.arglasses.core.config.FusionConfig.MAP_SAVE_TRAIL.get() ? List.copyOf(history) : List.of()));
        changes = 0;
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        UUID player = mc.player == null ? null : mc.player.getUUID();
        if (world != mc.level || !java.util.Objects.equals(profile, player)) {
            if (current != null) { current.flush(); current.meshes.clear(); }
            world = mc.level;
            profile = player;
            current = world == null || player == null ? null : new MapAtlas(path(mc,world,player));
            ticks = 0;
        }
        if (current == null || !current.finishLoading()) return;
        if (++ticks % 160 == 0) current.flush();
        if (Equipment.kind(Equipment.worn(mc.player)) == null || mc.player.isSpectator() || !mc.player.isAlive()) return;
        var survey = new SurveyProfile(dev.arglasses.core.smart.PlayerTech.level(mc.player,
                dev.arglasses.core.smart.PlayerTech.Module.NAVIGATION));
        int interval = survey.sampleInterval(dev.arglasses.core.config.FusionConfig.MAP_SAMPLE_INTERVAL.get());
        boolean sample = ticks % interval == 0 && !mc.isPaused();
        boolean mapOpen = mc.screen instanceof dev.arglasses.reconbird.client.HologramMapScreen;
        int markers = survey.markerInterval(dev.arglasses.core.scheduler.MapPerformance.stage() >= 5);
        boolean updateMarkers = mapOpen && ticks % markers == 0;
        boolean trace = ticks % 5 == 0;
        if (!sample && !trace && !updateMarkers) return;
        var bird = BirdCameraView.ownedBird(mc);
        if (updateMarkers) current.updateUnits(mc,bird);
        if (trace) current.updateTrace(bird);
        if (sample) {
            current.playerCursor = current.sample(world, mc.player.getEyePosition(), mc.player, PLAYER,
                    current.playerCursor, survey.columns(false, mapOpen), survey);
            if (bird != null && dev.arglasses.core.config.FusionConfig.MAP_BIRD_EXPLORATION.get())
                current.birdCursor = current.sample(world, bird.getEyePosition(), bird, BIRD,
                        current.birdCursor, survey.columns(true, mapOpen), survey);
        }
    }

    @SubscribeEvent public static void logout(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        if (current != null) { current.flush(); current.meshes.clear(); }
        current = null;
        world = null;
        profile = null;
    }

    private boolean finishLoading() {
        if (loading == null) return true;
        if (!loading.isDone()) return false;
        var loaded = loading.join();
        loading = null;
        var snapshot = loaded.snapshot();
        writable = loaded.writable();
        snapshot.tiles().forEach(tile -> tiles.put(tile, MapStore.MAX_CELLS));
        birdId = snapshot.bird();
        history.addAll(snapshot.history());
        marks.addAll(snapshot.marks());
        renderMarks=null;
        renderTrail=null;
        view = new View(snapshot.yaw(),snapshot.pitch(),snapshot.zoom(),snapshot.height(),snapshot.layers(),snapshot.follow());
        return true;
    }

    private static final net.minecraft.core.Direction[] SIDES = {net.minecraft.core.Direction.NORTH,
            net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.SOUTH, net.minecraft.core.Direction.WEST,
            net.minecraft.core.Direction.DOWN};

    private int sample(ClientLevel level, Vec3 source, net.minecraft.world.entity.Entity entity, int layer, int cursor, int budget, SurveyProfile survey) {
        var origin = BlockPos.containing(source);
        boolean bird = layer == BIRD;
        var order = bird ? BIRD_SPIRAL : PLAYER_SPIRAL;
        int columns = (bird ? BIRD_COLUMNS : PLAYER_COLUMNS)[survey.radius(bird)];
        int reach = survey.reach(bird);
        int limit = dev.arglasses.core.config.FusionConfig.MAP_CAPACITY.get();
        int shellBudget = survey.shellBudget();
        long seen = level.getGameTime();
        for (int i = 0; i < budget; i++) {
            var offset = order.get(cursor++ % columns);
            // 来自已加载区块的独立 X/Z 栏，先检查观察点射线，随后读取真实表面。
            int x = origin.getX() + offset.getX(), z = origin.getZ() + offset.getZ();
            var column = new BlockPos(x,origin.getY(),z);
            if (!level.hasChunkAt(column)) continue;
            var old = tile(x,z);
            if (old != null && (old.discovery() & layer) != 0 && seen >= old.seen() && seen - old.seen() < survey.refreshAge()) continue;
            int height = level.getHeight(Heightmap.Types.MOTION_BLOCKING,x,z);
            if (height <= level.getMinBuildHeight() || height > level.getMaxBuildHeight()) continue;
            Vec3 endpoint = new Vec3(x+.5,height+.04,z+.5);
            if (source.distanceToSqr(endpoint) > reach * reach
                    || !lineVisible(level,source,endpoint,entity)) continue;
            var ground = new BlockPos(x,height-1,z);
            // 铁轨等薄表面位于支撑块上，单独核实顶部，再保留其真实类别。
            if (height < level.getMaxBuildHeight() && level.getBlockState(ground.above()).is(BlockTags.RAILS)
                    && lineVisible(level,source,endpoint.add(0,.2,0),entity)) ground = ground.above();
            var state = level.getBlockState(ground);
            var fluid = state.getFluidState();
            int water = fluid.is(FluidTags.WATER) ? (fluid.isSource() ? 1 : 2) : fluid.is(FluidTags.LAVA) ? 3 : 0;
            int material = water > 0 ? WATER : state.is(Blocks.DIRT_PATH) || state.is(BlockTags.RAILS) ? PATH
                    : state.is(BlockTags.PLANKS) || state.is(Blocks.BRICKS) || state.is(Blocks.STONE_BRICKS)
                    || state.is(Blocks.COBBLESTONE) || state.is(Blocks.GLASS) || state.is(Blocks.IRON_BLOCK)
                    || state.is(Blocks.COPPER_BLOCK) || state.is(Blocks.SMOOTH_STONE) ? STRUCTURE : 0;
            String block = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
            int rgb = state.getMapColor(level,ground).col;
            int biome = water == 1 || water == 2 ? net.minecraft.client.renderer.BiomeColors.getAverageWaterColor(level,ground)
                    : state.is(BlockTags.LEAVES) ? net.minecraft.client.renderer.BiomeColors.getAverageFoliageColor(level,ground)
                    : state.is(Blocks.GRASS_BLOCK) ? net.minecraft.client.renderer.BiomeColors.getAverageGrassColor(level,ground) : 0;
            int top = ground.getY()+1;
            var exterior = old != null && old.block().equals(block) && old.y() == top ? old.exterior() : List.<Facade>of();
            if (dev.arglasses.core.config.FusionConfig.MAP_SHELL.get() && (material==STRUCTURE || material==PATH)
                    && shellBudget>0 && source.distanceToSqr(endpoint)<24*24) {
                shellBudget--;
                exterior = outside(level,source,ground,entity,exterior);
            }
            var value = new Tile(x,z,top,material,layer | (old == null ? 0 : old.discovery()),false,block,rgb,biome,
                    water,water > 0 ? top : 0,seen,exterior);
            if (tiles.put(value,limit)) {
                changes++;
                if(old==null||old.y()!=top||!java.util.Objects.equals(old.block(),block))
                    dev.arglasses.sandbox.TableScene.observed(world,x,z);
            }
        }
        return cursor % columns;
    }

    private static List<Facade> outside(ClientLevel world, Vec3 eye, BlockPos top,
                                        net.minecraft.world.entity.Entity viewer,List<Facade> previous) {
        var visible = new java.util.LinkedHashMap<Long,Facade>();
        for (var face:previous) visible.put((long)face.y()*5+face.direction(),face);
        for (int d=0; d<SIDES.length; d++) {
            var side = SIDES[d];
            var vector = Vec3.atLowerCornerOf(side.getNormal());
            int depth = d == 4 ? 1 : 8;
            for (int j=0; j<depth; j++) {
                var at=top.below(j);
                if (at.getY() < world.getMinBuildHeight()) break;
                var point=Vec3.atCenterOf(at).add(vector.scale(.502));
                var adjacent=at.relative(side);
                if (eye.subtract(point).dot(vector)<=0 || !world.hasChunkAt(adjacent)
                        || !world.getBlockState(adjacent).isAir() || !lineVisible(world,eye,point,viewer)) continue;
                long key=(long)at.getY()*5+d;
                var state=world.getBlockState(at);
                if (state.isCollisionShapeFullBlock(world,at))
                    visible.put(key,new Facade(at.getY(),d,state.getMapColor(world,at).col));
                else visible.remove(key);
            }
        }
        return visible.values().stream().limit(32).toList();
    }

    public static boolean lineVisible(Level level, Vec3 start, Vec3 end, net.minecraft.world.entity.Entity viewer) {
        boolean loaded = net.minecraft.world.level.BlockGetter.traverseBlocks(start,end,level,
                (world,pos) -> world.hasChunkAt(pos) ? null : Boolean.FALSE, ignored -> Boolean.TRUE);
        return loaded && level.clip(new ClipContext(start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,viewer))
                .getType()==HitResult.Type.MISS;
    }

    private void updateUnits(Minecraft mc,ReconBirdEntity bird) {
        var player=mc.player;
        var known=new ArrayList<Unit>();
        var shown = new java.util.HashSet<UUID>();
        var previous=new java.util.HashMap<UUID,Unit>();
        for (var unit:units) previous.put(unit.id(),unit);
        long now=net.minecraft.Util.getMillis();
        long blend=dev.arglasses.core.scheduler.MapPerformance.stage()>=5?900:460;
        var range=player.getBoundingBox().inflate(30);
        if (bird!=null) range=range.minmax(bird.getBoundingBox().inflate(25));
        for (var entity:world.getEntities(player,range,e -> e!=bird && e.isAlive())) {
            if (known.size()>=24) break;
            var relation = dev.arglasses.compat.entity.EntityRelations.of(entity, player, player.getUUID());
            boolean owned = relation == dev.arglasses.compat.entity.EntityRelations.Relation.FRIEND;
            boolean dynamic=dev.arglasses.core.config.FusionConfig.MAP_DYNAMIC.get()
                    && dev.arglasses.compat.structure.DynamicStructures.isDynamic(entity);
            boolean recon=bird!=null && (dynamic || entity instanceof net.minecraft.world.entity.LivingEntity)
                    && entity.distanceToSqr(bird)<=24*24;
            if (!owned && !dynamic && !recon && !(entity instanceof net.minecraft.world.entity.player.Player)) continue;
            var target=dynamic?dev.arglasses.compat.structure.DynamicStructures.mapPosition(entity):entity.getEyePosition();
            if (!(target.distanceToSqr(player.position())<=30*30 && lineVisible(world,player.getEyePosition(),target,player)
                    || recon && lineVisible(world,bird.getEyePosition(),target,bird))) continue;
            int color=owned?0xff79f0a4:dynamic?0xff81cdf9:
                    relation == dev.arglasses.compat.entity.EntityRelations.Relation.DEFAULT
                            && entity instanceof net.minecraft.world.entity.monster.Enemy ? 0xffff715e : 0xffe8cf95;
            var label=dynamic && dev.arglasses.compat.structure.DynamicStructures.train(entity)
                    ? net.minecraft.network.chat.Component.literal("⇆ ").append(entity.getDisplayName()) : entity.getDisplayName();
            var pos=dynamic?target:entity.position();
            var old=previous.remove(entity.getUUID());
            var start=old==null || old.position().distanceToSqr(pos)>16*16 ? pos : old.at(now);
            shown.add(entity.getUUID());
            known.add(new Unit(entity.getUUID(),entity.getId(),start,pos,label,color,now,blend));
        }
        for (var mark:dev.arglasses.scan.Targets.marks()) {
            var entity=mark.entity;
            if (known.size()>=24) break;
            if (entity.level()!=world || !entity.isAlive() || entity==bird || !mark.visible()
                    || !shown.add(mark.id)) continue;
            var pos=entity.position();
            var old=previous.remove(mark.id);
            var start = old == null || old.position().distanceToSqr(pos) > 16*16 ? pos : old.at(now);
            known.add(new Unit(mark.id, entity.getId(), start, pos, entity.getDisplayName(), mark.kind.color, now, blend));
        }
        known.sort(java.util.Comparator.comparing(Unit::id));
        units=List.copyOf(known);
    }

    private void updateTrace(ReconBirdEntity bird) {
        if (bird==null) return;
        if (!bird.getUUID().equals(birdId)) {
            history.clear();
            renderTrail=null;
            birdId=bird.getUUID();
        }
        if (history.isEmpty() || bird.position().distanceToSqr(history.peekLast())>=.8) {
            if (history.size()>=192) history.removeFirst();
            history.addLast(bird.position());
            renderTrail=null;
            if (dev.arglasses.core.config.FusionConfig.MAP_SAVE_TRAIL.get()) changes++;
        }
    }

    private static int[] columnCounts(List<BlockPos> order, int max) {
        var counts = new int[max + 1];
        int end = 0;
        for (int radius = 0; radius <= max; radius++) {
            while (end < order.size()) {
                var offset = order.get(end);
                if (offset.getX() * offset.getX() + offset.getZ() * offset.getZ() > radius * radius) break;
                end++;
            }
            counts[radius] = end;
        }
        return counts;
    }

    private static List<BlockPos> spiral(int radius) {
        var offsets = new ArrayList<BlockPos>();
        for (int z=-radius;z<=radius;z++) for (int x=-radius;x<=radius;x++)
            if (x*x+z*z<=radius*radius) offsets.add(new BlockPos(x,0,z));
        offsets.sort(java.util.Comparator.comparingInt(b -> b.getX()*b.getX()+b.getZ()*b.getZ()));
        return List.copyOf(offsets);
    }

    private static Path path(Minecraft mc, ClientLevel level, UUID player) {
        var server = mc.getSingleplayerServer();
        var remote = mc.getCurrentServer();
        String worldId = server != null ? server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().toString()
                : remote == null ? "unidentified:" + System.identityHashCode(level) : remote.ip;
        String key = worldId + "\n" + player + "\n" + level.dimension().location();
        try {
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
            return mc.gameDirectory.toPath().resolve("arglasses-atlas").resolve(hash+".armp");
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
}
