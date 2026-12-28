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

package art.arcane.iris.probe.browser;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.datapack.pack.DatapackException;
import art.arcane.iris.generation.datapack.terrain.ColumnMove;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.datapack.terrain.LandGenerator;
import art.arcane.iris.generation.land.Land;
import art.arcane.iris.generation.land.LandRegions;
import art.arcane.iris.generation.land.LandRuntime;
import art.arcane.iris.generation.land.LandSource;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.runtime.BaseGround;
import art.arcane.iris.generation.terrain.IrisRegion;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleBinaryOperator;

/** The land of other dimensions in a preview world, before surface rules and carvers. Several threads may ask. */
final class WorldLand {
    private static final int SIDE = 16;
    private static final int MOST_SQUARES = 4096;
    /** With more blocks between two cells a map leaves out how the ground bends at the border of the land. */
    static final int NEAR = 4;

    private final WorldFiles files;
    private final LandRegions regions;
    private final BaseGround ground;
    /** The dimensions alone. They stay when the ground of Iris changes. */
    private final LandRuntime dimensions;
    private final LandRuntime runtime;
    private final int bottom;
    private final Map<IrisRegion, Land> lands = new IdentityHashMap<>();
    private final Map<Place, Square> squares;
    private final List<Deque<LandGenerator>> idle = new ArrayList<>();

    /** @param former the land before a file changed, or null; what the change left as it was is kept */
    WorldLand(WorldFiles files, long seed, LandRegions regions, BaseGround ground, WorldLand former) {
        this.files = files;
        this.regions = regions;
        this.ground = ground;
        bottom = files.dimension().getMinHeight();
        boolean same = former != null && former.regions == regions && former.files.sameLand(files);
        dimensions = same ? former.dimensions : dimensions(seed);
        runtime = runtime(seed, (x, z) -> ground.height(x, z) + bottom, files::land, dimensions);
        squares = same ? former.squares : new LinkedHashMap<>(16, 0.75F, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Place, Square> eldest) {
                return size() > MOST_SQUARES;
            }
        };
        for (Land land : runtime.lands()) {
            idle.add(new ArrayDeque<>());
            for (IrisRegion region : regions.regions()) {
                if (region.getLand().getDimension().equals(land.dimension())) {
                    lands.put(region, land);
                }
            }
        }
    }

    /** Reads one dimension after the other, so a problem is that of the last. */
    private LandRuntime dimensions(long seed) {
        String[] last = new String[1];
        try {
            return runtime(seed, (x, z) -> 0D, dimension -> files.land(last[0] = dimension), null);
        } catch (DatapackException | IllegalStateException problem) {
            throw files.landPlace(last[0]).problem(problem.getMessage());
        }
    }

    private LandRuntime runtime(long seed, DoubleBinaryOperator height, LandSource source, LandRuntime shared) {
        return LandRuntime.create(new LandRuntime.Options(files.dimension(), seed, regions, height, MemoryBudget.get(), source, shared));
    }

    boolean isOf(LandRegions regions, BaseGround ground, WorldFiles files) {
        return this.regions == regions && this.ground == ground && this.files.sameLand(files);
    }

    /** One for each biome of the lands. */
    List<IrisBiome> biomes() {
        List<IrisBiome> biomes = new ArrayList<>();
        for (Land land : runtime.lands()) {
            for (int number = 0; number < land.source().biomes().size(); number++) {
                biomes.add(runtime.biomes().of(land, number));
            }
        }
        return biomes;
    }

    /** What {@link UsualGround#at} says about a column, nothing in one of Iris. */
    List<String> ground(int x, int z) {
        IrisRegion region = regions.at(x, z);
        if (region == null) {
            return List.of();
        }
        Land land = lands.get(region);
        LandGenerator generator = borrow(land.id());
        List<String> ground = new UsualGround(land.source().states(), generator).at(x, z);
        release(land.id(), generator);
        return ground;
    }

    /** For one thread and a map with this distance between its cells. */
    View view(double step) {
        return new View(step);
    }

    final class View {
        private final int step;
        private final int side;
        private final boolean near;

        private View(double step) {
            boolean whole = step >= 1D && step == Math.rint(step);
            this.step = whole ? (int) step : 1;
            side = whole || step < NEAR ? SIDE : 1;
            near = step <= NEAR;
        }

        /** The region with land that shows in a column, or null where Iris makes it. */
        IrisRegion region(int x, int z) {
            return near ? regions.at(x, z) : regions.single(x, z);
        }

        /** The biome at the ground, or null in a column of Iris. */
        IrisBiome biome(int x, int z) {
            IrisRegion region = region(x, z);
            if (region == null) {
                return null;
            }
            Land land = lands.get(region);
            return runtime.biomes().of(land, square(land, x, z).biome(x, z));
        }

        /** Fills in the height of every listed column above the bottom of the dimension. */
        void heights(double[] xs, double[] zs, int size, double[] out) {
            double[] ownXs = new double[size];
            double[] ownZs = new double[size];
            int[] places = new int[size];
            int count = 0;
            for (int index = 0; index < size; index++) {
                int x = (int) xs[index];
                int z = (int) zs[index];
                IrisRegion region = region(x, z);
                if (region != null) {
                    out[index] = height(lands.get(region), x, z);
                    continue;
                }
                ownXs[count] = x;
                ownZs[count] = z;
                places[count++] = index;
            }
            double[] own = new double[count];
            ground.heights(ownXs, ownZs, count, own);
            for (int index = 0; index < count; index++) {
                out[places[index]] = near ? bent((int) ownXs[index], (int) ownZs[index], own[index]) : own[index];
            }
        }

        /** The height that the ground of Iris has at a column, which the border of the land may bend. */
        double bent(int x, int z, double own) {
            double world = own + bottom;
            double bent = runtime.plan().irisHeight(x, z, world);
            return bent == world ? own : bent - bottom;
        }

        private double height(Land land, int x, int z) {
            int floor = square(land, x, z).floor(x, z);
            LandDimension source = land.source();
            if (floor <= Math.max(source.minY(), source.groundMinY())) {
                return 0D;
            }
            int shift = near ? runtime.plan().shift(x, z) : 0;
            return Math.max(new ColumnMove(source.minY(), floor, shift).ground() - 1 + land.offset() - bottom, 0);
        }

        private Square square(Land land, int x, int z) {
            int column = Math.floorDiv(x, step);
            int row = Math.floorDiv(z, step);
            Place place = new Place(land.id(), step, side, Math.floorDiv(column, side) * side * step + Math.floorMod(x, step),
                    Math.floorDiv(row, side) * side * step + Math.floorMod(z, step));
            synchronized (squares) {
                return squares.computeIfAbsent(place, Square::new);
            }
        }
    }

    private LandGenerator borrow(int land) {
        Deque<LandGenerator> free = idle.get(land);
        synchronized (free) {
            if (!free.isEmpty()) {
                return free.pop();
            }
        }
        return runtime.lands().get(land).source().generator();
    }

    private void release(int land, LandGenerator generator) {
        Deque<LandGenerator> free = idle.get(land);
        synchronized (free) {
            free.push(generator);
        }
    }

    /** @param x the first of the columns, which lie a step apart */
    private record Place(int land, int step, int side, int x, int z) {
    }

    /** The ground of columns that lie a step apart, by X, then Z. */
    private final class Square {
        private final Place place;
        private int[] floors;
        private int[] biomes;

        private Square(Place place) {
            this.place = place;
        }

        private int index(int x, int z) {
            return (x - place.x) / place.step * place.side + (z - place.z) / place.step;
        }

        private synchronized int floor(int x, int z) {
            if (floors == null) {
                LandGenerator generator = borrow(place.land);
                floors = floors(generator);
                release(place.land, generator);
            }
            return floors[index(x, z)];
        }

        private int[] floors(LandGenerator generator) {
            int[] floors = new int[place.side * place.side];
            generator.heights(place.x, place.z, place.step, place.side, new int[floors.length], floors);
            return floors;
        }

        private synchronized int biome(int x, int z) {
            if (biomes == null) {
                LandGenerator generator = borrow(place.land);
                if (floors == null) {
                    floors = floors(generator);
                }
                biomes = biomes(generator);
                release(place.land, generator);
            }
            return biomes[index(x, z)];
        }

        private int[] biomes(LandGenerator generator) {
            int lowest = runtime.lands().get(place.land).source().minY();
            int[] biomes = new int[floors.length];
            // The game has one biome for 4 x 4 x 4 blocks.
            Map<Cell, Integer> known = new LinkedHashMap<>();
            for (int index = 0; index < biomes.length; index++) {
                int x = place.x + index / place.side * place.step;
                int z = place.z + index % place.side * place.step;
                int y = Math.max(floors[index] - 1, lowest);
                biomes[index] = known.computeIfAbsent(new Cell(x >> 2, y >> 2, z >> 2), cell -> generator.biome(x, y, z));
            }
            return biomes;
        }
    }

    private record Cell(int x, int y, int z) {
    }
}
