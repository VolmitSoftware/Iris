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

import art.arcane.iris.structure.object.PlacementWorld;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.structure.StructureCarveShape;
import art.arcane.volmlib.util.structure.StructureTerrainMode;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

/**
 * How far an underground assembly sinks so that its carve envelope stays under every terrain column above it
 * with a block of cover. Surface heights are sampled once per column, up to a fixed column budget.
 */
final class StructureBurialShift {
    private static final int MAX_BURIAL_COLUMNS = 2_000_000;
    private static final int UNDERGROUND_SURFACE_CLEARANCE = 1;
    private static final int OVER_COLUMN_BUDGET = Integer.MIN_VALUE;

    private final SurfaceHeight surfaceHeight;

    StructureBurialShift(SurfaceHeight surfaceHeight) {
        this.surfaceHeight = surfaceHeight;
    }

    static StructureBurialShift forWorld(PlacementWorld world) {
        return new StructureBurialShift((x, z) -> world.hostSurfaceHeight(x, z, true) + world.getMinHeight());
    }

    /**
     * The shift, zero or downward, that buries the pieces inside the placement's height band, or null when the
     * pieces cannot stay buried there.
     */
    Integer resolve(KList<PlacedStructurePiece> pieces, IrisStructurePlacement placement, int baseY,
                    int worldMin, int worldMax) {
        StructurePieceBounds bounds = StructurePieceBounds.of(pieces);
        if (bounds == null || placement == null || !placement.isAnchoredUnderground()
                || placement.resolvedAnchor().isCave()) {
            return null;
        }
        CarveEnvelope envelope = CarveEnvelope.of(placement.resolvedTerrain());
        PlacementHeightBand band = PlacementHeightBand.of(placement, worldMin, worldMax);
        int minimumShift = Math.max(worldMin - (bounds.minY() - envelope.bottom()), band.min() - baseY);
        int maximumShift = Math.min(0, Math.min(worldMax - (bounds.maxY() + envelope.top()), band.max() - baseY));
        if (minimumShift > maximumShift) {
            return null;
        }
        maximumShift = deepestCoveredShift(pieces, bounds, envelope, maximumShift);
        if (maximumShift == OVER_COLUMN_BUDGET) {
            return null;
        }
        return minimumShift > maximumShift ? null : maximumShift;
    }

    private int deepestCoveredShift(KList<PlacedStructurePiece> pieces, StructurePieceBounds bounds,
                                    CarveEnvelope envelope, int maximumShift) {
        SurfaceColumns columns = new SurfaceColumns();
        if (envelope.enclosesWholeAssembly()) {
            return columns.coveredShift(
                    bounds.minX() - envelope.side(), bounds.maxX() + envelope.side(),
                    bounds.minZ() - envelope.side(), bounds.maxZ() + envelope.side(),
                    bounds.maxY() + envelope.top(), maximumShift);
        }
        for (PlacedStructurePiece piece : pieces) {
            maximumShift = columns.coveredShift(
                    piece.getMinX() - envelope.side(), piece.getMaxX() + envelope.side(),
                    piece.getMinZ() - envelope.side(), piece.getMaxZ() + envelope.side(),
                    piece.getMaxY() + envelope.top(), maximumShift);
            if (maximumShift == OVER_COLUMN_BUDGET) {
                return OVER_COLUMN_BUDGET;
            }
        }
        return maximumShift;
    }

    /** Blocks the terrain carve adds around the pieces, and whether it carves one box around all of them. */
    private record CarveEnvelope(int side, int top, int bottom, boolean enclosesWholeAssembly) {
        private static CarveEnvelope of(IrisStructureTerrain terrain) {
            StructureTerrainMode mode = terrain.resolvedMode();
            boolean forceCarve = mode == StructureTerrainMode.FORCE_CARVE;
            boolean bore = mode == StructureTerrainMode.BORE;
            StructureCarveShape shape = terrain.resolvedShape();
            int side = forceCarve || bore ? Math.max(0, terrain.getHorizontalPadding()) : 0;
            int top = forceCarve
                    ? shape.maximumCeilingExtension(terrain.getCeilingPadding(), terrain.resolvedErosionStrength())
                    : bore ? Math.max(0, terrain.getCeilingPadding()) : 0;
            int bottom = forceCarve || bore ? Math.max(0, terrain.getFloorPadding()) : 0;
            return new CarveEnvelope(side, top, bottom, bore || forceCarve && shape == StructureCarveShape.BOX);
        }
    }

    /** Surface heights sampled for one resolution. */
    private final class SurfaceColumns {
        private static final int UNSAMPLED = Integer.MIN_VALUE;

        private final Long2IntOpenHashMap surfaceYByColumn = new Long2IntOpenHashMap();

        private SurfaceColumns() {
            surfaceYByColumn.defaultReturnValue(UNSAMPLED);
        }

        /** The deepest shift that keeps the envelope top under every column of the box, within the budget. */
        private int coveredShift(int minX, int maxX, int minZ, int maxZ, int envelopeTopY, int maximumShift) {
            int shift = maximumShift;
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    long columnKey = ((long) x << 32) ^ (z & 0xffffffffL);
                    int surfaceY = surfaceYByColumn.get(columnKey);
                    if (surfaceY == UNSAMPLED) {
                        if (surfaceYByColumn.size() >= MAX_BURIAL_COLUMNS) {
                            return OVER_COLUMN_BUDGET;
                        }
                        surfaceY = surfaceHeight.at(x, z);
                        surfaceYByColumn.put(columnKey, surfaceY);
                    }
                    int allowedTopY = surfaceY - UNDERGROUND_SURFACE_CLEARANCE;
                    shift = Math.min(shift, allowedTopY - envelopeTopY);
                }
            }
            return shift;
        }
    }

    /** The terrain surface height of a block column. */
    @FunctionalInterface
    interface SurfaceHeight {
        int at(int x, int z);
    }
}
