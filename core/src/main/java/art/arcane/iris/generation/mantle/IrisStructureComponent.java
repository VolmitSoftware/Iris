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

import art.arcane.iris.structure.object.IrisObjectVacuum;
import art.arcane.iris.structure.object.ObjectWaterRule;
import art.arcane.volmlib.util.structure.StructureCarvingFootprint;

import art.arcane.volmlib.util.structure.StructureCarveEnvelope;

import art.arcane.volmlib.nativelib.terrain.structure.StructureWaterRules;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.cache.Cache;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.structure.placement.IrisStructureLocator;
import art.arcane.iris.structure.placement.IrisStructureWater;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.structure.placement.StructurePlacementScope;
import art.arcane.iris.structure.placement.StructurePlacementMarker;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.ObjectPlaceMode;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.volmlib.util.structure.StructureCarveShape;
import art.arcane.iris.structure.placement.IrisStructurePlacement;
import art.arcane.iris.structure.placement.IrisStructureStiltSettings;
import art.arcane.iris.structure.nativegen.NativeStructureSuppression;
import art.arcane.iris.structure.placement.IrisStructureTerrain;
import art.arcane.volmlib.util.structure.StructureTerrainMode;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.structure.layout.CaveWorks;
import art.arcane.iris.structure.layout.EngineLayoutTerrain;
import art.arcane.iris.structure.layout.GroundWorks;
import art.arcane.iris.structure.layout.GroundWriter;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.layout.LayoutTerrain;
import art.arcane.volmlib.util.documentation.ChunkCoordinates;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.Matter;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

@ComponentFlag(ReservedFlag.JIGSAW)
public class IrisStructureComponent extends IrisMantleComponent {
    private static final MatterCavern CARVE_CAVERN = new MatterCavern(true, "", (byte) 3);

    private final Object startsLock = new Object();
    private volatile StructureStartReach starts;

    public IrisStructureComponent(EngineMantle engineMantle) {
        super(engineMantle, ReservedFlag.JIGSAW, 5);
    }

    /** Only the chunks around a start have anything to do with it. */
    @Override
    public int getCommonOutputRadius() {
        return 0;
    }

    @Override
    public List<DistantInvocation> getDistantInvocations(int chunkX, int chunkZ) {
        return starts().touching(chunkX, chunkZ);
    }

    /** Whether any structure may write into the chunk or clear something in it. */
    public boolean touches(int chunkX, int chunkZ) {
        return starts().isTouched(chunkX, chunkZ);
    }

    /** The lowest world height a structure that touches the chunk builds at, see {@link StructureStartReach#lowestTouching}. */
    public int lowestTouching(int chunkX, int chunkZ) {
        return starts().lowestTouching(chunkX, chunkZ);
    }

    /** Hands over all that is still to find out about the structures that could reach one of the chunks. */
    public void plan(ChunkArea chunks, Consumer<Runnable> unknown) {
        starts().plan(chunks, unknown);
    }

    /** What each structure that reaches into the chunks touches, as far as it is known. */
    public List<ChunkArea> reaching(ChunkArea chunks) {
        return starts().reaching(chunks);
    }

    @Override
    public boolean awaits(int chunkX, int chunkZ) {
        Mantle<Matter> mantle = getEngineMantle().getMantle();
        return starts().isAwaited(chunkX, chunkZ, (startX, startZ) -> mantle.hasLoadedFlag(startX, startZ, getFlag()));
    }

    @Override
    public void hotload() {
        super.hotload();
        synchronized (startsLock) {
            starts = null;
        }
    }

    private StructureStartReach starts() {
        Engine engine = getEngineMantle().getEngine();
        int revision = engine.getCacheID();
        StructureStartReach current = starts;
        if (current != null && current.revision() == revision) {
            return current;
        }
        synchronized (startsLock) {
            current = starts;
            if (current == null || current.revision() != revision) {
                current = startReach(engine, revision);
                starts = current;
            }
            return current;
        }
    }

    private StructureStartReach startReach(Engine engine, int revision) {
        ClearedObjects cleared = new ClearedObjects(getEngineMantle(), objectRadius(ReservedFlag.OBJECT), objectRadius(ReservedFlag.FLOATING_OBJECT));
        return new StructureStartReach(engine, revision, placements(), this::blocksFrom,
                (placement, chunkX, chunkZ, possible) -> footprint(engine, placement, chunkX, chunkZ, cleared, possible));
    }

    /** Null when no site stands there. */
    private static StructureStartReach.Footprint footprint(Engine engine, IrisStructurePlacement placement, int chunkX, int chunkZ,
                                                           ClearedObjects cleared, ChunkArea possible) {
        IrisStructureLocator.SiteGround site;
        try {
            site = IrisStructureLocator.siteGround(engine, placement, chunkX, chunkZ);
        } catch (RuntimeException failure) {
            if (GenerationFailures.isEngineFailure(failure)) {
                throw failure;
            }
            return StructureStartReach.Footprint.of(possible);
        }
        if (site == null) {
            return null;
        }
        return site.bounds() == null ? StructureStartReach.Footprint.of(possible)
                : new SiteFootprint(site.bounds(), site.minY(), blocksMoved(placement, site.structure()), cleared);
    }

    private int objectRadius(MantleFlag flag) {
        MantleComponent objects = getEngineMantle().getRegisteredComponents().get(flag);
        return objects == null ? 0 : objects.getRadius();
    }

    @Override
    @ChunkCoordinates
    public void generateLayer(MantleWriter writer, int x, int z, ChunkContext context) {
        IrisComplex complex = context.getComplex();
        if (!complex.allowsNewGenerationChunk(x, z)) {
            return;
        }
        int ordinal = 0;
        for (IrisStructurePlacement placement : StructurePlacementScope.startsAt(
                getEngineMantle().getEngine(), x, z, IrisStructurePlacement::hasIrisStructures)) {
            try {
                placeFromPlacement(writer, placement, x, z, ordinal++);
            } catch (Throwable e) {
                GenerationFailures.skipPlacement(e, "structure", String.valueOf(placement.getStructures()), x << 4, -1, z << 4, "none");
            }
        }
    }

    @ChunkCoordinates
    private void placeFromPlacement(
            MantleWriter writer,
            IrisStructurePlacement placement,
            int cx,
            int cz,
            int ordinal
    ) {
        IrisStructureLocator.ResolvedPlacement resolved = IrisStructureLocator.resolvePlacement(
                getEngineMantle().getEngine(), placement, cx, cz);
        if (resolved == null) {
            return;
        }

        boolean trace = IrisSettings.get().getGeneral().isDebug();
        if (trace) {
            IrisLogging.debug("[StructTrace] ORIGIN chunk=" + cx + "," + cz + " structures=" + placement.getStructures()
                    + " anchor=" + placement.resolvedAnchor() + " band=" + placement.getMinHeight() + ".." + placement.getMaxHeight());
        }

        String key = resolved.structureKey();
        IrisStructure structure = resolved.structure();
        KList<PlacedStructurePiece> pieces = resolvedPiecesOrNull(resolved, cx, cz);
        if (pieces == null) {
            return;
        }
        IrisStructureTerrain terrain = placement.resolvedTerrain();
        if (!IrisStructureLocator.allowsResolvedFootprint(getEngineMantle().getEngine(), resolved)) {
            return;
        }
        RNG rng = resolved.rng();
        int baseY = resolved.baseY();
        if (trace) {
            IrisLogging.debug("[StructTrace] ASSEMBLED chunk=" + cx + "," + cz + " key=" + key + " baseY=" + baseY + " pieces=" + pieces.size());
        }

        try (MantleWriter.ObjectPlacementCapture capture = writer.captureObjectPlacement(
                new ObjectContinuationBundle.PlacementKey(ObjectContinuationBundle.Kind.STRUCTURE, cx, cz, ordinal))) {
            if (resolved.site() != null) {
                shapeGround(writer, resolved.site().ground());
            }
            if (!placement.isAnchoredUnderground()) {
                clearIntersectingObjectTrees(writer, resolved);
            }

            StructureTerrainMode terrainMode = terrain.resolvedMode();
            if (terrainMode == StructureTerrainMode.FORCE_CARVE) {
                forceCarveStructure(writer, pieces, terrain);
            } else if (terrainMode == StructureTerrainMode.BORE) {
                boreStructure(writer, pieces, terrain);
            } else if (terrainMode != StructureTerrainMode.PRESERVE
                    && terrainMode != StructureTerrainMode.SOURCE) {
                throw new IllegalStateException("Iris assembly terrain mode " + terrainMode
                        + " is not implemented for structure '" + key + "'");
            }

            int failedPieces = placePieces(writer, placement, structure, pieces, rng);
            if (resolved.site() != null) {
                meetCaves(writer, resolved.site().caves());
            }
            // A planned site stands without the odd object that was rejected, so its later chunks need the rest of it.
            if (failedPieces == 0 || resolved.site() != null) {
                capture.commit();
            }
        }
    }

    /** Cuts, fills and paves the columns a layout planned, and removes every tree and object that reaches into them. */
    void shapeGround(MantleWriter writer, GroundWorks works) {
        Engine engine = getEngineMantle().getEngine();
        LayoutTerrain terrain = new EngineLayoutTerrain(engine);
        int mantleOffset = engine.getMinHeight();
        TouchedObjects objects = new TouchedObjects(writer);
        works.forEachCleared(terrain, (x, z, from, to) -> {
            for (int y = from; y <= to; y++) {
                objects.touch(x, y - mantleOffset, z);
            }
        });
        objects.clear();
        writer.beginObjectPlacement(ObjectWaterRule.ENTERS_WATER);
        try {
            GroundWriter.write(getData(), works, terrain, new MantleGroundSpace(writer, mantleOffset), engine.getSeedManager().getMantle());
        } finally {
            writer.endObjectPlacement();
        }
    }

    private void meetCaves(MantleWriter writer, CaveWorks works) {
        writer.beginObjectPlacement(ObjectWaterRule.ENTERS_WATER);
        try {
            works.apply(new MantleGroundSpace(writer, getEngineMantle().getEngine().getMinHeight()));
        } finally {
            writer.endObjectPlacement();
        }
    }

    int placePieces(MantleWriter writer, IrisStructurePlacement placement, IrisStructure structure,
                    KList<PlacedStructurePiece> pieces, RNG rng) {
        IrisStructureStiltSettings stilt = placement.getStilt();
        PieceRun run = new PieceRun(structure, rng, stilt == null ? null : new Long2IntOpenHashMap(),
                stilt != null && stilt.isSupportNonOccluding(), placement.getNativeSuppression() == NativeStructureSuppression.REPLACE_SOURCE);
        ObjectPlaceMode mode = placement.pieceMode(structure, pieces.size());
        boolean forced = placement.forcesPieces(structure, pieces.size());
        ObjectWaterRule rule = forced ? ObjectWaterRule.FORCED
                : placement.isAllowWater() ? ObjectWaterRule.ENTERS_WATER : ObjectWaterRule.KEEP_OUT;
        int failedPieces = 0;
        writer.beginObjectPlacement(rule);
        try {
            for (PlacedStructurePiece p : pieces) {
                if (placeObject(writer, run, p, mode, forced) == -1) {
                    failedPieces++;
                }
            }
            if (failedPieces == 0 && stilt != null) {
                placeFoundation(writer, run.foundationColumns(), stilt, rng, !placement.isAnchoredUnderground());
            }
        } finally {
            writer.endObjectPlacement();
        }
        return failedPieces;
    }

    private void placeFoundation(MantleWriter writer, Long2IntOpenHashMap columns,
                                 IrisStructureStiltSettings settings, RNG rng,
                                 boolean surfaceStructure) {
        IrisMaterialPalette palette = Objects.requireNonNull(
                settings.getPalette(), "Structure stilt palette must not be null");
        int mantleOffset = getEngineMantle().getEngine().getMinHeight();
        int maxDepth = Math.max(1, settings.getMaxDepth());
        PackRuntime runtime = PackRuntime.of(getEngineMantle().getEngine(), getData());
        for (Long2IntMap.Entry column : columns.long2IntEntrySet()) {
            int worldX = StructureFoundationPlanner.unpackX(column.getLongKey());
            int worldZ = StructureFoundationPlanner.unpackZ(column.getLongKey());
            int foundationY = column.getIntValue();
            NativeBlockState foundationState = writer.getDataIfPresent(
                    worldX, foundationY, worldZ, NativeBlockState.class);
            if (foundationState == null || !foundationState.isSolid()) {
                continue;
            }
            int terrainHeight = getEngineMantle().trueHeight(worldX, worldZ);
            int groundY = StructureFoundationPlanner.findGroundY(
                    foundationY, maxDepth, 0,
                    y -> {
                        NativeBlockState overlay = writer.getDataIfPresent(
                                worldX, y, worldZ, NativeBlockState.class);
                        boolean carved = writer.getDataIfPresent(
                                worldX, y, worldZ, MatterCavern.class) != null;
                        return surfaceStructure
                                ? StructureFoundationPlanner.isSurfaceSupportBoundary(
                                        overlay, carved, y, terrainHeight)
                                : StructureFoundationPlanner.isGroundSolid(
                                        overlay, carved, y, terrainHeight);
                    });
            if (groundY == StructureFoundationPlanner.NO_GROUND) {
                continue;
            }
            StructureFoundationPlanner.fillSupportColumn(foundationY, groundY, y -> {
                writeFoundationSupport(
                        writer, palette, rng, runtime, worldX, y, worldZ, mantleOffset);
            });
        }
    }

    static void writeFoundationSupport(MantleWriter writer, IrisMaterialPalette palette, RNG rng,
                                       PackRuntime runtime, int worldX, int mantleY, int worldZ,
                                       int mantleOffset) {
        int worldY = mantleY + mantleOffset;
        NativeBlockState support = palette.get(rng, worldX, worldY, worldZ, runtime);
        if (support == null) {
            throw new IllegalStateException("Structure stilt palette resolved no block at "
                    + worldX + "," + worldY + "," + worldZ);
        }
        writer.clearData(worldX, mantleY, worldZ, MatterCavern.class);
        writer.set(worldX, mantleY, worldZ, support);
    }

    static KList<PlacedStructurePiece> resolvedPiecesOrNull(
            IrisStructureLocator.ResolvedPlacement resolved,
            int chunkX,
            int chunkZ
    ) {
        if (resolved == null) {
            return null;
        }
        KList<PlacedStructurePiece> pieces = resolved.pieces();
        if (!IrisStructureLocator.placementOutput(
                resolved.placement(), resolved.structureKey(), chunkX, chunkZ,
                pieces != null && !pieces.isEmpty(), "no assembled pieces", null)) {
            return null;
        }
        return pieces;
    }

    void boreStructure(MantleWriter writer, KList<PlacedStructurePiece> pieces,
                       IrisStructureTerrain terrain) {
        int[] bounds = computePieceBounds(pieces);
        if (bounds == null) {
            return;
        }
        int pad = Math.max(0, terrain.getHorizontalPadding());
        int minX = bounds[0] - pad;
        int minY = bounds[1] - Math.max(0, terrain.getFloorPadding());
        int minZ = bounds[2] - pad;
        int maxX = bounds[3] + pad;
        int maxY = bounds[4] + Math.max(0, terrain.getCeilingPadding());
        int maxZ = bounds[5] + pad;
        int worldMin = getEngineMantle().getEngine().getMinHeight() + 1;
        int worldMax = getEngineMantle().getEngine().getMinHeight() + getEngineMantle().getEngine().getHeight() - 1;
        minY = Math.max(minY, worldMin);
        maxY = Math.min(maxY, worldMax);
        if (maxX < minX || maxY < minY || maxZ < minZ) {
            return;
        }
        int mantleOffset = getEngineMantle().getEngine().getMinHeight();
        carveBox(writer, minX, minY, minZ, maxX, maxY, maxZ, mantleOffset);
    }

    void forceCarveStructure(MantleWriter writer, KList<PlacedStructurePiece> pieces,
                             IrisStructureTerrain terrain) {
        int[] bounds = computePieceBounds(pieces);
        if (bounds == null) {
            return;
        }
        StructureCarveShape shape = terrain.resolvedShape();
        int margin = Math.max(0, terrain.getHorizontalPadding());
        int head = Math.max(0, terrain.getCeilingPadding());
        int floorCut = Math.max(0, terrain.getFloorPadding());
        double strength = terrain.resolvedErosionStrength();
        int mantleOffset = getEngineMantle().getEngine().getMinHeight();
        int worldMin = getEngineMantle().getEngine().getMinHeight() + 1;
        int worldMax = getEngineMantle().getEngine().getMinHeight() + getEngineMantle().getEngine().getHeight() - 1;
        int upExtension = shape.maximumCeilingExtension(head, strength);

        if (shape == StructureCarveShape.BOX) {
            carveOverboreBox(writer, bounds, margin, head, floorCut, mantleOffset, worldMin, worldMax);
            return;
        }

        long work = overboreCandidateVolume(bounds, margin, upExtension, floorCut);
        StructureCarvingFootprint footprint = StructurePieceColumns.from(
                pieces, margin, Integer.MAX_VALUE);
        if (footprint == null) {
            throw new IllegalStateException("Structure force-carve footprint is empty or exceeds addressable memory");
        }

        double frequency = terrain.resolvedErosionFrequency();
        boolean eroded = shape == StructureCarveShape.ERODED && strength > 0D;
        CNG blob = null;
        CNG roll = null;
        if (eroded) {
            RNG noiseRng = new RNG(seed() + Cache.key(bounds[0], bounds[2]));
            blob = CNG.signature(noiseRng);
            roll = CNG.signature(noiseRng.nextParallelRNG(0x2A17));
        }

        if (IrisSettings.get().getGeneral().isDebug()) {
            IrisLogging.info("Overbore carving structure cavern: shape=" + shape + " pieces=" + pieces.size()
                    + " footprint=" + footprint.width() + "x" + footprint.depth()
                    + " margin=" + margin + " head=" + head + " floorCut=" + floorCut + " work=" + work);
        }

        StructureWaterRules.Carve water = StructureWaterRules.carve(IrisStructureWater.mantle(getEngineMantle().getComplex()),
                footprint.minX(), footprint.minZ(), footprint.maxX(), footprint.maxZ());
        double sideReachSquared = (double) margin * margin;
        double downReach = Math.max(1D, floorCut);
        for (int bz = footprint.minZ(); bz <= footprint.maxZ(); bz++) {
            int footprintIndex = footprint.indexAt(footprint.minX(), bz);
            for (int bx = footprint.minX(); bx <= footprint.maxX(); bx++, footprintIndex++) {
                long horizontalDistanceSquared = footprint.distanceSquaredAt(footprintIndex);
                if (horizontalDistanceSquared < 0L || horizontalDistanceSquared > sideReachSquared) {
                    continue;
                }
                double normalizedHorizontalDistanceSquared = sideReachSquared == 0D
                        ? 0D : horizontalDistanceSquared / sideReachSquared;
                int sourceMinY = footprint.sourceMinYAt(footprintIndex);
                int sourceMaxY = footprint.sourceMaxYAt(footprintIndex);
                double upReach = eroded
                        ? StructureCarveEnvelope.erodedUpReach(roll, frequency, strength, bx, bz, head)
                        : Math.max(1D, head);
                int columnUpExtension = eroded
                        ? (int) Math.ceil(upReach) : head;
                int minY = Math.max(worldMin, sourceMinY - floorCut);
                int maxY = Math.min(worldMax, sourceMaxY + columnUpExtension);
                for (int by = minY; by <= maxY; by++) {
                    if (water.keeps(bx, by - mantleOffset, bz)) {
                        continue;
                    }
                    double normalizedY = StructureCarveEnvelope.normalizedVerticalDistance(
                            by, sourceMinY, sourceMaxY, upReach, downReach);
                    double distanceSquared = normalizedHorizontalDistanceSquared
                            + normalizedY * normalizedY;
                    if (distanceSquared <= 0D) {
                        writer.setForcedCarve(bx, by - mantleOffset, bz, CARVE_CAVERN);
                        continue;
                    }
                    if (distanceSquared > 1D) {
                        continue;
                    }
                    if (!eroded) {
                        writer.setForcedCarve(bx, by - mantleOffset, bz, CARVE_CAVERN);
                        continue;
                    }
                    double noise = blob.fitDouble(
                            0D, 1D, bx * frequency, by * frequency, bz * frequency);
                    if (StructureCarveEnvelope.shouldCarveOverboreCell(
                            shape, distanceSquared, noise, strength)) {
                        writer.setForcedCarve(bx, by - mantleOffset, bz, CARVE_CAVERN);
                    }
                }
            }
        }
    }

    private void carveOverboreBox(MantleWriter writer, int[] bounds, int margin, int head, int floorCut,
                                  int mantleOffset, int worldMin, int worldMax) {
        carveBox(writer, bounds[0] - margin, Math.max(worldMin, bounds[1] - floorCut), bounds[2] - margin,
                bounds[3] + margin, Math.min(worldMax, bounds[4] + head), bounds[5] + margin, mantleOffset);
    }

    private void carveBox(MantleWriter writer, int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int mantleOffset) {
        StructureWaterRules.Carve water = StructureWaterRules.carve(IrisStructureWater.mantle(getEngineMantle().getComplex()),
                minX, minZ, maxX, maxZ);
        for (int bx = minX; bx <= maxX; bx++) {
            for (int bz = minZ; bz <= maxZ; bz++) {
                for (int by = minY; by <= maxY; by++) {
                    int mantleY = by - mantleOffset;
                    if (!water.keeps(bx, mantleY, bz)) {
                        writer.setForcedCarve(bx, mantleY, bz, CARVE_CAVERN);
                    }
                }
            }
        }
    }

    private static long overboreCandidateVolume(int[] bounds, int margin, int upExtension,
                                                int floorCut) {
        return inclusiveVolume(
                bounds[0] - margin, bounds[1] - floorCut, bounds[2] - margin,
                bounds[3] + margin, bounds[4] + upExtension, bounds[5] + margin);
    }

    private static long inclusiveVolume(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        long width = (long) maxX - minX + 1L;
        long height = (long) maxY - minY + 1L;
        long depth = (long) maxZ - minZ + 1L;
        if (width <= 0L || height <= 0L || depth <= 0L
                || width > Long.MAX_VALUE / height
                || width * height > Long.MAX_VALUE / depth) {
            return Long.MAX_VALUE;
        }
        return width * height * depth;
    }

    private void clearIntersectingObjectTrees(MantleWriter writer, IrisStructureLocator.ResolvedPlacement resolved) {
        int mantleOffset = getEngineMantle().getEngine().getMinHeight();
        TouchedObjects trees = new TouchedObjects(writer);
        for (PlacedStructurePiece piece : resolved.pieces()) {
            piece.forEachBlock((x, y, z) -> trees.touchTrees(x, y - mantleOffset, z));
        }
        trees.clear();
    }

    private int[] computePieceBounds(KList<PlacedStructurePiece> pieces) {
        if (pieces == null || pieces.isEmpty()) {
            return null;
        }
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (PlacedStructurePiece p : pieces) {
            minX = Math.min(minX, p.getMinX());
            minY = Math.min(minY, p.getMinY());
            minZ = Math.min(minZ, p.getMinZ());
            maxX = Math.max(maxX, p.getMaxX());
            maxY = Math.max(maxY, p.getMaxY());
            maxZ = Math.max(maxZ, p.getMaxZ());
        }
        return new int[]{minX, minY, minZ, maxX, maxY, maxZ};
    }

    private int placeObject(MantleWriter writer, PieceRun run, PlacedStructurePiece p, ObjectPlaceMode mode,
                            boolean sampledHeight) {
        IrisObject object = p.getObject();
        String objectKey = object.getLoadKey();
        IrisObjectPlacement config = piecePlacement(run.structure(), p, mode);
        String marker = structurePlacementMarker(run.structure(), p, objectKey);
        BiConsumer<BlockPosition, NativeBlockState> listener = (position, state) -> {
            StructureFoundationPlanner.recordBaseCell(
                    run.foundationColumns(), position.getX(), position.getY(), position.getZ(), state,
                    run.supportNonOccluding());
            if (marker != null && shouldWriteStructureMarker(state)) {
                writer.setData(position.getX(), position.getY(), position.getZ(), marker);
            }
        };
        try {
            int placed = sampledHeight
                    ? object.place(p.getX(), p.getZ(), writer, config, run.rng(), listener, null, getData())
                    : object.place(p.getX(), p.getY() - getEngineMantle().getEngine().getMinHeight(), p.getZ(), writer, config, run.rng(), listener, null, getData());
            if (placed == -1 && run.replacesSource()) {
                GenerationFailures.skipStructureObject(run.structure().getLoadKey(), objectKey, "it can not be placed there", p.getX() >> 4, p.getZ() >> 4);
            }
            return placed;
        } catch (Throwable e) {
            GenerationFailures.skipStructurePiece(e, run.structure().getLoadKey(), objectKey, p.getX(), p.getY(), p.getZ());
            return -1;
        }
    }

    static IrisObjectPlacement piecePlacement(IrisStructure structure, PlacedStructurePiece piece, ObjectPlaceMode mode) {
        IrisObjectPlacement config = structure.createLootPlacement(piece.getObject().getLoadKey());
        config.setMode(mode);
        config.setRotation(piece.getRotation());
        if (!structure.getEdit().isEmpty()) {
            config.setEdit(structure.getEdit());
        }
        if (mode != ObjectPlaceMode.STRUCTURE_PIECE && mode != ObjectPlaceMode.FLOATING) {
            config.setForcePlace(true);
        }
        return config;
    }

    static boolean shouldWriteStructureMarker(NativeBlockState state) {
        return state != null && state.isStorageChest();
    }

    static int structurePlacementId(String structureKey, String objectKey, int x, int y, int z) {
        int hash = 17;
        hash = 31 * hash + structureKey.hashCode();
        hash = 31 * hash + objectKey.hashCode();
        hash = 31 * hash + x;
        hash = 31 * hash + y;
        hash = 31 * hash + z;
        return hash & Integer.MAX_VALUE;
    }

    private static String structurePlacementMarker(IrisStructure structure, PlacedStructurePiece piece, String objectKey) {
        String structureKey = structure.getLoadKey();
        if (structureKey == null || structureKey.isBlank() || objectKey == null || objectKey.isBlank()) {
            return null;
        }
        int placementId = structurePlacementId(structureKey, objectKey, piece.getX(), piece.getY(), piece.getZ());
        return StructurePlacementMarker.encodeStructure(objectKey, placementId, structureKey);
    }

    @Override
    protected int computeRadius() {
        int maxBlocks = 0;
        for (IrisStructurePlacement placement : placements()) {
            maxBlocks = Math.max(maxBlocks, blocksFrom(placement));
        }
        return maxBlocks;
    }

    private Set<IrisStructurePlacement> placements() {
        IrisDimension dimension = getDimension();
        Set<IrisStructurePlacement> placements = new LinkedHashSet<>(dimension.getStructures());
        for (IrisRegion region : dimension.getAllRegions(this::getData)) {
            placements.addAll(region.getStructures());
        }
        for (IrisBiome biome : dimension.getReachableBiomes(this::getData)) {
            placements.addAll(biome.getStructures());
        }
        placements.remove(null);
        return placements;
    }

    /**
     * How far from its start a placement may write: its largest structure, the terrain that one moves, and the trees it
     * touches, which are cleared whole and may stand two object radii away.
     */
    private int blocksFrom(IrisStructurePlacement placement) {
        if (!placement.hasIrisStructures()) {
            return 0;
        }
        int treeBlocks = 2 * Math.max(objectRadius(ReservedFlag.OBJECT), objectRadius(ReservedFlag.FLOATING_OBJECT));
        int max = 0;
        for (String key : placement.getStructures()) {
            IrisStructure structure = getData().load(IrisStructure.class, key, false);
            if (structure != null) {
                boolean clears = !placement.isAnchoredUnderground() || structure.getLayout() != null;
                max = Math.max(max, Math.max(1, structure.getMaxSizeChunks()) * 16
                        + Math.max(blocksMoved(placement, structure), clears ? treeBlocks : 0));
            }
        }
        return max;
    }

    /** How far past its own columns the structure moves terrain. */
    private static int blocksMoved(IrisStructurePlacement placement, IrisStructure structure) {
        IrisStructureTerrain terrain = placement.resolvedTerrain();
        boolean carves = terrain.resolvedMode() == StructureTerrainMode.FORCE_CARVE || terrain.resolvedMode() == StructureTerrainMode.BORE;
        boolean pulls = !placement.isAnchoredUnderground() && IrisObjectVacuum.isVacuumMode(structure.getPlaceMode());
        return Math.max(carves ? Math.max(0, terrain.getHorizontalPadding()) : 0,
                pulls ? IrisObjectVacuum.resolveRadius(structure.getPlaceMode(), null) : 0);
    }

    /** A planned site: its own columns, the terrain it moves around them, and the trees and objects it clears whole. */
    private record SiteFootprint(LayoutBounds ground, int minY, int moved, ClearedObjects cleared) implements StructureStartReach.Footprint {
        @Override
        public ChunkArea widest() {
            return ChunkArea.of(ground.grown(Math.max(moved, 2 * cleared.maximum())));
        }

        @Override
        public ChunkArea exact() {
            return ChunkArea.of(ground.grown(moved).union(cleared.touchedBy(ground)));
        }

        @Override
        public int lowestY() {
            return minY - moved;
        }
    }

    private record PieceRun(IrisStructure structure, RNG rng, Long2IntOpenHashMap foundationColumns,
                            boolean supportNonOccluding, boolean replacesSource) {
    }
}
