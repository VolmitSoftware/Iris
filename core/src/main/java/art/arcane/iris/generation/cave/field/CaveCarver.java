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

package art.arcane.iris.generation.cave.field;

import art.arcane.iris.generation.cave.CaveDepth;
import art.arcane.iris.generation.cave.CaveValue;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.field.CaveLimits.Columns;
import art.arcane.iris.generation.hydrology.underground.WaterCaveCorridor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * One cave of a pack, ready to carve chunks of one world: its shapes with their noise built for the world's seed, and
 * the heights it may carve at. Heights count from the dimension's bottom. Safe to use from several threads at once.
 */
public final class CaveCarver {
    /** Caves stay this far above the dimension's bottom, clear of the bedrock floor. */
    private static final int ROCK_KEPT_ABOVE_BOTTOM_BLOCKS = 5;
    private static final int SEED_MIX_PER_CAVE_KEY = 31;

    private final List<LatticeShape> shapes = new ArrayList<>();
    private final int worldBottomY;
    private final int worldHeight;
    private final CaveWallRelief wallRelief;
    private final ValueField depthMin;
    private final ValueField depthMax;
    private final ValueField fade;
    private final ValueField surfaceClearance;
    private final ValueField ceilingFade;
    private final boolean opensToSurface;
    private final double[] fixedFade;
    private final double[] fixedCeilingFade;
    /** The depth range of every column where neither end varies, null otherwise. Shared by all chunks, so never written to. */
    private final int[] fixedDepthMinY;
    private final int[] fixedDepthMaxY;

    /**
     * @param seed          the seed of this cave in this world; two caves with the same settings and seed carve the same
     * @param worldBottomY  world Y of the dimension's lowest block
     * @param worldHeight   the dimension's height in blocks
     */
    public CaveCarver(IrisCave cave, NoiseFactory noise, long seed, int worldBottomY, int worldHeight) {
        this(cave, noise, seed, worldBottomY, worldHeight, false);
    }

    public CaveCarver(IrisCave cave, NoiseFactory noise, long seed, int worldBottomY, int worldHeight, boolean varyWalls) {
        CaveNoise caveNoise = new CaveNoise(noise, seed);
        this.worldBottomY = worldBottomY;
        this.worldHeight = worldHeight;
        this.wallRelief = varyWalls ? new CaveWallRelief(seed) : null;
        CaveDepth depth = cave.depth().orElse(null);
        this.depthMin = depth == null ? ValueField.constant(worldBottomY) : caveValue(depth.min(), caveNoise, "depth.min");
        this.depthMax = depth == null ? ValueField.constant(worldBottomY + worldHeight - 1) : caveValue(depth.max(), caveNoise, "depth.max");
        this.fade = caveValue(cave.fade(), caveNoise, "fade");
        this.surfaceClearance = caveValue(cave.surfaceClearance(), caveNoise, "surfaceClearance");
        this.ceilingFade = caveValue(cave.ceilingFade(), caveNoise, "ceilingFade");
        this.opensToSurface = cave.opensToSurface();
        this.fixedFade = fixedBlocks(fade);
        this.fixedCeilingFade = fixedBlocks(ceilingFade);
        boolean depthVaries = depthMin.varies() || depthMax.varies();
        this.fixedDepthMinY = depthVaries ? null : everywhere(depthMinYAt(0D, 0D));
        this.fixedDepthMaxY = depthVaries ? null : everywhere(depthMaxYAt(0D, 0D));
        cave.tunnel().ifPresent(tunnel -> shapes.add(new TunnelShape(caveNoise, tunnel)));
        cave.cavern().ifPresent(cavern -> shapes.add(new CavernShape(caveNoise, cavern, new DepthHeights())));
    }

    private static ValueField caveValue(CaveValue value, CaveNoise caveNoise, String name) {
        return ValueField.inColumns(value, caveNoise, name, IrisCave.VALUE_CHANGE_BLOCKS);
    }

    /** The seed the cave filed under {@code caveKey} carves with in a world whose carve seed is {@code carveSeed}. */
    public static long seedOf(long carveSeed, String caveKey) {
        return carveSeed + (SEED_MIX_PER_CAVE_KEY * (long) caveKey.hashCode());
    }

    /**
     * What a chunk's columns allow the cave, indexed as {@code (localX << 4) | localZ}.
     *
     * @param surfaceY     the height of the surface in each column
     * @param weight       how much each column lists this cave, from 0 to 1
     * @param sealed       columns whose surface the cave must not cut through, even if it opens to the surface
     * @param topLimitY    the highest height the cave may carve in each column, where something else caps it, such as the
     *                     ceiling of a cave pool; the cave closes under the cap like it does under the rock it keeps. Null for no caps
     * @param corridor     the rock that water caves nearby keep around their water
     */
    public record ChunkColumns(int[] surfaceY, double[] weight, boolean[] sealed, int[] topLimitY, int[] bandFloorY, int[] bandRoofY,
                               WaterCaveCorridor corridor) {
        public ChunkColumns(int[] surfaceY, double[] weight, boolean[] sealed, int[] topLimitY) {
            this(surfaceY, weight, sealed, topLimitY, null, null, WaterCaveCorridor.NONE);
        }
    }

    /**
     * Carves the chunk whose first block is {@code originX}, {@code originZ}. Columns are indexed as
     * {@code (localX << 4) | localZ}.
     *
     * @param surfaceY     the height of the surface in each column
     * @param columnWeight how much each column lists this cave, from 0 to 1
     * @param sealed       columns whose surface the cave must not cut through, even if it opens to the surface
     */
    public void carve(int originX, int originZ, int[] surfaceY, double[] columnWeight, boolean[] sealed, CarveSink sink) {
        carve(originX, originZ, new ChunkColumns(surfaceY, columnWeight, sealed, null), HeightBand.UNLIMITED, sink);
    }

    /** {@link #carve} within {@code band}, with the caps and seals of {@code columns}. */
    public void carve(int originX, int originZ, ChunkColumns columns, HeightBand band, CarveSink sink) {
        prepare(originX, originZ, columns, band, false).carve(sink);
    }

    @FunctionalInterface
    public interface Plan {
        Plan EMPTY = sink -> {};
        void carve(CarveSink sink);
    }

    /** Capture only the selected caves and their actual height ranges. No block writes occur here. */
    public Plan prepare(int originX, int originZ, ChunkColumns columns, HeightBand band, boolean ahead) {
        if (shapes.isEmpty() || !mayReach(band)) return Plan.EMPTY;
        CaveLimits limits = limitsOf(originX, originZ, columns, band);
        if (limits.carvesNothing()) return Plan.EMPTY;
        int readsBelow = 0;
        for (LatticeShape shape : shapes) {
            readsBelow = Math.max(readsBelow, shape.readsBelow());
        }
        ChunkLattice lattice = ChunkLattice.covering(originX, originZ, limits.lowestY() - readsBelow, limits.highestY());
        TunnelProgram.Masks[][] prepared = ahead ? new TunnelProgram.Masks[shapes.size()][] : null;
        if (ahead) {
            for (int i = 0; i < shapes.size(); i++) {
                prepared[i] = shapes.get(i).prepareBands(lattice, limits);
            }
        }
        return sink -> {
            for (int i = 0; i < shapes.size(); i++) {
                shapes.get(i).carvePrepared(lattice, limits, sink, prepared == null ? null : prepared[i]);
            }
        };
    }

    /** Whether the depth range may meet the band. A range that varies has to be read column by column first. */
    private boolean mayReach(HeightBand band) {
        return fixedDepthMinY == null || (fixedDepthMinY[0] <= band.highestY() && fixedDepthMaxY[0] >= band.lowestY());
    }

    private CaveLimits limitsOf(int originX, int originZ, ChunkColumns chunk, HeightBand band) {
        int[] depthMinY = fixedDepthMinY;
        int[] depthMaxY = fixedDepthMaxY;
        if (depthMinY == null) {
            depthMinY = new int[CaveLimits.CHUNK_COLUMNS];
            depthMaxY = new int[CaveLimits.CHUNK_COLUMNS];
            for (int column = 0; column < CaveLimits.CHUNK_COLUMNS; column++) {
                double x = originX + (column >> 4);
                double z = originZ + (column & 15);
                double a = depthMin.at(x, z);
                double b = depthMax.at(x, z);
                depthMinY[column] = lowest(a, b);
                depthMaxY[column] = highest(a, b);
            }
        }
        Columns columns = new Columns(raisedTo(chunk.bandFloorY(), depthMinY), loweredTo(chunk.bandRoofY(), depthMaxY),
                blocks(fade, fixedFade, originX, originZ), new int[CaveLimits.CHUNK_COLUMNS], new boolean[CaveLimits.CHUNK_COLUMNS],
                blocks(ceilingFade, fixedCeilingFade, originX, originZ), chunk.weight());
        int constantClearance = surfaceClearance.varies() ? 0 : surfaceClearanceAt(originX, originZ);
        for (int column = 0; column < CaveLimits.CHUNK_COLUMNS; column++) {
            int clearance = surfaceClearance.varies()
                    ? surfaceClearanceAt(originX + (column >> 4), originZ + (column & 15)) : constantClearance;
            boolean opens = opensToSurface && !chunk.sealed()[column];
            int topY = opens ? chunk.surfaceY()[column] : chunk.surfaceY()[column] - clearance;
            if (chunk.topLimitY() != null && chunk.topLimitY()[column] < topY) {
                topY = chunk.topLimitY()[column];
                opens = false;
            }
            columns.opensToSurface()[column] = opens;
            columns.topY()[column] = topY;
        }
        return new CaveLimits(columns, band, wallRelief, chunk.corridor(), originX, originZ);
    }

    /** Copies the fixed heights before the first change; heights read for this chunk change in place. */
    private int[] raisedTo(int[] floorY, int[] heights) {
        if (floorY == null) return heights;
        int[] raised = heights;
        for (int column = 0; column < CaveLimits.CHUNK_COLUMNS; column++) {
            if (floorY[column] <= raised[column]) continue;
            if (raised == fixedDepthMinY) raised = fixedDepthMinY.clone();
            raised[column] = floorY[column];
        }
        return raised;
    }

    /** {@link #raisedTo} for the upper end. */
    private int[] loweredTo(int[] roofY, int[] heights) {
        if (roofY == null) return heights;
        int[] lowered = heights;
        for (int column = 0; column < CaveLimits.CHUNK_COLUMNS; column++) {
            if (roofY[column] >= lowered[column]) continue;
            if (lowered == fixedDepthMaxY) lowered = fixedDepthMaxY.clone();
            lowered[column] = roofY[column];
        }
        return lowered;
    }

    private static int[] everywhere(int height) {
        int[] heights = new int[CaveLimits.CHUNK_COLUMNS];
        Arrays.fill(heights, height);
        return heights;
    }

    // Limits only read these arrays. Constant fades can serve every band and chunk of this cave.
    private static double[] fixedBlocks(ValueField value) {
        if (value.varies()) return null;
        double[] blocks = new double[CaveLimits.CHUNK_COLUMNS];
        Arrays.fill(blocks, Math.max(0D, value.min()));
        return blocks;
    }

    private static double[] blocks(ValueField value, double[] fixed, int originX, int originZ) {
        if (fixed != null) return fixed;
        double[] blocks = new double[CaveLimits.CHUNK_COLUMNS];
        for (int column = 0; column < CaveLimits.CHUNK_COLUMNS; column++) {
            blocks[column] = Math.max(0D, value.at(originX + (column >> 4), originZ + (column & 15)));
        }
        return blocks;
    }

    private final class DepthHeights implements PillarStands.Heights {
        @Override
        public int lowest(double x, double z) {
            return depthMinYAt(x, z);
        }

        @Override
        public int highest(double x, double z) {
            return depthMaxYAt(x, z);
        }

        @Override
        public double openness(double x, int y, double z) {
            int fromEnd = Math.min(y - depthMinYAt(x, z), depthMaxYAt(x, z) - y);
            return fromEnd < 0 ? 0D : CaveLimits.easeIn(fromEnd, Math.max(0D, fade.at(x, z)));
        }
    }

    private int depthMinYAt(double x, double z) {
        return lowest(depthMin.at(x, z), depthMax.at(x, z));
    }

    private int lowest(double a, double b) {
        double lowest = Math.min(a, b);
        return Math.max(ROCK_KEPT_ABOVE_BOTTOM_BLOCKS, (int) Math.floor(lowest) - worldBottomY);
    }

    private int depthMaxYAt(double x, double z) {
        return highest(depthMin.at(x, z), depthMax.at(x, z));
    }

    private int highest(double a, double b) {
        double highest = Math.max(a, b);
        return Math.min(worldHeight - 1, (int) Math.ceil(highest) - worldBottomY);
    }

    public int surfaceClearanceAt(double x, double z) {
        return (int) Math.round(Math.max(0D, surfaceClearance.at(x, z)));
    }
}
