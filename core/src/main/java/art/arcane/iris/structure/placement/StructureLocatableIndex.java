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

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.nativegen.IrisNativeStructure;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * The structure keys {@code /locate} can find on an engine: keys of placed structures whose placement can start
 * anywhere in the world, split into editable Iris structures and native registry structures.
 */
final class StructureLocatableIndex {
    /** Indexes of live engines; each engine invalidates its own entry when it closes. */
    private static final Cache<StructureWorld, Stamped> CACHE = Caffeine.newBuilder().build();
    private static final StructureLocatableIndex EMPTY = new StructureLocatableIndex(
            KeySet.EMPTY, KeySet.EMPTY, KeySet.EMPTY);

    private final KeySet all;
    private final KeySet editable;
    private final KeySet nativeStructures;

    private StructureLocatableIndex(KeySet all, KeySet editable, KeySet nativeStructures) {
        this.all = all;
        this.editable = editable;
        this.nativeStructures = nativeStructures;
    }

    static StructureLocatableIndex of(StructureWorld engine) {
        if (engine == null) {
            return EMPTY;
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
    private record Stamped(long revision, StructureLocatableIndex index) {
    }

    static void invalidate(StructureWorld engine) {
        CACHE.invalidate(engine);
    }

    KeySet all() {
        return all;
    }

    KeySet editable() {
        return editable;
    }

    KeySet nativeStructures() {
        return nativeStructures;
    }

    private static StructureLocatableIndex build(StructureWorld engine) {
        IrisData data = engine.getData();
        KeySetBuilder all = new KeySetBuilder();
        KeySetBuilder editable = new KeySetBuilder();
        KeySetBuilder nativeStructures = new KeySetBuilder();
        for (IrisStructurePlacement placement : StructurePlacementIndex.of(engine).placements()) {
            if (!StructureSearchCatalog.isSearchable(engine, placement)) {
                continue;
            }
            if (placement.hasNativeStructures()) {
                for (IrisNativeStructure source : placement.getNativeStructures()) {
                    all.add(source.getStructure());
                    nativeStructures.add(source.getStructure());
                }
                continue;
            }
            for (String structureKey : placement.getStructures()) {
                IrisStructure structure = data.load(IrisStructure.class, structureKey, false);
                if (structure == null) {
                    throw new IllegalStateException(
                            "Iris structure placement references missing structure '" + structureKey + "'");
                }
                for (String key : new String[]{structureKey, structure.getLoadKey(), structure.getVanillaSource()}) {
                    all.add(key);
                    editable.add(key);
                }
            }
        }
        return new StructureLocatableIndex(all.build(), editable.build(), nativeStructures.build());
    }

    /** Locatable keys as authored, for suggestions, and lower-cased, for lookups. */
    record KeySet(Set<String> keys, Set<String> normalizedKeys) {
        private static final KeySet EMPTY = new KeySet(Collections.emptySet(), Collections.emptySet());

        boolean contains(String key) {
            return normalizedKeys.contains(StructureKeys.normalize(key));
        }
    }

    private static final class KeySetBuilder {
        private final Set<String> keys = new LinkedHashSet<>();
        private final Set<String> normalizedKeys = new LinkedHashSet<>();

        private void add(String key) {
            if (key == null || key.isBlank()) {
                return;
            }
            String trimmedKey = key.trim();
            keys.add(trimmedKey);
            normalizedKeys.add(StructureKeys.normalize(trimmedKey));
        }

        private KeySet build() {
            return new KeySet(Collections.unmodifiableSet(keys), Collections.unmodifiableSet(normalizedKeys));
        }
    }
}
