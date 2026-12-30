package dev.arglasses.client.map;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;

/** 每个区块独立维护原始单格、历史样本和几何修订号。提交给工作线程的数组从此不再修改。 */
final class MapGrid {
    private static final int SIDE = 16;
    private static final class Chunk {
        final MapAtlas.Tile[] exact = new MapAtlas.Tile[256], legacy = new MapAtlas.Tile[16];
        long revision;
        ChunkSnapshot frozen;
        List<MapAtlas.Tile> disk;
    }
    record ChunkSnapshot(MapAtlas.Tile[] exact, MapAtlas.Tile[] legacy, long revision) {
        MapAtlas.Tile exact(int x, int z) { return exact[index(x,z)]; }
        MapAtlas.Tile legacy(int x, int z) { return legacy[legacyIndex(x,z)]; }
    }
    private final LinkedHashMap<Long,Chunk> chunks = new LinkedHashMap<>();
    private int size;
    private long sequence;

    MapAtlas.Tile exact(int x,int z) {
        var chunk = chunks.get(MapAtlas.key(x >> 4,z >> 4));
        return chunk == null ? null : chunk.exact[index(x,z)];
    }

    long revision(int cx, int cz) {
        var c = chunks.get(MapAtlas.key(cx,cz));
        return c == null ? 0 : c.revision;
    }

    ChunkSnapshot chunk(int cx,int cz) {
        var c = chunks.get(MapAtlas.key(cx,cz));
        if (c == null) return null;
        if (c.frozen == null) c.frozen = new ChunkSnapshot(c.exact.clone(), c.legacy.clone(), c.revision);
        return c.frozen;
    }

    boolean put(MapAtlas.Tile tile, int limit) {
        long key = MapAtlas.key(tile.x() >> 4, tile.z() >> 4);
        var c = chunks.get(key);
        if (c == null) {
            if (size >= limit) return false;
            c = new Chunk();
            chunks.put(key,c);
        }
        boolean legacy = tile.legacy();
        int i = legacy ? legacyIndex(tile.x(),tile.z()) : index(tile.x(),tile.z());
        var array = legacy ? c.legacy : c.exact;
        var old = array[i];
        if (tile.equals(old)) return false;
        if (old == null && size >= limit) return false;
        if (old == null) size++;
        array[i] = tile;
        c.disk = null;
        if (old == null || !tile.sameSurface(old)) {
            c.frozen = null;
            c.revision = ++sequence;
        }
        return true;
    }

    java.util.Set<Long> knownKeys(){return java.util.Collections.unmodifiableSet(chunks.keySet());}
    int size() { return size; }
    int chunks() { return chunks.size(); }
    void clear() { chunks.clear(); size = 0; }

    /** 仅冻结发生变更的区块。顺序压缩写入遍历冻结分块，无需在客户端刻复制全图。 */
    List<MapAtlas.Tile> diskSnapshot() {
        var lists = new ArrayList<List<MapAtlas.Tile>>(chunks.size());
        for (var c : chunks.values()) {
            if (c.disk == null) {
                var values = new ArrayList<MapAtlas.Tile>();
                for (var tile : c.legacy) if (tile != null) values.add(tile);
                for (var tile : c.exact) if (tile != null) values.add(tile);
                c.disk = List.copyOf(values);
            }
            lists.add(c.disk);
        }
        int[] offsets = new int[lists.size() + 1];
        for (int i=0; i<lists.size(); i++) offsets[i+1] = offsets[i] + lists.get(i).size();
        return new AbstractList<>() {
            @Override public int size() { return offsets[offsets.length - 1]; }
            @Override public java.util.Iterator<MapAtlas.Tile> iterator() {
                return lists.stream().flatMap(List::stream).iterator();
            }
            @Override public MapAtlas.Tile get(int index) {
                java.util.Objects.checkIndex(index, size());
                int chunk = Arrays.binarySearch(offsets,index);
                if (chunk < 0) chunk = -chunk-2;
                return lists.get(chunk).get(index-offsets[chunk]);
            }
        };
    }

    private static int index(int x,int z) { return (z & 15) * SIDE + (x & 15); }
    private static int legacyIndex(int x,int z) { return ((z & 15) >> 2) * 4 + ((x & 15) >> 2); }
}
