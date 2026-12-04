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

package art.arcane.iris.structure.placement;

import art.arcane.iris.structure.object.ObjectPlaceMode;
import art.arcane.volmlib.util.collection.KList;

/** Vertical alignment of assembled pieces: onto their anchor, onto the surface, and into the world height. */
final class StructurePieceAlignment {
    private StructurePieceAlignment() {
    }

    /** Moves the anchored face of a cave structure (floor, ceiling or middle) to the anchor height. */
    static KList<PlacedStructurePiece> alignToCaveAnchor(KList<PlacedStructurePiece> pieces,
                                                       IrisStructurePlacement placement, int anchorY) {
        IrisStructureAnchorMode mode = placement.resolvedAnchor();
        if (!mode.isCave()) {
            return pieces;
        }
        StructurePieceBounds bounds = StructurePieceBounds.of(pieces);
        if (bounds == null) {
            return pieces;
        }
        int targetY = switch (mode) {
            case CAVE_FLOOR -> bounds.minY();
            case CAVE_CEILING -> bounds.maxY();
            case CAVE_CENTER, CAVE_ANY -> bounds.minY() + Math.floorDiv(bounds.maxY() - bounds.minY(), 2);
            default -> anchorY;
        };
        return shift(pieces, anchorY - targetY);
    }

    /** Rests a multi-piece surface assembly on the surface height. */
    static KList<PlacedStructurePiece> alignToSurface(KList<PlacedStructurePiece> pieces,
                                                    IrisStructurePlacement placement,
                                                    IrisStructure structure, int baseY) {
        if (placement.isAnchoredUnderground() || pieces.size() <= 1 || placesAtAbsoluteY(structure)) {
            return pieces;
        }
        StructurePieceBounds bounds = StructurePieceBounds.of(pieces);
        return bounds == null ? pieces : shift(pieces, baseY - bounds.minY());
    }

    /** Whether the piece heights are final, rather than adjusted to the terrain when each object places. */
    static boolean hasExactY(IrisStructurePlacement placement, IrisStructure structure,
                             KList<PlacedStructurePiece> pieces) {
        return placement.isAnchoredUnderground() || pieces.size() > 1 || placesAtAbsoluteY(structure);
    }

    /**
     * The smallest shift that keeps the pieces inside the world and an underground anchor inside its height
     * band, or null when no shift does.
     */
    static Integer verticalShift(KList<PlacedStructurePiece> pieces, IrisStructurePlacement placement,
                                 int baseY, int worldMin, int worldMax) {
        StructurePieceBounds bounds = StructurePieceBounds.of(pieces);
        if (bounds == null) {
            return null;
        }
        if (!placement.isAnchoredUnderground() || placement.resolvedAnchor().isCave()) {
            return bounds.fitsVertically(worldMin, worldMax) ? 0 : null;
        }
        PlacementHeightBand band = PlacementHeightBand.of(placement, worldMin, worldMax);
        int minimumShift = Math.max(worldMin - bounds.minY(), band.min() - baseY);
        int maximumShift = Math.min(worldMax - bounds.maxY(), band.max() - baseY);
        if (minimumShift > maximumShift) {
            return null;
        }
        if (minimumShift > 0) {
            return minimumShift;
        }
        if (maximumShift < 0) {
            return maximumShift;
        }
        return 0;
    }

    static KList<PlacedStructurePiece> shift(KList<PlacedStructurePiece> pieces, int shiftY) {
        KList<PlacedStructurePiece> shifted = new KList<>();
        for (PlacedStructurePiece piece : pieces) {
            shifted.add(new PlacedStructurePiece(
                    piece.getPiece(), piece.getObject(), piece.getX(), piece.getY() + shiftY, piece.getZ(),
                    piece.getRotation(),
                    piece.getMinX(), piece.getMinY() + shiftY, piece.getMinZ(),
                    piece.getMaxX(), piece.getMaxY() + shiftY, piece.getMaxZ()));
        }
        return shifted;
    }

    private static boolean placesAtAbsoluteY(IrisStructure structure) {
        return structure.getPlaceMode() == ObjectPlaceMode.STRUCTURE_PIECE
                || structure.getPlaceMode() == ObjectPlaceMode.FLOATING;
    }
}
