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

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The blocks the parts of one variant claim, before materials turn them into block data: each with the role of the
 * part that placed it, how far along that part it sits, and the axis a log there would follow.
 */
final class PartCanvas {
    enum Axis {
        NONE, X, Y, Z;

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
     * @param part  the {@link PartOutline} id of the part that placed the block
     * @param stand the copy on the ground the block belongs to, 0 for the object itself
     */
    record Cell(int role, float along, Axis axis, int part, int stand) {
    }

    /** The end of a stem, where tip decorations go. */
    record Tip(int x, int y, int z, double[] heading, int role) {
    }

    /** A named spot and the side it opens to. */
    record CanvasAnchor(String name, long key, BlockFace facing) {
    }

    private final Map<Long, Cell> cells = new HashMap<>();
    private final List<Tip> tips = new ArrayList<>();
    private final List<String> roles = new ArrayList<>();
    private long remainingCells = PackLimits.MAX_PROCEDURAL_SAMPLES;
    /** The blocks to join to their neighbours, each with the point on the middle of its part it was drawn from. */
    private final Map<Long, double[]> joined = new HashMap<>();
    private final Map<Long, Integer> rules = new HashMap<>();
    private final Map<Long, Integer> decorations = new HashMap<>();
    private final Map<Long, Long> supports = new LinkedHashMap<>();
    private final Map<Long, BuildBlock> built = new HashMap<>();
    private final Map<Long, NativeBlockState> kept = new HashMap<>();
    private final Map<Long, TileData> tiles = new HashMap<>();
    private final Map<Long, ObjectFixture> held = new HashMap<>();
    private final Set<Long> cleared = new LinkedHashSet<>();
    private final List<CanvasAnchor> anchors = new ArrayList<>();
    private final Set<Long> spared = new HashSet<>();
    private final Set<Long> indoors = new HashSet<>();
    private final List<List<Long>> corners = new ArrayList<>();
    private final CanvasStands stands = new CanvasStands();

    void sample(long cells) {
        if (cells < 0 || cells > remainingCells) throw new IllegalArgumentException("Procedural object exceeds sampling budget");
        remainingCells -= cells;
    }

    void rule(long key, int index) { rules.put(key, index); }
    int rule(long key) { return rules.getOrDefault(key, -1); }
    void forgetRules() { rules.clear(); }
    void decorate(long key, int index, long support) {
        decorations.put(key, index);
        supports.put(key, support);
    }
    void support(long key, long support) { supports.put(key, support); }
    int decoration(long key) { return decorations.getOrDefault(key, -1); }
    Map<Long, Long> supports() { return supports; }
    void join(long key, double[] middle) { joined.put(key, middle); }
    Map<Long, double[]> joined() { return Collections.unmodifiableMap(joined); }

    /** Remembers how the block a built part placed is cut and what it holds. */
    void build(long key, BuildBlock block) {
        built.put(key, block);
    }

    /** How a built part made the block; null when the block is not from one. */
    BuildBlock built(long key) {
        return built.get(key);
    }

    Map<Long, BuildBlock> built() {
        return Collections.unmodifiableMap(built);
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

    Map<Long, TileData> tiles() {
        return Collections.unmodifiableMap(tiles);
    }

    /** Remembers what a decoration holds. */
    void hold(long key, ObjectFixture fixture) {
        held.put(key, fixture);
    }

    /** What every block that is no plain block holds, whether a built part or a decoration placed it. */
    Map<Long, ObjectFixture> held() {
        Map<Long, ObjectFixture> all = new HashMap<>(held);
        built.forEach((key, block) -> {
            if (block.fixture() != null) {
                all.put(key, block.fixture());
            }
        });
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
    }

    /** Keeps the block at a claimed position through any wear and the space over it open. */
    void spare(long key) {
        spared.add(key);
    }

    Set<Long> spared() {
        return Collections.unmodifiableSet(spared);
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

    Set<Long> cleared() {
        return Collections.unmodifiableSet(cleared);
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

    /** Whether the cell was put there: not where {@link PartMode#FILL} found another one, and never by {@link PartMode#CARVE}. */
    boolean place(int x, int y, int z, PartMode mode, Cell cell) {
        long key = key(x, y, z);
        if (mode == PartMode.CARVE) {
            remove(key);
            return false;
        }
        Cell taken = cells.get(key);
        if (taken != null) {
            stands.join(taken.stand(), cell.stand());
        }
        if (mode == PartMode.FILL && taken != null) {
            return false;
        }
        put(key, cell);
        if (cells.size() > PackLimits.MAX_PROCEDURAL_BLOCKS) throw new IllegalArgumentException("Procedural object has too many blocks");
        return true;
    }

    CanvasStands stands() {
        return stands;
    }

    private void put(long key, Cell cell) {
        cells.put(key, cell);
        forget(key);
        cleared.remove(key);
    }

    boolean has(int x, int y, int z) {
        return cells.containsKey(key(x, y, z));
    }

    Cell get(long key) {
        return cells.get(key);
    }

    Map<Long, Cell> cells() {
        return Collections.unmodifiableMap(cells);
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
