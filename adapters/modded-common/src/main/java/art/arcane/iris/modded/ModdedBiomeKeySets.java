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


package art.arcane.iris.modded;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.platform.biome.EngineQueryScope;
import art.arcane.iris.platform.biome.OwnedBiome;
import art.arcane.iris.world.history.GenerationEpoch;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.world.history.GenerationRegistryContract;
import art.arcane.iris.world.history.GenerationRegistryContractFactory;
import art.arcane.volmlib.nativelib.minecraft26_2.terrain.NativeResourceKeys;
import art.arcane.volmlib.nativelib.terrain.NativeBiomeSourceAccess;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Required and visible-only biome keys for one pack generation. Required keys are the structure derivatives and the
 * generated custom biomes: a missing one is fatal. Visible-only keys are the raw derivative plus every
 * {@code biomeScatter} and {@code biomeSkyScatter} entry - biomes Iris writes into chunk sections but which vanilla
 * previously dropped, because {@code applyBiomeDecoration} intersects the chunk's biomes with
 * {@code possibleBiomes()}.
 */
record ModdedBiomeKeySets(
        long generation,
        Set<String> structureRequired,
        Set<String> visibleRequired,
        Set<String> visibleOnly,
        Set<String> visibleEmittable,
        boolean visibleFallbackPossible
) {
    static ModdedBiomeKeySets collect(ModdedBiomePolicy.RuntimeCallbacks runtime, long generation) {
        if (runtime == null) {
            return new ModdedBiomeKeySets(generation, Set.of(), Set.of(), Set.of(), Set.of(), false);
        }
        Engine engine = runtime.currentEngine().get();
        if (engine == null) {
            return new ModdedBiomeKeySets(
                    generation, runtime.configuredStructureKeys().get(), Set.of(), Set.of(), Set.of(), false);
        }
        return EngineQueryScope.require(engine, "modded_structure_biome_keys", "structure biome key lookup",
                () -> collectFromEngine(runtime, engine, generation));
    }

    static Set<String> collectStructureBiomeKeys(IrisDimension dimension, IrisData data) {
        LinkedHashSet<String> keys = new LinkedHashSet<>();
        for (IrisBiome irisBiome : dimension.getReachableBiomes(() -> data)) {
            String derivative = NativeResourceKeys.normalize(irisBiome.getStructureDerivativeKey());
            if (derivative != null) {
                keys.add(derivative);
            }
        }
        return Set.copyOf(keys);
    }

    /** The biome keys every recorded generation epoch registered, so a restored world keeps them reachable. */
    static Set<String> retainedBiomeKeys(Engine engine) {
        if (!(engine instanceof IrisEngine irisEngine)) {
            return Set.of();
        }
        GenerationHistoryRuntimeRouter router = irisEngine.getGenerationHistoryRuntimeRouter().orElse(null);
        if (router == null) {
            return Set.of();
        }
        LinkedHashSet<String> keys = new LinkedHashSet<>();
        Collection<GenerationEpoch> epochs = router.history().manifest().epochs();
        for (GenerationEpoch epoch : epochs) {
            GenerationRegistryContract contract = epoch.registryContract();
            for (GenerationRegistryContract.PhysicalResourceKey key : contract.definitions().keySet()) {
                if (GenerationRegistryContractFactory.BIOME_REGISTRY.equals(key.registryKey())) {
                    keys.add(key.resourceKey());
                }
            }
        }
        return Set.copyOf(keys);
    }

    static boolean isGeneratedBiomeKey(String key, Set<String> generatedBiomeKeys) {
        return key != null && generatedBiomeKeys.contains(key.toLowerCase(Locale.ROOT));
    }

    static Set<String> requireConfiguredStructureBiomeKeys(Set<String> configuredBiomeKeys) {
        if (configuredBiomeKeys == null || configuredBiomeKeys.isEmpty()) {
            throw new IllegalStateException("Iris has no configured structure biomes");
        }
        return configuredBiomeKeys;
    }

    /** True when an emittable visible key is unregistered, so the plains fallback can appear in chunks. */
    <H> boolean needsVisibleFallback(NativeBiomeSourceAccess.RegistryView<H> registry) {
        if (visibleFallbackPossible) {
            return true;
        }
        for (String key : visibleEmittable) {
            if (registry.lookup(key) == null) {
                return true;
            }
        }
        return false;
    }

    private static ModdedBiomeKeySets collectFromEngine(ModdedBiomePolicy.RuntimeCallbacks runtime, Engine engine,
                                                        long generation) {
        LinkedHashSet<String> structureRequired = new LinkedHashSet<>(collectStructureBiomeKeys(
                engine.getDimension(), engine.getData()));
        structureRequired.addAll(runtime.retainedBiomeKeys().apply(engine));
        LinkedHashSet<String> visibleRequired = new LinkedHashSet<>();
        LinkedHashSet<String> visibleEmittable = new LinkedHashSet<>();
        boolean visibleFallbackPossible = false;
        for (OwnedBiome ownedBiome : OwnedBiome.reachableIn(engine)) {
            if (ownedBiome.biome().isCustom()) {
                addCustomBiomeKeys(ownedBiome, visibleRequired, visibleEmittable);
                continue;
            }
            for (String key : ownedBiome.authoredVanillaKeys()) {
                visibleFallbackPossible |= !addVisibleBiomeKey(visibleEmittable, key);
            }
        }
        LinkedHashSet<String> visibleOnly = new LinkedHashSet<>(visibleEmittable);
        visibleOnly.removeAll(structureRequired);
        visibleOnly.removeAll(visibleRequired);
        return new ModdedBiomeKeySets(
                generation,
                Set.copyOf(structureRequired),
                Set.copyOf(visibleRequired),
                Set.copyOf(visibleOnly),
                Set.copyOf(visibleEmittable),
                visibleFallbackPossible
        );
    }

    private static void addCustomBiomeKeys(OwnedBiome ownedBiome, Set<String> visibleRequired,
                                           Set<String> visibleEmittable) {
        for (IrisBiomeCustom customBiome : ownedBiome.biome().getCustomDerivitives()) {
            String customKey = ownedBiome.data().customBiomeResourceKey(ownedBiome.dimension(), customBiome);
            visibleRequired.add(customKey);
            visibleEmittable.add(customKey);
        }
    }

    private static boolean addVisibleBiomeKey(Set<String> target, String key) {
        String normalized = NativeResourceKeys.normalize(key);
        if (normalized == null) {
            return false;
        }
        target.add(normalized);
        return true;
    }
}
