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

package art.arcane.iris.platform.bukkit.nms;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.platform.biome.OwnedBiome;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.NativeBiomeRegistry;
import art.arcane.volmlib.util.collection.KMap;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** The custom biome holders and their vanilla spawn biomes, built once per engine runtime. */
final class BukkitRuntimeBiomes<H, V> {
    private final NativeBiomeRegistry<H, V> registry;
    private final BukkitBiomeCatalog<H, V> catalog;
    private final H fallback;
    private final Function<IrisBiome, H> vanillaDerivativeHolder;
    private final ConcurrentHashMap<Integer, State<H, V>> states = new ConcurrentHashMap<>();

    BukkitRuntimeBiomes(NativeBiomeRegistry<H, V> registry, BukkitBiomeCatalog<H, V> catalog, H fallback,
                        Function<IrisBiome, H> vanillaDerivativeHolder) {
        this.registry = registry;
        this.catalog = catalog;
        this.fallback = fallback;
        this.vanillaDerivativeHolder = vanillaDerivativeHolder;
    }

    State<H, V> current(Engine engine) {
        IrisDimension dimension = engine.getDimension();
        int runtimeId = engine.getCacheID();
        State<H, V> existing = states.get(runtimeId);
        if (existing != null) {
            return requireSameDimension(existing, dimension);
        }
        synchronized (states) {
            existing = states.get(runtimeId);
            if (existing != null) {
                return requireSameDimension(existing, dimension);
            }
            State<H, V> created = new State<>(dimension, customBiomes(engine), vanillaSpawnBiomes(engine));
            states.put(runtimeId, created);
            return created;
        }
    }

    void evict(int runtimeId) {
        states.remove(runtimeId);
    }

    private static <H, V> State<H, V> requireSameDimension(State<H, V> state, IrisDimension dimension) {
        if (state.dimension() != dimension) {
            throw new IllegalStateException("Iris biome runtime cache ID is shared by different dimensions.");
        }
        return state;
    }

    private KMap<String, H> customBiomes(Engine engine) {
        KMap<String, H> holders = new KMap<>();
        if (registry == null) {
            return holders;
        }
        for (OwnedBiome ownedBiome : OwnedBiome.reachableIn(engine)) {
            if (ownedBiome.biome().isCustom()) {
                addCustomBiomes(holders, engine, ownedBiome);
            }
        }
        return holders;
    }

    private void addCustomBiomes(KMap<String, H> holders, Engine engine, OwnedBiome ownedBiome) {
        for (IrisBiomeCustom customBiome : ownedBiome.biome().getCustomDerivitives()) {
            String key = BukkitBiomePolicy.customBiomeKey(ownedBiome.dimension(), customBiome.getId());
            H holder = catalog.customHolder(engine, ownedBiome.dimension(), customBiome.getId());
            if (holder != null) {
                holders.put(key, holder);
                continue;
            }
            if (fallback != null) {
                holders.put(key, fallback);
            }
            IrisLogging.error("Cannot find biome for IrisBiomeCustom " + key + " from engine " + engine.getName());
        }
    }

    private Map<V, H> vanillaSpawnBiomes(Engine engine) {
        IdentityHashMap<V, H> spawnBiomes = new IdentityHashMap<>();
        if (registry == null) {
            return Collections.unmodifiableMap(spawnBiomes);
        }
        for (OwnedBiome ownedBiome : OwnedBiome.reachableIn(engine)) {
            IrisBiome irisBiome = ownedBiome.biome();
            if (!irisBiome.isCustom()) {
                continue;
            }
            H vanillaHolder = vanillaDerivativeHolder.apply(irisBiome);
            if (vanillaHolder != null) {
                addSpawnBiomes(spawnBiomes, engine, ownedBiome, vanillaHolder);
            }
        }
        return Collections.unmodifiableMap(spawnBiomes);
    }

    private void addSpawnBiomes(Map<V, H> spawnBiomes, Engine engine, OwnedBiome ownedBiome, H vanillaHolder) {
        for (IrisBiomeCustom customBiome : ownedBiome.biome().getCustomDerivitives()) {
            H customHolder = catalog.customHolder(engine, ownedBiome.dimension(), customBiome.getId());
            if (customHolder != null) {
                spawnBiomes.putIfAbsent(registry.value(customHolder), vanillaHolder);
            }
        }
    }

    record State<H, V>(IrisDimension dimension, KMap<String, H> customBiomes, Map<V, H> vanillaSpawnBiomes) {
    }
}
