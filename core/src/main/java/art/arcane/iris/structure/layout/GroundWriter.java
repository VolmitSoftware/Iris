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

import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.ObjectBuilder;
import art.arcane.iris.generation.procedural.ProceduralBlocks;
import art.arcane.iris.generation.procedural.built.BlockForms;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.layout.GroundColumn.Kind;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;

/**
 * Writes ground works: every shaped column ends at exactly its planned height. Water standing over a column is never
 * emptied, and a cave that opens under one is filled down to its floor.
 */
public final class GroundWriter {
    /** How many layers of a biome's soil move with its surface. */
    private static final int SOIL_LAYERS = 4;
    /** How deep under the land a biome shows its rock, which holds a high fill. */
    private static final int ROCK_DEPTH = 12;
    private static final int MAX_HOLE_FILL = 64;
    private static final int MAX_FACE = 48;
    private static final int MAX_FENCE_STEP = 3;
    private static final long AGE_SALT = 653L;
    private static final double MOSS_HEIGHT = 6D;
    private static final int MOSS_PATCH = 3;
    private static final double CRACKED = 0.4D;
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};

    private final GroundWorks works;
    private final LayoutTerrain terrain;
    private final GroundSpace space;
    private final ObjectBuilder blocks;
    private final long seed;
    private final LayoutNoise age;

    private GroundWriter(IrisData data, GroundWorks works, LayoutTerrain terrain, GroundSpace space, long seed) {
        this.works = works;
        this.terrain = terrain;
        this.space = space;
        this.blocks = new ObjectBuilder(data);
        this.seed = seed;
        this.age = new LayoutNoise(seed + AGE_SALT);
    }

    /** @param seed seeds the palettes' noise; the same for every site of a world keeps their noise cached */
    public static void write(IrisData data, GroundWorks works, LayoutTerrain terrain, GroundSpace space, long seed) {
        LayoutBounds bounds = works.bounds();
        if (bounds != null) {
            write(data, works, terrain, space, seed, bounds);
        }
    }

    /** Writes only the columns inside the bounds. No column looks at a block of another, so a site may be written in parts. */
    public static void write(IrisData data, GroundWorks works, LayoutTerrain terrain, GroundSpace space, long seed, LayoutBounds part) {
        GroundWriter writer = new GroundWriter(data, works, terrain, space, seed);
        for (int x = part.minX(); x <= part.maxX(); x++) {
            for (int z = part.minZ(); z <= part.maxZ(); z++) {
                writer.write(x, z);
            }
        }
    }

    private void write(int x, int z) {
        GroundColumn column = works.at(x, z);
        if (column != null) {
            shape(x, z, column);
            if (column.fence() != null) {
                fence(x, z, column);
            }
        }
        for (GroundRun run : works.raised(x, z)) {
            raise(x, z, run);
        }
        if (works.isKept(x, z)) {
            space.finish(x, works.keptY(), z, GroundFinish.KEPT);
        }
    }

    private void shape(int x, int z, GroundColumn column) {
        int ground = terrain.ground(x, z);
        int water = terrain.waterSurface(x, z);
        int y = column.y();
        for (int above = Math.max(ground, y) + 1; above <= Math.min(y + column.headroom(), terrain.maxY()); above++) {
            if (above > water) {
                space.clear(x, above, z);
            }
        }
        GroundSurface surface = column.surface();
        if (column.kind() == Kind.DECK && ground < y) {
            put(x, y, z, pick(surface.top() == null ? surface.fill() : surface.top(), x, y, z));
            space.finish(x, y, z, GroundFinish.BARE);
            return;
        }
        boolean moved = y != ground;
        boolean missing = space.isOpen(x, y, z);
        boolean hollow = false;
        for (int depth = 0; depth < LayoutTerrain.ROOF; depth++) {
            hollow |= space.isOpen(x, y - depth, z);
        }
        NativeBlockState[] soil = moved || hollow ? soil(x, ground, z) : null;
        // The terrain smooths its surface with loose slabs that lie one block higher.
        int highest = y < ground || y == ground && !surface.planted() && column.headroom() > 0 ? ground + 1 : ground;
        for (int above = y + 1; above <= highest; above++) {
            if (above > water) {
                space.dig(x, above, z);
            }
        }
        if (soil != null) {
            fill(x, z, y, ground, surface, soil);
        }
        if (surface.top() != null) {
            put(x, y, z, climbing(pick(surface.top(), x, y, z), x, y, z));
        }
        if (surface.fill() != null) {
            face(x, z, y, surface.fill());
        }
        space.finish(x, y, z, !surface.planted() ? GroundFinish.BARE : moved || missing ? GroundFinish.PLANTED : GroundFinish.KEPT);
    }

    /** Stairs turned so that they lead up from the paved column below them, around a corner when there are two; other blocks as they are. */
    private NativeBlockState climbing(NativeBlockState block, int x, int y, int z) {
        if (block == null || ProceduralBlocks.propertyValue(block, "half") == null || ProceduralBlocks.propertyValue(block, "shape") == null) {
            return block;
        }
        BlockFace low = null;
        BlockFace alsoLow = null;
        for (BlockFace side : SIDES) {
            GroundColumn beside = works.at(x + side.stepX(), z + side.stepZ());
            if (beside == null || beside.surface().top() == null || beside.y() != y - 1) {
                continue;
            }
            if (low == null) {
                low = side;
            } else if (side != low.opposite()) {
                alsoLow = side;
            }
        }
        if (low == null) {
            return block;
        }
        NativeBlockState turned = blocks.withPropertyIfAccepted(block, "facing", low.opposite().key());
        return alsoLow == null ? turned
                : blocks.withPropertyIfAccepted(turned, "shape", alsoLow == low.opposite().turned(1) ? "outer_left" : "outer_right");
    }

    /** The biome's soil from the surface down and the rock under it, read before anything is dug. */
    private NativeBlockState[] soil(int x, int ground, int z) {
        NativeBlockState[] soil = new NativeBlockState[SOIL_LAYERS + 1];
        for (int depth = 0; depth < SOIL_LAYERS; depth++) {
            soil[depth] = space.uncarved(x, ground - depth, z);
        }
        soil[SOIL_LAYERS] = firstUnder(x, ground - ROCK_DEPTH, z);
        NativeBlockState below = soil[SOIL_LAYERS - 1] == null ? firstUnder(x, ground - SOIL_LAYERS, z) : null;
        for (int depth = SOIL_LAYERS - 1; depth >= 0; depth--) {
            soil[depth] = soil[depth] == null ? below : soil[depth];
            below = soil[depth];
        }
        soil[SOIL_LAYERS] = soil[SOIL_LAYERS] == null ? soil[SOIL_LAYERS - 1] : soil[SOIL_LAYERS];
        return soil;
    }

    private NativeBlockState firstUnder(int x, int y, int z) {
        NativeBlockState block = null;
        for (int layer = y; block == null && layer > y - MAX_HOLE_FILL && layer >= terrain.minY(); layer--) {
            block = space.uncarved(x, layer, z);
        }
        return block;
    }

    private void fill(int x, int z, int y, int ground, GroundSurface surface, NativeBlockState[] soil) {
        int lowest = Math.max(terrain.minY(), Math.min(ground, y - SOIL_LAYERS + 1));
        for (int layer = y; layer >= lowest; layer--) {
            put(x, layer, z, ground(surface, soil, x, layer, z, y - layer));
        }
        for (int layer = lowest - 1; layer >= Math.max(terrain.minY(), lowest - MAX_HOLE_FILL) && space.isOpen(x, layer, z); layer--) {
            put(x, layer, z, ground(surface, soil, x, layer, z, y - layer));
        }
    }

    private NativeBlockState ground(GroundSurface surface, NativeBlockState[] soil, int x, int y, int z, int depth) {
        NativeBlockState held = depth == 0 ? null : pick(surface.fill(), x, y, z);
        return held == null ? soil[Math.min(depth, SOIL_LAYERS)] : held;
    }

    /** Shows the fill wherever the column stands above a neighbour. */
    private void face(int x, int z, int y, IrisMaterialPalette fill) {
        int lowest = y;
        for (BlockFace side : SIDES) {
            GroundColumn beside = works.at(x + side.stepX(), z + side.stepZ());
            lowest = Math.min(lowest, beside == null || beside.kind() == Kind.DECK
                    ? terrain.ground(x + side.stepX(), z + side.stepZ()) : beside.y());
        }
        for (int layer = y - 1; layer >= Math.max(Math.max(lowest, terrain.minY()), y - MAX_FACE); layer--) {
            put(x, layer, z, pick(fill, x, layer, z));
        }
    }

    private void raise(int x, int z, GroundRun run) {
        for (int y = Math.max(run.from(), terrain.minY()); y <= Math.min(run.to(), terrain.maxY()); y++) {
            NativeBlockState block = pick(run.blocks(), x, y, z);
            if (block != null) {
                NativeBlockState shaped = aged(BlockForms.shaped(blocks, block, run.shape(), run.forms()), x, y, z, run.aged());
                space.put(x, y, z, ProceduralBlocks.hasProperty(shaped, "north") ? connected(shaped, x, y, z, !isFenced(x, y + 1, z)) : shaped);
            }
        }
    }

    /** Cracks a block, or covers it in moss that creeps up from the ground, where its kind has such blocks. */
    private NativeBlockState aged(NativeBlockState block, int x, int y, int z, double aged) {
        if (aged <= 0) {
            return block;
        }
        GroundColumn column = works.at(x, z);
        double low = Math.clamp(1 - (y - (column == null ? terrain.ground(x, z) : column.y())) / MOSS_HEIGHT, 0, 1);
        if (age.smooth(x, y, z, MOSS_PATCH) < aged * (0.2D + 0.5D * low)) {
            return blocks.worn(block, BlockForms.Weathering.MOSSY);
        }
        return age.grain(x, y, z) < aged * CRACKED ? blocks.worn(block, BlockForms.Weathering.CRACKED) : block;
    }

    private void fence(int x, int z, GroundColumn column) {
        int top = fenceTop(x, z, column);
        for (int y = column.y() + 1; y <= Math.min(top, terrain.maxY()); y++) {
            NativeBlockState block = pick(column.fence().blocks(), x, y, z);
            if (block != null) {
                space.put(x, y, z, connected(block, x, y, z, y == top));
            }
        }
    }

    /** A fence on a step down reaches up to the one above it, or the two would not connect. */
    private int fenceTop(int x, int z, GroundColumn column) {
        int top = column.y() + column.fence().height();
        if (!column.fence().joins()) {
            return top;
        }
        for (BlockFace side : SIDES) {
            GroundColumn beside = works.at(x + side.stepX(), z + side.stepZ());
            if (beside != null && beside.fence() != null && beside.fence().joins() && beside.y() + 1 > top) {
                top = Math.max(top, Math.min(beside.y() + 1, column.y() + column.fence().height() + MAX_FENCE_STEP));
            }
        }
        return top;
    }

    private NativeBlockState connected(NativeBlockState block, int x, int y, int z, boolean top) {
        NativeBlockState connected = block;
        boolean[] sides = new boolean[SIDES.length];
        for (int side = 0; side < SIDES.length; side++) {
            sides[side] = isFenced(x + SIDES[side].stepX(), y, z + SIDES[side].stepZ());
            String property = SIDES[side].key();
            String open = ProceduralBlocks.propertyValue(block, property);
            if (!sides[side] || open == null) {
                continue;
            }
            boolean covered = !top && isFenced(x + SIDES[side].stepX(), y + 1, z + SIDES[side].stepZ());
            connected = blocks.withPropertyIfAccepted(connected, property, !"none".equals(open) ? "true" : covered ? "tall" : "low");
        }
        boolean straight = sides[0] && sides[2] && !sides[1] && !sides[3] || sides[1] && sides[3] && !sides[0] && !sides[2];
        return ProceduralBlocks.propertyValue(block, "up") == null ? connected
                : blocks.withPropertyIfAccepted(connected, "up", Boolean.toString(!straight));
    }

    private boolean isFenced(int x, int y, int z) {
        for (GroundRun run : works.raised(x, z)) {
            if (run.covers(y)) {
                return true;
            }
        }
        GroundColumn column = works.at(x, z);
        return column != null && column.fence() != null && column.fence().joins() && y > column.y() && y <= fenceTop(x, z, column);
    }

    private NativeBlockState pick(IrisMaterialPalette palette, int x, int y, int z) {
        return palette == null ? null : blocks.pick(palette, seed, x, y, z);
    }

    private void put(int x, int y, int z, NativeBlockState block) {
        if (block != null && y >= terrain.minY() && y <= terrain.maxY()) {
            space.put(x, y, z, block);
        }
    }
}
