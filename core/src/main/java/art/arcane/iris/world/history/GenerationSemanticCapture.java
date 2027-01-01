package art.arcane.iris.world.history;

import art.arcane.volmlib.nativelib.terrain.NativeBlockPositionPredicate;

import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.DimensionStackContext;
import art.arcane.iris.generation.runtime.DimensionStackLayout;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.SubterrainChunkCells;
import art.arcane.iris.structure.placement.IrisStructureLocator;
import art.arcane.iris.structure.placement.StructurePlacementMarker;
import art.arcane.iris.structure.placement.StructurePlacementScope;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveAction;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.hydrology.grid.CellHash;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.hydrology.underground.WaterCave;
import art.arcane.iris.generation.hydrology.water.HydrologyTier;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.HeightBand;
import art.arcane.iris.generation.terrain.IrisDimensionCarvingResolver;
import art.arcane.iris.structure.placement.IrisStructurePlacement;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterStructurePOI;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class GenerationSemanticCapture {
    private static final int CHUNK_SIZE = 16;
    private static final String INLET_PROFILE = HydrologyFeatureType.SEA_INLET.key();
    private static final Set<HydrologyFeatureType> INLET_TYPES = Set.of(HydrologyFeatureType.SEA_INLET);
    private static final long CAVE_POOL_SALT = 0x43415645504f4f4cL;

    private GenerationSemanticCapture() {
    }

    static ChunkGenerationSemantics captureScoped(
            Engine engine,
            GenerationHistory.GenerationStage stage,
            NativeBlockPositionPredicate caveSpace
    ) {
        return capture(engine, stage.chunkX(), stage.chunkZ(), stage.activation().activationId(), caveSpace, true);
    }

    public static ChunkGenerationSemantics capture(
            Engine engine,
            GenerationHistory.GenerationStage stage,
            NativeBlockPositionPredicate caveSpace
    ) {
        Engine requiredEngine = Objects.requireNonNull(engine, "engine");
        GenerationHistory.GenerationStage requiredStage = Objects.requireNonNull(stage, "stage");
        return capture(
                requiredEngine,
                requiredStage.chunkX(),
                requiredStage.chunkZ(),
                requiredStage.activation().activationId(),
                caveSpace,
                false
        );
    }

    public static ChunkGenerationSemantics capture(
            Engine engine,
            int chunkX,
            int chunkZ,
            long activationId
    ) {
        return capture(engine, chunkX, chunkZ, activationId, (x, y, z) -> true, false);
    }

    private static ChunkGenerationSemantics capture(
            Engine engine,
            int chunkX,
            int chunkZ,
            long activationId,
            NativeBlockPositionPredicate caveSpace,
            boolean scoped
    ) {
        Objects.requireNonNull(caveSpace, "cave space");
        Engine requiredEngine = Objects.requireNonNull(engine, "engine");
        ChunkGenerationSemantics.Builder semantics = ChunkGenerationSemantics.builder(
                chunkX,
                chunkZ,
                activationId
        );
        captureColumns(requiredEngine, chunkX, chunkZ, semantics);
        captureWater(requiredEngine, chunkX, chunkZ, semantics);
        captureMantleFacts(requiredEngine, chunkX, chunkZ, semantics, caveSpace, scoped);
        captureStructures(requiredEngine, chunkX, chunkZ, semantics);
        return semantics.seal().build();
    }

    private static void captureColumns(
            Engine engine,
            int chunkX,
            int chunkZ,
            ChunkGenerationSemantics.Builder semantics
    ) {
        IrisComplex complex = engine.getComplex();
        int minimumX = Math.multiplyExact(chunkX, CHUNK_SIZE);
        int minimumZ = Math.multiplyExact(chunkZ, CHUNK_SIZE);
        for (int localX = 0; localX < CHUNK_SIZE; localX++) {
            int blockX = minimumX + localX;
            for (int localZ = 0; localZ < CHUNK_SIZE; localZ++) {
                int blockZ = minimumZ + localZ;
                if (complex.allowsNewDiscreteContentAt(blockX, blockZ)) {
                    IrisBiome biome = complex.getTrueBiomeStream().get(blockX, blockZ);
                    if (biome != null && biome.getLoadKey() != null) {
                        semantics.addSurfaceBiome(biome.getLoadKey());
                    }
                    IrisRegion region = complex.getRegionStream().get(blockX, blockZ);
                    if (region != null && region.getLoadKey() != null) {
                        semantics.addRegion(region.getLoadKey());
                    }
                }
            }
        }
    }

    private static void captureWater(
            Engine engine,
            int chunkX,
            int chunkZ,
            ChunkGenerationSemantics.Builder semantics
    ) {
        IrisComplex complex = engine.getComplex();
        HydrologyRuntime runtime = complex.getHydrologyRuntime();
        if (runtime == null || !runtime.enabled()) {
            return;
        }
        ChunkWaterRaster raster = runtime.raster(chunkX, chunkZ);
        if (raster.provisional()) {
            throw new IllegalStateException("Chunk " + chunkX + "," + chunkZ
                    + " cannot record its water features: its water raster is not planned on this thread.");
        }
        int minimumX = Math.multiplyExact(chunkX, CHUNK_SIZE);
        int minimumZ = Math.multiplyExact(chunkZ, CHUNK_SIZE);
        int minimumY = engine.getDimension().getMinHeight();
        captureCaveMouths(runtime, chunkX, chunkZ, minimumY, semantics);
        if (raster.empty()) {
            return;
        }
        Map<Long, Set<HydrologyFeatureType>> standing = new HashMap<>();
        Map<Long, String> reachFluids = new HashMap<>();
        Set<WaterFeature> recorded = new HashSet<>();
        for (int localX = 0; localX < CHUNK_SIZE; localX++) {
            int blockX = minimumX + localX;
            for (int localZ = 0; localZ < CHUNK_SIZE; localZ++) {
                int blockZ = minimumZ + localZ;
                if (!hasFullHydrologyWeight(complex, blockX, blockZ)) {
                    continue;
                }
                WaterRole role = complex.getWaterRoleStream().get(blockX, blockZ);
                if (!role.wet()) {
                    continue;
                }
                long id = raster.featureId(localX, localZ);
                HydrologyTier tier = raster.tier(localX, localZ);
                // A neighbouring river can raise an inlet into a flowing column. Its reach still belongs to the inlet.
                if (role.flowing() && runtime.settings().tidalTier().equals(tier)) {
                    role = WaterRole.INLET;
                }
                Set<HydrologyFeatureType> types = switch (role) {
                    case POND -> standing.computeIfAbsent(id, feature -> runtime.standingWaterTypes(chunkX, chunkZ, feature));
                    case INLET -> INLET_TYPES;
                    default -> flowingTypes(runtime, role, tier);
                };
                String fluid = role == WaterRole.INLET ? INLET_PROFILE : role == WaterRole.MOUTH
                        ? reachFluids.computeIfAbsent(id, reach -> runtime.channelFluid(chunkX, chunkZ, reach))
                        : Objects.requireNonNull(raster.fluid(localX, localZ), "Water column " + blockX + "," + blockZ + " has no fluid profile");
                int y = Math.addExact((int) Math.round(complex.getWaterHeadStream().getDouble(blockX, blockZ)), minimumY);
                for (HydrologyFeatureType type : types) {
                    if (recorded.add(new WaterFeature(type, id))) {
                        semantics.addRiverFeature(fluid, type, id, blockX, y, blockZ);
                    }
                }
            }
        }
    }

    private static void captureCaveMouths(HydrologyRuntime runtime, int chunkX, int chunkZ, int minimumY, ChunkGenerationSemantics.Builder semantics) {
        for (WaterCave cave : runtime.waterCaves(chunkX, chunkZ, 0)) {
            if (cave.mouthX() >> 4 == chunkX && cave.mouthZ() >> 4 == chunkZ) {
                semantics.addRiverFeature(HydrologyFeatureType.GROTTO.key(), HydrologyFeatureType.GROTTO, cave.id(), cave.mouthX(),
                        Math.addExact(cave.level(), minimumY), cave.mouthZ());
            }
        }
    }

    private static Set<HydrologyFeatureType> flowingTypes(HydrologyRuntime runtime, WaterRole role, HydrologyTier tier) {
        return switch (role) {
            case CHANNEL -> Set.of(runtime.channelType(tier));
            case CASCADE -> Set.of(HydrologyFeatureType.CASCADE, runtime.channelType(tier));
            case WATERFALL -> Set.of(HydrologyFeatureType.WATERFALL, runtime.channelType(tier));
            case MOUTH -> Set.of(HydrologyFeatureType.MOUTH, runtime.channelType(tier));
            case NONE, BANK, SHORE, POND, POND_SHORE, DAM, INLET, SILL ->
                    throw new IllegalArgumentException("Water role " + role + " is not flowing water");
        };
    }

    private static void captureMantleFacts(
            Engine engine,
            int chunkX,
            int chunkZ,
            ChunkGenerationSemantics.Builder semantics,
            NativeBlockPositionPredicate caveSpace,
            boolean scoped
    ) {
        MantleChunk<Matter> chunk = engine.getMantle().getMantle().useChunk(chunkX, chunkZ);
        try {
            captureCells(engine, new ChunkCells(chunk), chunkX, chunkZ, semantics, caveSpace, scoped);
        } finally {
            chunk.release();
        }
    }

    private static void captureCells(
            Engine engine,
            ChunkCells cells,
            int chunkX,
            int chunkZ,
            ChunkGenerationSemantics.Builder semantics,
            NativeBlockPositionPredicate caveSpace,
            boolean scoped
    ) {
        int minimumX = Math.multiplyExact(chunkX, CHUNK_SIZE);
        int minimumZ = Math.multiplyExact(chunkZ, CHUNK_SIZE);
        CaveBiomes caveBiomes = new CaveBiomes(engine, chunkX, chunkZ, semantics, caveSpace, scoped);
        cells.forEach(MatterCavern.class, caveBiomes::capture);
        IrisComplex complex = engine.getComplex();
        Map<Integer, String> poolCells = new HashMap<>();
        cells.forEach(HydrologyCaveCell.class, (localX, y, localZ, cell) -> {
            if (!caveSpace.test(localX, y, localZ)) {
                return;
            }
            if (cell != null && cell.action() == HydrologyCaveAction.POOL_SOURCE) {
                poolCells.put(poolCell(localX, y, localZ), cell.fluidProfileKey());
            }
            int blockX = minimumX + localX;
            int blockZ = minimumZ + localZ;
            if (!hasFullHydrologyWeight(complex, blockX, blockZ)) {
                return;
            }
            caveBiomes.capture(localX, y, localZ);
            if (cell != null && cell.isWet() && cell.fluidProfileKey() != null && !cell.fluidProfileKey().isBlank()
                    && !HydrologyCaveCell.SEA_FLUID.equals(cell.fluidProfileKey())) {
                semantics.addRiverProfile(cell.fluidProfileKey());
            }
        });
        if (!poolCells.isEmpty()) {
            captureCavePools(poolCells, minimumX, minimumZ, engine.getDimension().getMinHeight(), semantics);
        }
        cells.forEach(MatterStructurePOI.class, (localX, y, localZ, point) -> {
            if (point != null) {
                semantics.addPointOfInterest(new ChunkGenerationSemantics.PointOfInterest(point.getType(),
                        new ChunkGenerationSemantics.BlockPosition(Math.addExact(minimumX, localX), y,
                                Math.addExact(minimumZ, localZ))));
            }
        });
        ObjectMarkers objects = new ObjectMarkers(semantics);
        cells.forEach(String.class, (localX, y, localZ, marker) -> objects.add(marker));
    }

    private static void captureCavePools(Map<Integer, String> cells, int minimumX, int minimumZ, int minimumY,
                                         ChunkGenerationSemantics.Builder semantics) {
        Set<Integer> visited = new HashSet<>();
        for (int start : cells.keySet()) {
            if (!visited.add(start)) {
                continue;
            }
            int top = start;
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            queue.add(start);
            while (!queue.isEmpty()) {
                int cell = queue.poll();
                if (abovePoolCell(cell, top)) {
                    top = cell;
                }
                for (int neighbour : poolNeighbours(cell)) {
                    if (neighbour >= 0 && cells.containsKey(neighbour) && visited.add(neighbour)) {
                        queue.add(neighbour);
                    }
                }
            }
            int blockX = minimumX + poolX(top);
            int blockZ = minimumZ + poolZ(top);
            int y = Math.addExact(poolY(top), minimumY);
            semantics.addRiverFeature(cells.get(top), HydrologyFeatureType.CAVE_POOL, CellHash.mix(CAVE_POOL_SALT, y, blockX, blockZ),
                    blockX, y, blockZ);
        }
    }

    private static int poolCell(int localX, int y, int localZ) {
        return (y << 8) | (localX << 4) | localZ;
    }

    private static int poolX(int cell) {
        return (cell >> 4) & 15;
    }

    private static int poolZ(int cell) {
        return cell & 15;
    }

    private static int poolY(int cell) {
        return cell >>> 8;
    }

    private static boolean abovePoolCell(int cell, int top) {
        if (poolY(cell) != poolY(top)) {
            return poolY(cell) > poolY(top);
        }
        return poolX(cell) != poolX(top) ? poolX(cell) < poolX(top) : poolZ(cell) < poolZ(top);
    }

    private static int[] poolNeighbours(int cell) {
        int x = poolX(cell);
        int y = poolY(cell);
        int z = poolZ(cell);
        return new int[]{
                x < 15 ? poolCell(x + 1, y, z) : -1,
                x > 0 ? poolCell(x - 1, y, z) : -1,
                z < 15 ? poolCell(x, y, z + 1) : -1,
                z > 0 ? poolCell(x, y, z - 1) : -1,
                poolCell(x, y + 1, z),
                y > 0 ? poolCell(x, y - 1, z) : -1
        };
    }

    private static boolean hasFullHydrologyWeight(IrisComplex complex, int blockX, int blockZ) {
        TransitionDisplacementField displacement = complex.getTransitionDisplacement();
        return displacement == null || displacement.seamWeight(blockX, blockZ) == 1D;
    }

    private static void captureStructures(
            Engine engine,
            int chunkX,
            int chunkZ,
            ChunkGenerationSemantics.Builder semantics
    ) {
        IrisComplex complex = engine.getComplex();
        Mantle<Matter> mantle = engine.getMantle().getMantle();
        if (!complex.allowsNewGenerationChunk(chunkX, chunkZ)
                || !mantle.hasFlag(chunkX, chunkZ, ReservedFlag.JIGSAW)) {
            return;
        }
        for (IrisStructurePlacement placement : StructurePlacementScope.startsAt(
                engine, chunkX, chunkZ, IrisStructurePlacement::hasIrisStructures)) {
            IrisStructureLocator.ResolvedPlacement resolved;
            try {
                resolved = IrisStructureLocator.resolvePlacement(
                        engine,
                        placement,
                        chunkX,
                        chunkZ
                );
                if (resolved == null || !IrisStructureLocator.allowsResolvedFootprint(engine, resolved)) {
                    continue;
                }
            } catch (Throwable e) {
                GenerationFailures.skipPlacement(e, "structure", String.valueOf(placement.getStructures()), chunkX << 4, -1, chunkZ << 4, "none");
                continue;
            }
            semantics.addStructure(
                    resolved.structureKey(),
                    resolved.originX(),
                    resolved.baseY(),
                    resolved.originZ()
            );
        }
    }

    private static final class ObjectMarkers {
        private final ChunkGenerationSemantics.Builder semantics;
        private String lastMarker;

        private ObjectMarkers(ChunkGenerationSemantics.Builder semantics) {
            this.semantics = semantics;
        }

        private void add(String marker) {
            if (marker != null && marker.equals(lastMarker)) {
                return;
            }
            StructurePlacementMarker.Decoded decoded = StructurePlacementMarker.decode(marker);
            if (decoded != null) {
                semantics.addObject(decoded.objectKey());
            }
            lastMarker = marker;
        }
    }

    private static final class CavePositions {
        private static final int INITIAL_WORDS = 1536;

        private long[] words = new long[INITIAL_WORDS];

        private boolean contains(int position) {
            int word = position >>> 6;
            return word < words.length && (words[word] & 1L << position) != 0L;
        }

        private boolean add(int position) {
            int word = position >>> 6;
            if (word >= words.length) {
                words = Arrays.copyOf(words, Math.max(word + 1, words.length << 1));
            }
            long bit = 1L << position;
            if ((words[word] & bit) != 0L) {
                return false;
            }
            words[word] |= bit;
            return true;
        }
    }

    /** Records which cave biomes a chunk holds. A band of heights that share a biome in one column is resolved once. */
    private static final class CaveBiomes {
        private final Engine engine;
        private final int chunkX;
        private final int chunkZ;
        private final ChunkGenerationSemantics.Builder semantics;
        private final NativeBlockPositionPredicate caveSpace;
        private final boolean scoped;
        private final CaveFallback fallback;
        private final CavePositions settled = new CavePositions();
        private final HeightBand[] recorded = new HeightBand[CHUNK_SIZE * CHUNK_SIZE];
        private SubterrainChunkCells subterrain;
        private IrisDimensionCarvingResolver.Snapshot snapshot;
        private int minimumY;
        private String lastKey;
        private MatterCavern lastCavern;
        private String customBiome;

        private CaveBiomes(Engine engine, int chunkX, int chunkZ, ChunkGenerationSemantics.Builder semantics,
                           NativeBlockPositionPredicate caveSpace, boolean scoped) {
            this.engine = engine;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.semantics = semantics;
            this.caveSpace = caveSpace;
            this.scoped = scoped;
            this.fallback = scoped && engine instanceof IrisEngine irisEngine
                    && irisEngine.hasGenerationRuntimeScope() && !engine.getPlatformHooks().isMainThread()
                    ? new CaveFallback(engine.getComplex(), engine.getDimensionStackContext())
                    : null;
        }

        private void capture(int localX, int y, int localZ, MatterCavern cavern) {
            if (cavern != lastCavern) {
                String key = cavern.getCustomBiome();
                customBiome = key == null || key.isBlank() ? null : key;
                lastCavern = cavern;
            }
            if (customBiome == null) {
                capture(localX, y, localZ);
            } else if (settled.add(position(localX, y, localZ)) && !customBiome.equals(lastKey) && caveSpace.test(localX, y, localZ)) {
                add(customBiome);
            }
        }

        private void capture(int localX, int y, int localZ) {
            if (settled.contains(position(localX, y, localZ))) {
                return;
            }
            int blockX = (chunkX << 4) + localX;
            int blockZ = (chunkZ << 4) + localZ;
            if (scoped && snapshot == null) {
                snapshot = IrisDimensionCarvingResolver.snapshot(engine);
                minimumY = engine.getWorld().minHeight();
                subterrain = SubterrainChunkCells.of(engine, chunkX, chunkZ);
            }
            IrisBiome featureBiome = scoped ? subterrain.biome(blockX, y, blockZ) : null;
            HeightBand band = recorded[(localX << 4) | localZ];
            if (featureBiome == null && band != null && band.contains(y + minimumY)
                    || !caveSpace.test(localX, y, localZ)) {
                return;
            }
            if (featureBiome != null) {
                add(featureBiome);
                return;
            }
            if (!scoped) {
                settled.add(position(localX, y, localZ));
                add(engine.getCaveBiome(blockX, y, blockZ));
                return;
            }
            band = new HeightBand();
            IrisBiome biome = snapshot.resolveBiome(blockX, y + minimumY, blockZ, band);
            if (biome == null) {
                if (fallback == null) {
                    settled.add(position(localX, y, localZ));
                    add(engine.getCaveBiome(blockX, y, blockZ));
                    return;
                }
                biome = fallback.resolve(blockX, y, blockZ, minimumY, band);
            }
            recorded[(localX << 4) | localZ] = band;
            add(biome);
        }

        private void add(IrisBiome biome) {
            if (biome != null && biome.getLoadKey() != null) {
                add(biome.getLoadKey());
            }
        }

        private void add(String key) {
            if (!key.equals(lastKey)) {
                semantics.addCaveBiome(key);
                lastKey = key;
            }
        }

        private static int position(int localX, int y, int localZ) {
            return (y << 8) | (localX << 4) | localZ;
        }
    }

    private static final class CaveFallback {
        private final ProceduralStream<IrisBiome> surfaceBiomes;
        private final ProceduralStream<IrisBiome> caveBiomes;
        private final ProceduralStream<Double> heights;
        private final DimensionStackContext stack;
        private final CaveColumn[] columns = new CaveColumn[CHUNK_SIZE * CHUNK_SIZE];

        private CaveFallback(IrisComplex complex, DimensionStackContext stack) {
            this.surfaceBiomes = complex.getTrueBiomeStream();
            this.caveBiomes = complex.getCaveBiomeStream();
            this.heights = complex.getHeightStream();
            this.stack = stack;
        }

        private IrisBiome resolve(int x, int y, int z, int minimumY, HeightBand band) {
            int index = ((x & 15) << 4) | (z & 15);
            CaveColumn column = columns[index];
            if (column == null) {
                IrisBiome surfaceBiome = surfaceBiomes.get(x, z);
                int surfaceY = heights.get(x, z).intValue();
                IrisBiome caveBiome = caveBiomes.get(x, z);
                if (caveBiome == null || caveBiome.getLoadKey() == null) {
                    caveBiome = surfaceBiome;
                    if (stack != null) {
                        DimensionStackLayout.Layer layer = stack.getLayout(x, z).surfaceLayer();
                        if (layer != null && layer.biome() != null) {
                            caveBiome = layer.biome();
                        }
                    }
                }
                int highestCaveY = caveBiome == null ? Integer.MIN_VALUE
                        : surfaceY - Math.max(1, caveBiome.getCaveMinDepthBelowSurface());
                column = new CaveColumn(surfaceBiome, caveBiome, highestCaveY);
                columns[index] = column;
            }
            if (y <= column.highestCaveY()) {
                band.narrow(Integer.MIN_VALUE, column.highestCaveY() + minimumY);
                return column.caveBiome();
            }
            if (column.caveBiome() != null) {
                band.narrow(column.highestCaveY() + minimumY + 1, Integer.MAX_VALUE);
            }
            return column.surfaceBiome();
        }
    }

    private record CaveColumn(IrisBiome surfaceBiome, IrisBiome caveBiome, int highestCaveY) {
    }

    private record WaterFeature(HydrologyFeatureType type, long id) {
    }
}
