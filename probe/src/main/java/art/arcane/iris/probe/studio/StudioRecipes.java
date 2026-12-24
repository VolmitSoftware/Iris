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

package art.arcane.iris.probe.studio;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Recipes of one variant with the blocks that Iris bakes for each, for the sketch of the Studio to be compared with. */
final class StudioRecipes {
    private StudioRecipes() {
    }

    static JsonArray golden(Path folder, List<JsonObject> recipes) throws IOException {
        Path procedural = Files.createDirectories(folder.resolve("procedural"));
        for (int index = 0; index < recipes.size(); index++) {
            Files.writeString(procedural.resolve("recipe-" + index + ".json"), recipes.get(index).toString(), StandardCharsets.UTF_8);
        }
        JsonArray golden = new JsonArray();
        IrisData pack = IrisData.get(folder.toFile());
        try {
            for (int index = 0; index < recipes.size(); index++) {
                JsonObject baked = new JsonObject();
                baked.add("recipe", recipes.get(index));
                baked.add("blocks", blocks(pack.objectVariants("procedural/recipe-" + index).getFirst()));
                golden.add(baked);
            }
        } finally {
            pack.close();
        }
        return golden;
    }

    private static JsonArray blocks(IrisObject object) {
        JsonArray blocks = new JsonArray();
        List<IrisBlockVector> positions = new ArrayList<>();
        object.getBlocks().keys().forEach(positions::add);
        positions.sort(StudioObjects.DRAW_ORDER);
        for (IrisBlockVector position : positions) {
            NativeBlockState state = object.getBlocks().get(position);
            if (state.isAir()) {
                continue;
            }
            JsonArray block = new JsonArray();
            block.add(position.getBlockX());
            block.add(position.getBlockY());
            block.add(position.getBlockZ());
            block.add(state.key());
            blocks.add(block);
        }
        return blocks;
    }
}
