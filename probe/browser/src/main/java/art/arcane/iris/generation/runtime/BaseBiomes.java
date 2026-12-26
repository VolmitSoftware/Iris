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

package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.land.BareTerrainFiles;
import art.arcane.iris.generation.land.LandRegions;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.RegionSelection;
import art.arcane.iris.generation.terrain.TerrainFiles;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;

/**
 * The region and the biome of every block column as the engine picks them, before the height of the ground decides
 * about shores.
 */
public final class BaseBiomes {
    private static final List<InferredType> TYPES = List.of(InferredType.LAND, InferredType.SEA);

    final BiomeLayout layout;
    final List<IrisRegion> regions;
    final IrisBiome focus;
    final ProceduralStream<InferredType> continents;
    private final ProceduralStream<IrisRegion> regionPicks;
    private final LandRegions land;
    // Null where Iris has a region of its own to show.
    private final LandRegions.BareRegion bare;
    private final Deque<Places> idle = new ArrayDeque<>();

    /** @param focus what is everywhere instead of what the noise picks */
    public BaseBiomes(IrisDimension dimension, BaseNoise noise, TerrainFiles files, NoiseRuntime runtime, Focus focus) {
        this.focus = focus.biome();
        KList<IrisRegion> listed = files.regions(dimension);
        List<IrisRegion> withLand = listed.stream().filter(region -> region.getLand() != null).toList();
        ProceduralStream<IrisRegion> picked = focus.region() == null ? RegionSelection.listed(dimension, noise.regions, files) : everywhere(focus.region());
        bare = withLand.isEmpty() || focus.region() == null && !LandRegions.needsBare(dimension, files) ? null
                : LandRegions.BareRegion.create();
        land = withLand.isEmpty() ? null
                : new LandRegions(new LandRegions.Options(dimension, files, noise.regions, picked, withLand, bare, MemoryBudget.get()));
        regionPicks = land == null ? picked : ProceduralStream.of(land::own, picked);
        regions = new ArrayList<>(listed.stream().filter(region -> region.getLand() == null).toList());
        if (bare != null) {
            regions.add(bare.region());
        }
        continents = this.focus == null ? noise.continents : everywhere(this.focus.getInferredType());
        layout = new BiomeLayout(new BiomeLayout.Source(withBare(files), runtime, noise.seeds, noise.biomes), regions, TYPES);
    }

    /** Where the land of other dimensions shows, or null when no region has any. Every {@link Places} answers as if there was none. */
    public LandRegions land() {
        return land;
    }

    /** The files, which also know a region that stands in where the dimension has land alone. */
    TerrainFiles withBare(TerrainFiles files) {
        return bare == null ? files : new BareTerrainFiles(files, bare);
    }

    static <T> ProceduralStream<T> everywhere(T value) {
        return ProceduralStream.of((x, z) -> value, Interpolated.of(any -> 0D, any -> value));
    }

    /** Every biome that can be the answer of {@link Places#biome}. */
    Set<IrisBiome> reachable() {
        if (focus != null) {
            return Set.of(focus);
        }
        List<IrisBiome> picked = new ArrayList<>();
        for (IrisRegion region : regions) {
            for (InferredType type : TYPES) {
                picked.addAll(layout.biomes(region, type));
            }
        }
        return layout.reachable(picked);
    }

    /** For one thread at a time, until it gives them back. */
    public Places borrow() {
        synchronized (idle) {
            return idle.isEmpty() ? new Places() : idle.pop();
        }
    }

    public void release(Places places) {
        synchronized (idle) {
            idle.push(places);
        }
    }

    /** Null where nothing is in focus. A focus biome comes with its region. */
    public record Focus(IrisRegion region, IrisBiome biome) {
    }

    /** Looks up block columns and remembers the latest ones. */
    public final class Places {
        private final PlaceMemory<IrisRegion> knownRegions = new PlaceMemory<>();
        // An IrisBiome, or a RegionBounds.Pick where nobody has asked for the child yet.
        private final PlaceMemory<Object> knownBiomes = new PlaceMemory<>();
        private final RegionLinks.Memory memory = new RegionLinks.Memory() {
            @Override
            public <T> T remember(double x, double z, T sample) {
                return knownBiomes.put((int) x, (int) z, sample);
            }
        };

        private Places() {
        }

        public IrisRegion region(int x, int z) {
            IrisRegion known = knownRegions.get(x, z);
            return known == null ? knownRegions.put(x, z, regionPicks.get(x, z)) : known;
        }

        public IrisBiome biome(int x, int z) {
            if (focus != null) {
                return focus;
            }
            Object known = knownBiomes.get(x, z);
            if (known instanceof IrisBiome biome) {
                return biome;
            }
            IrisBiome picked = known instanceof RegionBounds.Pick pick ? pick.biome() : pick(x, z);
            return knownBiomes.put(x, z, layout.implode(picked, x, z));
        }

        private IrisBiome pick(int x, int z) {
            return listed(layout.regions().baseType(region(x, z), continents.get(x, z)), x, z);
        }

        /** What the land or the sea list of the region has here, before its children; null when the list is empty. */
        public IrisBiome listed(InferredType type, int x, int z) {
            return layout.regions().stream(region(x, z), type).get(x, z);
        }

        /** What the biome of a column gives a group of generators, without looking further than it takes to know that. */
        GeneratorBounds links(RegionLinks links, TerrainGenerators terrain, int group, int x, int z) {
            Object known = knownBiomes.get(x, z);
            if (known instanceof IrisBiome biome) {
                return terrain.links(group, biome);
            }
            RegionBounds.Pick pick = (RegionBounds.Pick) known;
            return links.at(group, pick == null ? region(x, z) : pick.region(), pick, x, z, memory);
        }
    }
}
