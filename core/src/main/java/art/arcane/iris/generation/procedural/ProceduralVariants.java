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
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The pool of variants one procedural definition bakes, placed through the object key {@code procedural/<path>}: a
 * placement picks one variant per object it places, or always the same one with {@code procedural/<path>#<index>}.
 */
public abstract class ProceduralVariants {
    private static final long VARIANT_SEED_STRIDE = 7919L;

    private final String path;
    private final long seed;
    private final int variantCount;
    private final IrisData data;
    private final art.arcane.iris.generation.decoration.ProceduralVariants cache =
            new art.arcane.iris.generation.decoration.ProceduralVariants();

    protected ProceduralVariants(String path, long seed, int variantCount, IrisData data) {
        this.path = path;
        this.seed = seed;
        if (variantCount < PackLimits.MIN_PROCEDURAL_VARIANTS || variantCount > PackLimits.MAX_PROCEDURAL_VARIANTS) {
            throw new IllegalArgumentException("Expected " + PackLimits.MIN_PROCEDURAL_VARIANTS + " to " + PackLimits.MAX_PROCEDURAL_VARIANTS + " variants for " + path);
        }
        this.variantCount = variantCount;
        this.data = data;
    }

    /** The shape variant {@code index} is baked as, from its own seeded stream; null when it has no blocks. */
    protected abstract ProceduralShape generate(int index, RNG rng, ObjectBuilder blocks, BakeProfile profile);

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

    /** Every variant, baked on first use. */
    public List<IrisObject> variants() {
        return java.util.Collections.unmodifiableList(cache.get(() -> new KList<>(bake(newBuilder(), BakeProfile.NONE))));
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

    private IrisObject bakeVariant(int index, ObjectBuilder blocks, BakeProfile profile) {
        profile.startVariant();
        ProceduralShape generated = generate(index, variantRng(index), blocks, profile);
        if (generated == null || generated.blocks().isEmpty()) return null;
        IrisObject object = blocks.build(variantKey(index), generated);
        object.setRecipe(this);
        profile.lap(BakeProfile.Stage.BUILD);
        return object;
    }

    protected final RNG variantRng(int index) {
        return new RNG(seed + (index * VARIANT_SEED_STRIDE));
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
}
