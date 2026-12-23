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

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.CaveHost;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.subterrain.SubterrainPlan;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingEntry;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.collection.KList;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The cave biomes that place objects in a chunk. Rooms are often narrower than a chunk, so every biome present gets its
 * turn, and an object is only tried in columns its biome owns. That keeps a biome's density the same per block of cave
 * whether it fills the chunk or only a corner of it.
 */
final class CaveObjectHosts {
    private static final int CHUNK_SIZE = 16;
    private static final int SAMPLE_STEP = 4;
    private static final int SAMPLE_OFFSET = 2;

    private CaveObjectHosts() {
    }

    /** The cave biome of each column at one depth, or null where there is none. */
    @FunctionalInterface
    interface Layer {
        IrisBiome at(int x, int z);
    }

    /**
     * @param layers              the layers this biome was found in, empty when its columns are only known once carved
     * @param endsAtForeignAnchor whether an attempt ends when it finds another biome's cave, instead of looking again
     */
    record Host(IrisBiome biome, List<Layer> layers, boolean endsAtForeignAnchor) {
        /** A biome that may use any column, for surface biomes whose objects reach into caves. */
        static Host anywhere(IrisBiome biome) {
            return new Host(biome, List.of(), false);
        }

        boolean ownsColumn(int x, int z) {
            if (layers.isEmpty()) {
                return true;
            }
            for (Layer layer : layers) {
                if (sameBiome(layer.at(x, z), biome)) {
                    return true;
                }
            }
            return false;
        }
    }

    static List<Host> resolve(Engine engine, IrisBiome surfaceBiome, IrisRegion region, int chunkX, int chunkZ) {
        List<Layer> layers = new ArrayList<>();
        layers.add(engine::getCaveBiome);
        layers.addAll(depthBands(engine));
        List<Host> columnHosts = resolve(chunkX << 4, chunkZ << 4, layers, List.of(), List.of());
        List<CaveHost> caveHosts = new ArrayList<>(List.of(engine.getDimension(), region, surfaceBiome));
        for (Host host : columnHosts) {
            caveHosts.add(host.biome());
        }
        return merge(columnHosts, load(engine, painted(caveHosts)), roomBiomes(engine, chunkX, chunkZ));
    }

    static List<Host> resolve(int minX, int minZ, List<Layer> layers, Collection<IrisBiome> shapeBiomes, Collection<IrisBiome> roomBiomes) {
        Map<String, Host> hosts = new LinkedHashMap<>();
        for (Layer layer : layers) {
            for (int x = SAMPLE_OFFSET; x < CHUNK_SIZE; x += SAMPLE_STEP) {
                for (int z = SAMPLE_OFFSET; z < CHUNK_SIZE; z += SAMPLE_STEP) {
                    IrisBiome biome = layer.at(minX + x, minZ + z);
                    if (biome == null || biome.getLoadKey() == null) {
                        continue;
                    }
                    Host host = hosts.computeIfAbsent(biome.getLoadKey(), key -> new Host(biome, new ArrayList<>(), false));
                    if (!host.layers().contains(layer)) {
                        host.layers().add(layer);
                    }
                }
            }
        }
        return merge(List.copyOf(hosts.values()), shapeBiomes, roomBiomes);
    }

    private static List<Host> merge(List<Host> columnHosts, Collection<IrisBiome> shapeBiomes, Collection<IrisBiome> roomBiomes) {
        Map<String, Host> hosts = new LinkedHashMap<>();
        for (Host host : columnHosts) {
            hosts.put(host.biome().getLoadKey(), host);
        }
        for (IrisBiome biome : shapeBiomes) {
            hosts.putIfAbsent(biome.getLoadKey(), new Host(biome, List.of(), true));
        }
        for (IrisBiome biome : roomBiomes) {
            hosts.putIfAbsent(biome.getLoadKey(), Host.anywhere(biome));
        }
        return List.copyOf(hosts.values());
    }

    /** One layer for each stretch of height the dimension's carving entries give their own cave biome. */
    private static List<Layer> depthBands(Engine engine) {
        KList<IrisDimensionCarvingEntry> entries = engine.getDimension().getCarving();
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        int bottom = engine.getWorld().minHeight();
        int top = bottom + engine.getHeight();
        TreeSet<Integer> cuts = new TreeSet<>(List.of(bottom, top));
        for (IrisDimensionCarvingEntry entry : entries) {
            if (entry != null && entry.isEnabled() && entry.getWorldYRange() != null) {
                cuts.add(Math.clamp((int) Math.ceil(entry.getWorldYRange().getMin()), bottom, top));
                cuts.add(Math.clamp((int) Math.floor(entry.getWorldYRange().getMax()) + 1, bottom, top));
            }
        }
        List<Layer> bands = new ArrayList<>();
        Integer from = null;
        for (Integer to : cuts) {
            if (from != null) {
                int middle = Math.floorDiv(from + to, 2);
                if (IrisDimensionCarvingResolver.resolveRootEntry(engine, middle) != null) {
                    bands.add((x, z) -> IrisDimensionCarvingResolver.resolveBiome(engine, x, middle, z, null));
                }
            }
            from = to;
        }
        return bands;
    }

    /** Every biome that the noise and the named shapes of these hosts paint with. */
    static Set<String> painted(List<CaveHost> hosts) {
        Set<String> keys = new LinkedHashSet<>();
        for (CaveHost host : hosts) {
            CaveHost.Bindings bindings = host.getCaveBindings();
            keys.addAll(new CaveHost.Bindings(bindings.noise(), NamedCaveCarving.select(host)).biomes());
        }
        return keys;
    }

    private static List<IrisBiome> roomBiomes(Engine engine, int chunkX, int chunkZ) {
        SubterrainPlanner planner = engine.getComplex().getSubterrainPlanner();
        if (planner == null || planner.isEmpty()) {
            return List.of();
        }
        int x = chunkX << 4;
        int z = chunkZ << 4;
        Set<String> keys = new LinkedHashSet<>();
        for (SubterrainPlan plan : planner.plansForBounds(x, z, x + CHUNK_SIZE - 1, z + CHUNK_SIZE - 1)) {
            keys.add(plan.biome());
            keys.add(plan.childBiome());
        }
        return load(engine, keys);
    }

    private static List<IrisBiome> load(Engine engine, Set<String> keys) {
        List<IrisBiome> biomes = new ArrayList<>();
        for (String key : keys) {
            IrisBiome biome = key == null || key.isBlank() ? null : engine.getData().getBiomeLoader().load(key);
            if (biome != null && !biome.isCompatExcluded()) {
                biomes.add(biome);
            }
        }
        return biomes;
    }

    private static boolean sameBiome(IrisBiome found, IrisBiome biome) {
        return found == biome || found != null && found.getLoadKey() != null && found.getLoadKey().equals(biome.getLoadKey());
    }
}
