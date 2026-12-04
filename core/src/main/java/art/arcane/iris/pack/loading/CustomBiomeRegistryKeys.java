/*
 * Iris is a World Generator for Minecraft Bukkit Servers
 * Copyright (c) 2022 Arcane Arts (Volmit Software)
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

package art.arcane.iris.pack.loading;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.spi.PlatformGenerationRegistry;
import art.arcane.iris.world.history.GenerationRegistryContract;
import art.arcane.iris.world.history.GenerationRegistryContractFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * The registry keys a pack's custom biomes are registered under: content-addressed through the pack's content
 * gate, or exactly as recorded once the pack is bound to the registry contract of an immutable epoch.
 */
final class CustomBiomeRegistryKeys {
    private static final int CUSTOM_BIOME_KEY_CACHE_LIMIT = 4096;

    private final Supplier<ContentGate> contentGate;
    private final Map<IrisDimension, Map<String, String>> dimensionCustomBiomeResourceKeys =
            Collections.synchronizedMap(new IdentityHashMap<>());
    private volatile GenerationRegistryContract generationRegistryContract;
    private volatile GenerationRegistryContractFactory.CustomBiomeResourceResolver customBiomeResourceResolver;
    private volatile CustomBiomeKeyCache customBiomeKeyCache;

    CustomBiomeRegistryKeys(Supplier<ContentGate> contentGate) {
        this.contentGate = contentGate;
    }

    boolean hasContract() {
        return generationRegistryContract != null;
    }

    void bind(GenerationRegistryContract contract) {
        GenerationRegistryContract required = Objects.requireNonNull(contract, "contract");
        if (generationRegistryContract != null && !generationRegistryContract.equals(required)) {
            throw new IllegalStateException("Iris data is already bound to another generation registry contract.");
        }
        generationRegistryContract = required;
        customBiomeResourceResolver = new GenerationRegistryContractFactory.CustomBiomeResourceResolver(
                required,
                PlatformGenerationRegistry::contentAddressedCustomBiomeResourceKey
        );
        clearDimensionKeys();
    }

    void clearDimensionKeys() {
        synchronized (dimensionCustomBiomeResourceKeys) {
            dimensionCustomBiomeResourceKeys.clear();
        }
    }

    String resourceKey(IrisDimension dimension, IrisBiomeCustom customBiome) {
        IrisDimension requiredDimension = Objects.requireNonNull(dimension, "dimension");
        IrisBiomeCustom requiredBiome = Objects.requireNonNull(customBiome, "customBiome");
        GenerationRegistryContractFactory.CustomBiomeResourceResolver resolver = customBiomeResourceResolver;
        ContentGate gate = resolver == null ? contentGate.get() : null;
        Object owner = resolver == null ? gate : resolver;
        CustomBiomeKeyCache cache = customBiomeKeyCache;
        if (cache == null || cache.owner() != owner) {
            cache = new CustomBiomeKeyCache(owner, new ConcurrentHashMap<>());
            customBiomeKeyCache = cache;
        }
        CustomBiomeKey key = new CustomBiomeKey(requiredDimension.getLoadKey(), requiredBiome);
        String cached = cache.keys().get(key);
        if (cached != null) {
            return cached;
        }
        String resolved = resolveCustomBiomeResourceKey(requiredDimension, requiredBiome, resolver, gate);
        if (cache.keys().size() >= CUSTOM_BIOME_KEY_CACHE_LIMIT) {
            cache.keys().clear();
        }
        cache.keys().put(key, resolved);
        return resolved;
    }

    private String resolveCustomBiomeResourceKey(
            IrisDimension requiredDimension,
            IrisBiomeCustom requiredBiome,
            GenerationRegistryContractFactory.CustomBiomeResourceResolver resolver,
            ContentGate gate
    ) {
        if (resolver != null) {
            try {
                return resolver.resolve(
                        requiredDimension.getLoadKey(),
                        requiredBiome
                );
            } catch (IOException failure) {
                throw new IllegalStateException("Immutable Iris epoch has no registry mapping for custom biome '"
                        + requiredDimension.getLoadKey() + ":" + requiredBiome.getId() + "'.", failure);
            }
        }
        return GenerationRegistryContractFactory.customBiomeResourceKey(
                requiredDimension.getLoadKey(),
                requiredBiome,
                gate
        );
    }

    /** Every custom biome of the dimension by its logical key, mapped to the registry key it is registered under. */
    Map<String, String> logicalKeys(IrisDimension dimension, DataProvider provider) {
        synchronized (dimensionCustomBiomeResourceKeys) {
            Map<String, String> cached = dimensionCustomBiomeResourceKeys.get(dimension);
            if (cached != null) {
                return cached;
            }
            String namespace = dimension.getLoadKey().toLowerCase(Locale.ROOT);
            Map<String, String> resolved = new LinkedHashMap<>();
            List<IrisBiome> registryBiomes = new ArrayList<>(dimension.getAllBiomes(provider));
            registryBiomes.addAll(dimension.getReachableBiomes(provider));
            for (IrisBiome biome : registryBiomes) {
                if (biome == null || !biome.isCustom()) {
                    continue;
                }
                for (IrisBiomeCustom customBiome : biome.getCustomDerivitives()) {
                    if (customBiome == null || customBiome.getId() == null || customBiome.getId().isBlank()) {
                        continue;
                    }
                    String logicalKey = namespace + ":" + customBiome.getId().toLowerCase(Locale.ROOT);
                    String physicalKey = resourceKey(dimension, customBiome);
                    resolved.merge(logicalKey, physicalKey,
                            (first, second) -> first.compareTo(second) <= 0 ? first : second);
                }
            }
            Map<String, String> immutable = Map.copyOf(resolved);
            dimensionCustomBiomeResourceKeys.put(dimension, immutable);
            return immutable;
        }
    }

    private record CustomBiomeKeyCache(Object owner, ConcurrentHashMap<CustomBiomeKey, String> keys) {
    }

    private static final class CustomBiomeKey {
        private final String dimensionKey;
        private final IrisBiomeCustom biome;
        private final int hash;

        private CustomBiomeKey(String dimensionKey, IrisBiomeCustom biome) {
            this.dimensionKey = dimensionKey;
            this.biome = biome;
            hash = 31 * Objects.hashCode(dimensionKey) + System.identityHashCode(biome);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof CustomBiomeKey key && key.biome == biome && Objects.equals(key.dimensionKey, dimensionKey);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }
}
