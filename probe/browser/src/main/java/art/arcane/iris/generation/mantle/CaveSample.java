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

import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.field.HeightBand;
import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.volmlib.util.matter.MatterCavern;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** One cave on its own under flat ground, carved as the engine carves it. */
public final class CaveSample {
    private static final int COLUMNS = 256;
    private static final MatterCavern PILLAR = new MatterCavern(false, "", (byte) 0);

    private final CaveWorld world;
    private final CaveDesign design;
    private final List<String> biomes;
    private final int pillarBiome;
    private final int[] surface = new int[COLUMNS];

    /**
     * @param seed   the seed of the world
     * @param offset moves a shape to another seed
     * @param ground world Y of the ground
     */
    public CaveSample(IrisDimension dimension, IrisCave cave, long seed, long offset, int ground, NoiseRuntime runtime) {
        int bottom = dimension.getMinHeight();
        world = CaveWorld.of(runtime, new SeedManager(seed).getCarve(), bottom, dimension.getMaxHeight() - bottom, dimension,
                (int x, int z) -> ground - bottom);
        design = CaveDesign.of(world, cave, offset);
        biomes = new ArrayList<>(cave.biomes());
        pillarBiome = labelOf(design.pillarBiome());
        Arrays.fill(surface, ground - bottom);
    }

    /** The seed that the cave rolls from. */
    public long seed() {
        return design.seed();
    }

    /** The biomes that a cell of {@link View#cells} names by their place from 1. */
    public List<String> biomes() {
        return biomes;
    }

    /** Whether its views have a density, as those of noise do. */
    public boolean hasDensity() {
        return design.hasDensity();
    }

    public View view(Box box) {
        return new View(box);
    }

    private int labelOf(String biome) {
        return biome == null ? 0 : biomes.indexOf(biome) + 1;
    }

    /** Blocks of the world whose columns are {@code step} apart. They are listed by their height, then by z, then by x. */
    public record Box(int x, int y, int z, int width, int height, int depth, int step) {
        public Box {
            if (Math.min(Math.min(width, height), Math.min(depth, step)) < 1) {
                throw new IllegalArgumentException("The box has no blocks");
            }
        }
    }

    /** A box of blocks. Its pieces are carved in any order and on any thread, then it can be read. */
    public final class View {
        private final Box box;
        private final HeightBand band;
        private final int firstX;
        private final int firstZ;
        private final int wide;
        private final int deep;
        private final Map<Long, Chunk> chunks = new ConcurrentHashMap<>();

        private View(Box box) {
            this.box = box;
            int low = box.y - world.bottom();
            int high = low + box.height - 1;
            band = design.hasFluid() ? new HeightBand(low - 2, high + 1) : new HeightBand(low, high);
            firstX = box.x >> 4;
            firstZ = box.z >> 4;
            wide = (box.x + (box.width - 1) * box.step >> 4) - firstX + 1;
            deep = (box.z + (box.depth - 1) * box.step >> 4) - firstZ + 1;
        }

        public int pieces() {
            return wide * deep;
        }

        public void carve(int piece) {
            chunk(firstX + piece % wide, firstZ + piece / wide);
        }

        /** For every block the ordinal of its {@link CavePreview.Cell}, plus 16 times the place of its biome. */
        public byte[] cells() {
            byte[] cells = new byte[box.width * box.height * box.depth];
            NamedCaveFluid.Terrain terrain = (int x, int y, int z) -> chunk(x >> 4, z >> 4).cell(x & 15, y, z & 15);
            int at = 0;
            for (int layer = 0; layer < box.height; layer++) {
                int y = box.y + layer - world.bottom();
                for (int row = 0; row < box.depth; row++) {
                    int z = box.z + row * box.step;
                    Chunk chunk = null;
                    for (int column = 0; column < box.width; column++, at++) {
                        int x = box.x + column * box.step;
                        if (chunk == null || chunk.x != x >> 4) {
                            chunk = chunk(x >> 4, z >> 4);
                        }
                        MatterCavern cell = chunk.cell(x & 15, y, z & 15);
                        if (cell == PILLAR) {
                            cells[at] = (byte) (CavePreview.Cell.PILLAR.ordinal() | pillarBiome << 4);
                        } else if (cell != null) {
                            cells[at] = (byte) (CavePreview.Cell.of(cell, x, y, z, terrain).ordinal() | labelOf(cell.getCustomBiome()) << 4);
                        }
                    }
                }
            }
            return cells;
        }

        /** The density of the noise in one layer. */
        public double[] density(int layer) {
            double[] values = new double[box.width * box.depth];
            int y = box.y + layer - world.bottom();
            CaveCarveScratch scratch = CaveCarveScratch.borrow();
            try {
                for (int index = 0; index < values.length; index++) {
                    values[index] = design.density(scratch, box.x + index % box.width * box.step, y, box.z + index / box.width * box.step);
                }
            } finally {
                scratch.release();
            }
            return values;
        }

        private Chunk chunk(int x, int z) {
            Chunk chunk = carved(x, z);
            if (box.step == 1 && box.height > 1 && isShown(x, z)) {
                chunk.openLooseRock();
            }
            return chunk;
        }

        private Chunk carved(int x, int z) {
            return chunks.computeIfAbsent((long) x << 32 | z & 0xFFFFFFFFL, (Long key) -> new Chunk(this, x, z));
        }

        /** 1 for the columns of a chunk that have to be carved. */
        private double[] weights(int x, int z) {
            double[] weights = new double[COLUMNS];
            for (int index = 0; index < COLUMNS; index++) {
                boolean shown = Math.floorMod((x << 4 | index >> 4) - box.x, box.step) == 0
                        && Math.floorMod((z << 4 | index & 15) - box.z, box.step) == 0;
                // Whether fluid stays depends on the blocks around it.
                weights[index] = shown || design.hasFluid() ? 1D : 0D;
            }
            return weights;
        }

        private boolean isShown(int x, int z) {
            return x >= firstX && x < firstX + wide && z >= firstZ && z < firstZ + deep;
        }
    }

    private final class Chunk implements CaveCellSink {
        private final View view;
        private final int x;
        private final int z;
        private final int low;
        private final int high;
        private final MatterCavern[] cells;
        private boolean isSwept;

        private Chunk(View view, int x, int z) {
            this.view = view;
            this.x = x;
            this.z = z;
            low = view.band.lowestY();
            high = view.band.highestY();
            cells = new MatterCavern[(high - low + 1) * COLUMNS];
            StandingPillars pillars = new StandingPillars(world.height());
            design.carve(this, x, z, view.weights(x, z), surface, view.band, pillars);
            pillars.forEach((int localX, int y, int localZ) -> {
                if (cell(localX, y, localZ) == null) {
                    set(localX, y, localZ, PILLAR);
                }
            });
        }

        @Override
        public void set(int localX, int y, int localZ, MatterCavern cell) {
            cells[index(localX, y, localZ)] = cell;
        }

        @Override
        public void fill(int localX, int y, int localZ) {
            set(localX, y, localZ, null);
        }

        @Override
        public MatterCavern cell(int localX, int y, int localZ) {
            return y < low || y > high ? null : cells[index(localX, y, localZ)];
        }

        private int index(int localX, int y, int localZ) {
            return (y - low) * COLUMNS | localX << 4 | localZ;
        }

        private synchronized void openLooseRock() {
            if (isSwept) {
                return;
            }
            isSwept = true;
            new LooseRock(high + 1, x << 4, z << 4, new Carved(view)).sweep(
                    (int blockX, int y, int blockZ, MatterCavern cavern) -> set(blockX & 15, y, blockZ & 15, cavern));
        }
    }

    /** Rock that reaches the edge of a view counts as held, since nothing beyond it was carved. */
    private record Carved(View view) implements LooseRock.Terrain {
        @Override
        public int top(int x, int z) {
            return view.isShown(x >> 4, z >> 4) ? view.band.highestY() : -1;
        }

        @Override
        public MatterCavern cavern(int x, int y, int z) {
            return view.isShown(x >> 4, z >> 4) ? view.carved(x >> 4, z >> 4).cell(x & 15, y, z & 15) : null;
        }

        @Override
        public int carvedFrom(int x, int y, int z) {
            return next(x, Math.max(y, view.band.lowestY()), z, true);
        }

        @Override
        public int rockFrom(int x, int y, int z) {
            return next(x, y, z, false);
        }

        private int next(int x, int y, int z, boolean open) {
            Chunk chunk = view.carved(x >> 4, z >> 4);
            int next = y;
            while (next <= view.band.highestY() && chunk.isOpen(x & 15, next, z & 15) != open) {
                next++;
            }
            return next;
        }

        @Override
        public boolean owned(int x, int y, int z) {
            return false;
        }
    }
}
