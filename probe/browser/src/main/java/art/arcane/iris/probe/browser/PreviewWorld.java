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
    private final List<String> regionNames;
    private final List<String> biomeNames;
    private final Map<IrisRegion, Integer> regionNumbers = new IdentityHashMap<>();
    private final Map<IrisBiome, Integer> biomeNumbers = new IdentityHashMap<>();
    // The noise of a generator lives as long as its file stays the same.
    final Map<IrisGenerator, PreviewRuntime> generatorNoise = new IdentityHashMap<>();

    /** @param former the world of the same dimension that was opened last, or null */
    static PreviewWorld open(WorldFiles files, long seed, PreviewWorld former) {
        PreviewWorld usable = former != null && former.seed == seed ? former : null;
        return usable != null && files.sameEdges(usable.files) && files.sameGenerators(usable.files) ? usable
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
        Map<String, Integer> regions = new LinkedHashMap<>();
        for (IrisRegion region : files.regions(dimension)) {
            regionNumbers.put(region, number(regions, region.getLoadKey()));
        }
        Map<String, Integer> names = new LinkedHashMap<>();
        for (IrisBiome biome : files.biomes()) {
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

    public List<String> missing() {
        return files.missing();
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

    /** Writes rows of the grid. A cell shows the block column it lies in. */
    public void fill(List<Target> targets, Grid grid, int from, int to, Row out) {
        if (surface == null && targets.stream().anyMatch(target -> target == Target.SHORE || target == Target.CAVE || target == Target.SURFACE)) {
            throw files.edgeProblem();
        }
        RowOfBlocks cells = new RowOfBlocks(grid);
        for (int row = from; row < to; row++) {
            int blockZ = (int) Math.floor(grid.zOf(row));
            for (Target target : targets) {
                out.write(target, row, target == Target.HEIGHT ? cells.heights(ground, blockZ, bottom()) : numbers(target, cells, blockZ));
            }
        }
    }

    private double[] numbers(Target target, RowOfBlocks cells, int z) {
        BaseBiomes.Places places = biomes.borrow();
        try {
            return switch (target) {
                case REGION -> cells.each(x -> regionNumbers.get(places.region(x, z)));
                case BIOME -> cells.each(x -> number(places.biome(x, z)));
                case LAND -> cells.each(x -> number(places.listed(InferredType.LAND, x, z)));
                case SEA -> cells.each(x -> number(places.listed(InferredType.SEA, x, z)));
                case SHORE -> cells.each(x -> number(surface.shore(places, x, z)));
                case CAVE -> cells.each(x -> number(surface.cave(places, x, z)));
                case SURFACE -> cells.each(ground, z, (x, height) -> number(surface.surface(places, ground, x, z, height)));
                case HEIGHT -> throw new IllegalArgumentException("A height has no number");
            };
        } finally {
            biomes.release(places);
        }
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
