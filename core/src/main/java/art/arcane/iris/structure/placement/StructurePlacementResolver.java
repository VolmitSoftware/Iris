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

import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.structure.graph.StructureAssemblyResult;
import art.arcane.iris.structure.graph.StructureGraphCatalog;
import art.arcane.iris.structure.graph.StructureGraphCompilation;
import art.arcane.iris.structure.nativegen.NativeStructurePlacementPlanner;
import art.arcane.iris.structure.nativegen.NativeStructureSuppression;
import art.arcane.iris.structure.object.IrisObjectVacuum;
import art.arcane.iris.structure.placement.IrisStructureLocator.ResolvedPlacement;
import art.arcane.volmlib.nativelib.terrain.structure.StructureStagePolicy;
import art.arcane.volmlib.nativelib.terrain.structure.StructureWaterRules;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.structure.StructureTerrainMode;

import java.util.ArrayList;
import java.util.List;

/**
 * Resolves whether and how an Iris structure placement starts in a chunk: it draws the start origin and anchor,
 * picks and assembles a structure, fits the pieces into the world, and applies the water and footprint rules.
 * The placement RNG is drawn in a fixed order, so a chunk always resolves the same way.
 */
final class StructurePlacementResolver {
    private static final long CAVE_ANCHOR_DOMAIN = 0x43415645414E4348L;
    private static final int CHUNK_SIZE_BLOCKS = 16;

    private final Engine engine;

    StructurePlacementResolver(Engine engine) {
        this.engine = engine;
    }

    ResolvedPlacement resolve(IrisStructurePlacement placement, int chunkX, int chunkZ) {
        requireResolvable(placement);
        long seed = engine.getSeedManager().getMantle();
        if (!StructurePlacementGrid.startsInChunk(placement, chunkX, chunkZ, seed)) {
            return null;
        }
        RNG rng = StructurePlacementGrid.placementRng(placement, chunkX, chunkZ, seed);
        PlacementAnchor anchor = drawAnchor(placement, chunkX, chunkZ, rng);
        if (anchor == null) {
            return null;
        }
        boolean submerged = isSubmerged(placement, anchor);
        Attempt attempt = selectStructure(placement, chunkX, chunkZ, rng, submerged);
        if (attempt == null) {
            return null;
        }
        KList<PlacedStructurePiece> assembled = assemble(attempt, anchor, rng, submerged);
        if (assembled == null) {
            return null;
        }
        PlacedPieces placed = fitIntoWorld(attempt, assembled, anchor);
        if (placed == null || !admitsTerrain(attempt, placed.pieces())) {
            return null;
        }
        return new ResolvedPlacement(placement, attempt.structureKey(), attempt.structure(), placed.pieces(), rng,
                anchor.x(), placed.baseY(), anchor.z(), placed.exactY());
    }

    /** Whether the pieces stay clear of terrain that earlier generation already owns. */
    boolean allowsFootprint(IrisStructurePlacement placement, IrisStructure structure,
                            KList<PlacedStructurePiece> pieces) {
        StructurePieceBounds bounds = StructurePieceBounds.of(pieces);
        if (bounds == null) {
            return false;
        }
        IrisStructureTerrain terrain = placement.resolvedTerrain();
        StructureTerrainMode mode = terrain.resolvedMode();
        int padding = mode == StructureTerrainMode.FORCE_CARVE || mode == StructureTerrainMode.BORE
                ? Math.max(0, terrain.getHorizontalPadding())
                : 0;
        if (pieces.size() == 1 && !placement.isAnchoredUnderground()
                && IrisObjectVacuum.isVacuumMode(structure.getPlaceMode())) {
            padding = Math.max(padding, IrisObjectVacuum.resolveRadius(structure.getPlaceMode(), null));
        }
        return engine.getComplex().allowsNewGenerationFootprint(
                saturatedOffset(bounds.minX(), -padding),
                saturatedOffset(bounds.minZ(), -padding),
                saturatedOffset(bounds.maxX(), padding),
                saturatedOffset(bounds.maxZ(), padding));
    }

    /**
     * Whether the placement produced output. A missing output of a REPLACE_SOURCE placement is reported as a
     * skipped structure, since vanilla no longer generates it there.
     */
    static boolean hasOutput(IrisStructurePlacement placement, String structureKey, int chunkX, int chunkZ,
                             boolean outputPresent, String cause, String detail) {
        if (outputPresent) {
            return true;
        }
        if (placement != null && NativeStructureSuppression.REPLACE_SOURCE == placement.getNativeSuppression()) {
            String key = structureKey == null || structureKey.isBlank()
                    ? String.valueOf(placement.getStructures()) : structureKey;
            GenerationFailures.skipStructure(key, cause, detail, chunkX, chunkZ);
        }
        return false;
    }

    static String selectStructureKey(IrisStructurePlacement placement, RNG rng) {
        if (placement == null || placement.getStructures() == null || placement.getStructures().isEmpty()) {
            return null;
        }
        return placement.getStructures().get(rng.nextInt(placement.getStructures().size()));
    }

    private void requireResolvable(IrisStructurePlacement placement) {
        if (engine == null || engine.getData() == null || engine.getSeedManager() == null) {
            throw new IllegalStateException("Iris structure placement requires a fully bound engine");
        }
        NativeStructurePlacementPlanner.validateBackend(placement);
        if (!placement.hasIrisStructures() || placement.getDistribution() == null) {
            throw new IllegalStateException("Iris structure placement is missing its distribution or structure list");
        }
    }

    private PlacementAnchor drawAnchor(IrisStructurePlacement placement, int chunkX, int chunkZ, RNG rng) {
        int originX = (chunkX << 4) + rng.nextInt(CHUNK_SIZE_BLOCKS);
        int originZ = (chunkZ << 4) + rng.nextInt(CHUNK_SIZE_BLOCKS);
        if (placement.resolvedAnchor().isCave()) {
            StructureCaveAnchorResolver.Anchor caveAnchor = StructureCaveAnchorResolver.resolve(
                    engine, placement, chunkX, chunkZ, rng.nextParallelRNG(CAVE_ANCHOR_DOMAIN));
            return caveAnchor == null ? null : new PlacementAnchor(caveAnchor.x(), caveAnchor.y(), caveAnchor.z());
        }
        Integer baseY = drawBaseY(placement, originX, originZ, rng);
        return baseY == null ? null : new PlacementAnchor(originX, baseY, originZ);
    }

    private Integer drawBaseY(IrisStructurePlacement placement, int originX, int originZ, RNG rng) {
        int worldMin = worldMinY();
        int worldMax = worldMaxY();
        if (worldMin > worldMax) {
            return null;
        }
        if (placement.resolvedAnchor() == IrisStructureAnchorMode.SURFACE) {
            int surfaceY = Engine.hostHeight(engine, originX, originZ, true) + engine.getMinHeight();
            return surfaceY < placement.getMinHeight() || surfaceY > placement.getMaxHeight() ? null : surfaceY;
        }
        PlacementHeightBand band = PlacementHeightBand.of(placement, worldMin, worldMax);
        if (band.isEmpty()) {
            return null;
        }
        return randomInclusive(rng, band.min(), band.max());
    }

    private boolean isSubmerged(IrisStructurePlacement placement, PlacementAnchor anchor) {
        return !placement.resolvedAnchor().isCave() && !placement.isUnderwater()
                && NativeStructurePlacementPlanner.isSubmerged(engine, anchor.x(), anchor.z());
    }

    /** Picks the structure; a submerged start skips broken references and structures that may not force pieces. */
    private Attempt selectStructure(IrisStructurePlacement placement, int chunkX, int chunkZ, RNG rng,
                                    boolean submerged) {
        String selectedKey = selectStructureKey(placement, rng);
        if (selectedKey == null || selectedKey.isBlank()) {
            if (submerged) {
                return null;
            }
            throw new IllegalStateException("Iris structure placement selected a blank structure key");
        }
        IrisStructure structure = engine.getData().load(IrisStructure.class, selectedKey, false);
        if (structure == null) {
            if (submerged) {
                return null;
            }
            throw new IllegalStateException("Iris structure placement references missing structure '"
                    + selectedKey + "'");
        }
        if (structure.isCompatExcluded()) {
            // Gated out on this Minecraft version; the pack report already says why.
            return null;
        }
        if (submerged && !placement.forcesPieces(structure, 1)) {
            return null;
        }
        return new Attempt(placement, selectedKey, structure, chunkX, chunkZ);
    }

    private KList<PlacedStructurePiece> assemble(Attempt attempt, PlacementAnchor anchor, RNG rng, boolean submerged) {
        StructureGraphCompilation compilation = StructureGraphCatalog.compile(engine.getData(), attempt.structure());
        if (!compilation.isAssemblyViable()) {
            throw new IllegalStateException("Iris structure '" + attempt.structureKey()
                    + "' has no runtime-viable assembly graph");
        }
        IrisPosition origin = new IrisPosition(anchor.x(), anchor.y(), anchor.z());
        StructureAssemblyResult assembly = StructureAssembler.forData(engine.getData(), attempt.structure(), origin)
                .assemble(rng);
        if (submerged && !attempt.placement().forcesPieces(attempt.structure(), assembly.pieces().size())) {
            return null;
        }
        if (!attempt.hasOutput(assembly.hasOutput(), "assembly " + assembly.status(), assembly.detail())) {
            return null;
        }
        return new KList<>(assembly.pieces());
    }

    /** Aligns the pieces to their anchor and shifts them into the world height and the structure bounds. */
    private PlacedPieces fitIntoWorld(Attempt attempt, KList<PlacedStructurePiece> assembled,
                                      PlacementAnchor anchor) {
        IrisStructurePlacement placement = attempt.placement();
        KList<PlacedStructurePiece> pieces = StructurePieceAlignment.alignToCaveAnchor(assembled, placement, anchor.y());
        pieces = StructurePieceAlignment.alignToSurface(pieces, placement, attempt.structure(), anchor.y());
        if (!attempt.hasOutput(pieces != null && !pieces.isEmpty(), "surface alignment left no pieces", null)) {
            return null;
        }
        boolean exactY = StructurePieceAlignment.hasExactY(placement, attempt.structure(), pieces);
        PlacedPieces placed = new PlacedPieces(pieces, anchor.y(), exactY);
        int worldMin = worldMinY();
        int worldMax = worldMaxY();
        if (exactY) {
            Integer verticalShift = StructurePieceAlignment.verticalShift(
                    placed.pieces(), placement, placed.baseY(), worldMin, worldMax);
            if (!attempt.hasOutput(verticalShift != null, "pieces do not fit the vertical bounds", null)) {
                return null;
            }
            placed = placed.shiftedBy(verticalShift);
        }
        if (placement.isAnchoredUnderground() && !placement.resolvedAnchor().isCave()) {
            Integer burialShift = StructureBurialShift.forEngine(engine)
                    .resolve(placed.pieces(), placement, placed.baseY(), worldMin, worldMax);
            if (!attempt.hasOutput(burialShift != null, "pieces cannot stay buried", null)) {
                return null;
            }
            placed = placed.shiftedBy(burialShift);
        }
        boolean withinBounds = fitsBounds(placed, attempt.structure(), anchor, worldMin, worldMax);
        return attempt.hasOutput(withinBounds, "pieces exceed the structure or world bounds", null) ? placed : null;
    }

    private static boolean fitsBounds(PlacedPieces placed, IrisStructure structure, PlacementAnchor anchor,
                                      int worldMin, int worldMax) {
        long configuredRadius = (long) Math.max(1, structure.getMaxSizeChunks()) * CHUNK_SIZE_BLOCKS;
        int structureRadius = (int) Math.min(Integer.MAX_VALUE, configuredRadius);
        StructurePieceBounds bounds = StructurePieceBounds.of(placed.pieces());
        return bounds != null && bounds.fitsHorizontally(anchor.x(), anchor.z(), structureRadius)
                && (!placed.exactY() || bounds.fitsVertically(worldMin, worldMax));
    }

    private boolean admitsTerrain(Attempt attempt, KList<PlacedStructurePiece> pieces) {
        IrisStructurePlacement placement = attempt.placement();
        if (!placement.isAnchoredUnderground() && !placement.isAllowWater()
                && !placement.forcesPieces(attempt.structure(), pieces.size())
                && !StructureWaterRules.admitsFootprint(
                IrisStructureWater.mantle(engine.getComplex()), pieceFootprints(pieces))) {
            return false;
        }
        return allowsFootprint(placement, attempt.structure(), pieces);
    }

    private int worldMinY() {
        return engine.getMinHeight() + 1;
    }

    private int worldMaxY() {
        return engine.getMinHeight() + engine.getHeight() - 1;
    }

    private static List<StructureStagePolicy.Footprint> pieceFootprints(KList<PlacedStructurePiece> pieces) {
        List<StructureStagePolicy.Footprint> footprints = new ArrayList<>(pieces.size());
        for (PlacedStructurePiece piece : pieces) {
            footprints.add(new StructureStagePolicy.Footprint(
                    piece.getMinX(), piece.getMinZ(), piece.getMaxX(), piece.getMaxZ()));
        }
        return footprints;
    }

    private static int saturatedOffset(int coordinate, int offset) {
        long result = (long) coordinate + offset;
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, result));
    }

    private static int randomInclusive(RNG rng, int minimum, int maximum) {
        if (minimum == maximum) {
            return minimum;
        }
        return minimum + rng.nextInt((maximum - minimum) + 1);
    }

    private record PlacementAnchor(int x, int y, int z) {
    }

    /** The structure a placement picked for a chunk, which every missing-output report names. */
    private record Attempt(IrisStructurePlacement placement, String structureKey, IrisStructure structure,
                           int chunkX, int chunkZ) {
        private boolean hasOutput(boolean outputPresent, String cause, String detail) {
            return StructurePlacementResolver.hasOutput(
                    placement, structureKey, chunkX, chunkZ, outputPresent, cause, detail);
        }
    }

    private record PlacedPieces(KList<PlacedStructurePiece> pieces, int baseY, boolean exactY) {
        private PlacedPieces shiftedBy(int shiftY) {
            if (shiftY == 0) {
                return this;
            }
            return new PlacedPieces(StructurePieceAlignment.shift(pieces, shiftY), baseY + shiftY, exactY);
        }
    }
}
