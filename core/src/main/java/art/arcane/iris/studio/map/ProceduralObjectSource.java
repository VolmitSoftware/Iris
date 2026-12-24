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

package art.arcane.iris.studio.map;

import art.arcane.iris.generation.procedural.ProceduralVariants;
import art.arcane.iris.generation.procedural.part.ResolvedProceduralObject;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ObjectResourceLoader;
import art.arcane.iris.structure.object.IrisObject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.OptionalLong;

/** The recipes in the pack's procedural folder. */
final class ProceduralObjectSource implements ObjectSource {
    private static final int EMPTY_ICON_SIZE = 40;

    private volatile Map<String, ProceduralVariants> recipes = Map.of();

    @Override
    public String noun() {
        return "procedural object";
    }

    @Override
    public EmptyState emptyState() {
        return new EmptyState(MapViewIcon.large(MapView.PROCEDURAL, EMPTY_ICON_SIZE), "No procedural objects yet",
                "Put recipes in", "procedural/", "They appear here once the pack reloads.");
    }

    @Override
    public List<String> keys(IrisData data) {
        Map<String, ProceduralVariants> named = new LinkedHashMap<>();
        if (data.getObjectLoader() instanceof ObjectResourceLoader loader) {
            for (String key : loader.procedural().definitionKeys()) {
                loader.procedural().variants(key).ifPresent(recipe -> named.put(key, recipe));
            }
        }
        recipes = named;
        return List.copyOf(named.keySet());
    }

    @Override
    public List<IrisObject> variants(IrisData data, String key) {
        ProceduralVariants recipe = recipes.get(key);
        return recipe == null ? List.of() : recipe.variants();
    }

    @Override
    public OptionalLong seed(String key) {
        ProceduralVariants recipe = recipes.get(key);
        return recipe == null ? OptionalLong.empty() : OptionalLong.of(recipe.seed());
    }

    // Procedural objects are baked with their ground at height 0, which placement puts one block above the surface.
    @Override
    public OptionalInt groundY(IrisObject object) {
        return OptionalInt.of(1 - object.getH() / 2);
    }

    // The pack's own seed reuses the variants world generation bakes.
    @Override
    public List<IrisObject> variants(IrisData data, String key, long seed) {
        if (!(recipes.get(key) instanceof ResolvedProceduralObject recipe)) {
            return List.of();
        }
        return seed == recipe.seed() ? recipe.variants() : recipe.preview(data, seed).variants();
    }

    @Override
    public boolean isBaked() {
        return true;
    }

    // A fresh copy every run, since a recipe keeps the variants it baked.
    @Override
    public BakeRun timeBake(IrisData data, String key, long seed) {
        if (!(recipes.get(key) instanceof ResolvedProceduralObject recipe)) {
            return null;
        }
        ResolvedProceduralObject preview = recipe.preview(data, seed);
        long start = System.nanoTime();
        int count = preview.variants().size();
        return new BakeRun(System.nanoTime() - start, count);
    }
}
