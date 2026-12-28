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
import art.arcane.iris.generation.land.LandBiomes;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.runtime.BaseBiomes;
import art.arcane.iris.generation.runtime.BaseGround;
import art.arcane.iris.generation.runtime.BaseNoise;
import art.arcane.iris.generation.runtime.BaseSurface;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntToDoubleFunction;

/**
 * Regions, biomes and heights of one dimension and seed. A world is made of the noise of the dimension, the biomes on
 * top of it, the ground on top of those and the surface at the end; a world opened after a change takes over what lies
 * below the change. Several threads may fill maps of it.
 */
public final class PreviewWorld {
    private final WorldFiles files;
    private final long seed;
    private final int revision;
    final BaseNoise noise;
    final BaseBiomes biomes;
    final BaseGround ground;
    /** Null when a file of a shore or a cave has a problem. */
    final BaseSurface surface;
    /** Null when no region has the land of another dimension. */
    final WorldLand land;
    private final List<String> regionNames;
    private final List<String> biomeNames;
    private final Map<IrisRegion, Integer> regionNumbers = new IdentityHashMap<>();
    private final Map<IrisBiome, Integer> biomeNumbers = new IdentityHashMap<>();
    // The noise of a generator lives as long as its file stays the same.
    final Map<IrisGenerator, PreviewRuntime> generatorNoise = new IdentityHashMap<>();
    private SolidGround solid;

    /** @param former the world of the same dimension that was opened last, or null */
    static PreviewWorld open(WorldFiles files, long seed, PreviewWorld former) {
        PreviewWorld usable = former != null && former.seed == seed ? former : null;
        return usable != null && files.sameEdges(usable.files) && files.sameGenerators(usable.files) && files.sameLand(usable.files) ? usable
                : new PreviewWorld(files, seed, former == null ? 1 : former.revision + 1, usable);
    }

    private PreviewWorld(WorldFiles files, long seed, int revision, PreviewWorld usable) {
        this.files = files;
        this.seed = seed;
        this.revision = revision;
        IrisDimension dimension = files.dimension();
        boolean sameBiomes = usable != null && files.sameLayout(usable.files);
        noise = usable != null && usable.files.dimension() == dimension ? usable.noise
                : new BaseNoise(dimension, seed, new PreviewRuntime(files.pack(), seed));
        biomes = sameBiomes ? usable.biomes : new BaseBiomes(dimension, noise, files, new PreviewRuntime(files.pack(), seed), files.focus());
        for (IrisGenerator generator : files.generators()) {
            PreviewRuntime known = usable == null ? null : usable.generatorNoise.get(generator);
            generatorNoise.put(generator, known == null ? new PreviewRuntime(files.pack(), seed) : known);
        }
        ground = sameBiomes && files.sameGenerators(usable.files) ? usable.ground
                : new BaseGround(noise, biomes, files, generatorNoise::get, usable == null ? null : usable.ground);
        surface = files.edgeProblem() != null ? null : usable != null && files.sameEdges(usable.files) ? usable.surface
                : new BaseSurface(noise, biomes, files, new PreviewRuntime(files.pack(), seed));
        land = biomes.land() == null ? null : usable != null && usable.land != null && usable.land.isOf(biomes.land(), ground, files) ? usable.land
                : new WorldLand(files, seed, biomes.land(), ground, usable == null ? null : usable.land);
        Map<String, Integer> regions = new LinkedHashMap<>();
        for (IrisRegion region : files.regions(dimension)) {
            regionNumbers.put(region, number(regions, region.getLoadKey()));
        }
        Map<String, Integer> names = new LinkedHashMap<>();
        for (IrisBiome biome : files.biomes()) {
            biomeNumbers.put(biome, number(names, biome.getLoadKey()));
        }
        for (IrisBiome biome : land == null ? List.<IrisBiome>of() : land.biomes()) {
            biomeNumbers.put(biome, number(names, biome.getLoadKey()));
        }
        regionNames = new ArrayList<>(regions.keySet());
        biomeNames = new ArrayList<>(names.keySet());
    }

    private static int number(Map<String, Integer> names, String name) {
        Integer known = names.putIfAbsent(name, names.size());
        return known == null ? names.size() - 1 : known;
    }

    /** Another number than before when the world of this dimension may look different. */
    public int revision() {
        return revision;
    }

    public List<String> regions() {
        return regionNames;
    }

    public List<String> biomes() {
        return biomeNames;
    }

    /** The color of each of the {@link #biomes} as #rrggbb, empty for one of the pack, which says it itself. */
    public List<String> colors() {
        return biomeNames.stream().map(name -> name.indexOf(':') < 0 ? "" : "#%06x".formatted(LandBiomes.color(name))).toList();
    }

    public List<String> missing() {
        return files.missing();
    }

    /** The most blocks between two cells of a map that shows how the ground bends at the border of land, 0 without one. */
    public int bendStep() {
        return files.hasLandBorders() ? WorldLand.NEAR : 0;
    }

    public int bottom() {
        return files.dimension().getMinHeight();
    }

    public int top() {
        return files.dimension().getMaxHeight();
    }

    public int fluid() {
        return files.dimension().getFluidHeight() + bottom();
    }

    /**
     * The blocks that the biome of a column usually has, where the column shows the land of another dimension: the
     * fluid over it or an empty name, then its ground from the top down. Nothing in a column of Iris.
     */
    public List<String> ground(int x, int z) {
        return land == null ? List.of() : land.ground(x, z);
    }

    /**
     * The solid blocks of some columns with their 3D terrain, by rows from the column at x and z: for each column how
     * many runs it has, then the lowest and the highest block of each above the bottom of the dimension.
     */
    public int[] solids(int x, int z, int width, int depth) {
        return solid().solids(x, z, width, depth);
    }

    private synchronized SolidGround solid() {
        if (surface == null) {
            throw files.edgeProblem();
        }
        if (solid == null) {
            files.checkTerrain3D();
            solid = new SolidGround(this, files.dimension(), new PreviewRuntime(files.pack(), seed), seed);
        }
        return solid;
    }

    /** Writes rows of the grid. A cell shows the block column it lies in. */
    public void fill(List<Target> targets, Grid grid, int from, int to, Row out) {
        if (surface == null && targets.stream().anyMatch(target -> target == Target.SHORE || target == Target.CAVE || target == Target.SURFACE)) {
            throw files.edgeProblem();
        }
        RowOfBlocks cells = new RowOfBlocks(grid);
        WorldLand.View shown = land == null ? null : land.view(grid.step());
        RowOfBlocks.Heights heights = shown == null ? ground::heights : shown::heights;
        for (int row = from; row < to; row++) {
            int blockZ = (int) Math.floor(grid.zOf(row));
            for (Target target : targets) {
                out.write(target, row, target == Target.HEIGHT ? cells.heights(heights, blockZ, bottom()) : numbers(target, cells, heights, shown, blockZ));
            }
        }
    }

    private double[] numbers(Target target, RowOfBlocks cells, RowOfBlocks.Heights heights, WorldLand.View shown, int z) {
        BaseBiomes.Places places = biomes.borrow();
        try {
            return switch (target) {
                case REGION -> cells.each(x -> {
                    IrisRegion region = shown == null ? null : shown.region(x, z);
                    return regionNumbers.get(region == null ? places.region(x, z) : region);
                });
                case BIOME -> cells.each(orLand(shown, z, x -> number(places.biome(x, z))));
                case LAND -> cells.each(orLand(shown, z, x -> number(places.listed(InferredType.LAND, x, z))));
                case SEA -> cells.each(orLand(shown, z, x -> number(places.listed(InferredType.SEA, x, z))));
                case SHORE -> cells.each(orLand(shown, z, x -> number(surface.shore(places, x, z))));
                case CAVE -> cells.each(orLand(shown, z, x -> number(surface.cave(places, x, z))));
                case SURFACE -> cells.each(heights, z, (x, height) -> {
                    IrisBiome biome = shown == null ? null : shown.biome(x, z);
                    return number(biome == null ? surface.surface(places, ground, x, z, height) : biome);
                });
                case HEIGHT -> throw new IllegalArgumentException("A height has no number");
            };
        } finally {
            biomes.release(places);
        }
    }

    /** Land has one biome at its ground, whatever a map asks for. */
    private IntToDoubleFunction orLand(WorldLand.View shown, int z, IntToDoubleFunction own) {
        return shown == null ? own : x -> {
            IrisBiome biome = shown.biome(x, z);
            return biome == null ? own.applyAsDouble(x) : number(biome);
        };
    }

    private int number(IrisBiome biome) {
        return biomeNumbers.getOrDefault(biome, Target.NONE);
    }

    /** Takes one row of a target, which the next one overwrites. */
    @FunctionalInterface
    public interface Row {
        void write(Target target, int row, double[] values);
    }
}
