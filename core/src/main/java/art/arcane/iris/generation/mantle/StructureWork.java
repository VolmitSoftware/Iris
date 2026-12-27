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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.GenerationMeter;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngineMantle;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.layout.CaveWorks;
import art.arcane.iris.structure.layout.EngineLayoutTerrain;
import art.arcane.iris.structure.layout.GroundWorks;
import art.arcane.iris.structure.layout.GroundWriter;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.layout.LayoutSite;
import art.arcane.iris.structure.layout.LayoutTerrain;
import art.arcane.iris.structure.nativegen.NativeStructureSuppression;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectWaterRule;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.IrisStructureLocator;
import art.arcane.iris.structure.placement.IrisStructurePlacement;
import art.arcane.iris.structure.placement.IrisStructureStiltSettings;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.structure.placement.StructurePlacementMarker;
import art.arcane.iris.world.storage.matter.PreObjectMatterCell;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.terrain.structure.StructureStagePolicy.StandInPart;
import art.arcane.volmlib.util.cache.CacheKey;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.mantle.runtime.MantleHooks;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.IrisMatter;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * One structure as it stands in the world, worked out once for all the chunks it lies in. Each of them writes its own part
 * of it, in any order, and needs no other chunk for that but the terrain of those a cave opening is looked for in.
 */
final class StructureWork {
    private static final int CHUNK = 16;

    private final EngineMantle engineMantle;
    private final StructureStart start;
    private final String structure;
    private final LayoutBounds columns;
    private final GroundWorks ground;
    private final StructureCarve carve;
    private final Pieces pieces;
    private final CaveWorks caves;
    private final CaveWorks.Meeting meeting;
    private final StructureStandIns standIns;
    private final RNG rng;
    private final LongOpenHashSet chunks;
    private final AtomicBoolean handedOn = new AtomicBoolean();

    /** @param built the columns the site lies in, without what is carved around it */
    StructureWork(EngineMantle engineMantle, StructureStart start, String structure, LayoutBounds built, GroundWorks ground,
                  StructureCarve carve, Pieces pieces, CaveWorks caves, StructureStandIns standIns, RNG rng) {
        this.engineMantle = engineMantle;
        this.start = start;
        this.structure = structure;
        this.ground = ground;
        this.carve = carve;
        this.pieces = pieces;
        this.caves = caves;
        this.standIns = standIns;
        this.rng = rng;
        this.meeting = new CaveWorks.Meeting(caves);
        this.columns = carve == null ? built : built.union(carve.columns());
        this.chunks = new LongOpenHashSet(ground.chunks());
        chunks.addAll(this.pieces.blocks().chunks());
        if (carve != null) {
            ChunkArea carved = ChunkArea.of(carve.columns());
            for (int chunkX = carved.minX(); chunkX <= carved.maxX(); chunkX++) {
                for (int chunkZ = carved.minZ(); chunkZ <= carved.maxZ(); chunkZ++) {
                    chunks.add(CacheKey.key(chunkX, chunkZ));
                }
            }
        }
    }

    /** Null when the start builds nothing. */
    static StructureWork of(EngineMantle engineMantle, StructureStart start) {
        Engine engine = engineMantle.getEngine();
        IrisComplex complex = engineMantle.getComplex();
        if (!complex.allowsNewGenerationChunk(start.chunkX(), start.chunkZ())) {
            return null;
        }
        IrisStructurePlacement placement = start.placement();
        IrisStructureLocator.ResolvedPlacement resolved = IrisStructureLocator.resolvePlacement(engine, placement, start.chunkX(), start.chunkZ());
        KList<PlacedStructurePiece> pieces = resolvedPiecesOrNull(resolved, start.chunkX(), start.chunkZ());
        if (pieces == null || !IrisStructureLocator.allowsResolvedFootprint(engine, resolved)) {
            return null;
        }
        if (IrisSettings.get().getGeneral().isDebug()) {
            IrisLogging.debug("[StructTrace] PLANNED chunk=" + start.chunkX() + "," + start.chunkZ() + " key=" + resolved.structureKey() + " anchor=" + placement.getAnchor()
                    + " band=" + placement.getMinHeight() + ".." + placement.getMaxHeight() + " baseY=" + resolved.baseY() + " pieces=" + pieces.size());
        }
        int reach = ChunkArea.of(resolved.site().plan().built()).radiusFrom(start.chunkX(), start.chunkZ());
        try (GenerationMeter.Section shared = GenerationMeter.plan(GenerationMeter.Stage.STRUCTURE_PIECES, start.chunkX(), start.chunkZ(), reach);
             GenerationMeter.Section named = GenerationMeter.part(GenerationMeter.Stage.STRUCTURE_PIECES, resolved.structureKey())) {
            LayoutSite site = resolved.site();
            return new StructureWork(engineMantle, start, resolved.structureKey(), site.plan().built(), site.ground(),
                    StructureCarve.of(engine, resolved.structureKey(), pieces, placement.resolvedTerrain(), engine.getSeedManager().getMantle()),
                    Pieces.record(engineMantle, placement, resolved.structure(), pieces, resolved.rng()), site.caves(),
                    StructureStandIns.of(resolved.structure(), pieces, site.plan().drawing(), placement.isUnderground()), resolved.rng());
        }
    }

    static KList<PlacedStructurePiece> resolvedPiecesOrNull(IrisStructureLocator.ResolvedPlacement resolved, int chunkX, int chunkZ) {
        if (resolved == null) {
            return null;
        }
        KList<PlacedStructurePiece> pieces = resolved.pieces();
        return IrisStructureLocator.placementOutput(resolved.placement(), resolved.structureKey(), chunkX, chunkZ,
                pieces != null && !pieces.isEmpty(), "its layout holds no objects", null) ? pieces : null;
    }

    StructureStart start() {
        return start;
    }

    /** Writes what the chunk has of the structure, and leaves the others theirs in case the pack changes before they generate. */
    void write(MantleWriter writer, int chunkX, int chunkZ) {
        try (GenerationMeter.Section ignored = GenerationMeter.part(GenerationMeter.Stage.STRUCTURES, structure)) {
            if (chunks.contains(CacheKey.key(chunkX, chunkZ))) {
                writeBlocks(writer, chunkX, chunkZ);
            }
            int minHeight = engineMantle.getEngine().getMinHeight();
            writer.beginObjectPlacement(ObjectWaterRule.ENTERS_WATER);
            try {
                caves.apply(new MantleGroundSpace(writer, minHeight), meeting, new TerrainCaves(writer, minHeight), blocks(chunkX, chunkZ));
            } finally {
                writer.endObjectPlacement();
            }
            if (handedOn.compareAndSet(false, true)) {
                handOn();
            }
        }
    }

    private void writeBlocks(MantleWriter writer, int chunkX, int chunkZ) {
        LayoutBounds part = blocks(chunkX, chunkZ);
        writeGround(writer, engineMantle, ground, part);
        if (carve != null) {
            carve.write(writer, part);
        }
        pieces.write(writer, engineMantle, start.placement(), rng, chunkX, chunkZ);
    }

    /** Cuts, fills and paves the columns the layout planned. */
    static void writeGround(MantleWriter writer, EngineMantle engineMantle, GroundWorks works, LayoutBounds part) {
        Engine engine = engineMantle.getEngine();
        writer.beginObjectPlacement(ObjectWaterRule.ENTERS_WATER);
        try {
            GroundWriter.write(engineMantle.getData(), works, new EngineLayoutTerrain(engine), new MantleGroundSpace(writer, engine.getMinHeight()),
                    engine.getSeedManager().getMantle(), part);
        } finally {
            writer.endObjectPlacement();
        }
    }

    /**
     * Whether an object with a block here is in the way of the ground works.
     *
     * @param y counted from the bottom of the world
     */
    boolean clears(LayoutTerrain terrain, int x, int y, int z) {
        return columns.contains(x, z) && ground.clears(terrain, x, y + engineMantle.getEngine().getMinHeight(), z);
    }

    /**
     * Whether a tree with a block here is in the way of a piece. Nothing grows over one that lies underground.
     *
     * @param y counted from the bottom of the world
     */
    boolean meets(int x, int y, int z) {
        return !start.placement().isUnderground() && pieces.blocks().meets(x, y, z);
    }

    /** What the chunk has of the structures of the game this one stands in for. */
    void addStandInsAt(int chunkX, int chunkZ, List<StandInPart> found) {
        standIns.addAt(chunkX, chunkZ, found);
    }

    /** About how much memory it takes. */
    long heapBytes() {
        return standIns.heapBytes() + ground.heapBytes() + caves.heapBytes() + pieces.blocks().heapBytes() + (carve == null ? 0L : carve.heapBytes()) + HeapBytes.longs(chunks.size() * 2L);
    }

    /**
     * Keeps for every chunk of the structure what it gets of it, on the land as it is without caves and objects: only a pack
     * that changes meanwhile ever reads that, and with it the rest of the terrain is another one.
     */
    private void handOn() {
        Map<ObjectContinuationBundle.ChunkPosition, Supplier<Matter>> parts = new LinkedHashMap<>();
        for (long chunk : chunks) {
            int chunkX = CacheKey.keyX(chunk);
            int chunkZ = CacheKey.keyZ(chunk);
            parts.put(new ObjectContinuationBundle.ChunkPosition(chunkX, chunkZ), () -> drawn(chunkX, chunkZ));
        }
        ObjectContinuationPersistence.persist(engineMantle.getMantle(), start.key(),
                new ObjectContinuationBundle.Bounds(columns.minX(), columns.minZ(), columns.maxX(), columns.maxZ()), parts);
    }

    private Matter drawn(int chunkX, int chunkZ) {
        int height = engineMantle.getMantle().getWorldHeight();
        MantleChunk<Matter> chunk = new MantleChunk<>(Math.ceilDiv(height, CHUNK), chunkX, chunkZ,
                IrisEngineMantle.createRuntimeDataAdapter(engineMantle.getData()), MantleHooks.NONE);
        try (MantleWriter writer = MantleWriter.around(engineMantle, engineMantle.getMantle(), chunk, chunkX, chunkZ, 0)) {
            writer.withComponentPriority(IrisStructureComponent.PRIORITY, () -> writeBlocks(writer, chunkX, chunkZ));
        }
        Matter drawn = new IrisMatter(CHUNK, height, CHUNK);
        for (int section = 0; section * CHUNK < height; section++) {
            Matter matter = chunk.exists(section) ? chunk.get(section) : null;
            if (matter != null) {
                int bottom = section * CHUNK;
                matter.getSliceMap().forEach((type, slice) -> {
                    if (type != PreObjectMatterCell.class) {
                        copy(slice, drawn.slice(type), bottom);
                    }
                });
            }
        }
        return drawn;
    }

    private static <T> void copy(MatterSlice<T> from, MatterSlice<T> to, int bottom) {
        from.iterateSync((x, y, z, value) -> to.set(x, bottom + y, z, value));
    }

    private static LayoutBounds blocks(int chunkX, int chunkZ) {
        return new LayoutBounds(chunkX * CHUNK, chunkZ * CHUNK, chunkX * CHUNK + CHUNK - 1, chunkZ * CHUNK + CHUNK - 1);
    }

    /**
     * The blocks of the pieces.
     *
     * @param failed    how many pieces could not be placed; without all of them nothing is put under the others
     * @param waterRule whether they go into rivers and lakes
     */
    record Pieces(RecordedPieces blocks, int failed, ObjectWaterRule waterRule) {
        static Pieces record(EngineMantle engineMantle, IrisStructurePlacement placement, IrisStructure structure, KList<PlacedStructurePiece> pieces, RNG rng) {
            PieceRecorder recorder = new PieceRecorder(engineMantle);
            boolean replacesSource = placement.getNativeSuppression() == NativeStructureSuppression.REPLACE_SOURCE;
            int failed = 0;
            for (PlacedStructurePiece piece : pieces) {
                if (place(recorder, engineMantle, placement, structure, piece, rng, replacesSource) == -1) {
                    failed++;
                }
            }
            return new Pieces(recorder.recorded(), failed, placement.isAllowWater() || structure.keepsLand() ? ObjectWaterRule.ENTERS_WATER : ObjectWaterRule.KEEP_OUT);
        }

        private static int place(PieceRecorder recorder, EngineMantle engineMantle, IrisStructurePlacement placement, IrisStructure structure,
                                 PlacedStructurePiece piece, RNG rng, boolean replacesSource) {
            IrisObject object = piece.getObject();
            String key = object.getLoadKey();
            String marker = structurePlacementMarker(structure, piece, key);
            BiConsumer<BlockPosition, NativeBlockState> listener = (position, state) -> {
                if (marker != null && shouldWriteStructureMarker(state)) {
                    recorder.setData(position.getX(), position.getY(), position.getZ(), marker);
                }
            };
            try {
                int placed = object.place(piece.getX(), piece.getY() - engineMantle.getEngine().getMinHeight(), piece.getZ(), recorder,
                        structure.piecePlacement(piece).setWaterloggable(placement.isAllowWater()), rng, listener, null, engineMantle.getData());
                if (placed == -1 && replacesSource) {
                    GenerationFailures.skipStructureObject(structure.getLoadKey(), key, "it can not be placed there", piece.getX() >> 4, piece.getZ() >> 4);
                }
                return placed;
            } catch (Throwable failure) {
                GenerationFailures.skipStructurePiece(failure, structure.getLoadKey(), key, piece.getX(), piece.getY(), piece.getZ());
                return -1;
            }
        }

        void write(MantleWriter writer, EngineMantle engineMantle, IrisStructurePlacement placement, RNG rng, int chunkX, int chunkZ) {
            IrisStructureStiltSettings stilt = failed == 0 ? placement.getStilt() : null;
            Long2IntOpenHashMap feet = new Long2IntOpenHashMap();
            writer.beginObjectPlacement(waterRule);
            try {
                blocks.write(writer, chunkX, chunkZ, (x, y, z, state) -> {
                    if (stilt != null) {
                        StructureFoundationPlanner.recordBaseCell(feet, x, y, z, state, stilt.isSupportNonOccluding());
                    }
                });
                if (stilt != null) {
                    placeFoundation(writer, engineMantle, feet, stilt, rng, !placement.isUnderground());
                }
            } finally {
                writer.endObjectPlacement();
            }
        }
    }

    private static void placeFoundation(MantleWriter writer, EngineMantle engineMantle, Long2IntOpenHashMap columns,
                                        IrisStructureStiltSettings settings, RNG rng, boolean surfaceStructure) {
        IrisMaterialPalette palette = Objects.requireNonNull(settings.getPalette(), "Structure stilt palette must not be null");
        int mantleOffset = engineMantle.getEngine().getMinHeight();
        int maxDepth = Math.max(1, settings.getMaxDepth());
        PackRuntime runtime = PackRuntime.of(engineMantle.getEngine(), engineMantle.getData());
        for (Long2IntMap.Entry column : columns.long2IntEntrySet()) {
            int worldX = StructureFoundationPlanner.unpackX(column.getLongKey());
            int worldZ = StructureFoundationPlanner.unpackZ(column.getLongKey());
            int foundationY = column.getIntValue();
            NativeBlockState foundationState = writer.getDataIfPresent(worldX, foundationY, worldZ, NativeBlockState.class);
            if (foundationState == null || !foundationState.isSolid()) {
                continue;
            }
            int terrainHeight = engineMantle.trueHeight(worldX, worldZ);
            int groundY = StructureFoundationPlanner.findGroundY(foundationY, maxDepth, 0, y -> {
                NativeBlockState overlay = writer.getDataIfPresent(worldX, y, worldZ, NativeBlockState.class);
                boolean carved = writer.getDataIfPresent(worldX, y, worldZ, MatterCavern.class) != null;
                return surfaceStructure ? StructureFoundationPlanner.isSurfaceSupportBoundary(overlay, carved, y, terrainHeight)
                        : StructureFoundationPlanner.isGroundSolid(overlay, carved, y, terrainHeight);
            });
            if (groundY == StructureFoundationPlanner.NO_GROUND) {
                continue;
            }
            StructureFoundationPlanner.fillSupportColumn(foundationY, groundY,
                    y -> writeFoundationSupport(writer, palette, rng, runtime, worldX, y, worldZ, mantleOffset));
        }
    }

    static void writeFoundationSupport(MantleWriter writer, IrisMaterialPalette palette, RNG rng, PackRuntime runtime, int worldX, int mantleY, int worldZ, int mantleOffset) {
        int worldY = mantleY + mantleOffset;
        NativeBlockState support = palette.get(rng, worldX, worldY, worldZ, runtime);
        if (support == null) {
            throw new IllegalStateException("Structure stilt palette resolved no block at " + worldX + "," + worldY + "," + worldZ);
        }
        writer.clearData(worldX, mantleY, worldZ, MatterCavern.class);
        writer.set(worldX, mantleY, worldZ, support);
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
}
