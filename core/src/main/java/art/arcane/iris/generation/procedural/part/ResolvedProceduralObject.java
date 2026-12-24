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
package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.BakeProfile;
import art.arcane.iris.generation.procedural.ObjectBuilder;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.procedural.ProceduralShape;
import art.arcane.iris.generation.procedural.ProceduralVariants;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.math.RNG;
import com.google.gson.JsonElement;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

/** The variants of a procedural object, baked by {@link ObjectBaker}. */
public final class ResolvedProceduralObject extends ProceduralVariants {
    private final ProceduralObject definition;
    private final PartOutline outline;
    private final IrisData data;
    private final EmbeddedObjects embeds;
    private volatile JsonElement written;
    private volatile ThemeUse themeUse;

    public ResolvedProceduralObject(String path, ProceduralObject definition, IrisData data) {
        super(path, definition.seed(), definition.variants(), data);
        this.definition = definition;
        this.outline = PartOutline.of(definition);
        this.data = data;
        this.embeds = new EmbeddedObjects(path, definition, data);
    }

    @Override
    protected ProceduralShape generate(int index, ProceduralInputs inputs, RNG rng, ObjectBuilder blocks, BakeProfile profile) {
        VariantRecipe recipe = recipeOf(index, inputs, rng);
        return ObjectBaker.bake(recipe, embeds.drawnWith(recipe.theme()), rng, blocks, profile);
    }

    @Override
    public boolean takes(String param) {
        return definition.params().stream().anyMatch(declared -> declared.name().equals(param));
    }

    private VariantRecipe recipeOf(int index, ProceduralInputs inputs, RNG rng) {
        embeds.requireSound();
        VariantRolls rolls = index == SPOT ? VariantRolls.ofSpot(rng.getSeed()) : new VariantRolls(seed(), index, variantCount());
        return VariantRecipe.draw(definition, outline, inputs, rolls, this::withParams);
    }

    private ProceduralObject withParams(Map<String, Double> params) {
        JsonElement tree = written;
        if (tree == null) {
            tree = data.getGson().toJsonTree(definition);
            written = tree;
        }
        JsonElement settings = tree;
        return ProceduralValue.withParams(params, () -> data.getGson().fromJson(settings, ProceduralObject.class));
    }

    /** Whether the theme changes anything about this object, be it in a recipe placed inside it. */
    boolean isChangedBy(ProceduralTheme theme) {
        ThemeUse use = themeUse;
        if (use == null) {
            use = embeds.themeUse();
            themeUse = use;
        }
        return use.isChangedBy(theme);
    }

    /** One of these variants with a theme its host drew. */
    Optional<IrisObject> themed(IrisObject variant, ProceduralTheme theme) {
        return variant(bakeIndexOf(variant), new ProceduralInputs(Map.of(), theme, OptionalDouble.empty()));
    }

    public ProceduralObject definition() {
        return definition;
    }

    public ResolvedProceduralObject preview(IrisData data, long seed) {
        var copy = data.getGson().fromJson(data.getGson().toJson(definition), ProceduralObject.class);
        copy.setPreviewSeed(seed);
        return new ResolvedProceduralObject(path(), copy, data);
    }

    @Override
    public boolean isTree() {
        return definition.rootRole() != null;
    }

    public PartOutline outline() {
        return outline;
    }

    /** The part of each block of {@code variant} that has one, in the positions of its blocks; empty when it is not one of these. */
    public Map<IrisBlockVector, Integer> parts(IrisObject variant) {
        PartTrace trace = trace(variant);
        Map<IrisBlockVector, Integer> partsByBlock = new HashMap<>();
        variant.getBlocks().forEach((position, state) -> {
            int part = trace.partAt(position.getBlockX(), position.getBlockY(), position.getBlockZ());
            if (part != PartOutline.NO_PART) {
                partsByBlock.put(position, part);
            }
        });
        return partsByBlock;
    }

    /** Which part placed each block of {@code variant}, baked again to find out; empty when it is not one of these. */
    public PartTrace trace(IrisObject variant) {
        int index = bakeIndexOf(variant);
        if (index < 0) {
            return PartTrace.EMPTY;
        }
        RNG rng = variantRng(index);
        VariantRecipe recipe = recipeOf(index, ProceduralInputs.NONE, rng);
        return ObjectBaker.trace(recipe, embeds.drawnWith(recipe.theme()), rng, newBuilder());
    }
}
