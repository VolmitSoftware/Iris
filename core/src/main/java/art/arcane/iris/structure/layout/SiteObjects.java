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

import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/** The objects of one site, each baked once: where they meet the ground shapes the plan, and later the site stands there with them. */
public final class SiteObjects {
    private final IrisData data;
    private final Map<Bake, IrisObject> baked = new HashMap<>();

    SiteObjects(IrisData data) {
        this.data = data;
    }

    /** Everything that decides what an object looks like. */
    private record Bake(String key, ProceduralInputs inputs, long seed) {
    }

    IrisData data() {
        return data;
    }

    /** The object of the piece; null when the pack has none or nothing is left of it. */
    IrisObject of(PlannedPiece piece) {
        return baked.computeIfAbsent(new Bake(piece.key(), piece.inputs(), piece.seed()), bake -> PieceBaker.object(data, piece));
    }

    /** The columns the piece fills, when its object was baked already; null when it was not. */
    @Nullable
    LayoutBounds filled(PlannedPiece piece) {
        IrisObject object = baked.get(new Bake(piece.key(), piece.inputs(), piece.seed()));
        if (object == null || object.getBlocks().isEmpty()) {
            return null;
        }
        PlacedStructurePiece stands = PieceBaker.place(object, piece);
        return new LayoutBounds(stands.getMinX(), stands.getMinZ(), stands.getMaxX(), stands.getMaxZ());
    }
}
