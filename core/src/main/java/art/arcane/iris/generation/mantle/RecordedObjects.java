/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.generation.mantle.RecordedChunks.Cell;
import art.arcane.iris.generation.procedural.ProceduralBlocks;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.structure.placement.StructurePlacementMarker;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/**
 * The trees and objects generation recorded in a loaded world. The ones a structure touches make way whole, wherever they
 * reach. What nobody recorded, such as a tree a player grew, is not known here. Heights are world y.
 *
 * <p>Where two trees cross, only the later one is recorded, so the other keeps a gap when that one goes. A tree whose trunk
 * then hangs in the air goes too, and so do a branch that hangs and loose leaves.
 */
public final class RecordedObjects {
    private static final int[] BESIDE = {-1, 0, 1, 0, 0, -1, 0, 1};
    static final Comparator<Cell> UPWARDS = Comparator.comparingInt(Cell::y).thenComparingInt(Cell::x).thenComparingInt(Cell::z);

    private final Engine engine;
    private final int minHeight;
    private final WoodMaterials materials = new WoodMaterials();
    private final Map<String, Recorded> touched = new LinkedHashMap<>();
    /** The touched objects, the ones that may go with them, and what stands beside those. */
    private final Map<String, Recorded> objects = new HashMap<>();
    private final Long2ObjectOpenHashMap<NativeBlockState> land = new Long2ObjectOpenHashMap<>();

    public RecordedObjects(Engine engine) {
        this.engine = engine;
        this.minHeight = engine.getMinHeight();
    }

    /** Touches every object that has a block in the column between the two heights, both included. */
    public void touch(RecordedMantles mantles, int x, int z, int from, int to) {
        mantles.inChunk(x >> 4, z >> 4, chunk -> {
            for (int y = from; y <= to; y++) {
                touch(chunk, x, y, z);
            }
        });
    }

    private void touch(MantleChunk<Matter> chunk, int x, int y, int z) {
        String owner = StructurePlacementMarker.withoutLoot(chunk.get(x, y - minHeight, z, String.class));
        if (owner != null && (touched.containsKey(owner) || StructurePlacementMarker.isObject(owner))) {
            touched.computeIfAbsent(owner, ignored -> new Recorded()).touched.add(new Cell(x, y, z, chunk.get(x, y - minHeight, z, TreeBlockMaterial.class)));
        }
    }

    /**
     * Follows the touched objects from chunk to chunk until none holds a block of them, and then what hangs on them. The
     * chunks beside each one are loaded first: an object is not recorded where nothing was generated yet, and would grow
     * the rest of itself there.
     */
    public CompletableFuture<Void> follow(Chunks chunks) {
        RecordedChunks records = new RecordedChunks(engine);
        ObjectTerrainSampler terrain = new ObjectTerrainSampler(engine);
        objects.putAll(touched);
        touched.forEach((owner, object) -> object.touched.forEach(cell -> object.from.add(chunkOf(cell))));
        return follow(touched.keySet(), records, chunks, terrain, new HashSet<>());
    }

    private CompletableFuture<Void> follow(Collection<String> going, RecordedChunks records, Chunks loading, ObjectTerrainSampler terrain,
                                           Set<String> followed) {
        if (going.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        followed.addAll(going);
        return collect(going, records, loading).thenComposeAsync(ignored -> {
            Map<String, Set<String>> beside = new LinkedHashMap<>();
            Set<String> unknown = new LinkedHashSet<>();
            for (String owner : going) {
                Set<String> neighbours = beside(owner, records, unknown);
                neighbours.removeAll(touched.keySet());
                beside.put(owner, neighbours);
            }
            return collect(unknown, records, loading).thenComposeAsync(done -> {
                Set<String> next = new LinkedHashSet<>();
                beside.forEach((owner, neighbours) -> {
                    Recorded object = objects.get(owner);
                    object.blocks.sort(UPWARDS);
                    object.blocks.forEach(cell -> remember(cell, records, terrain));
                    for (String neighbour : neighbours) {
                        if (hang(owner, neighbour, records, terrain) && !followed.contains(neighbour)) {
                            next.add(neighbour);
                        }
                    }
                });
                return follow(next, records, loading, terrain, followed);
            }, MultiBurst.burst);
        }, MultiBurst.burst);
    }

    private void remember(Cell cell, RecordedChunks records, ObjectTerrainSampler terrain) {
        if (records.isLandKnown(cell)) {
            land.put(RecordedChunks.cellKey(cell.x(), cell.y(), cell.z()), terrain.block(cell.x(), cell.y() - minHeight, cell.z(), false, false));
        }
    }

    /** Finds every block of the objects. */
    private CompletableFuture<Void> collect(Collection<String> owners, RecordedChunks records, Chunks loading) {
        Map<Long, Set<String>> chunks = new HashMap<>();
        for (String owner : owners) {
            Recorded object = objects.get(owner);
            object.from.forEach((long chunk) -> enter(chunks, owner, object, chunk));
        }
        return collect(chunks, records, loading);
    }

    private CompletableFuture<Void> collect(Map<Long, Set<String>> chunks, RecordedChunks records, Chunks loading) {
        if (chunks.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<?>[] loaded = chunks.keySet().stream()
                .map(chunk -> loading.load((int) (chunk >> 32), chunk.intValue())).toArray(CompletableFuture<?>[]::new);
        return CompletableFuture.allOf(loaded).thenComposeAsync(ignored -> {
            Map<Long, Set<String>> beside = new HashMap<>();
            try (RecordedMantles mantles = new RecordedMantles(engine)) {
                chunks.forEach((chunk, owners) -> {
                    int chunkX = (int) (chunk >> 32);
                    int chunkZ = chunk.intValue();
                    for (String owner : owners) {
                        Recorded object = objects.get(owner);
                        List<Cell> blocks = records.blocks(mantles, owner, chunkX, chunkZ);
                        object.blocks.addAll(blocks);
                        for (int side = 0; side < 9 && !blocks.isEmpty(); side++) {
                            enter(beside, owner, object, RecordedChunks.chunkKey(chunkX + side / 3 - 1, chunkZ + side % 3 - 1));
                        }
                    }
                });
            }
            return collect(beside, records, loading);
        }, MultiBurst.burst);
    }

    private static void enter(Map<Long, Set<String>> chunks, String owner, Recorded object, long chunk) {
        if (object.chunks.add(chunk)) {
            chunks.computeIfAbsent(chunk, ignored -> new HashSet<>()).add(owner);
        }
    }

    /** The objects that have a block next to one of this object. */
    private Set<String> beside(String owner, RecordedChunks records, Set<String> unknown) {
        Set<String> beside = new LinkedHashSet<>();
        for (Cell cell : objects.get(owner).blocks) {
            around(cell, (x, y, z) -> {
                String other = records.owner(x, y, z);
                if (other != null && !other.equals(owner) && beside.add(other) && !objects.containsKey(other)) {
                    Recorded object = new Recorded();
                    object.from.add(RecordedChunks.chunkKey(x >> 4, z >> 4));
                    objects.put(other, object);
                    unknown.add(other);
                }
            });
        }
        return beside;
    }

    /** Whether a part of the neighbour is held by nothing but the object. */
    private boolean hang(String owner, String neighbour, RecordedChunks records, ObjectTerrainSampler terrain) {
        List<Hanging> hanging = objects.get(owner).hanging;
        int before = hanging.size();
        Recorded other = objects.get(neighbour);
        other.split(materials, cell -> records.isLandKnown(cell) && isOnLand(cell, terrain));
        Predicate<Cell> atObject = cell -> touches(cell, (x, y, z) -> owner.equals(records.owner(x, y, z)));
        for (List<Cell> part : other.loose) {
            if (part.stream().anyMatch(atObject)) {
                hanging.add(hanging(neighbour, part, true, records));
            }
        }
        for (RecordedLimbs limbs : other.limbs) {
            RecordedLimbs.Cut cut = limbs.cut(atObject);
            if (!cut.cells().isEmpty()) {
                hanging.add(hanging(neighbour, cut.cells(), cut.most(), records));
            }
        }
        hanging.subList(before, hanging.size()).forEach(part -> part.cells().forEach(cell -> remember(cell, records, terrain)));
        return hanging.size() > before;
    }

    private Hanging hanging(String owner, List<Cell> cells, boolean takesRest, RecordedChunks records) {
        List<Cell> wood = cells.stream().filter(materials::isWood).toList();
        List<Cell> feet = (wood.isEmpty() ? cells : wood).stream().filter(cell -> records.owner(cell.x(), cell.y() - 1, cell.z()) == null).toList();
        return new Hanging(owner, cells, feet, takesRest);
    }

    private boolean isOnLand(Cell cell, ObjectTerrainSampler terrain) {
        return B.isSolid(terrain.block(cell.x(), cell.y() - minHeight - 1, cell.z(), false, false));
    }

    /** Whether the test holds anywhere around the cell. */
    static boolean touches(Cell cell, CellTest test) {
        for (int side = 0; side < 27; side++) {
            if (test.passes(cell.x() + side / 9 - 1, cell.y() + side / 3 % 3 - 1, cell.z() + side % 3 - 1)) {
                return true;
            }
        }
        return false;
    }

    static void around(Cell cell, CellVisitor visitor) {
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    visitor.visit(cell.x() + x, cell.y() + y, cell.z() + z);
                }
            }
        }
    }

    /** Takes the touched objects out of the world. One that no longer stands where it was touched is left alone. */
    public void remove(IObjectPlacer world) {
        ArrayDeque<String> going = new ArrayDeque<>();
        touched.forEach((owner, object) -> {
            if (object.touched.stream().anyMatch(cell -> stands(world, cell))) {
                going.add(owner);
            }
        });
        Set<String> gone = new LinkedHashSet<>();
        List<Cell> fallen = new ArrayList<>();
        while (!going.isEmpty()) {
            String owner = going.remove();
            if (gone.add(owner)) {
                for (Hanging part : objects.get(owner).hanging) {
                    if (part.feet().stream().anyMatch(foot -> B.isSolid(world.get(foot.x(), foot.y() - 1, foot.z())))) {
                        continue;
                    }
                    if (part.takesRest() && part.cells().stream().anyMatch(cell -> stands(world, cell) && WoodMaterials.isWood(world.get(cell.x(), cell.y(), cell.z())))) {
                        going.add(part.owner());
                    } else {
                        fallen.addAll(part.cells());
                    }
                }
            }
        }
        gone.forEach(owner -> remove(world, objects.get(owner).blocks));
        remove(world, fallen);
    }

    /** Whether the block still is what generation put there; a player may have built in its place. */
    static boolean stands(IObjectPlacer world, Cell cell) {
        NativeBlockState state = world.get(cell.x(), cell.y(), cell.z());
        return !B.isAirOrFluid(state) && (cell.material() == null || cell.material().matches(state.key()));
    }

    private void remove(IObjectPlacer world, List<Cell> cells) {
        for (Cell cell : cells) {
            if (stands(world, cell)) {
                remove(world, cell);
            }
        }
    }

    private void remove(IObjectPlacer world, Cell cell) {
        NativeBlockState natural = land.get(RecordedChunks.cellKey(cell.x(), cell.y(), cell.z()));
        replace(world, cell, natural == null || B.isSolid(natural) && hangsFree(world, cell) ? B.getAirState() : natural);
    }

    /** Puts a block in the place of another, and takes the plant that stood on that one along when the new one is not solid. */
    static void replace(IObjectPlacer world, Cell cell, NativeBlockState block) {
        world.set(cell.x(), cell.y(), cell.z(), block);
        NativeBlockState above = world.get(cell.x(), cell.y() + 1, cell.z());
        if (B.isSolid(block) || B.isAirOrFluid(above) || B.isSolid(above)) {
            return;
        }
        world.set(cell.x(), cell.y() + 1, cell.z(), B.getAirState());
        if ("lower".equals(ProceduralBlocks.propertyValue(above, "half"))) {
            world.set(cell.x(), cell.y() + 2, cell.z(), B.getAirState());
        }
    }

    /** A root in a cave leaves the cave open; one in the ground leaves ground. */
    private static boolean hangsFree(IObjectPlacer world, Cell cell) {
        for (int side = 0; side < BESIDE.length; side += 2) {
            if (B.isSolid(world.get(cell.x() + BESIDE[side], cell.y(), cell.z() + BESIDE[side + 1]))) {
                return false;
            }
        }
        return true;
    }

    /** Takes everything that hangs together with the block out of what is left. */
    static List<Cell> flood(Cell start, Long2ObjectOpenHashMap<Cell> left) {
        List<Cell> part = new ArrayList<>(List.of(start));
        for (int next = 0; next < part.size(); next++) {
            around(part.get(next), (x, y, z) -> {
                Cell cell = left.remove(RecordedChunks.cellKey(x, y, z));
                if (cell != null) {
                    part.add(cell);
                }
            });
        }
        return part;
    }

    private static long chunkOf(Cell cell) {
        return RecordedChunks.chunkKey(cell.x() >> 4, cell.z() >> 4);
    }

    /** Loads chunks and keeps them loaded until the structure is placed. */
    @FunctionalInterface
    public interface Chunks {
        CompletableFuture<?> load(int chunkX, int chunkZ);
    }

    @FunctionalInterface
    interface CellVisitor {
        void visit(int x, int y, int z);
    }

    @FunctionalInterface
    interface CellTest {
        boolean passes(int x, int y, int z);
    }

    /**
     * A part of another object that falls when the one it is noted at goes.
     *
     * @param feet      its wood that has no object under it; one on solid ground, such as a floating island, holds the part
     * @param takesRest whether the rest of the object goes too when there is wood in the part
     */
    private record Hanging(String owner, List<Cell> cells, List<Cell> feet, boolean takesRest) {
    }

    private static final class Recorded {
        private final List<Cell> touched = new ArrayList<>();
        private final LongOpenHashSet from = new LongOpenHashSet();
        private final LongOpenHashSet chunks = new LongOpenHashSet();
        private final List<Cell> blocks = new ArrayList<>();
        private final List<Hanging> hanging = new ArrayList<>();
        /** The parts that do not stand on the land. */
        private @Nullable List<List<Cell>> loose;
        /** The wood of the parts that do. */
        private final List<RecordedLimbs> limbs = new ArrayList<>();

        private void split(WoodMaterials materials, Predicate<Cell> onLand) {
            if (loose != null) {
                return;
            }
            loose = new ArrayList<>();
            Long2ObjectOpenHashMap<Cell> left = new Long2ObjectOpenHashMap<>();
            blocks.forEach(cell -> left.put(RecordedChunks.cellKey(cell.x(), cell.y(), cell.z()), cell));
            for (Cell start : blocks) {
                if (left.remove(RecordedChunks.cellKey(start.x(), start.y(), start.z())) == null) {
                    continue;
                }
                List<Cell> part = flood(start, left);
                if (!RecordedLimbs.stands(part, materials, onLand)) {
                    loose.add(part);
                    continue;
                }
                RecordedLimbs joined = RecordedLimbs.of(part, materials, onLand);
                if (joined != null) {
                    limbs.add(joined);
                }
            }
        }
    }
}
