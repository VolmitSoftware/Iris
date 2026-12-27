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

package art.arcane.iris.generation.procedural.part;

import art.arcane.iris.generation.procedural.ObjectBuilder;
import art.arcane.iris.generation.procedural.built.BuildSite;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;

import java.util.List;

/** An object drawn block by block in code instead of from a recipe, and painted with materials the way a recipe is. */
public final class DrawnObject {
    private final PartCanvas canvas = new PartCanvas();
    private final Look look;
    private final CanvasSite site;

    /**
     * @param theme what conditions and overgrowth are looked up in; null for none
     * @param decay how old it looks, from 0 to 1
     */
    public DrawnObject(ProceduralTheme theme, double decay) {
        look = new Look(theme, decay);
        PartFill fill = new PartFill(canvas, PartMode.ADD, canvas.role("main"), 1, PartPattern.RANDOM, 1, 0, 0, null);
        site = new CanvasSite(canvas, fill, 0, 0, 0, null, look::holds);
    }

    /** Where it is drawn. Its origin becomes the origin of the object. */
    public BuildSite site() {
        return site;
    }

    /** Whether something was drawn or cleared. */
    public boolean isEmpty() {
        return canvas.isEmpty() && canvas.cleared().isEmpty();
    }

    /** Works out the blocks without making an object of them. */
    public void paint(IrisData data, List<ProceduralMaterial> materials, long seed, Painted visitor) {
        for (Long2ObjectMap.Entry<NativeBlockState> block : new MaterialPainter(canvas, materials, new ObjectBuilder(data), seed, seed).paint().long2ObjectEntrySet()) {
            long key = block.getLongKey();
            visitor.at(PartCanvas.x(key), PartCanvas.y(key), PartCanvas.z(key), block.getValue());
        }
    }

    public interface Painted {
        void at(int x, int y, int z, NativeBlockState state);
    }

    /**
     * @param materials  the blocks of the roles drawn with; a role without one takes the first, so there has to be one
     * @param overgrowth what grows into the cleared space as it decays
     * @param seed       seeds the noise of palettes and rules
     */
    public IrisObject bake(IrisData data, String key, List<ProceduralMaterial> materials, List<ProceduralDecoration> overgrowth, long seed) {
        ObjectBuilder blocks = new ObjectBuilder(data);
        return blocks.build(key, ObjectBaker.drawn(canvas, materials, overgrowth, look, blocks, seed));
    }

    /** A drawing has no params, so nothing that asks for one is there. */
    private record Look(ProceduralTheme theme, double decay) implements VariantLook {
        @Override
        public boolean holds(ProceduralCondition condition) {
            return condition == null || condition.param().isBlank() && suits(condition);
        }
    }
}
