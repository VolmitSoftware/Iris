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

package art.arcane.iris.structure.placement;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.graph.StructureGraphCatalog;
import art.arcane.iris.structure.nativegen.IrisNativeStructure;
import art.arcane.iris.structure.nativegen.NativeStructurePlacementPlanner;
import art.arcane.iris.structure.nativegen.NativeStructureSuppression;
import art.arcane.volmlib.util.collection.KList;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The structure placements of an engine's dimension, regions and reachable biomes, with the keys they place and
 * the vanilla sources they replace. Building it validates every placement, so a broken reference fails here
 * instead of during generation.
 */
final class StructurePlacementIndex {
    private static final Pattern NAMESPACED_RESOURCE_KEY = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");

    /** Indexes of live engines; each engine invalidates its own entry when it closes. */
    private static final Cache<StructureWorld, Stamped> CACHE = Caffeine.newBuilder().build();
    private static final StructurePlacementIndex EMPTY = new StructurePlacementIndex(
            Collections.emptySet(), Collections.emptySet(), Collections.emptySet(), Collections.emptySet(),
            Collections.emptySet(), Collections.emptyList());

    private final Set<String> loadKeys;
    private final Set<String> normalizedLoadKeys;
    private final Set<String> vanillaAliases;
    private final Set<String> suppressedVanillaSources;
    private final Set<String> nativeKeys;
    private final List<IrisStructurePlacement> placements;

    private StructurePlacementIndex(Set<String> loadKeys, Set<String> normalizedLoadKeys,
                                    Set<String> vanillaAliases, Set<String> suppressedVanillaSources,
                                    Set<String> nativeKeys, List<IrisStructurePlacement> placements) {
        this.loadKeys = loadKeys;
        this.normalizedLoadKeys = normalizedLoadKeys;
        this.vanillaAliases = vanillaAliases;
        this.suppressedVanillaSources = suppressedVanillaSources;
        this.nativeKeys = nativeKeys;
        this.placements = placements;
    }

    static StructurePlacementIndex of(StructureWorld engine) {
        if (engine == null) {
            return EMPTY;
        }
        if (engine.getData() == null || engine.getDimension() == null) {
            throw new IllegalStateException("Iris structure index requires a fully bound engine and dimension");
        }
        if (engine.isClosed()) {
            return build(engine);
        }
        long revision = structureRevision(engine);
        return CACHE.asMap().compute(engine, (ignored, cached) -> cached != null && cached.revision() == revision
                ? cached : new Stamped(revision, build(engine))).index();
    }

    private static long structureRevision(StructureWorld engine) {
        IrisData data = engine.getData();
        return data == null ? 0L : data.getStructureResourceRevision();
    }

    /** An index together with the pack's structure revision it was built from. */
    private record Stamped(long revision, StructurePlacementIndex index) {
    }

    static void invalidate(StructureWorld engine) {
        CACHE.invalidate(engine);
    }

    Set<String> loadKeys() {
        return loadKeys;
    }

    List<IrisStructurePlacement> placements() {
        return placements;
    }

    boolean places(String normalizedKey) {
        return normalizedLoadKeys.contains(normalizedKey) || vanillaAliases.contains(normalizedKey);
    }

    boolean placesNative(String normalizedKey) {
        return nativeKeys.contains(normalizedKey);
    }

    boolean suppressesVanilla(String normalizedKey) {
        return suppressedVanillaSources.contains(normalizedKey);
    }

    private static StructurePlacementIndex build(StructureWorld engine) {
        Builder builder = new Builder(engine.getData());
        builder.addAll(engine.getDimension().getStructures(), true);
        KList<IrisRegion> regions = engine.getDimension().getAllRegions(engine);
        if (regions != null) {
            for (IrisRegion region : regions) {
                builder.addAll(region == null ? null : region.getStructures(), false);
            }
        }
        KList<IrisBiome> biomes = engine.getDimension().getReachableBiomes(engine);
        if (biomes != null) {
            for (IrisBiome biome : biomes) {
                builder.addAll(biome == null ? null : biome.getStructures(), false);
            }
        }
        return builder.build();
    }

    private static final class Builder {
        private final IrisData data;
        private final Set<String> loadKeys = new LinkedHashSet<>();
        private final Set<String> normalizedLoadKeys = new LinkedHashSet<>();
        private final Set<String> vanillaAliases = new LinkedHashSet<>();
        private final Set<String> suppressedVanillaSources = new LinkedHashSet<>();
        private final List<IrisStructurePlacement> placements = new ArrayList<>();

        private Builder(IrisData data) {
            this.data = data;
        }

        private void addAll(KList<IrisStructurePlacement> source, boolean allowNativeSuppression) {
            if (source == null) {
                return;
            }
            for (IrisStructurePlacement placement : source) {
                add(placement, allowNativeSuppression);
            }
        }

        private void add(IrisStructurePlacement placement, boolean allowNativeSuppression) {
            if (placement == null) {
                throw new IllegalStateException("Iris structure placement list contains a null placement");
            }
            if (placement.getDistribution() == null) {
                throw new IllegalStateException("Iris structure placement is missing its distribution");
            }
            NativeStructurePlacementPlanner.validateBackend(placement);
            boolean replacesNative = NativeStructureSuppression.REPLACE_SOURCE == placement.getNativeSuppression();
            if (replacesNative && !allowNativeSuppression) {
                throw new IllegalStateException("REPLACE_SOURCE is only valid on dimension-level structure placements");
            }
            if (placement.hasNativeStructures()) {
                addNativeSources(placement, replacesNative);
            } else {
                addIrisStructures(placement, replacesNative);
            }
            placements.add(placement);
        }

        private void addNativeSources(IrisStructurePlacement placement, boolean replacesNative) {
            for (IrisNativeStructure nativeStructure : placement.getNativeStructures()) {
                if (nativeStructure == null || !isNamespacedResourceKey(nativeStructure.getStructure())) {
                    throw new IllegalStateException("Native structure placement contains an invalid structure key");
                }
                String sourceKey = nativeStructure.getStructure();
                String normalizedSourceKey = StructureKeys.normalize(sourceKey);
                loadKeys.add(sourceKey);
                normalizedLoadKeys.add(normalizedSourceKey);
                vanillaAliases.add(normalizedSourceKey);
                if (replacesNative) {
                    suppressedVanillaSources.add(normalizedSourceKey);
                }
            }
        }

        private void addIrisStructures(IrisStructurePlacement placement, boolean replacesNative) {
            for (String structureKey : placement.getStructures()) {
                IrisStructure structure = loadReferencedStructure(structureKey, replacesNative);
                loadKeys.add(structureKey);
                normalizedLoadKeys.add(StructureKeys.normalize(structureKey));
                if (structure.getLoadKey() != null && !structure.getLoadKey().isBlank()) {
                    loadKeys.add(structure.getLoadKey());
                    normalizedLoadKeys.add(StructureKeys.normalize(structure.getLoadKey()));
                }
                if (structure.getVanillaSource() != null && !structure.getVanillaSource().isBlank()) {
                    vanillaAliases.add(StructureKeys.normalize(structure.getVanillaSource()));
                }
                if (replacesNative) {
                    suppressedVanillaSources.add(StructureKeys.normalize(replacedVanillaSource(structureKey, structure)));
                }
            }
        }

        private IrisStructure loadReferencedStructure(String structureKey, boolean replacesNative) {
            if (structureKey == null || structureKey.isBlank()) {
                throw new IllegalStateException(replacesNative
                        ? "REPLACE_SOURCE contains a blank Iris structure reference"
                        : "Iris structure placement contains a blank structure reference");
            }
            IrisStructure structure = data.load(IrisStructure.class, structureKey, false);
            if (structure == null) {
                throw new IllegalStateException((replacesNative
                        ? "REPLACE_SOURCE references missing Iris structure '"
                        : "Iris structure placement references missing structure '")
                        + structureKey + "'");
            }
            return structure;
        }

        private String replacedVanillaSource(String structureKey, IrisStructure structure) {
            String vanillaSource = structure.getVanillaSource();
            if (!isNamespacedResourceKey(vanillaSource)) {
                throw new IllegalStateException("REPLACE_SOURCE structure '" + structureKey
                        + "' must declare a valid namespaced vanillaSource");
            }
            if (!StructureGraphCatalog.guaranteesRuntimeOutput(data, structure)) {
                throw new IllegalStateException("REPLACE_SOURCE structure '" + structureKey
                        + "' is not runtime-viable; native generation will not be used as a fallback");
            }
            return vanillaSource;
        }

        private static boolean isNamespacedResourceKey(String key) {
            return key != null && NAMESPACED_RESOURCE_KEY.matcher(key).matches();
        }

        private StructurePlacementIndex build() {
            return new StructurePlacementIndex(
                    Collections.unmodifiableSet(loadKeys),
                    Collections.unmodifiableSet(normalizedLoadKeys),
                    Collections.unmodifiableSet(vanillaAliases),
                    Collections.unmodifiableSet(suppressedVanillaSources),
                    nativeKeysOf(placements),
                    List.copyOf(placements));
        }

        private static Set<String> nativeKeysOf(List<IrisStructurePlacement> placements) {
            Set<String> nativeKeys = new LinkedHashSet<>();
            for (IrisStructurePlacement placement : placements) {
                if (!placement.hasNativeStructures()) {
                    continue;
                }
                for (IrisNativeStructure source : placement.getNativeStructures()) {
                    if (source != null) {
                        nativeKeys.add(StructureKeys.normalize(source.getStructure()));
                    }
                }
            }
            return Collections.unmodifiableSet(nativeKeys);
        }
    }
}
