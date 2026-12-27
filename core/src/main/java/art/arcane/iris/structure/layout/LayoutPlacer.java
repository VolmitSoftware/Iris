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

package art.arcane.iris.structure.layout;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.ObjectPlaceMode;
import art.arcane.iris.structure.placement.AssemblyReplay;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.volmlib.util.math.RNG;

import java.util.ArrayList;
import java.util.List;

/** Builds layouts outside world generation, for commands and previews. Generation goes through the structure pass instead. */
public final class LayoutPlacer {
    private LayoutPlacer() {
    }

    /** A site on level ground around 0, 0. */
    public static LayoutAttempt sample(IrisData data, IrisStructure structure, long seed) {
        return sample(data, structure, FlatLayoutTerrain.SAMPLE, false, LayoutSite.radius(structure), seed);
    }

    /**
     * A site that starts at 0, 0 and the height of {@link FlatLayoutTerrain#SAMPLE}, and stays within {@code radius} blocks.
     *
     * @param fixedHeight whether the site stays at that height, wherever the ground lies
     */
    public static LayoutAttempt sample(IrisData data, IrisStructure structure, LayoutTerrain terrain, boolean fixedHeight, int radius, long seed) {
        return LayoutSite.plan(data, structure, new PackPieceCatalog(data), terrain, 0, FlatLayoutTerrain.SAMPLE.y(), 0,
                fixedHeight, Math.min(radius, LayoutSite.radius(structure)), seed, false, structure.requireLayout().style(seed), JoinLog.NONE);
    }

    /** A site as steps that place one object each, the drawn one included. The outcome counts the objects that stand in it. */
    public static AssemblyReplay replay(LayoutAttempt attempt, JoinLog log) {
        List<AssemblyReplay.Step> steps = new ArrayList<>();
        for (PlacedStructurePiece piece : attempt.site() == null ? List.<PlacedStructurePiece>of() : attempt.site().pieces()) {
            AssemblyReplay.Footprint bounds = AssemblyReplay.Footprint.of(piece);
            steps.add(new AssemblyReplay.Step(piece.getObject().getLoadKey(), log.door(bounds), bounds));
        }
        String outcome = attempt.site() == null ? attempt.refusal().name().replace('_', ' ') : "COMPLETE";
        long objects = steps.stream().filter(step -> !SiteDrawing.isDrawnKey(step.key())).count();
        return new AssemblyReplay(List.copyOf(steps), outcome + " · " + AssemblyReplay.counted(objects == 0 ? steps.size() : (int) objects), log.refusals());
    }

    /** Writes a planned site: first the ground, then its objects, then whatever caves need. */
    public static void write(IrisData data, IrisStructure structure, LayoutSite site, LayoutTerrain terrain, IObjectPlacer placer, long seed) {
        GroundSpace space = new PlacerGroundSpace(placer, terrain);
        GroundWriter.write(data, site.ground(), terrain, space, seed);
        RNG rng = new RNG(seed);
        for (PlacedStructurePiece piece : site.pieces()) {
            IrisObjectPlacement config = structure.createLootPlacement(piece.getObject().getLoadKey());
            config.setMode(ObjectPlaceMode.STRUCTURE_PIECE);
            config.setRotation(piece.getRotation());
            if (!structure.getEdit().isEmpty()) {
                config.setEdit(structure.getEdit());
            }
            piece.getObject().place(piece.getX(), piece.getY(), piece.getZ(), placer, config, rng, data);
        }
        site.caves().apply(space);
    }
}
