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

package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Land a site is built into, block by block, and walked through the way a player would without jumping: half a block up
 * or down at a time, over stairs, slabs and ladders, through doors, with two blocks of head room.
 */
final class DugWorld implements GroundSpace {
    private static final int HEAD = 4;

    /** Where caves are, and what stands in them. */
    interface Caves {
        /** Null for rock, empty for air, or a fluid. */
        String at(int x, int y, int z);
    }

    /** A place to stand, its height in half blocks. */
    record Spot(int x, int height, int z) {
    }

    /** What was written, by packed position; empty for air. */
    final Long2ObjectOpenHashMap<String> written = new Long2ObjectOpenHashMap<>();
    /** The positions the site emptied, some of them filled again. */
    final LongOpenHashSet dug = new LongOpenHashSet();
    private final Map<NativeBlockState, String> names = new IdentityHashMap<>();
    private final LayoutTerrain land;
    private final Caves caves;
    private int margin = 2;
    private LayoutBounds around;

    DugWorld(LayoutTerrain land, Caves caves) {
        this.land = land;
        this.caves = caves;
    }

    static DugWorld solid(LayoutTerrain land) {
        return new DugWorld(land, (x, y, z) -> null);
    }

    /** How far around the site one may walk. */
    DugWorld walkedAround(int columns) {
        margin = columns;
        return this;
    }

    DugWorld build(IrisData data, String key, LayoutPlan plan) {
        around = plan.bounds().grown(margin);
        PieceBaker.BakedSite site = PieceBaker.bake(new SiteObjects(data), key, plan);
        GroundWriter.write(data, site.ground(), land, this, 1);
        writePieces(site, null);
        site.caves().apply(this);
        return this;
    }

    /** Builds the site the way chunks generate, each its own part and in any order. */
    DugWorld buildByChunk(IrisData data, String key, LayoutPlan plan, Random order) {
        around = plan.bounds().grown(margin);
        PieceBaker.BakedSite site = PieceBaker.bake(new SiteObjects(data), key, plan);
        CaveWorks.Meeting meeting = new CaveWorks.Meeting(site.caves());
        DugWorld untouched = new DugWorld(land, caves);
        List<LayoutBounds> parts = new ArrayList<>();
        LayoutBounds built = plan.built();
        for (int chunkX = built.minX() >> 4; chunkX <= built.maxX() >> 4; chunkX++) {
            for (int chunkZ = built.minZ() >> 4; chunkZ <= built.maxZ() >> 4; chunkZ++) {
                parts.add(new LayoutBounds(chunkX << 4, chunkZ << 4, chunkX << 4 | 15, chunkZ << 4 | 15));
            }
        }
        Collections.shuffle(parts, order);
        for (LayoutBounds part : parts) {
            GroundWriter.write(data, site.ground(), land, this, 1, part);
            writePieces(site, part);
            site.caves().apply(this, meeting, untouched, part);
        }
        return this;
    }

    /** @param part null for all of them */
    private void writePieces(PieceBaker.BakedSite site, LayoutBounds part) {
        for (PlacedStructurePiece piece : site.pieces()) {
            if (piece.getObject().getDetails() != null) {
                piece.getObject().getDetails().cleared().stream().map(cell -> at(piece, cell)).filter(at -> isIn(part, at))
                        .forEach(at -> dig(at.getBlockX(), at.getBlockY(), at.getBlockZ()));
            }
            for (Map.Entry<IrisBlockVector, NativeBlockState> block : piece.getObject().getBlocks()) {
                IrisBlockVector at = at(piece, block.getKey());
                if (isIn(part, at)) {
                    put(at.getBlockX(), at.getBlockY(), at.getBlockZ(), block.getValue());
                }
            }
        }
    }

    private static boolean isIn(LayoutBounds part, IrisBlockVector at) {
        return part == null || part.contains(at.getBlockX(), at.getBlockZ());
    }

    private static IrisBlockVector at(PlacedStructurePiece piece, IrisBlockVector cell) {
        IrisBlockVector turned = piece.getRotation().rotate(cell.clone());
        return new IrisBlockVector(piece.getX() + turned.getBlockX(), piece.getY() + turned.getBlockY(), piece.getZ() + turned.getBlockZ());
    }

    static long key(int x, int y, int z) {
        return (long) (x & 0x3FFFFFF) << 38 | (long) (z & 0x3FFFFFF) << 12 | y & 0xFFF;
    }

    static int x(long key) {
        return (int) (key >> 38);
    }

    static int y(long key) {
        return (int) (key << 52 >> 52);
    }

    static int z(long key) {
        return (int) (key << 26 >> 38);
    }

    /** The block, as its key; empty for air. */
    String block(int x, int y, int z) {
        String state = written.get(key(x, y, z));
        return state == null ? natural(x, y, z) : state;
    }

    String material(int x, int y, int z) {
        String state = block(x, y, z);
        int bracket = state.indexOf('[');
        return (bracket < 0 ? state : state.substring(0, bracket)).replace("minecraft:", "");
    }

    /** Whether the site emptied the position. */
    boolean isDug(int x, int y, int z) {
        return dug.contains(key(x, y, z));
    }

    private String natural(int x, int y, int z) {
        if (y > land.ground(x, z)) {
            return land.isWater(x, z) && y <= land.waterSurface(x, z) ? "minecraft:water" : "";
        }
        String cave = caves.at(x, y, z);
        return cave == null ? "minecraft:stone" : cave;
    }

    @Override
    public NativeBlockState terrain(int x, int y, int z) {
        return y > land.ground(x, z) || isOpen(x, y, z) ? null : B.getState("minecraft:stone");
    }

    @Override
    public boolean isOpen(int x, int y, int z) {
        return !written.containsKey(key(x, y, z)) && y <= land.ground(x, z) && caves.at(x, y, z) != null;
    }

    @Override
    public boolean isFlooded(int x, int y, int z) {
        return isOpen(x, y, z) && !caves.at(x, y, z).isEmpty();
    }

    @Override
    public void put(int x, int y, int z, NativeBlockState block) {
        written.put(key(x, y, z), names.computeIfAbsent(block, state -> state.isAir() ? "" : state.key()));
    }

    @Override
    public void dig(int x, int y, int z) {
        written.put(key(x, y, z), "");
        dug.add(key(x, y, z));
    }

    @Override
    public void clear(int x, int y, int z) {
        written.remove(key(x, y, z));
    }

    /** Everywhere one gets to from a column's surface. */
    Set<Spot> walk(int x, int z) {
        return walk(List.of(new Spot(x, 2 * (land.ground(x, z) + 1), z), new Spot(x, 2 * (land.ground(x, z) + 2), z), new Spot(x, 2 * land.ground(x, z), z)));
    }

    Set<Spot> walk(List<Spot> starts) {
        Set<Spot> reached = new HashSet<>();
        ArrayDeque<Spot> open = new ArrayDeque<>();
        starts.stream().filter(spot -> isStandable(spot.x, spot.height, spot.z)).forEach(open::add);
        reached.addAll(open);
        while (!open.isEmpty()) {
            Spot at = open.poll();
            boolean ladder = isLadder(at);
            for (int step = -2; step <= 2; step++) {
                Spot other = new Spot(at.x, at.height + step, at.z);
                if (step != 0 && (ladder || isLadder(other) || isStair(at.x, at.height, at.z) && Math.abs(step) == 1)
                        && isStandable(other.x, other.height, other.z) && reached.add(other)) {
                    open.add(other);
                }
            }
            for (BlockFace side : DungeonFloor.SIDES) {
                for (int step = -1; step <= 1; step++) {
                    Spot next = new Spot(at.x + side.stepX(), at.height + step, at.z + side.stepZ());
                    if (!reached.contains(next) && around.contains(next.x, next.z) && isStandable(next.x, next.height, next.z)) {
                        reached.add(next);
                        open.add(next);
                    }
                }
            }
        }
        return reached;
    }

    /** Whether one can stand with one's feet at the height, in half blocks. */
    boolean isStandable(int x, int height, int z) {
        for (int half = height; half < height + HEAD; half++) {
            boolean step = half == height && isStair(x, height, z) && Math.floorMod(height, 2) == 1;
            if (!step && isBlocked(x, half, z)) {
                return false;
            }
        }
        return isBlocked(x, height - 1, z) || isLadder(new Spot(x, height, z));
    }

    /** Whether the foot stands on the low half of a stair block. */
    private boolean isStair(int x, int height, int z) {
        String state = block(x, Math.floorDiv(height - 1, 2), z);
        return state.contains("_stairs") && state.contains("half=bottom");
    }

    private boolean isLadder(Spot spot) {
        int y = Math.floorDiv(spot.height, 2);
        return material(spot.x, y, spot.z).equals("ladder") || material(spot.x, y - 1, spot.z).equals("ladder");
    }

    private boolean isBlocked(int x, int half, int z) {
        String state = block(x, Math.floorDiv(half, 2), z);
        if (state.isEmpty() || state.startsWith("minecraft:water") || state.startsWith("minecraft:lava")) {
            return false;
        }
        String name = material(x, Math.floorDiv(half, 2), z);
        if (name.endsWith("_door") || name.endsWith("_gate") || name.endsWith("carpet") || name.endsWith("torch") || name.endsWith("ladder") || name.endsWith("rail")
                || name.endsWith("cobweb") || name.endsWith("lichen") || name.endsWith("moss")) {
            return false;
        }
        if (name.endsWith("_slab") && !state.contains("double")) {
            return Math.floorMod(half, 2) == (state.contains("type=top") ? 1 : 0);
        }
        return true;
    }
}
