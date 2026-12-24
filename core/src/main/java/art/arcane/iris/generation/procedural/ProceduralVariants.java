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

import art.arcane.iris.generation.procedural.part.PartTrace;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.iris.pack.PackLimits;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.math.RNG;
import com.google.gson.JsonParseException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;

/**
 * The pool of variants one procedural definition bakes, placed through the object key {@code procedural/<path>}: a
 * placement picks one variant per object it places, or always the same one with {@code procedural/<path>#<index>}.
 */
public abstract class ProceduralVariants {
    /** The index of an object baked for one spot instead of as one of the pool's variants. */
    protected static final int SPOT = -1;
    private static final long VARIANT_SEED_STRIDE = 7919L;

    private final String path;
    private final long seed;
    private final int variantCount;
    private final IrisData data;
    private final BakedVariants cache = new BakedVariants();
    private final Map<RoomVariant, BakedVariants> byRoom = new ConcurrentHashMap<>();
    /** Why the pool can not be baked, only touched while the cache bakes; null when nothing is known to be wrong. */
    private RuntimeException failure;

    protected ProceduralVariants(String path, long seed, int variantCount, IrisData data) {
        this.path = path;
        this.seed = seed;
        if (variantCount < PackLimits.MIN_PROCEDURAL_VARIANTS || variantCount > PackLimits.MAX_PROCEDURAL_VARIANTS) {
            throw new IllegalArgumentException("Expected " + PackLimits.MIN_PROCEDURAL_VARIANTS + " to " + PackLimits.MAX_PROCEDURAL_VARIANTS + " variants for " + path);
        }
        this.variantCount = variantCount;
        this.data = data;
    }

    /**
     * The shape an object is baked as; null when it has no blocks.
     *
     * @param index  the variant, drawn with its own seeded stream; {@link #SPOT} for an object of its own
     * @param inputs what its host decided
     */
    protected abstract ProceduralShape generate(int index, ProceduralInputs inputs, RNG rng, ObjectBuilder blocks, BakeProfile profile);

    final ProceduralShape generate(int index, RNG rng, ObjectBuilder blocks, BakeProfile profile) {
        return generate(index, ProceduralInputs.NONE, rng, blocks, profile);
    }

    /** Whether the definition has a param of this name for hosts to set. */
    public abstract boolean takes(String param);

    /** Where the pack keeps the definition, under {@code procedural/}, like {@code trees/oak}. */
    public String path() {
        return path;
    }

    /** The key placements name the whole pool by, like {@code procedural/trees/oak}. */
    public String key() {
        return ProceduralObjectCatalog.KEY_PREFIX + path;
    }

    /** The key variant {@code index} is placed under, like {@code procedural/trees/oak#0}. */
    public String variantKey(int index) {
        return key() + ProceduralObjectCatalog.VARIANT_SEPARATOR + index;
    }

    /** How many variants the definition asks for, known without baking; a variant may still bake no blocks. */
    public int variantCount() {
        return variantCount;
    }

    public abstract boolean isTree();

    public abstract PartTrace trace(IrisObject object);

    /** Every variant, baked on first use. A recipe that can not be baked fails the same way every time, without being tried again. */
    public List<IrisObject> variants() {
        return java.util.Collections.unmodifiableList(cache.get(this::bakePool));
    }

    private KList<IrisObject> bakePool() {
        if (failure != null) {
            throw failure;
        }
        try {
            return new KList<>(bake(newBuilder(), BakeProfile.NONE));
        } catch (IllegalArgumentException | JsonParseException wrongRecipe) {
            failure = wrongRecipe;
            throw wrongRecipe;
        }
    }

    /** Bakes every variant again the way world generation does, without keeping them, and times each stage. */
    public BakeProfile profile() {
        BakeProfile profile = new BakeProfile();
        bake(newBuilder(), profile);
        return profile;
    }

    /** One of the variants, picked with {@code rng}; empty when none baked. */
    public Optional<IrisObject> variant(RNG rng) {
        List<IrisObject> all = variants();
        return all.isEmpty() ? Optional.empty() : Optional.of(all.get(rng.i(all.size())));
    }

    /** The variant baked at {@code index}; empty when it baked no blocks or the definition asks for fewer. */
    public Optional<IrisObject> variant(int index) {
        String key = variantKey(index);
        return variants().stream().filter(variant -> key.equals(variant.getLoadKey())).findFirst();
    }

    /**
     * Variant {@code index} grown to suit a room {@code height} blocks tall. Heights are rounded down, so nearby rooms
     * share an object and it always fits; empty when it has no blocks or the recipe can not be grown to that height.
     */
    public Optional<IrisObject> roomVariant(int height, int index) {
        RoomVariant wanted = new RoomVariant(RoomVariant.rounded(height), index);
        return byRoom.computeIfAbsent(wanted, ignored -> new BakedVariants()).get(() -> bakeFor(wanted)).stream().findFirst();
    }

    /** Every object {@link #roomVariant} gives for these variants in rooms of the heights {@code allowed} accepts. */
    List<IrisObject> roomVariants(IntPredicate allowed, IntStream indices) {
        int[] heights = IntStream.rangeClosed(1, RoomVariant.LARGEST_HEIGHT).filter(allowed).map(RoomVariant::rounded).distinct().toArray();
        return indices.boxed().flatMap(index -> Arrays.stream(heights).mapToObj(height -> roomVariant(height, index)))
                .flatMap(Optional::stream).toList();
    }

    private KList<IrisObject> bakeFor(RoomVariant room) {
        ProceduralInputs inputs = new ProceduralInputs(Map.of(ProceduralInputs.ROOM, (double) room.height()), null, OptionalDouble.empty());
        try {
            return new KList<>(variant(room.index(), inputs).stream().toList());
        } catch (IllegalArgumentException | JsonParseException wrongHeight) {
            IrisLogging.warnOnce(IrisData.onceKey(data, "procedural-room", path), key() + " can not be grown for a cave room "
                    + room.height() + " blocks tall: " + wrongHeight.getMessage());
            return new KList<>();
        }
    }

    /** Bakes every variant; variant {@code i} is drawn from {@code seed + i * stride}. */
    private List<IrisObject> bake(ObjectBuilder blocks, BakeProfile profile) {
        List<IrisObject> all = new ArrayList<>();
        for (int i = 0; i < variantCount; i++) {
            IrisObject variant = bakeVariant(i, blocks, profile);
            if (variant != null) all.add(variant);
        }
        return all;
    }

    /** Bake just the requested variant for an interactive preview, leaving the pool untouched. */
    public final Optional<IrisObject> previewVariant(int index) {
        if (index < 0 || index >= variantCount) throw new IllegalArgumentException("Invalid variant " + index);
        return Optional.ofNullable(bakeVariant(index, newBuilder(), BakeProfile.NONE));
    }

    /** Variant {@code index} the way it comes out with these inputs, outside the pool; empty when it has no blocks. */
    public final Optional<IrisObject> variant(int index, ProceduralInputs inputs) {
        return Optional.ofNullable(bake(index, variantKey(index), inputs, variantRng(index), newBuilder(), BakeProfile.NONE));
    }

    /** Bakes one object for a single spot, outside the pool; empty when it has no blocks. */
    public final Optional<IrisObject> bake(ProceduralInputs inputs, long spotSeed) {
        return Optional.ofNullable(bake(SPOT, key(), inputs, new RNG(spotSeed), newBuilder(), BakeProfile.NONE));
    }

    private IrisObject bakeVariant(int index, ObjectBuilder blocks, BakeProfile profile) {
        return bake(index, variantKey(index), ProceduralInputs.NONE, variantRng(index), blocks, profile);
    }

    private IrisObject bake(int index, String name, ProceduralInputs inputs, RNG rng, ObjectBuilder blocks, BakeProfile profile) {
        profile.startVariant();
        ProceduralShape generated = generate(index, inputs, rng, blocks, profile);
        if (generated == null || generated.blocks().isEmpty()) return null;
        IrisObject object = blocks.build(name, generated);
        object.setRecipe(this);
        profile.lap(BakeProfile.Stage.BUILD);
        return object;
    }

    protected final RNG variantRng(int index) {
        return new RNG(variantSeed(index));
    }

    /** What variant {@code index} is drawn from. */
    public final long variantSeed(int index) {
        return seed + (index * VARIANT_SEED_STRIDE);
    }

    /** The index {@code variant} was baked at; -1 when it is not one of these variants. */
    protected final int bakeIndexOf(IrisObject variant) {
        for (int index = 0; index < variantCount; index++) {
            if (variantKey(index).equals(variant.getLoadKey())) {
                return index;
            }
        }
        return -1;
    }

    protected final ObjectBuilder newBuilder() {
        return new ObjectBuilder(data);
    }

    /** The seed every variant is baked from. */
    public final long seed() {
        return seed;
    }

    /** A variant grown for a room of a rounded height. */
    private record RoomVariant(int height, int index) {
        private static final int LARGEST_HEIGHT = 256;
        private static final int STEPS_PER_DOUBLING = 8;

        static int rounded(int height) {
            int inRange = Math.max(1, Math.min(LARGEST_HEIGHT, height));
            int step = Math.max(1, Integer.highestOneBit(inRange) / STEPS_PER_DOUBLING);
            return inRange / step * step;
        }
    }
}
