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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectPlacementAlignment;
import art.arcane.iris.structure.object.ObjectPlaceMode;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.volmlib.util.math.RNG;

import java.util.function.BiConsumer;

/**
 * Places one object at a cave anchor through a {@link CaveObjectPlacementTransaction}: its blocks reach the
 * mantle only when the whole object stays inside the cave and below the surface.
 */
final class ContainedCaveObjectPlacer {
    private static final int FLOOR_SETTLE_DEPTH_BLOCKS = 3;

    private final EngineMantle engineMantle;

    ContainedCaveObjectPlacer(EngineMantle engineMantle) {
        this.engineMantle = engineMantle;
    }

    /** What to place, where, and how it lines up with the anchor. */
    record Request(
            IrisObject object,
            IrisObjectPlacement placement,
            CavePlacementAnchor anchor,
            IrisObjectPlacementAlignment alignment,
            int minDepthBelowSurface
    ) {
    }

    /** The {@code key@id} marker the placed blocks carry, and whether they also carry tree material. */
    record Marking(int id, String context, boolean treePlacement) {
    }

    record Result(int resultY, CaveObjectPlacementTransaction.CommitResult commitResult) {
        boolean committed() {
            return commitResult == CaveObjectPlacementTransaction.CommitResult.COMMITTED;
        }
    }

    Result place(IObjectPlacer placer, Request request, Marking marking, RNG rng) {
        IrisObject object = request.object();
        IrisObjectPlacement placement = request.placement();
        CavePlacementAnchor anchor = request.anchor();
        Engine engine = engineMantle.getEngine();
        IrisComplex complex = engine == null ? null : engine.getComplex();
        if (!ObjectTransitionGuard.allowsObjectPlacement(complex, object, placement, anchor.x(), anchor.z())) {
            return new Result(-1, CaveObjectPlacementTransaction.CommitResult.REJECTED_TRANSITION);
        }
        CaveObjectPlacementTransaction transaction = new CaveObjectPlacementTransaction(placer, engine, anchor.y(), request.minDepthBelowSurface());
        int placeY = placementY(placer, transaction, request);
        String marker = ObjectPlacementMarkers.placementMarker(object, marking.id(), marking.context());
        BiConsumer<BlockPosition, NativeBlockState> listener =
                ObjectPlacementMarkers.markingWithTreasure(transaction, marker, marking.treePlacement(), placement);
        int result = request.alignment() == IrisObjectPlacementAlignment.FLOOR
                ? object.placeOnFloor(anchor.x(), placeY, anchor.z(), transaction, placement, rng, listener, engineMantle.getData())
                : object.place(anchor.x(), placeY, anchor.z(), transaction, placement, rng, listener, null, engineMantle.getData());
        if (result < 0) {
            transaction.discard();
            return new Result(result, CaveObjectPlacementTransaction.CommitResult.EMPTY);
        }
        return new Result(result, transaction.commit());
    }

    /** Lowers a scanned floor anchor through up to three carved blocks so the object rests on the real floor. */
    static int proceduralFloorY(IObjectPlacer placer, int x, int scannedY, int z) {
        int floorY = scannedY;
        for (int depth = 0; depth < FLOOR_SETTLE_DEPTH_BLOCKS && floorY > 1; depth++) {
            if (!placer.isCarved(x, floorY - 1, z)) {
                break;
            }
            floorY--;
        }
        return floorY;
    }

    private static int placementY(IObjectPlacer placer, CaveObjectPlacementTransaction transaction, Request request) {
        CavePlacementAnchor anchor = request.anchor();
        int placeY = request.alignment() == IrisObjectPlacementAlignment.FLOOR
                ? proceduralFloorY(placer, anchor.x(), anchor.y(), anchor.z()) : anchor.y();
        if (request.placement().getMode() == ObjectPlaceMode.CEILING_HANG) {
            placeY = Math.max(1, transaction.getCaveCeiling(anchor.x(), anchor.z()) - 1 - Math.floorDiv(request.object().getH(), 2));
        }
        return placeY;
    }
}
