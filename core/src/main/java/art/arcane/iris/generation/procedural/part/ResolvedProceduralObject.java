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

import art.arcane.iris.generation.procedural.BakeProfile;
import art.arcane.iris.generation.procedural.ObjectBuilder;
import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.procedural.ProceduralShape;
import art.arcane.iris.generation.procedural.ProceduralVariants;
import art.arcane.iris.generation.procedural.VariantSize;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.math.RNG;
import com.google.gson.JsonObject;

import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

/** The variants of a procedural object, baked by {@link ObjectBaker}. */
public final class ResolvedProceduralObject extends ProceduralVariants {
    private final String path;
    private final ProceduralObject definition;
    private final PartOutline outline;
    private final IrisData data;
    private final EmbeddedObjects embeds;
    private final ParamFiller params;
    private volatile ThemeUse themeUse;

    public ResolvedProceduralObject(String path, ProceduralObject definition, IrisData data) {
        super(path, definition.seed(), definition.variants(), data);
        this.path = path;
        this.definition = definition;
        this.outline = PartOutline.of(definition);
        this.data = data;
        this.params = new ParamFiller(definition);
        this.embeds = new EmbeddedObjects(path, definition, data);
    }

    @Override
    protected ProceduralShape generate(int index, ProceduralInputs inputs, RNG rng, ObjectBuilder blocks, BakeProfile profile) {
        VariantRecipe recipe = recipeOf(index, inputs, rng);
        return ObjectBaker.bake(recipe, embeds.drawnWith(recipe.theme()), rng, blocks, profile);
    }

    @Override
    protected Optional<VariantSize> largest(int index, ProceduralInputs inputs, RNG rng) {
        VariantRecipe recipe = recipeOf(index, inputs, rng);
        return SizeBound.of(recipe, embeds.drawnWith(recipe.theme()), rng);
    }

    /** The loose blocks of variant {@code index}, without those of parts that say they are not joined. */
    public LooseBlocks looseBlocks(int index) {
        RNG rng = variantRng(index);
        VariantRecipe recipe = recipeOf(index, ProceduralInputs.NONE, rng);
        return ObjectBaker.looseBlocks(recipe, embeds.drawnWith(recipe.theme()), rng, newBuilder());
    }

    /** The same recipe with every part joined that does not say it is not. */
    ResolvedProceduralObject joined() {
        JsonObject settings = data.getGson().toJsonTree(definition).getAsJsonObject();
        settings.addProperty("joined", true);
        return new ResolvedProceduralObject(path, data.getGson().fromJson(settings, ProceduralObject.class), data);
    }

    @Override
    public boolean takes(String param) {
        return definition.params().stream().anyMatch(declared -> declared.name().equals(param));
    }

    private VariantRecipe recipeOf(int index, ProceduralInputs inputs, RNG rng) {
        embeds.requireSound();
        VariantRolls rolls = index == SPOT ? VariantRolls.ofSpot(rng.getSeed()) : new VariantRolls(seed(), index, variantCount());
        return VariantRecipe.draw(definition, outline, inputs, rolls, definition.warps().isEmpty() ? null : PackRuntime.forPack(data), params::filled);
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

    /** One of these variants with the inputs and theme its host supplied. */
    Optional<IrisObject> instanced(IrisObject variant, ProceduralTheme theme, Map<String, Double> inputs) {
        return variant(bakeIndexOf(variant), new ProceduralInputs(inputs, theme, OptionalDouble.empty()));
    }

    public ProceduralObject definition() {
        return definition;
    }

    @Override
    public boolean isTree() {
        return definition.rootRole() != null;
    }
}
