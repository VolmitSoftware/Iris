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
import art.arcane.volmlib.nativelib.terrain.NativeBiomeRegistry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The registered biome holders an engine's pack can emit, resolved against one pair of Bukkit registries. */
final class BukkitBiomeCatalog<H, V> {
    private final NativeBiomeRegistry<H, V> customRegistry;
    private final NativeBiomeRegistry<H, V> registry;
    private final H preferredFallback;

    BukkitBiomeCatalog(NativeBiomeRegistry<H, V> customRegistry, NativeBiomeRegistry<H, V> registry, H preferredFallback) {
        this.customRegistry = customRegistry;
        this.registry = registry;
        this.preferredFallback = preferredFallback;
    }

    /** The host biomes' structure derivatives, then every visible biome when the dimension stack is included. */
    List<H> possibleBiomes(Engine engine, boolean includeDimensionStack) {
        LinkedHashSet<H> biomes = new LinkedHashSet<>();
        for (OwnedBiome ownedBiome : OwnedBiome.hostReachableIn(engine)) {
            biomes.add(requireStructureDerivative(ownedBiome.biome()));
        }
        if (includeDimensionStack) {
            biomes.addAll(visibleBiomes(engine, fallbackBiome()));
        }
        if (biomes.isEmpty()) {
            throw new IllegalStateException("Iris pack '" + engine.getName()
                    + "' has no registered structure biomes");
        }
        return new ArrayList<>(biomes);
    }

    /** Every biome the pack writes into chunks, plus the fallback when an authored key is unregistered. */
    List<H> visibleBiomes(Engine engine, H fallback) {
        LinkedHashSet<H> biomes = new LinkedHashSet<>();
        boolean fallbackPossible = false;
        for (OwnedBiome ownedBiome : OwnedBiome.reachableIn(engine)) {
            fallbackPossible |= addVisibleHolders(biomes, engine, ownedBiome);
        }
        if (fallbackPossible && fallback != null) {
            biomes.add(fallback);
        }
        return new ArrayList<>(biomes);
    }

    /** The load keys of host biomes that can write one of the candidate holders. */
    Set<String> searchBiomeKeys(Engine engine, Set<H> candidates, H fallback) {
        Set<String> keys = new HashSet<>();
        for (OwnedBiome ownedBiome : OwnedBiome.hostReachableIn(engine)) {
            Set<H> holders = new HashSet<>();
            if (addVisibleHolders(holders, engine, ownedBiome)) {
                holders.add(fallback);
            }
            if (!Collections.disjoint(holders, candidates)) {
                keys.add(ownedBiome.biome().getLoadKey());
            }
        }
        return keys;
    }

    H fallbackBiome() {
        if (preferredFallback != null) {
            return preferredFallback;
        }
        H vanilla = firstHolder(registry);
        return vanilla != null ? vanilla : firstHolder(customRegistry);
    }

    H holder(String biomeKey) {
        return registry == null ? null : registry.lookup(biomeKey);
    }

    H customHolder(Engine engine, IrisDimension dimension, String customBiomeId) {
        if (customRegistry == null || engine == null || dimension == null
                || customBiomeId == null || customBiomeId.isBlank()) {
            return null;
        }
        return customRegistry.lookupCustom(engine.getData().customBiomeResourceKey(dimension, customBiomeId));
    }

    private H requireStructureDerivative(IrisBiome biome) {
        H holder = holder(biome.getStructureDerivativeKey());
        if (holder == null) {
            throw new IllegalStateException("Iris structure biome derivative '"
                    + biome.getStructureDerivativeKey() + "' is not registered for biome '" + biome.getLoadKey() + "'");
        }
        return holder;
    }

    /** Adds the holders the biome writes; true when one of its authored keys is unregistered. */
    private boolean addVisibleHolders(Set<H> biomes, Engine engine, OwnedBiome ownedBiome) {
        if (ownedBiome.biome().isCustom()) {
            addCustomHolders(biomes, engine, ownedBiome);
            return false;
        }
        boolean fallbackPossible = false;
        for (String biomeKey : ownedBiome.authoredVanillaKeys()) {
            fallbackPossible |= !addHolder(biomes, biomeKey);
        }
        return fallbackPossible;
    }

    private void addCustomHolders(Set<H> biomes, Engine engine, OwnedBiome ownedBiome) {
        for (IrisBiomeCustom customBiome : ownedBiome.biome().getCustomDerivitives()) {
            H customHolder = customHolder(engine, ownedBiome.dimension(), customBiome.getId());
            if (customHolder == null) {
                throw new IllegalStateException("Iris custom visible biome '"
                        + BukkitBiomePolicy.customBiomeKey(ownedBiome.dimension(), customBiome.getId())
                        + "' is not registered");
            }
            biomes.add(customHolder);
        }
    }

    private boolean addHolder(Set<H> biomes, String biomeKey) {
        H holder = holder(biomeKey);
        if (holder == null) {
            return false;
        }
        biomes.add(holder);
        return true;
    }

    private static <H, V> H firstHolder(NativeBiomeRegistry<H, V> registry) {
        return registry == null ? null : registry.first();
    }
}
