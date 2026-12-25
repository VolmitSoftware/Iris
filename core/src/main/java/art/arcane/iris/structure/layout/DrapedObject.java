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

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectDetails;
import art.arcane.iris.structure.object.ObjectFixture;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A saved object each of whose columns was moved up or down with the ground under it. */
final class DrapedObject {
    private DrapedObject() {
    }

    /** @param ground holds every column of the piece's plot */
    static PlacedStructurePiece place(IrisObject object, PlannedPiece piece, GroundWorks ground) {
        int lowest = Integer.MAX_VALUE;
        int highest = Integer.MIN_VALUE;
        LayoutBounds plot = piece.plot();
        for (int x = plot.minX(); x <= plot.maxX(); x++) {
            for (int z = plot.minZ(); z <= plot.maxZ(); z++) {
                int moved = ground.at(x, z).y() - piece.level();
                lowest = Math.min(lowest, moved);
                highest = Math.max(highest, moved);
            }
        }
        PlacedStructurePiece whole = PieceBaker.place(object, piece);
        IrisObject draped = new IrisObject(object.getW(), object.getH() + highest - lowest, object.getD());
        draped.setLoadKey(object.getLoadKey());
        draped.setLoader(object.getLoader());
        draped.setLoadFile(object.getLoadFile());
        int raised = object.getH() / 2 - draped.getH() / 2 - lowest;
        object.getBlocks().forEach((position, block) -> draped.getBlocks().put(moved(whole, position, piece, ground, raised), block));
        object.getStates().forEach((position, tile) -> draped.getStates().put(moved(whole, position, piece, ground, raised), tile.clone()));
        if (object.getDetails() != null) {
            Map<IrisBlockVector, ObjectFixture> fixtures = new HashMap<>();
            object.getDetails().fixtures().forEach((position, fixture) -> fixtures.put(moved(whole, position, piece, ground, raised), fixture));
            draped.setDetails(new ObjectDetails(null, fixtures, List.of(), List.of(), false));
        }
        return PieceBaker.place(draped, new PlannedPiece(piece.key(), piece.x(), piece.y() + lowest, piece.z(), piece.front(), piece.inputs(), piece.seed(), plot));
    }

    private static IrisBlockVector moved(PlacedStructurePiece whole, IrisBlockVector position, PlannedPiece piece, GroundWorks ground, int raised) {
        IrisBlockVector turned = whole.getRotation().rotate(position.clone());
        GroundColumn column = ground.at(whole.getX() + turned.getBlockX(), whole.getZ() + turned.getBlockZ());
        int moved = column == null ? 0 : column.y() - piece.level();
        return new IrisBlockVector(position.getBlockX(), position.getBlockY() + moved + raised, position.getBlockZ());
    }

    /** The columns such an object has something in from their own ground up. */
    static LongOpenHashSet covered(PlacedStructurePiece stands, GroundWorks ground) {
        LongOpenHashSet covered = new LongOpenHashSet();
        stands.getObject().getBlocks().forEach((position, block) -> {
            IrisBlockVector turned = stands.getRotation().rotate(position.clone());
            int x = stands.getX() + turned.getBlockX();
            int z = stands.getZ() + turned.getBlockZ();
            GroundColumn column = ground.at(x, z);
            if (column != null && !((NativeBlockState) block).isAir() && stands.getY() + turned.getBlockY() >= column.y()) {
                covered.add(GroundWorks.key(x, z));
            }
        });
        return covered;
    }
}
