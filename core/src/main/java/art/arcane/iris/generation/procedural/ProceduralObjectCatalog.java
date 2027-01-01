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

package art.arcane.iris.generation.procedural;

import art.arcane.iris.generation.procedural.part.ProceduralObject;
import art.arcane.iris.generation.procedural.part.ResolvedProceduralObject;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.math.RNG;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;

/**
 * The pack's procedural objects, each read from {@code procedural/<path>.json} and placed from any object placement
 * as {@code procedural/<path>}, or one variant as {@code procedural/<path>#<index>}. Variants are baked on first use.
 */
public final class ProceduralObjectCatalog {
    public static final String KEY_PREFIX = "procedural/";
    public static final char VARIANT_SEPARATOR = '#';

    private final IrisData data;
    private volatile Map<String, Optional<ProceduralVariants>> variantsByPath = new ConcurrentHashMap<>();

    public ProceduralObjectCatalog(IrisData data) {
        this.data = data;
    }

    /** Whether {@code key} names a procedural object rather than a pack object. */
    public static boolean isProceduralKey(String key) {
        return key != null && key.startsWith(KEY_PREFIX);
    }

    /** The variant {@code key} pins, or for a key naming the whole pool the one {@code rng} picks; empty when none. */
    public Optional<IrisObject> object(String key, RNG rng) {
        ObjectKey parsed = ObjectKey.parse(key);
        return variantsNamedBy(parsed).flatMap(variants -> parsed.isPinned() ? variants.variant(parsed.variantIndex()) : variants.variant(rng));
    }

    /** The key of the variant {@link #object(String, RNG)} gives for the same random, found without baking it; empty when none. */
    public Optional<String> drawnKey(String key, RNG rng) {
        ObjectKey parsed = ObjectKey.parse(key);
        return variants(parsed).map(variants -> variants.variantKey(parsed.isPinned() ? parsed.variantIndex() : rng.i(variants.variantCount())));
    }

    /** Whether {@code keys} holds {@code key}, a variant of the recipe it names or the recipe it is a variant of. */
    public static boolean contains(Collection<String> keys, String key) {
        if (keys.contains(key)) return true;
        if (!isProceduralKey(key)) return false;
        ObjectKey parsed = ObjectKey.parse(key);
        for (String other : keys) {
            if (parsed.matches(ObjectKey.parse(other))) return true;
        }
        return false;
    }

    /** Whether two keys may name the same object: equal ones, or a recipe and one of its variants. */
    public static boolean mayBeSame(String key, String other) {
        if (key.equals(other)) {
            return true;
        }
        return ObjectKey.parse(key).matches(ObjectKey.parse(other));
    }

    /**
     * The variant {@code key} pins, or for a key naming the whole pool its first variant, so a caller without a random
     * stream still gets the same object every time; empty when none.
     */
    public Optional<IrisObject> object(String key) {
        ObjectKey parsed = ObjectKey.parse(key);
        return variantsNamedBy(parsed).flatMap(variants -> parsed.isPinned()
                ? variants.variant(parsed.variantIndex())
                : variants.first());
    }

    /**
     * The object {@code key} names for one spot: a pooled variant when the host decided nothing about it, else one baked
     * from its inputs. A pinned variant keeps its own draw, changed by the inputs; empty when there is none.
     */
    public Optional<IrisObject> object(String key, ProceduralInputs inputs, long spotSeed) {
        if (inputs.isEmpty()) {
            return object(key, new RNG(spotSeed));
        }
        ObjectKey parsed = ObjectKey.parse(key);
        return variants(parsed).flatMap(variants -> parsed.isPinned() ? variants.variant(parsed.variantIndex(), inputs) : variants.bake(inputs, spotSeed));
    }

    /** Whether {@code key} names a recipe with a {@code room} param, which is grown for the cave it stands in. */
    public boolean takesRoom(String key) {
        return variantsNamedBy(ObjectKey.parse(key)).filter(variants -> variants.takes(ProceduralInputs.ROOM)).isPresent();
    }

    /**
     * For a recipe with a {@code room} param, a variant grown to suit a cave room of this height in blocks; the pinned
     * one, or the one {@code rng} picks. Empty when the recipe has no such param or there is none.
     */
    public Optional<IrisObject> objectForRoom(String key, int roomHeight, RNG rng) {
        ObjectKey parsed = ObjectKey.parse(key);
        return variantsNamedBy(parsed).filter(variants -> variants.takes(ProceduralInputs.ROOM) && parsed.variantIndex() < variants.variantCount())
                .flatMap(variants -> variants.roomVariant(roomHeight, parsed.isPinned() ? parsed.variantIndex() : rng.i(variants.variantCount())));
    }

    /** Everything {@link #objectForRoom} may give for the room heights a placement allows, baked or not. */
    public List<PooledVariant> pooledInRooms(String key, IntPredicate allowed) {
        ObjectKey parsed = ObjectKey.parse(key);
        return variants(parsed).filter(variants -> variants.takes(ProceduralInputs.ROOM)).map(variants -> variants.roomVariants(allowed,
                parsed.isPinned() ? IntStream.of(parsed.variantIndex()) : IntStream.range(0, variants.variantCount()))).orElse(List.of());
    }

    /** The variants {@code key} names, pinned to one or not; empty when the pack has no such object or the server lacks its blocks. */
    public Optional<ProceduralVariants> variants(String key) {
        return variants(ObjectKey.parse(key));
    }

    private Optional<ProceduralVariants> variants(ObjectKey parsed) {
        return variantsNamedBy(parsed).filter(pool -> parsed.variantIndex() < pool.variantCount());
    }

    /** Every variant {@code key} may place, baked: the one it pins, or the whole pool. */
    public List<IrisObject> placeable(String key) {
        return pooled(key).stream().map(PooledVariant::object).flatMap(Optional::stream).toList();
    }

    /** Every variant {@code key} may place, baked or not. */
    public List<PooledVariant> pooled(String key) {
        ObjectKey parsed = ObjectKey.parse(key);
        return variants(parsed).map(variants -> parsed.isPinned() ? List.of(variants.pool().get(parsed.variantIndex())) : variants.pool())
                .orElse(List.of());
    }

    /** The key of every definition the pack has, naming its whole variant pool. */
    public List<String> definitionKeys() {
        ResourceLoader<ProceduralObject> loader = data.getProceduralObjectLoader();
        if (loader == null) {
            return List.of();
        }
        return Arrays.stream(loader.getPossibleKeys()).map(path -> KEY_PREFIX + path).toList();
    }

    /** Forgets every baked variant, so the next lookup bakes from the definitions as they are now. */
    public void invalidate() {
        // A recipe still being read goes into the old map, so nobody finds it afterwards.
        variantsByPath = new ConcurrentHashMap<>();
    }

    public static String definitionPath(String key) {
        return ObjectKey.parse(key).path();
    }

    public static boolean validReference(String key, int count) {
        ObjectKey parsed = ObjectKey.parse(key);
        return !parsed.path().isEmpty() && parsed.variantIndex() < count;
    }

    private Optional<ProceduralVariants> variantsNamedBy(ObjectKey key) {
        if (key.path().isEmpty()) return Optional.empty();
        Map<String, Optional<ProceduralVariants>> kept = variantsByPath;
        Optional<ProceduralVariants> known = kept.get(key.path());
        if (known == null) {
            // Read outside the map, whose locks would hold up other recipes meanwhile. All callers get the same pool.
            Optional<ProceduralVariants> read = resolve(key.path());
            known = kept.putIfAbsent(key.path(), read);
            return known == null ? read : known;
        }
        return known;
    }

    private Optional<ProceduralVariants> resolve(String path) {
        ResourceLoader<ProceduralObject> loader = data.getProceduralObjectLoader();
        if (loader == null) {
            return Optional.empty();
        }
        ProceduralObject definition = loader.load(path, false);
        if (definition == null || definition.isCompatExcluded()) {
            return Optional.empty();
        }
        return Optional.of(new ResolvedProceduralObject(path, definition, data));
    }

    /** A procedural object key split into the definition's path and, when it pins one, a variant index. */
    private record ObjectKey(String path, int variantIndex) {
        private static final int UNPINNED = -1;

        private static final ObjectKey INVALID = new ObjectKey("", UNPINNED);

        boolean matches(ObjectKey other) {
            return !path.isEmpty() && path.equals(other.path)
                    && (!isPinned() || !other.isPinned() || variantIndex == other.variantIndex);
        }

        static ObjectKey parse(String key) {
            if (!isProceduralKey(key)) return INVALID;
            int separator = key.indexOf(VARIANT_SEPARATOR, KEY_PREFIX.length());
            String path = key.substring(KEY_PREFIX.length(), separator < 0 ? key.length() : separator);
            if (path.isBlank() || path.startsWith("/") || path.contains("..") || path.contains("\\")
                    || path.contains("//") || path.endsWith("/")) return INVALID;
            if (separator < 0) return new ObjectKey(path, UNPINNED);
            int digits = key.length() - separator - 1;
            if (digits < 1 || digits > 2) return INVALID;
            int first = key.charAt(separator + 1) - '0';
            if (first < 0 || first > 9) return INVALID;
            if (digits == 1) return new ObjectKey(path, first);
            int second = key.charAt(separator + 2) - '0';
            if (first == 0 || second < 0 || second > 9) return INVALID;
            return new ObjectKey(path, first * 10 + second);
        }

        boolean isPinned() {
            return variantIndex != UNPINNED;
        }
    }
}
