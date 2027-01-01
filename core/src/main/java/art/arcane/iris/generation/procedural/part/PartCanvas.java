/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.built.BuildBlock;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.structure.object.ObjectFixture;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The blocks the parts of one variant claim, before materials turn them into block data: each with the role of the
 * part that placed it, how far along that part it sits, and the axis a log there would follow.
 */
class PartCanvas {
    enum Axis {
        NONE, X, Y, Z;

        private final String key = name().toLowerCase(Locale.ROOT);

        /** The value a log's {@code axis} property has for it. */
        String key() {
            return key;
        }

        /** The axis a log along {@code direction} lies on, leaning toward upright as trees do. */
        static Axis along(double[] direction) {
            double x = Math.abs(direction[0]);
            double y = Math.abs(direction[1]) * 1.8;
            double z = Math.abs(direction[2]);
            if (y >= x && y >= z) {
                return Y;
            }
            return x >= z ? X : Z;
        }
    }

    /**
     * @param stand the copy on the ground the block belongs to, 0 for the object itself
     */
    record Cell(int role, float along, Axis axis, int stand) {
    }

    /** The end of a stem, where tip decorations go. */
    record Tip(int x, int y, int z, double[] heading, int role) {
    }

    /** A named spot and the side it opens to. */
    record CanvasAnchor(String name, long key, BlockFace facing) {
    }

    // Minecraft 1.20.1 ships fastutil 8.5.9, where ensureCapacity is private.
    private static final boolean CAN_RESERVE = canReserve();

    private static boolean canReserve() {
        try {
            Long2ObjectOpenHashMap.class.getMethod("ensureCapacity", int.class);
            return true;
        } catch (NoSuchMethodException unavailable) {
            return false;
        }
    }

    private final Long2ObjectOpenHashMap<Cell> cells = new Long2ObjectOpenHashMap<>();
    private final List<Tip> tips = new ArrayList<>();
    private final List<String> roles = new ArrayList<>();
    private long remainingCells = PackLimits.MAX_PROCEDURAL_SAMPLES;
    /** The blocks to join to their neighbours, each with the point on the middle of its part it was drawn from. */
    private final Long2ObjectOpenHashMap<double[]> joined = new Long2ObjectOpenHashMap<>();
    private final Long2IntOpenHashMap decorations = new Long2IntOpenHashMap();
    private final Long2LongLinkedOpenHashMap supports = new Long2LongLinkedOpenHashMap();
    private final Long2ObjectOpenHashMap<BuildBlock> built = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<NativeBlockState> kept = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<TileData> tiles = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<ObjectFixture> held = new Long2ObjectOpenHashMap<>();
    private final LongLinkedOpenHashSet cleared = new LongLinkedOpenHashSet();
    private final List<CanvasAnchor> anchors = new ArrayList<>();
    private final LongOpenHashSet spared = new LongOpenHashSet();
    private final LongOpenHashSet floating = new LongOpenHashSet();
    private final LongOpenHashSet indoors = new LongOpenHashSet();
    private final List<List<Long>> corners = new ArrayList<>();
    private final CanvasStands stands = new CanvasStands();

    /** Prepares for so many blocks at once. Blocks taken from one hash table into another that still has to grow collide. */
    void makeRoom(int blocks, boolean areJoined) {
        if (!CAN_RESERVE) return;
        cells.ensureCapacity(cells.size() + blocks);
        if (areJoined) {
            joined.ensureCapacity(joined.size() + blocks);
        }
    }

    void sample(long cells) {
        if (cells < 0 || cells > remainingCells) throw new IllegalArgumentException("Procedural object exceeds sampling budget");
        remainingCells -= cells;
    }

    void decorate(long key, int index, long support) {
        decorations.put(key, index);
        supports.put(key, support);
    }
    void support(long key, long support) { supports.put(key, support); }
    int decoration(long key) { return decorations.getOrDefault(key, -1); }
    Long2LongMap supports() { return supports; }
    void join(long key, double[] middle) { joined.put(key, middle); }
    Long2ObjectMap<double[]> joined() { return Long2ObjectMaps.unmodifiable(joined); }

    /** Remembers how the block a built part placed is cut and what it holds. */
    void build(long key, BuildBlock block) {
        built.put(key, block);
    }

    /** How a built part made the block; null when the block is not from one. */
    BuildBlock built(long key) {
        return built.get(key);
    }

    Long2ObjectMap<BuildBlock> built() {
        return Long2ObjectMaps.unmodifiable(built);
    }

    /** Fixes the block at a claimed position, whatever the material of its role. */
    void keep(long key, NativeBlockState state) {
        kept.put(key, state);
    }

    /** The fixed block at the position; null when its role's material decides. */
    NativeBlockState kept(long key) {
        return kept.get(key);
    }

    void hold(long key, TileData tile) {
        tiles.put(key, tile);
    }

    Long2ObjectMap<TileData> tiles() {
        return Long2ObjectMaps.unmodifiable(tiles);
    }

    /** Remembers what a decoration holds. */
    void hold(long key, ObjectFixture fixture) {
        held.put(key, fixture);
    }

    /** What every block that is no plain block holds, whether a built part or a decoration placed it. */
    Long2ObjectMap<ObjectFixture> held() {
        Long2ObjectOpenHashMap<ObjectFixture> all = new Long2ObjectOpenHashMap<>(held);
        for (Long2ObjectMap.Entry<BuildBlock> block : built.long2ObjectEntrySet()) {
            if (block.getValue().fixture() != null) {
                all.put(block.getLongKey(), block.getValue().fixture());
            }
        }
        return all;
    }

    void clear(int x, int y, int z) {
        long key = key(x, y, z);
        remove(key);
        cleared.add(key);
    }

    /** Takes a block away without asking for the terrain there to be carved. */
    void remove(long key) {
        cells.remove(key);
        forget(key);
    }

    private void forget(long key) {
        joined.remove(key);
        built.remove(key);
        kept.remove(key);
        tiles.remove(key);
        held.remove(key);
        supports.remove(key);
        spared.remove(key);
        floating.remove(key);
    }

    /** Keeps the block at a claimed position through any wear and the space over it open. */
    void spare(long key) {
        spared.add(key);
    }

    LongSet spared() {
        return LongSets.unmodifiable(spared);
    }

    /** Remembers that the block at a claimed position may touch nothing. */
    void letFloat(long key) {
        floating.add(key);
    }

    LongSet floating() {
        return LongSets.unmodifiable(floating);
    }

    /** Remembers a spot in a room of a building. */
    void indoors(long key) {
        indoors.add(key);
    }

    boolean isIndoors(long key) {
        return indoors.contains(key);
    }

    /** Remembers the tops of the corners of one building. One of them outlasts its other walls. */
    void corners(List<Long> tops) {
        corners.add(List.copyOf(tops));
    }

    List<List<Long>> corners() {
        return Collections.unmodifiableList(corners);
    }

    LongSet cleared() {
        return LongSets.unmodifiable(cleared);
    }

    void anchor(CanvasAnchor anchor) {
        anchors.add(anchor);
    }

    List<CanvasAnchor> anchors() {
        return Collections.unmodifiableList(anchors);
    }

    int role(String name) {
        int index = roles.indexOf(name);
        if (index >= 0) {
            return index;
        }
        roles.add(name);
        return roles.size() - 1;
    }

    String roleName(int role) {
        return roles.get(role);
    }

    /** Whether only how far the parts reach is wanted, not their blocks. */
    boolean measures() {
        return false;
    }

    /** Notes that a part stays in a box. Only asked for where {@link #measures()}. */
    void reach(int role, int fromX, int fromY, int fromZ, int toX, int toY, int toZ) {
        throw new IllegalStateException("The blocks themselves are wanted here");
    }

    /** How far the parts reach. */
    ReachedLayers reached() {
        return ReachedLayers.of(cells);
    }

    /** Whether the cell was put there: not where {@link PartMode#FILL} found another one, and never by {@link PartMode#CARVE}. */
    boolean place(int x, int y, int z, PartMode mode, Cell cell) {
        long key = key(x, y, z);
        if (mode == PartMode.CARVE) {
            remove(key);
            return false;
        }
        Cell taken = mode == PartMode.FILL ? cells.putIfAbsent(key, cell) : cells.put(key, cell);
        if (taken != null) {
            stands.join(taken.stand(), cell.stand());
        }
        if (mode == PartMode.FILL && taken != null) {
            return false;
        }
        forget(key);
        cleared.remove(key);
        if (cells.size() > PackLimits.MAX_PROCEDURAL_BLOCKS) throw new IllegalArgumentException("Procedural object has too many blocks");
        return true;
    }

    /** Copy geometry only. Never duplicate a loot chest, tile data or an anchor. */
    void copy(long at, long to) {
        Cell cell = cells.get(at);
        BuildBlock shape = built.get(at);
        if (cell == null || held.containsKey(at) || tiles.containsKey(at) || shape != null && shape.fixture() != null) return;
        if (!place(x(to), y(to), z(to), PartMode.FILL, cell)) return;
        if (shape != null) built.put(to, shape);
        if (kept.containsKey(at)) kept.put(to, kept.get(at));
        if (spared.contains(at)) spared.add(to);
        if (floating.contains(at)) floating.add(to);
    }

    /** Before painting, every position still belongs to the shape, including its empty rooms and saved block contents. */
    void warp(java.util.function.LongUnaryOperator warp) {
        move(cells, warp);
        move(built, warp);
        move(kept, warp);
        move(tiles, warp);
        move(held, warp);
        move(cleared, warp);
        cleared.removeAll(cells.keySet());
        move(spared, warp);
        move(floating, warp);
        move(indoors, warp);
        if (!joined.isEmpty()) {
            Long2ObjectOpenHashMap<double[]> old = joined.clone();
            joined.clear();
            old.forEach((at, line) -> {
                long to = warp.applyAsLong(at);
                joined.put(to, new double[]{line[0] + x(to) - x(at), line[1] + y(to) - y(at), line[2] + z(to) - z(at)});
            });
        }
        if (!supports.isEmpty()) {
            Long2LongMap old = supports.clone();
            supports.clear();
            for (Long2LongMap.Entry link : old.long2LongEntrySet()) {
                supports.put(warp.applyAsLong(link.getLongKey()), warp.applyAsLong(link.getLongValue()));
            }
        }
        corners.replaceAll(row -> row.stream().map(warp::applyAsLong).toList());
        anchors.replaceAll(anchor -> new CanvasAnchor(anchor.name(), warp.applyAsLong(anchor.key()), anchor.facing()));
        tips.replaceAll(tip -> {
            long to = warp.applyAsLong(key(tip.x(), tip.y(), tip.z()));
            return new Tip(x(to), y(to), z(to), tip.heading(), tip.role());
        });
    }

    private static <T> void move(Long2ObjectOpenHashMap<T> map, java.util.function.LongUnaryOperator warp) {
        if (map.isEmpty()) return;
        Long2ObjectOpenHashMap<T> old = map.clone();
        map.clear();
        for (Long2ObjectMap.Entry<T> entry : old.long2ObjectEntrySet()) {
            map.put(warp.applyAsLong(entry.getLongKey()), entry.getValue());
        }
    }

    private static void move(LongSet set, java.util.function.LongUnaryOperator warp) {
        if (set.isEmpty()) return;
        long[] old = set.toLongArray();
        set.clear();
        for (long at : old) set.add(warp.applyAsLong(at));
    }

    CanvasStands stands() {
        return stands;
    }

    boolean has(int x, int y, int z) {
        return cells.containsKey(key(x, y, z));
    }

    Cell get(long key) {
        return cells.get(key);
    }

    Long2ObjectMap<Cell> cells() {
        return cells;
    }

    void addTip(Tip tip) {
        tips.add(tip);
    }

    List<Tip> tips() {
        return Collections.unmodifiableList(tips);
    }

    boolean isEmpty() {
        return cells.isEmpty();
    }

    static long key(int x, int y, int z) {
        return ((long) (x & 0x1FFFFF)) | ((long) (y & 0x1FFFFF) << 21) | ((long) (z & 0x1FFFFF) << 42);
    }

    static int x(long key) {
        return signed((int) (key & 0x1FFFFF));
    }

    static int y(long key) {
        return signed((int) ((key >>> 21) & 0x1FFFFF));
    }

    static int z(long key) {
        return signed((int) ((key >>> 42) & 0x1FFFFF));
    }

    private static int signed(int value) {
        return (value << 11) >> 11;
    }
}
