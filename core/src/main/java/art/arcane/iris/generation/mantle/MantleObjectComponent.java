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


import java.util.Arrays;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.cache.Cache;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.GenerationMeter;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.UpperDimensionContext;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.generation.cave.CarvingMode;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.structure.object.IrisAxisRotationClamp;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cave.IrisCaveAnchorMode;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectPlacementAlignment;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.IrisObjectTranslate;
import art.arcane.iris.structure.object.IrisObjectVacuum;
import art.arcane.iris.generation.decoration.IrisProceduralObjects;
import art.arcane.iris.generation.decoration.IrisHeadroom;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.structure.object.ObjectPlaceMode;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainRasterizer;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KSet;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.documentation.ChunkCoordinates;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterStructurePOI;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.jetbrains.annotations.Nullable;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.DataProvider;
import art.arcane.iris.generation.decoration.ObjectHost;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;

@ComponentFlag(ReservedFlag.OBJECT)
public class MantleObjectComponent extends IrisMantleComponent {
    private static final long CAVE_REJECT_LOG_THROTTLE_MS = 5000L;
    private static final int BEDROCK_CLEARANCE = 6;
    /** How far below or above an anchor the rock may be. */
    private static final int ANCHOR_REACH = 3;
    private static final long OBJECT_SEPARATION_SEED_SALT = 0x5E9A2A7E0B1EC75L;
    /** How many of its objects a rare placement under water tries until one is low enough for the depth there. */
    private static final int SUNKEN_DRAWS = 8;
    private static final long CAVE_SEED_SALT = 0x3C6EF372FE94F82BL;
    static final byte LIQUID_FORCED_AIR = 3;
    private static final Map<String, CaveRejectLogState> CAVE_REJECT_LOG_STATE = new ConcurrentHashMap<>();
    private static final String MISSING_LOAD_KEY_KIND = "marker-missing-load-key";
    private static final long SOURCE_PLAN_STATS_INTERVAL_MS = 30_000L;
    private static final int MAXIMUM_TREE_MATERIALS = 8192;
    private static final Map<NativeBlockState, TreeBlockMaterial> TREE_MATERIALS = new ConcurrentHashMap<>();

    private final Object collisionRuleLock;
    private final ObjectSourcePlanCache sourcePlans;
    private final SourceReaches sourceReaches;
    private final AtomicLong lastSourcePlanStatsLog = new AtomicLong();
    private volatile int collisionRuleState;
    private volatile int inputReach;
    private volatile ObjectReaches reaches;

    public MantleObjectComponent(EngineMantle engineMantle) {
        this(engineMantle, MemoryBudget.get());
    }

    MantleObjectComponent(EngineMantle engineMantle, MemoryBudget budget) {
        super(engineMantle, ReservedFlag.OBJECT, 3);
        this.collisionRuleLock = new Object();
        this.sourcePlans = new ObjectSourcePlanCache("Object source plans", ObjectContinuationBundle.Kind.BIOME, budget);
        this.sourceReaches = new SourceReaches(budget);
        this.collisionRuleState = -1;
    }

    static String placementMarker(IrisObject object, int id, String context) {
        String key = object == null ? null : object.getLoadKey();
        if (key == null || key.isEmpty() || key.equals("null")) {
            warnMissingLoadKeyOnce(object, context);
            return null;
        }
        return key + "@" + id;
    }

    /**
     * Keyed by call-site context and object class only: the file path and coordinates stay in the message,
     * never in the key, so the key space is bounded.
     */
    private static void warnMissingLoadKeyOnce(IrisObject object, String context) {
        String fingerprint = context + "|" + (object == null ? "<null>" : object.getClass().getSimpleName());
        IrisData pack = object == null ? null : object.getLoader();
        java.io.File file = object == null ? null : object.getLoadFile();
        IrisLogging.warnOnce(IrisData.onceKey(pack, MISSING_LOAD_KEY_KIND, fingerprint),
                "Skipping placement marker write: IrisObject has no loadKey (context=" + context
                        + ", file=" + (file == null ? "<unknown>" : file.getPath()) + "). "
                        + "This would previously produce 'Couldn't find Object: null' warnings on chunk reload.");
    }

    private static boolean isTreePlacement(IrisObject object, IrisObjectPlacement placement) {
        String key = object == null ? null : object.getLoadKey();
        return (key != null && key.startsWith("trees/")) || (object != null && object.getTreeGrounding() != null)
                || (placement != null && placement.getTrees() != null && placement.getTrees().isNotEmpty());
    }

    private static void writeTreeMaterial(IObjectPlacer placer, int x, int y, int z, NativeBlockState data) {
        TreeBlockMaterial material = TREE_MATERIALS.get(data);
        if (material == null) {
            material = TreeBlockMaterial.of(data);
            if (TREE_MATERIALS.size() < MAXIMUM_TREE_MATERIALS) {
                TREE_MATERIALS.putIfAbsent(data, material);
            }
        }
        placer.setData(x, y, z, material);
    }

    @Override
    public int getOutputRadius() {
        return 0;
    }

    @Override
    public int getInputRadius() {
        int radius = getRadius();
        return calculateInputRadius(radius, inputReach, hasCollisionRules());
    }

    /**
     * The source chunks next to it plus one chunk of placement footprint, which nearly all objects stay in. The rest gets
     * its terrain generated on first access.
     */
    @Override
    public int getEagerInputRadius(int inputRadius) {
        int nearest = Math.min(getRadius(), 16);
        return Math.min(inputRadius, sourceChunkRadius(nearest) * 16 + nearest + 1);
    }

    @Override
    public void hotload() {
        super.hotload();
        synchronized (collisionRuleLock) {
            collisionRuleState = -1;
            sourcePlans.clear();
            sourceReaches.clear();
        }
    }

    @Override
    public GenerationMeter.Stage getStage() {
        return GenerationMeter.Stage.OBJECT_BLOCKS;
    }

    @Override
    public void generateLayer(MantleWriter writer, int x, int z, ChunkContext context) {
        IrisComplex complex = context.getComplex();
        sourcePlans.write(writer, x, z, getRadius(), (sourceX, sourceZ) -> chunksReached(sourceX, sourceZ, complex), hasCollisionRules(),
                (placer, sourceX, sourceZ) -> generateOrigin(placer, sourceX, sourceZ, context));
        logSourcePlanStats();
    }

    private void logSourcePlanStats() {
        long now = System.currentTimeMillis();
        long last = lastSourcePlanStatsLog.get();
        if (now - last < SOURCE_PLAN_STATS_INTERVAL_MS || !lastSourcePlanStatsLog.compareAndSet(last, now)) {
            return;
        }
        ObjectSourcePlanCache.Stats stats = sourcePlans.stats();
        IrisLogging.debug("Object source plans: lookups=" + stats.lookups()
                + " builds=" + stats.builds()
                + " waits=" + stats.waits()
                + " replays=" + stats.replays()
                + " drained=" + stats.drained()
                + " retired=" + stats.retired()
                + " retained=" + stats.retained()
                + " retainedMiB=" + (stats.retainedBytes() >> 20)
                + " limitMiB=" + (stats.limitBytes() >> 20));
    }

    /** How many chunks away the objects of a chunk may get, {@link ObjectSourcePlanCache#NOWHERE} when it places none. */
    private int chunksReached(int x, int z, IrisComplex complex) {
        return complex.allowsNewGenerationChunk(x, z) ? sourceChunkRadius(reachOf(x, z, complex)) : ObjectSourcePlanCache.NOWHERE;
    }

    /** No object of the chunk reaches farther, in blocks from the column it stands on, by what its biomes and its region place. */
    int reachOf(int x, int z, IrisComplex complex) {
        return sourceReaches.at(x, z, (chunkX, chunkZ) -> measureReach(chunkX, chunkZ, complex));
    }

    private int measureReach(int x, int z, IrisComplex complex) {
        int farthest = getRadius();
        if (UpperDimensionContext.placingObjects(getEngineMantle().getEngine()) != null) {
            return farthest;
        }
        ObjectReaches known = reaches;
        int reach = 0;
        for (ObjectSide side : ObjectSide.of(complex.getLand(), x, z)) {
            IrisRegion region = complex.getRegionStream().get(side.x(), side.z());
            IrisBiome surfaceBiome = complex.getTrueBiomeStream().get(side.x(), side.z());
            reach = Math.max(reach, Math.max(known.of(region), known.surface(surfaceBiome)));
            for (CaveObjectHosts.Host host : caveHosts(side, surfaceBiome, region, x, z)) {
                reach = Math.max(reach, known.cave(host.biome()));
            }
        }
        return Math.min(farthest, reach);
    }

    /** Iris' caves end where land begins. */
    private List<CaveObjectHosts.Host> caveHosts(ObjectSide side, IrisBiome surfaceBiome, IrisRegion region, int x, int z) {
        return side.isLand() ? List.of() : CaveObjectHosts.resolve(getEngineMantle().getEngine(), surfaceBiome, region, x, z);
    }

    void generateOrigin(ObjectPassPlacer writer, int x, int z, ChunkContext context) {
        IrisComplex complex = context.getComplex();
        if (!complex.allowsNewGenerationChunk(x, z)) {
            return;
        }
        for (ObjectSide side : ObjectSide.of(complex.getLand(), x, z)) {
            generateSide(writer, x, z, side, complex);
        }
    }

    private void generateSide(ObjectPassPlacer writer, int x, int z, ObjectSide side, IrisComplex complex) {
        boolean traceRegen = isRegenTraceThread();
        int xxx = side.x();
        int zzz = side.z();
        IrisRegion region = complex.getRegionStream().get(xxx, zzz);
        IrisBiome surfaceBiome = complex.getTrueBiomeStream().get(xxx, zzz);
        int surfaceY = complex.getRoundedHeighteightStream().get(xxx, zzz);
        List<CaveObjectHosts.Host> caveHosts = caveHosts(side, surfaceBiome, region, x, z);
        if (IrisSettings.get().getGeneral().isDebug() && (x & 31) == 0 && (z & 31) == 0) {
            int carvedBlocks = 0;
            int minY = 1;
            int maxY = Math.min(getEngineMantle().getEngine().getHeight() - 1, surfaceY - 14);
            for (int sy = minY; sy < maxY; sy++) {
                if (writer.isCarved(8 + (x << 4), sy, 8 + (z << 4))) {
                    carvedBlocks++;
                }
            }
            IrisLogging.debug("Cave object diag: chunk=" + x + "," + z
                    + " surfaceBiome=" + surfaceBiome.getLoadKey()
                    + " caveBiomes=" + describeHosts(caveHosts)
                    + " surfaceY=" + surfaceY
                    + " maxAnchorY=" + maxY
                    + " carvedAtCenter=" + carvedBlocks
                    + " regionCarvingObjects=" + region.getCarvingObjects().size());
        }
        if (traceRegen) {
            IrisLogging.debug("Regen object layer start: chunk=" + x + "," + z
                    + " surfaceBiome=" + surfaceBiome.getLoadKey()
                    + " caveBiomes=" + describeHosts(caveHosts)
                    + " region=" + region.getLoadKey()
                    + " biomeSurfacePlacers=" + surfaceBiome.getSurfaceObjects().size()
                    + " regionSurfacePlacers=" + region.getSurfaceObjects().size()
                    + " regionCavePlacers=" + region.getCarvingObjects().size());
        }
        ObjectRolls surfaceRolls = surfaceRolls(x, z, null);
        ObjectRolls caveRolls = caveRolls(x, z);
        CaveAnchorCache caveAnchorCache = new CaveAnchorCache();
        for (PlacementList list : PlacementList.values()) {
            PlacementTally tally = new PlacementTally();
            placeFrom(list, writer, side, x, z, surfaceBiome, caveHosts, region, complex, surfaceRolls, caveRolls, caveAnchorCache, tally, traceRegen);
            if (traceRegen) {
                IrisLogging.debug("Regen object layer done: chunk=" + x + "," + z + " list=" + list + " " + tally);
            }
        }
        UpperDimensionContext upperCtx = UpperDimensionContext.placingObjects(getEngineMantle().getEngine());
        if (upperCtx != null && !side.isLand()) {
            placeUpperObjects(writer, side, x, z, upperCtx, complex, traceRegen);
        }
    }

    static int sourceChunkRadius(int radius) {
        return radius > 0 ? Math.ceilDiv(radius, 16) : 0;
    }

    static int calculateInputRadius(int radius, int inputReach, boolean sourceAnchoredCollisions) {
        int normalizedRadius = Math.max(0, radius);
        long sourceChunkRadius = sourceChunkRadius(normalizedRadius);
        long sourceLegs = sourceAnchoredCollisions ? 2L : 1L;
        long inputRadius = (sourceChunkRadius * 16L * sourceLegs) + Math.max(normalizedRadius, inputReach) + 1L;
        return inputRadius >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) inputRadius;
    }

    static void replaySourceChunks(
            int destinationChunkX,
            int destinationChunkZ,
            int radius,
            SourceChunkConsumer consumer
    ) {
        int chunkRadius = sourceChunkRadius(radius);
        for (int offsetX = -chunkRadius; offsetX <= chunkRadius; offsetX++) {
            int sourceChunkX = destinationChunkX + offsetX;
            for (int offsetZ = -chunkRadius; offsetZ <= chunkRadius; offsetZ++) {
                consumer.accept(sourceChunkX, destinationChunkZ + offsetZ);
            }
        }
    }

    static void replaySourcePredecessors(
            int sourceChunkX,
            int sourceChunkZ,
            int radius,
            SourceChunkConsumer consumer
    ) {
        int chunkRadius = sourceChunkRadius(radius);
        for (int offsetX = -chunkRadius; offsetX <= 0; offsetX++) {
            int predecessorX = sourceChunkX + offsetX;
            int maximumOffsetZ = offsetX < 0 ? chunkRadius : -1;
            for (int offsetZ = -chunkRadius; offsetZ <= maximumOffsetZ; offsetZ++) {
                consumer.accept(predecessorX, sourceChunkZ + offsetZ);
            }
        }
    }

    private boolean hasCollisionRules() {
        int state = collisionRuleState;
        if (state >= 0) {
            return state == 1;
        }
        synchronized (collisionRuleLock) {
            state = collisionRuleState;
            if (state < 0) {
                state = scanCollisionRules() ? 1 : 0;
                collisionRuleState = state;
            }
            return state == 1;
        }
    }

    private boolean scanCollisionRules() {
        if (scanCollisionRules(getDimension(), this::getData)) {
            return true;
        }
        UpperDimensionContext upperContext = activeUpperContext();
        return upperContext != null && scanCollisionRules(upperContext.getDimension(), upperContext);
    }

    private static boolean scanCollisionRules(IrisDimension dimension, DataProvider dataProvider) {
        for (IrisRegion region : dimension.getAllRegions(dataProvider)) {
            if (region != null && (hasCollisionRules(region.getObjects())
                    || hasCollisionRules(region.getProceduralObjects()))) {
                return true;
            }
        }
        for (IrisBiome biome : dimension.getReachableBiomes(dataProvider)) {
            if (biome != null && (hasCollisionRules(biome.getObjects())
                    || hasCollisionRules(biome.getProceduralObjects()))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasCollisionRules(KList<IrisObjectPlacement> placements) {
        if (placements == null) {
            return false;
        }
        for (IrisObjectPlacement placement : placements) {
            if (hasCollisionRules(placement)) {
                return true;
            }
        }
        return false;
    }

    static boolean hasCollisionRules(IrisObjectPlacement placement) {
        return placement != null && (!placement.getAllowedCollisions().isEmpty()
                || !placement.getForbiddenCollisions().isEmpty());
    }

    private static boolean hasCollisionRules(IrisProceduralObjects proceduralObjects) {
        return proceduralObjects != null && hasCollisionRules(proceduralObjects.getRecipes());
    }

    private static String describeHosts(List<CaveObjectHosts.Host> hosts) {
        return hosts.stream().map(host -> host.biome().getLoadKey() + ":" + host.biome().getCarvingObjects().size()).toList().toString();
    }

    private static IrisCaveProfile firstProfile(List<CaveObjectHosts.Host> hosts) {
        return hosts.isEmpty() ? null : hosts.getFirst().biome().getCaveProfile();
    }

    @ChunkCoordinates
    private void placeFrom(
            PlacementList list,
            ObjectPassPlacer writer,
            ObjectSide side,
            int x,
            int z,
            IrisBiome surfaceBiome,
            List<CaveObjectHosts.Host> caveHosts,
            IrisRegion region,
            IrisComplex complex,
            ObjectRolls surfaceRolls,
            ObjectRolls caveRolls,
            CaveAnchorCache caveAnchorCache,
            PlacementTally tally,
            boolean traceRegen
    ) {
        for (IrisObjectPlacement placement : list.surface(surfaceBiome)) {
            tally.add(placeSurfacePlacement(writer, side, x, z, placement, surfaceRolls, complex, traceRegen,
                    list.scope("biome-surface"), surfaceBiome.getLoadKey(), true));
        }
        if (!side.isLand()) {
            for (CaveObjectHosts.Host host : list.caves(surfaceBiome, caveHosts)) {
                IrisCaveProfile caveProfile = resolveCaveProfile(host.biome().getCaveProfile(), region.getCaveProfile());
                for (IrisObjectPlacement placement : list.carving(host.biome())) {
                    tally.add(placeCavePlacement(writer, x, z, placement, list, caveRolls, caveProfile, complex, traceRegen,
                            list.scope("biome-cave"), host.biome().getLoadKey(), host, caveAnchorCache));
                }
            }
        }
        for (IrisObjectPlacement placement : list.surface(region)) {
            tally.add(placeSurfacePlacement(writer, side, x, z, placement, surfaceRolls, complex, traceRegen,
                    list.scope("region-surface"), region.getLoadKey(), false));
        }
        if (!side.isLand()) {
            IrisCaveProfile caveProfile = resolveCaveProfile(region.getCaveProfile(), firstProfile(caveHosts));
            for (IrisObjectPlacement placement : list.carving(region)) {
                tally.add(placeCavePlacement(writer, x, z, placement, list, caveRolls, caveProfile, complex, traceRegen,
                        list.scope("region-cave"), region.getLoadKey(), null, caveAnchorCache));
            }
        }
    }

    private ObjectRolls surfaceRolls(int x, int z, @Nullable UpperDimensionContext upper) {
        PackRuntime runtime = PackRuntime.of(getEngineMantle().getEngine(), upper == null ? getData() : upper.getData());
        return new ObjectRolls(new ObjectSeparation(seed() + OBJECT_SEPARATION_SEED_SALT, runtime,
                new SurfaceRules(getComplex(), getData(), upper)), getData(), x, z);
    }

    private ObjectRolls caveRolls(int x, int z) {
        Engine engine = getEngineMantle().getEngine();
        return new ObjectRolls(new ObjectSeparation(seed() + CAVE_SEED_SALT, PackRuntime.of(engine, getData()),
                new CaveRules(engine, getComplex(), getData())), getData(), x, z);
    }

    /** The object for one attempt, or null when there is none. One that cannot be made is reported and leaves the others alone. */
    private IrisObject drawObject(IrisObjectPlacement placement, DataProvider provider, IrisDimension dimension, RNG rng, @Nullable CaveRoom room,
                                  int chunkX, int chunkZ, String scope) {
        try {
            return placement.scaleObject(rng, placement.getObject(provider, rng, room), dimension);
        } catch (Throwable e) {
            GenerationFailures.skipPlacement(e, "object", placement.getPlace().toString(", "), chunkX << 4, -1, chunkZ << 4, scope);
            return null;
        }
    }

    private CavePlacementAnchor findCavePlacementAnchor(
            ObjectPassPlacer writer,
            ObjectSeparation.Roll roll,
            ObjectSeparation.Candidate candidate,
            IrisCaveAnchorMode anchorMode,
            int anchorScanStep,
            int minDepthBelowSurface,
            int searchAttempts,
            CaveObjectHosts.Host caveHost,
            boolean underwater,
            IrisHeadroom headroom,
            CaveAnchorCache anchorCache
    ) {
        RNG rng = candidate.rng();
        for (int search = 0; search < searchAttempts; search++) {
            boolean keepsColumn = search == 0 || roll.isFixed();
            int candidateX = keepsColumn ? candidate.x() : roll.minX() + rng.nextInt(16);
            int candidateZ = keepsColumn ? candidate.z() : roll.minZ() + rng.nextInt(16);
            if (caveHost != null && !caveHost.ownsColumn(candidateX, candidateZ)) {
                if (search == 0) {
                    return null;
                }
                continue;
            }
            int candidateY = findCaveAnchorY(
                    writer,
                    rng,
                    candidateX,
                    candidateZ,
                    anchorMode,
                    anchorScanStep,
                    minDepthBelowSurface,
                    anchorCache
            );
            HydrologyCaveCell hydrology = candidateY < 0
                    ? null
                    : writer.getDataIfPresent(candidateX, candidateY, candidateZ, HydrologyCaveCell.class);
            MatterCavern cavern = candidateY < 0
                    ? null
                    : writer.getDataIfPresent(candidateX, candidateY, candidateZ, MatterCavern.class);
            if (candidateY < 0 || !acceptsCaveAnchorAt(candidateX, candidateY, candidateZ, underwater, cavern, hydrology)) {
                continue;
            }
            if (caveHost != null && caveAnchorBiomeConflicts(candidateX, candidateY, candidateZ, caveHost.biome().getLoadKey())) {
                if (caveHost.endsAtForeignAnchor()) {
                    return null;
                }
                continue;
            }
            if (!headroom.isDefault()) {
                CaveRoom room = CaveRoom.measure(writer, candidateX, candidateY, candidateZ);
                if (room == null || !headroom.allows(room.height())) {
                    continue;
                }
            }
            return new CavePlacementAnchor(candidateX, candidateY, candidateZ);
        }
        return null;
    }

    private boolean acceptsCaveAnchorAt(int x, int y, int z, boolean underwater,
                                        MatterCavern cavern, HydrologyCaveCell hydrology) {
        SubterrainCell feature = getEngineMantle().getEngine().getSubterrainCell(x, y, z);
        if (feature != null && feature.owned()) {
            return !SubterrainRasterizer.protectsPlacement(feature)
                    && (underwater ? feature.fluid() : feature.kind() == SubterrainCell.Kind.AIR);
        }
        return acceptsCaveAnchorFluid(underwater, hydrology == null ? cavern : hydrology.asCavern(),
                hydrology, y, getDimension().getCaveLavaHeight());
    }


    static boolean acceptsCaveAnchorFluid(boolean underwater, MatterCavern cavern, int y, int lavaHeight) {
        return acceptsCaveAnchorFluid(underwater, cavern, null, y, lavaHeight);
    }

    static boolean acceptsCaveAnchorFluid(
            boolean underwater,
            MatterCavern cavern,
            HydrologyCaveCell hydrology,
            int y,
            int lavaHeight
    ) {
        if (hydrology != null) {
            return false;
        }
        if (cavern == null || !cavern.isCavern()) {
            return false;
        }
        if (underwater || cavern.getLiquid() == LIQUID_FORCED_AIR) {
            return true;
        }
        return cavern.isAir() && y > lavaHeight;
    }

    private ContainedPlacementResult placeContainedCaveObject(
            IObjectPlacer placer,
            IrisObject object,
            int x,
            int anchorY,
            int z,
            IrisObjectPlacement placement,
            IrisObjectPlacementAlignment alignment,
            int minDepthBelowSurface,
            int id,
            String markerContext,
            boolean treePlacement,
            RNG rng
    ) {
        IrisComplex complex = placer.getEngine() == null ? null : placer.getEngine().getComplex();
        if (!allowsObjectPlacement(complex, object, placement, x, z)) {
            return new ContainedPlacementResult(
                    -1,
                    CaveObjectPlacementTransaction.CommitResult.REJECTED_TRANSITION);
        }
        CaveObjectPlacementTransaction transaction = new CaveObjectPlacementTransaction(placer, anchorY, minDepthBelowSurface);
        int placeY = alignment == IrisObjectPlacementAlignment.FLOOR
                ? proceduralFloorY(placer, x, anchorY, z) : anchorY;
        if (placement.getMode() == ObjectPlaceMode.CEILING_HANG) {
            placeY = Math.max(1, transaction.getCaveCeiling(x, z) - 1 - Math.floorDiv(object.getH(), 2));
        }
        String marker = placementMarker(object, id, markerContext);
        BiConsumer<BlockPosition, NativeBlockState> listener = (block, data) -> {
            if (marker != null) {
                transaction.setData(block.getX(), block.getY(), block.getZ(), marker);
            }
            if (treePlacement && marker != null) {
                writeTreeMaterial(transaction, block.getX(), block.getY(), block.getZ(), data);
            }
            if (placement.isDolphinTarget() && placement.isUnderwater() && B.isStorageChest(data)) {
                transaction.setData(block.getX(), block.getY(), block.getZ(), MatterStructurePOI.BURIED_TREASURE);
            }
        };
        int result = alignment == IrisObjectPlacementAlignment.FLOOR
                ? object.placeOnFloor(x, placeY, z, transaction, placement, rng, listener, getData())
                : object.place(x, placeY, z, transaction, placement, rng, listener, null, getData());
        if (result < 0) {
            transaction.discard();
            return new ContainedPlacementResult(result, CaveObjectPlacementTransaction.CommitResult.EMPTY);
        }
        return new ContainedPlacementResult(result, transaction.commit());
    }

    @ChunkCoordinates
    private ObjectPlacementResult placeObject(
            ObjectPassPlacer writer,
            ObjectSide side,
            ObjectSeparation.Roll roll,
            int chunkX,
            int chunkZ,
            IrisObjectPlacement objectPlacement,
            IrisComplex complex,
            boolean traceRegen,
            String scope,
            boolean biomeSurface
    ) {
        int placed = 0;
        int rejected = 0;
        int nullObjects = 0;
        int errors = 0;
        int density = roll.count();

        for (int i = 0; i < density; i++) {
            ObjectSeparation.Candidate candidate = roll.next();
            RNG attempt = candidate.rng();
            int draws = objectPlacement.isSeparated() && objectPlacement.isUnderwater() ? SUNKEN_DRAWS : 1;
            for (int draw = 1; draw <= draws; draw++) {
                IrisObject v = drawObject(objectPlacement, complex, getDimension(), attempt, null, chunkX, chunkZ, scope);
                if (v == null) {
                    nullObjects++;
                    traceNullObject(traceRegen, chunkX, chunkZ, scope, i, density, objectPlacement);
                    break;
                }
                ObjectPlacementResult result = placeObjectAt(writer, attempt, side, v, candidate.x(), candidate.z(), objectPlacement, complex, traceRegen, chunkX, chunkZ, scope, i, density, biomeSurface);
                if (result.placed() + result.errors() == 0 && draw < draws) {
                    continue;
                }
                placed += result.placed();
                rejected += result.rejected();
                errors += result.errors();
                break;
            }
        }

        return new ObjectPlacementResult(density, placed, rejected, nullObjects, errors);
    }

    private void traceNullObject(boolean traceRegen, int chunkX, int chunkZ, String scope, int densityIndex, int density, IrisObjectPlacement objectPlacement) {
        if (!traceRegen) {
            return;
        }
        IrisLogging.debug("Regen object placement null object: chunk=" + chunkX + "," + chunkZ
                + " scope=" + scope
                + " densityIndex=" + densityIndex
                + " density=" + density
                + " placementKeys=" + objectPlacement.getPlace().toString(","));
    }

    @BlockCoordinates
    private ObjectPlacementResult placeObjectAt(
            ObjectPassPlacer writer,
            RNG rng,
            ObjectSide side,
            IrisObject v,
            int xx,
            int zz,
            IrisObjectPlacement objectPlacement,
            IrisComplex complex,
            boolean traceRegen,
            int chunkX,
            int chunkZ,
            String scope,
            int densityIndex,
            int density,
            boolean biomeSurface
    ) {
        IrisObjectPlacement effectivePlacement = applyDimensionSurfaceSupport(objectPlacement);
        if (!side.holds(xx, zz) || !allowsObjectPlacement(complex, v, effectivePlacement, xx, zz)
                || biomeSurface && complex != null && complex.belowSurfaceFloor(xx, zz)) {
            return new ObjectPlacementResult(0, 0, 1, 0, 0);
        }
        boolean golden = GoldenDebugObjectPlacer.isGoldenDebugChunk(chunkX, chunkZ);
        boolean treePlacement = isTreePlacement(v, effectivePlacement);
        int id = rng.i(0, Integer.MAX_VALUE);
        IObjectPlacer placePlacer = golden ? new GoldenDebugObjectPlacer(writer, scope + "/" + v.getLoadKey()) : writer;
        if (golden) {
            IrisLogging.debug("Goldendebug object attempt: chunk=" + chunkX + "," + chunkZ
                    + " scope=" + scope
                    + " object=" + v.getLoadKey()
                    + " densityIndex=" + densityIndex
                    + " xx=" + xx
                    + " zz=" + zz
                    + " mode=" + effectivePlacement.getMode());
        }
        try (GenerationMeter.Section ignored = GenerationMeter.part(GenerationMeter.Stage.OBJECTS, v.getLoadKey())) {
            String marker = placementMarker(v, id, "surface");
            int continuation = writer.beginObjectPlacement(effectivePlacement.waterRule());
            int result = v.place(xx, zz, placePlacer, effectivePlacement, rng, (b, data) -> {
                if (marker != null) {
                    writer.setData(b.getX(), b.getY(), b.getZ(), marker);
                }
                if (treePlacement && marker != null) {
                    writeTreeMaterial(writer, b.getX(), b.getY(), b.getZ(), data);
                }
                if (effectivePlacement.isDolphinTarget() && effectivePlacement.isUnderwater() && B.isStorageChest(data)) {
                    writer.setData(b.getX(), b.getY(), b.getZ(), MatterStructurePOI.BURIED_TREASURE);
                }
            }, null, getData());

            if (result >= 0) {
                writer.recordObjectPlacement(continuation);
            }

            if (golden) {
                IrisLogging.debug("Goldendebug object result: chunk=" + chunkX + "," + chunkZ
                        + " scope=" + scope
                        + " object=" + v.getLoadKey()
                        + " resultY=" + result
                        + " fallback=surface");
            }

            if (traceRegen) {
                IrisLogging.debug("Regen object placement result: chunk=" + chunkX + "," + chunkZ
                        + " scope=" + scope
                        + " object=" + v.getLoadKey()
                        + " resultY=" + result
                        + " px=" + xx
                        + " pz=" + zz
                        + " fallback=surface"
                        + " densityIndex=" + densityIndex
                        + " density=" + density);
            }
            return result >= 0 ? new ObjectPlacementResult(0, 1, 0, 0, 0) : new ObjectPlacementResult(0, 0, 1, 0, 0);
        } catch (Throwable e) {
            GenerationFailures.skipPlacement(e, "object", v.getLoadKey(), chunkX << 4, -1, chunkZ << 4, scope);
            return new ObjectPlacementResult(0, 0, 0, 0, 1);
        } finally {
            writer.endObjectPlacement();
        }
    }

    private Optional<ObjectPlacementResult> placeSurfacePlacement(
            ObjectPassPlacer writer,
            ObjectSide side,
            int chunkX,
            int chunkZ,
            IrisObjectPlacement placement,
            ObjectRolls rolls,
            IrisComplex complex,
            boolean traceRegen,
            String scope,
            String ownerKey,
            boolean biomeSurface
    ) {
        try {
            Optional<ObjectSeparation.Roll> roll = rolls.next(placement);
            traceChance(traceRegen, chunkX, chunkZ, scope, roll.isPresent(), placement);
            return roll.map(passed -> placeObject(writer, side, passed, chunkX, chunkZ, placement, complex, traceRegen, scope, biomeSurface));
        } catch (Throwable e) {
            GenerationFailures.skipPlacement(e, "object", placement.getPlace().toString(", "), chunkX << 4, -1, chunkZ << 4, ownerKey);
            return Optional.of(new ObjectPlacementResult(0, 0, 0, 0, 1));
        }
    }

    private Optional<ObjectPlacementResult> placeCavePlacement(
            ObjectPassPlacer writer,
            int chunkX,
            int chunkZ,
            IrisObjectPlacement placement,
            PlacementList list,
            ObjectRolls rolls,
            IrisCaveProfile caveProfile,
            IrisComplex complex,
            boolean traceRegen,
            String scope,
            String ownerKey,
            CaveObjectHosts.Host caveHost,
            CaveAnchorCache anchorCache
    ) {
        try {
            Optional<ObjectSeparation.Roll> roll = rolls.next(placement);
            traceChance(traceRegen, chunkX, chunkZ, scope, roll.isPresent(), placement);
            return roll.map(passed -> placeCaveObject(writer, passed, chunkX, chunkZ, placement, list, caveProfile, complex, traceRegen, scope, caveHost, anchorCache));
        } catch (Throwable e) {
            GenerationFailures.skipPlacement(e, "object", placement.getPlace().toString(", "), chunkX << 4, -1, chunkZ << 4, ownerKey);
            return Optional.of(new ObjectPlacementResult(0, 0, 0, 0, 1));
        }
    }

    private void traceChance(boolean traceRegen, int chunkX, int chunkZ, String scope, boolean passes, IrisObjectPlacement placement) {
        if (!traceRegen) {
            return;
        }
        IrisLogging.debug("Regen object placer chance: chunk=" + chunkX + "," + chunkZ
                + " scope=" + scope
                + " chanceResult=" + passes
                + " chanceBase=" + placement.getChance()
                + " densityMid=" + placement.getDensity()
                + " objects=" + placement.getPlace().size());
    }

    @ChunkCoordinates
    private boolean caveAnchorBiomeConflicts(int x, int y, int z, String expectedCaveBiomeKey) {
        if (expectedCaveBiomeKey == null) {
            return false;
        }
        Engine engine = getEngineMantle().getEngine();
        IrisBiome at = engine.getCaveOrMantleBiome(x, y, z);
        IrisBiome surface = engine.getComplex().getTrueBiomeStream().get(x, z);
        return caveAnchorBiomeConflicts(at, surface, expectedCaveBiomeKey);
    }

    static boolean caveAnchorBiomeConflicts(IrisBiome at, IrisBiome surface, String expectedCaveBiomeKey) {
        if (expectedCaveBiomeKey == null || at == null) {
            return false;
        }
        String atKey = at.getLoadKey();
        if (atKey == null || atKey.equals(expectedCaveBiomeKey)) {
            return false;
        }
        if (surface != null && atKey.equals(surface.getLoadKey())) {
            return false;
        }
        return true;
    }

    @ChunkCoordinates
    private ObjectPlacementResult placeCaveObject(
            ObjectPassPlacer writer,
            ObjectSeparation.Roll roll,
            int chunkX,
            int chunkZ,
            IrisObjectPlacement objectPlacement,
            PlacementList list,
            IrisCaveProfile caveProfile,
            IrisComplex complex,
            boolean traceRegen,
            String scope,
            CaveObjectHosts.Host caveHost,
            CaveAnchorCache anchorCache
    ) {
        int placed = 0;
        int rejected = 0;
        int nullObjects = 0;
        int errors = 0;
        int density = roll.count();
        boolean golden = GoldenDebugObjectPlacer.isGoldenDebugChunk(chunkX, chunkZ);
        IrisCaveAnchorMode anchorMode = resolveAnchorMode(objectPlacement, caveProfile);
        if (objectPlacement.getMode() == ObjectPlaceMode.CEILING_HANG) {
            anchorMode = IrisCaveAnchorMode.CEILING;
        }
        int anchorScanStep = resolveAnchorScanStep(caveProfile);
        int objectMinDepthBelowSurface = resolveObjectMinDepthBelowSurface(caveProfile);
        int anchorSearchAttempts = resolveAnchorSearchAttempts(caveProfile);

        for (int i = 0; i < density; i++) {
            ObjectSeparation.Candidate candidate = roll.next();
            RNG rng = candidate.rng();
            CavePlacementAnchor anchor = findCavePlacementAnchor(
                    writer,
                    roll,
                    candidate,
                    anchorMode,
                    anchorScanStep,
                    objectMinDepthBelowSurface,
                    anchorSearchAttempts,
                    caveHost,
                    objectPlacement.isUnderwater(),
                    objectPlacement.getHeadroom(),
                    anchorCache
            );

            if (anchor == null) {
                rejected++;
                logCaveReject(
                        scope,
                        "NO_ANCHOR",
                        chunkX,
                        chunkZ,
                        objectPlacement,
                        null,
                        i,
                        density,
                        anchorMode,
                        anchorSearchAttempts,
                        anchorScanStep,
                        objectMinDepthBelowSurface,
                        null,
                        null
                );
                continue;
            }

            int x = anchor.x();
            int y = anchor.y();
            int z = anchor.z();
            CaveRoom room = list == PlacementList.RECIPES ? CaveRoom.measure(writer, x, y, z) : null;
            IrisObject object = drawObject(objectPlacement, complex, getDimension(), rng, room, chunkX, chunkZ, scope);
            if (object == null) {
                nullObjects++;
                if (traceRegen) {
                    IrisLogging.debug("Regen cave object placement null object: chunk=" + chunkX + "," + chunkZ
                            + " scope=" + scope
                            + " densityIndex=" + i
                            + " density=" + density
                            + " placementKeys=" + objectPlacement.getPlace().toString(","));
                }
                logCaveReject(
                        scope,
                        "NULL_OBJECT",
                        chunkX,
                        chunkZ,
                        objectPlacement,
                        null,
                        i,
                        density,
                        anchorMode,
                        anchorSearchAttempts,
                        anchorScanStep,
                        objectMinDepthBelowSurface,
                        null,
                        null
                );
                continue;
            }

            int id = rng.i(0, Integer.MAX_VALUE);
            IrisObjectPlacement effectivePlacement = resolveCavePlacement(objectPlacement, object, caveProfile);

            try (GenerationMeter.Section ignored = GenerationMeter.part(GenerationMeter.Stage.OBJECTS, object.getLoadKey())) {
                int continuation = writer.beginObjectPlacement(effectivePlacement.waterRule());
                ContainedPlacementResult contained = placeContainedCaveObject(
                        golden ? new GoldenDebugObjectPlacer(writer, scope + "/" + object.getLoadKey()) : writer,
                        object,
                        x,
                        y,
                        z,
                        effectivePlacement,
                        list == PlacementList.RECIPES && anchorMode == IrisCaveAnchorMode.FLOOR && effectivePlacement.getMode() != ObjectPlaceMode.CEILING_HANG
                                ? IrisObjectPlacementAlignment.FLOOR : IrisObjectPlacementAlignment.CENTER,
                        objectMinDepthBelowSurface,
                        id,
                        "cave",
                        isTreePlacement(object, effectivePlacement),
                        rng
                );
                int result = contained.resultY();
                boolean wroteBlocks = contained.commitResult() == CaveObjectPlacementTransaction.CommitResult.COMMITTED;
                if (wroteBlocks) {
                    writer.recordObjectPlacement(continuation);
                    placed++;
                } else {
                    rejected++;
                    String rejectReason;
                    if (result < 0) {
                        rejectReason = "PLACE_NEGATIVE";
                    } else if (contained.commitResult() == CaveObjectPlacementTransaction.CommitResult.REJECTED_BOUNDS) {
                        rejectReason = "CONTAINMENT";
                    } else {
                        rejectReason = "NO_WRITES";
                    }
                    logCaveReject(
                            scope,
                            rejectReason,
                            chunkX,
                            chunkZ,
                            objectPlacement,
                            object,
                            i,
                            density,
                            anchorMode,
                            anchorSearchAttempts,
                            anchorScanStep,
                            objectMinDepthBelowSurface,
                            y,
                            null
                    );
                }

                if (traceRegen) {
                    IrisLogging.debug("Regen cave object placement result: chunk=" + chunkX + "," + chunkZ
                            + " scope=" + scope
                            + " object=" + object.getLoadKey()
                            + " resultY=" + result
                            + " anchorY=" + y
                            + " px=" + x
                            + " pz=" + z
                            + " wroteBlocks=" + wroteBlocks
                            + " densityIndex=" + i
                            + " density=" + density);
                }
            } catch (Throwable e) {
                GenerationFailures.skipPlacement(e, "cave object", object.getLoadKey(), chunkX << 4, y, chunkZ << 4, scope);
                errors++;
                logCaveReject(
                        scope,
                        "EXCEPTION",
                        chunkX,
                        chunkZ,
                        objectPlacement,
                        object,
                        i,
                        density,
                        anchorMode,
                        anchorSearchAttempts,
                        anchorScanStep,
                        objectMinDepthBelowSurface,
                        y,
                        e
                );
            } finally {
                writer.endObjectPlacement();
            }
        }

        return new ObjectPlacementResult(density, placed, rejected, nullObjects, errors);
    }

    @ChunkCoordinates
    private void placeUpperObjects(
            ObjectPassPlacer writer,
            ObjectSide side,
            int chunkX,
            int chunkZ,
            UpperDimensionContext upperCtx,
            IrisComplex complex,
            boolean traceRegen
    ) {
        IrisBiome upperBiome = upperCtx.getUpperBiome(side.x(), side.z());
        IrisRegion upperRegion = upperCtx.getUpperRegion(side.x(), side.z());
        ObjectRolls rolls = surfaceRolls(chunkX, chunkZ, upperCtx);
        for (PlacementList list : PlacementList.values()) {
            if (upperBiome != null) {
                for (IrisObjectPlacement placement : list.surface(upperBiome)) {
                    tryPlaceUpperObject(writer, side, chunkX, chunkZ, placement, rolls, upperCtx, complex, traceRegen, list.scope("upper-biome-surface"), upperBiome.getLoadKey());
                }
            }
            if (upperRegion != null) {
                for (IrisObjectPlacement placement : list.surface(upperRegion)) {
                    tryPlaceUpperObject(writer, side, chunkX, chunkZ, placement, rolls, upperCtx, complex, traceRegen, list.scope("upper-region-surface"), upperRegion.getLoadKey());
                }
            }
        }
    }

    @ChunkCoordinates
    private void tryPlaceUpperObject(
            ObjectPassPlacer writer,
            ObjectSide side,
            int chunkX,
            int chunkZ,
            IrisObjectPlacement placement,
            ObjectRolls rolls,
            UpperDimensionContext upperCtx,
            IrisComplex complex,
            boolean traceRegen,
            String scope,
            String host
    ) {
        try {
            placeUpperObject(writer, side, chunkX, chunkZ, placement, rolls, upperCtx, complex, getDimension().isUpperObjectsForcePlace(), traceRegen, scope);
        } catch (Throwable e) {
            GenerationFailures.skipPlacement(e, "upper object", placement.getPlace().toString(", "), chunkX << 4, -1, chunkZ << 4, host);
        }
    }

    @ChunkCoordinates
    private void placeUpperObject(
            ObjectPassPlacer writer,
            ObjectSide side,
            int chunkX,
            int chunkZ,
            IrisObjectPlacement objectPlacement,
            ObjectRolls rolls,
            UpperDimensionContext upperCtx,
            IrisComplex complex,
            boolean forcePlace,
            boolean traceRegen,
            String scope
    ) {
        ObjectSeparation.Roll roll = rolls.next(objectPlacement).orElse(null);
        if (roll == null) {
            return;
        }
        int chunkHeight = getEngineMantle().getEngine().getHeight();

        for (int i = 0; i < roll.count(); i++) {
            ObjectSeparation.Candidate candidate = roll.next();
            RNG rng = candidate.rng();
            IrisObject v = drawObject(objectPlacement, upperCtx, upperCtx.getDimension(), rng, null, chunkX, chunkZ, scope);
            if (v == null) {
                continue;
            }

            int xx = candidate.x();
            int zz = candidate.z();
            int upperSurfaceY = upperCtx.getEffectiveSurfaceY(xx, zz);
            if (!side.holds(xx, zz) || upperSurfaceY >= chunkHeight - 2) {
                continue;
            }

            int halfH = Math.floorDiv(v.getH(), 2);
            int anchorY = upperSurfaceY - 1 - halfH;
            if (anchorY <= 1) {
                continue;
            }

            int id = rng.i(0, Integer.MAX_VALUE);
            IrisObjectPlacement placement = objectPlacement.toPlacement(v.getLoadKey());
            placement.setMode(ObjectPlaceMode.CENTER_HEIGHT);
            placement.setRotation(upsideDownRotation());
            placement.setCarvingSupport(CarvingMode.ANYWHERE);
            if (forcePlace) {
                placement.setForcePlace(true);
            }
            if (!allowsObjectPlacement(complex, v, placement, xx, zz)) {
                continue;
            }
            boolean treePlacement = isTreePlacement(v, objectPlacement);
            String marker = placementMarker(v, id, "upper");
            int continuation = writer.beginObjectPlacement(placement.waterRule());
            int result;
            try (GenerationMeter.Section ignored = GenerationMeter.part(GenerationMeter.Stage.OBJECTS, v.getLoadKey())) {
                result = v.placeOverhead(xx, anchorY, zz, writer, placement, rng, (b, data) -> {
                    if (marker != null) {
                        writer.setData(b.getX(), b.getY(), b.getZ(), marker);
                    }
                    if (treePlacement && marker != null) {
                        writeTreeMaterial(writer, b.getX(), b.getY(), b.getZ(), data);
                    }
                    if (placement.isDolphinTarget() && placement.isUnderwater() && B.isStorageChest(data)) {
                        writer.setData(b.getX(), b.getY(), b.getZ(), MatterStructurePOI.BURIED_TREASURE);
                    }
                }, getData());
                if (result >= 0) {
                    writer.recordObjectPlacement(continuation);
                }
            } finally {
                writer.endObjectPlacement();
            }
            if (traceRegen) {
                IrisLogging.debug("Upper object placement: chunk=" + chunkX + "," + chunkZ
                        + " scope=" + scope
                        + " object=" + v.getLoadKey()
                        + " anchorY=" + anchorY
                        + " upperSurfaceY=" + upperSurfaceY
                        + " resultY=" + result
                        + " forcePlace=" + forcePlace);
            }
        }
    }

    static IrisObjectRotation upsideDownRotation() {
        IrisObjectRotation rt = new IrisObjectRotation();
        rt.setEnabled(true);
        rt.setXAxis(new IrisAxisRotationClamp(true, true, 180D, 180D, 90D));
        rt.setYAxis(new IrisAxisRotationClamp(true, false, 0D, 0D, 90D));
        rt.setZAxis(new IrisAxisRotationClamp());
        return rt;
    }

    private void logCaveReject(
            String scope,
            String reason,
            int chunkX,
            int chunkZ,
            IrisObjectPlacement objectPlacement,
            IrisObject object,
            int densityIndex,
            int density,
            IrisCaveAnchorMode anchorMode,
            int anchorSearchAttempts,
            int anchorScanStep,
            int objectMinDepthBelowSurface,
            Integer anchorY,
            Throwable error
    ) {
        if (!IrisSettings.get().getGeneral().isDebug()) {
            return;
        }

        String placementKeys = objectPlacement == null ? "none" : objectPlacement.getPlace().toString(",");
        String objectKey = object == null ? "null" : object.getLoadKey();
        String throttleKey = scope + "|" + reason + "|" + placementKeys + "|" + objectKey;
        CaveRejectLogState state = CAVE_REJECT_LOG_STATE.computeIfAbsent(throttleKey, (k) -> new CaveRejectLogState());
        long now = System.currentTimeMillis();
        long last = state.lastLogMs.get();
        if ((now - last) < CAVE_REJECT_LOG_THROTTLE_MS) {
            state.suppressed.incrementAndGet();
            return;
        }

        if (!state.lastLogMs.compareAndSet(last, now)) {
            state.suppressed.incrementAndGet();
            return;
        }

        int suppressed = state.suppressed.getAndSet(0);
        String anchorYText = anchorY == null ? "none" : String.valueOf(anchorY);
        String errorText = error == null ? "none" : error.getClass().getSimpleName() + ":" + String.valueOf(error.getMessage());
        IrisLogging.debug("Cave object reject: scope=" + scope
                + " reason=" + reason
                + " chunk=" + chunkX + "," + chunkZ
                + " object=" + objectKey
                + " placements=" + placementKeys
                + " densityIndex=" + densityIndex
                + " density=" + density
                + " anchorMode=" + anchorMode
                + " anchorSearchAttempts=" + anchorSearchAttempts
                + " anchorScanStep=" + anchorScanStep
                + " minDepthBelowSurface=" + objectMinDepthBelowSurface
                + " anchorY=" + anchorYText
                + " forcePlace=" + (objectPlacement != null && objectPlacement.isForcePlace())
                + " carvingSupport=" + (objectPlacement == null ? "none" : objectPlacement.getCarvingSupport())
                + " bottom=" + (objectPlacement != null && objectPlacement.isBottom())
                + " suppressed=" + suppressed
                + " error=" + errorText);
    }

    /** Dimension acts as the floor: it can force support on and widen the buffer, never weaken either. */
    private IrisObjectPlacement applyDimensionSurfaceSupport(IrisObjectPlacement placement) {
        IrisDimension dimension = getDimension();
        boolean require = placement.isRequireSurfaceSupport() && dimension.isRequireObjectSurfaceSupport();
        int buffer = Math.max(placement.getSurfaceSupportBuffer(), dimension.getObjectSurfaceSupportBuffer());
        if (require == placement.isRequireSurfaceSupport() && buffer == placement.getSurfaceSupportBuffer()) {
            return placement;
        }

        IrisObjectPlacement resolved = placement.toPlacement(placement.getPlace().toArray(new String[0]));
        resolved.setRequireSurfaceSupport(require);
        resolved.setSurfaceSupportBuffer(buffer);
        return resolved;
    }

    private IrisObjectPlacement resolveCavePlacement(IrisObjectPlacement objectPlacement, IrisObject object, IrisCaveProfile caveProfile) {
        IrisObjectPlacement resolvedPlacement = applyDimensionSurfaceSupport(objectPlacement);
        if (resolvedPlacement.getMode() != ObjectPlaceMode.CENTER_HEIGHT || caveProfile == null) {
            return resolvedPlacement;
        }

        ObjectPlaceMode profileMode = caveProfile.getDefaultObjectPlaceMode();
        if (profileMode == null) {
            return resolvedPlacement;
        }

        String loadKey = object.getLoadKey();
        if (loadKey == null || loadKey.isBlank()) {
            resolvedPlacement = resolvedPlacement.toPlacement();
        } else {
            resolvedPlacement = resolvedPlacement.toPlacement(loadKey);
        }
        resolvedPlacement.setMode(profileMode);
        return resolvedPlacement;
    }

    static int proceduralFloorY(IObjectPlacer placer, int x, int scannedY, int z) {
        int floorY = scannedY;
        for (int depth = 0; depth < ANCHOR_REACH && floorY > 1; depth++) {
            if (!placer.isCarved(x, floorY - 1, z)) {
                break;
            }
            floorY--;
        }
        return floorY;
    }

    static int caveAnchorScanUpperBound(int worldHeight, int surfaceY, int minDepthBelowSurface) {
        int maxAnchorY = CaveObjectPlacementTransaction.maxBuriedY(worldHeight, surfaceY, minDepthBelowSurface);
        if (maxAnchorY <= 1) {
            return 0;
        }
        return maxAnchorY + 1;
    }

    private int findCaveAnchorY(ObjectPassPlacer writer, RNG rng, int x, int z, IrisCaveAnchorMode anchorMode, int anchorScanStep, int objectMinDepthBelowSurface, CaveAnchorCache anchorCache) {
        KList<Integer> anchors = anchorCache.get(writer, anchorMode, anchorScanStep, objectMinDepthBelowSurface, x, z);
        if (anchors.isEmpty()) {
            return -1;
        }

        if (anchors.size() == 1) {
            return anchors.get(0);
        }

        return anchors.get(rng.i(anchors.size()));
    }

    private KList<Integer> scanCaveAnchorColumn(ObjectPassPlacer writer, IrisCaveAnchorMode anchorMode, int anchorScanStep, int objectMinDepthBelowSurface, int x, int z, CaveAnchorCache anchorCache) {
        int height = getEngineMantle().getEngine().getHeight();
        int step = Math.max(1, anchorScanStep);
        int surfaceY = anchorCache.getSurfaceHeight(x, z);
        int maxAnchorExclusive = caveAnchorScanUpperBound(height, surfaceY, objectMinDepthBelowSurface);
        if (maxAnchorExclusive == 0) {
            return new KList<>();
        }

        int carvedHeight = Math.min(height, maxAnchorExclusive + 3);
        byte[] carvedColumn = anchorCache.getCarvedColumn(writer, x, z, carvedHeight);
        return scanCaveAnchorRange(anchorMode, step, carvedHeight, BEDROCK_CLEARANCE, maxAnchorExclusive, carvedColumn);
    }

    private KList<Integer> scanCaveAnchorRange(IrisCaveAnchorMode anchorMode, int step, int height, int minAnchorY, int maxAnchorY, byte[] carvedColumn) {
        KList<Integer> anchors = new KList<>();
        int startY = alignAnchorScanStart(minAnchorY, step);
        for (int y = startY; y < maxAnchorY; y += step) {
            if (!isCarved(carvedColumn, y)) {
                continue;
            }

            boolean solidBelow = hasSolidNeighbor(carvedColumn, y, height, -1);
            boolean solidAbove = hasSolidNeighbor(carvedColumn, y, height, 1);
            if (matchesCaveAnchor(anchorMode, solidBelow, solidAbove)) {
                anchors.add(y);
            }
        }
        return anchors;
    }

    private int alignAnchorScanStart(int minAnchorY, int step) {
        if (minAnchorY <= BEDROCK_CLEARANCE) {
            return BEDROCK_CLEARANCE;
        }

        int delta = minAnchorY - BEDROCK_CLEARANCE;
        int steps = (delta + step - 1) / step;
        return BEDROCK_CLEARANCE + (steps * step);
    }

    private boolean isCarved(byte[] carvedColumn, int y) {
        return y >= 0 && y < carvedColumn.length && carvedColumn[y] == 1;
    }

    private boolean hasSolidNeighbor(byte[] carvedColumn, int y, int height, int direction) {
        for (int d = 1; d <= ANCHOR_REACH; d++) {
            int ny = y + (direction * d);
            if (ny < 0 || ny >= height) {
                return true;
            }
            if (!isCarved(carvedColumn, ny)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesCaveAnchor(IrisCaveAnchorMode anchorMode, boolean solidBelow, boolean solidAbove) {
        return switch (anchorMode) {
            case PROFILE_DEFAULT, FLOOR -> solidBelow;
            case CEILING -> solidAbove;
            case CENTER -> !solidBelow && !solidAbove;
            case ANY -> true;
        };
    }

    private IrisCaveProfile resolveCaveProfile(IrisCaveProfile preferred, IrisCaveProfile secondary) {
        IrisCaveProfile dimensionProfile = getDimension().getCaveProfile();
        if (preferred != null && preferred.isEnabled()) {
            return preferred;
        }

        if (secondary != null && secondary.isEnabled()) {
            return secondary;
        }

        if (dimensionProfile != null) {
            return dimensionProfile;
        }

        return new IrisCaveProfile();
    }

    private IrisCaveAnchorMode resolveAnchorMode(IrisObjectPlacement objectPlacement, IrisCaveProfile caveProfile) {
        IrisCaveAnchorMode placementMode = objectPlacement.getCaveAnchorMode();
        if (placementMode != null && !placementMode.equals(IrisCaveAnchorMode.PROFILE_DEFAULT)) {
            return placementMode;
        }

        if (caveProfile == null) {
            return IrisCaveAnchorMode.FLOOR;
        }

        IrisCaveAnchorMode profileMode = caveProfile.getDefaultObjectAnchor();
        if (profileMode == null || profileMode.equals(IrisCaveAnchorMode.PROFILE_DEFAULT)) {
            return IrisCaveAnchorMode.FLOOR;
        }

        return profileMode;
    }

    private int resolveAnchorScanStep(IrisCaveProfile caveProfile) {
        if (caveProfile == null) {
            return 1;
        }

        return Math.max(1, caveProfile.getAnchorScanStep());
    }

    private int resolveObjectMinDepthBelowSurface(IrisCaveProfile caveProfile) {
        if (caveProfile == null) {
            return 6;
        }

        return Math.max(0, caveProfile.getObjectMinDepthBelowSurface());
    }

    private int resolveAnchorSearchAttempts(IrisCaveProfile caveProfile) {
        if (caveProfile == null) {
            return 6;
        }

        return Math.max(1, caveProfile.getAnchorSearchAttempts());
    }

    private boolean isRegenTraceThread() {
        return Thread.currentThread().getName().startsWith("Iris-Regen-")
                && IrisSettings.get().getGeneral().isDebug();
    }

    /** What became of the placements of one list in a chunk. */
    private static final class PlacementTally {
        private int checked;
        private int triggered;
        private int attempts;
        private int placed;
        private int rejected;
        private int nullObjects;
        private int errors;

        private void add(Optional<ObjectPlacementResult> outcome) {
            checked++;
            if (outcome.isEmpty()) {
                return;
            }
            ObjectPlacementResult result = outcome.get();
            triggered++;
            attempts += result.attempts();
            placed += result.placed();
            rejected += result.rejected();
            nullObjects += result.nullObjects();
            errors += result.errors();
        }

        @Override
        public String toString() {
            return "checked=" + checked + " triggered=" + triggered + " attempts=" + attempts + " placed=" + placed
                    + " rejected=" + rejected + " null=" + nullObjects + " errors=" + errors;
        }
    }

    private record ObjectPlacementResult(int attempts, int placed, int rejected, int nullObjects, int errors) {
    }

    private record CavePlacementAnchor(int x, int y, int z) {
    }

    private record ContainedPlacementResult(
            int resultY,
            CaveObjectPlacementTransaction.CommitResult commitResult
    ) {
    }

    private static final class CaveRejectLogState {
        private final AtomicLong lastLogMs = new AtomicLong(0L);
        private final AtomicInteger suppressed = new AtomicInteger(0);
    }

    @ChunkCoordinates
    public Set<String> guess(int x, int z) {
        // Terrain, collision and support checks can still reject a predicted origin.
        Set<String> keys = new KSet<>();
        if (!getComplex().allowsNewGenerationChunk(x, z)) {
            return keys;
        }
        UpperDimensionContext upper = UpperDimensionContext.placingObjects(getEngineMantle().getEngine());
        for (ObjectSide side : ObjectSide.of(getComplex().getLand(), x, z)) {
            guessHosts(side, surfaceRolls(x, z, null), this::getData,
                    getComplex().getTrueBiomeStream().get(side.x(), side.z()), getComplex().getRegionStream().get(side.x(), side.z()), keys);
            if (upper != null && !side.isLand()) {
                guessHosts(side, surfaceRolls(x, z, upper), upper,
                        upper.getUpperBiome(side.x(), side.z()), upper.getUpperRegion(side.x(), side.z()), keys);
            }
        }
        return keys;
    }

    private static void guessHosts(ObjectSide side, ObjectRolls rolls, DataProvider provider, @Nullable IrisBiome biome, @Nullable IrisRegion region, Set<String> keys) {
        for (PlacementList list : PlacementList.values()) {
            for (ObjectHost host : Arrays.asList(biome, region)) {
                if (host != null) {
                    guessKeys(side, rolls, provider, list.surface(host), keys);
                }
            }
        }
    }

    private static void guessKeys(ObjectSide side, ObjectRolls rolls, DataProvider provider, List<IrisObjectPlacement> placements, Set<String> keys) {
        for (IrisObjectPlacement placement : placements) {
            ObjectSeparation.Roll roll = rolls.next(placement).orElse(null);
            if (roll == null) {
                continue;
            }
            for (int index = 0; index < roll.count(); index++) {
                ObjectSeparation.Candidate candidate = roll.next();
                if (!side.holds(candidate.x(), candidate.z())) {
                    continue;
                }
                String key = placement.drawnKey(provider, candidate.rng());
                if (key != null) {
                    keys.add(key);
                }
            }
        }
    }

    protected int computeRadius() {
        Engine engine = getEngineMantle().getEngine();
        ObjectReaches known = new ObjectReaches(engine, getDimension(), this::getData);
        reaches = known;
        PlacementReach reach = known.dimension();
        UpperDimensionContext upperContext = activeUpperContext();
        if (upperContext != null) {
            reach = reach.union(new ObjectReaches(engine, upperContext.getDimension(), upperContext).upperDimension());
        }
        inputReach = reach.input();
        return reach.horizontal();
    }

    static boolean allowsObjectPlacement(
            IrisComplex complex,
            IrisObject object,
            IrisObjectPlacement placement,
            int anchorX,
            int anchorZ
    ) {
        if (complex == null || object == null) {
            return true;
        }
        int reach = transitionFootprint(object, placement);
        return complex.allowsNewGenerationFootprint(
                saturatedOffset(anchorX, -reach),
                saturatedOffset(anchorZ, -reach),
                saturatedOffset(anchorX, reach),
                saturatedOffset(anchorZ, reach));
    }

    private static int transitionFootprint(IrisObject object, IrisObjectPlacement placement) {
        int width = Math.abs(object.getW());
        int height = Math.abs(object.getH());
        int depth = Math.abs(object.getD());
        if (placement == null) {
            return Math.max(width, depth);
        }
        IrisObjectRotation rotation = placement.getRotation();
        boolean rotateX = rotation != null && rotation.isEnabled() && rotation.getXAxis() != null && rotation.getXAxis().isEnabled();
        boolean rotateZ = rotation != null && rotation.isEnabled() && rotation.getZAxis() != null && rotation.getZAxis().isEnabled();
        int footprint = rotateX || rotateZ ? Math.max(width, Math.max(height, depth)) : Math.max(width, depth);
        int translation = transitionTranslation(placement.getTranslate(), rotation, rotateX || rotateZ);
        int warp = placement.getWarp() != null && !placement.getWarp().isFlat()
                ? (int) Math.ceil(Math.abs(placement.getWarp().getMultiplier()) / 2D)
                : 0;
        int vacuum = IrisObjectVacuum.isVacuumMode(placement.getMode())
                ? 2 * IrisObjectVacuum.resolveRadius(placement.getMode(), placement.getVacuumSettings())
                : 0;
        long reach = (long) footprint + translation + warp + vacuum;
        return reach > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) reach;
    }

    private static int saturatedOffset(int coordinate, int offset) {
        long result = (long) coordinate + offset;
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, result));
    }

    private static int transitionTranslation(IrisObjectTranslate translate, IrisObjectRotation rotation, boolean rotateVertically) {
        if (translate == null || !translate.canTranslate()) {
            return 0;
        }
        double x = translate.getX();
        double y = translate.getY();
        double z = translate.getZ();
        if (rotateVertically) {
            return (int) Math.ceil(Math.sqrt((x * x) + (y * y) + (z * z)));
        }
        boolean rotateY = rotation != null && rotation.isEnabled() && rotation.getYAxis() != null && rotation.getYAxis().isEnabled();
        return rotateY ? (int) Math.ceil(Math.hypot(x, z)) : (int) Math.max(Math.abs(x), Math.abs(z));
    }

    /** Null as well when the dimension hangs over itself, since its own objects count already. */
    private @Nullable UpperDimensionContext activeUpperContext() {
        UpperDimensionContext upperContext = UpperDimensionContext.placingObjects(getEngineMantle().getEngine());
        return upperContext == null || upperContext.isSelfReferencing() ? null : upperContext;
    }

    private final class CaveAnchorCache {
        private final Long2ObjectOpenHashMap<Long2ObjectOpenHashMap<KList<Integer>>> settingCaches;
        private final Long2ObjectOpenHashMap<byte[]> carvedColumns;
        private final Long2IntOpenHashMap surfaceHeights;

        private CaveAnchorCache() {
            this.settingCaches = new Long2ObjectOpenHashMap<>();
            this.carvedColumns = new Long2ObjectOpenHashMap<>();
            this.surfaceHeights = new Long2IntOpenHashMap();
            this.surfaceHeights.defaultReturnValue(Integer.MIN_VALUE);
        }

        private KList<Integer> get(ObjectPassPlacer writer, IrisCaveAnchorMode anchorMode, int anchorScanStep, int objectMinDepthBelowSurface, int x, int z) {
            if (anchorScanStep > 65535 || objectMinDepthBelowSurface > 65535) {
                return scanCaveAnchorColumn(writer, anchorMode, anchorScanStep, objectMinDepthBelowSurface, x, z, this);
            }

            long settingKey = ((long) anchorMode.ordinal() << 32) | ((long) anchorScanStep << 16) | objectMinDepthBelowSurface;
            Long2ObjectOpenHashMap<KList<Integer>> columnCache = settingCaches.get(settingKey);
            if (columnCache == null) {
                columnCache = new Long2ObjectOpenHashMap<>();
                settingCaches.put(settingKey, columnCache);
            }

            long columnKey = Cache.key(x, z);
            KList<Integer> anchors = columnCache.get(columnKey);
            if (anchors != null) {
                return anchors;
            }

            anchors = scanCaveAnchorColumn(writer, anchorMode, anchorScanStep, objectMinDepthBelowSurface, x, z, this);
            columnCache.put(columnKey, anchors);
            return anchors;
        }

        private byte[] getCarvedColumn(ObjectPassPlacer writer, int x, int z, int height) {
            long columnKey = Cache.key(x, z);
            byte[] carvedColumn = carvedColumns.get(columnKey);
            if (carvedColumn != null && carvedColumn.length == height) {
                return carvedColumn;
            }

            carvedColumn = writer.getCarvedColumn(x, z, height);
            carvedColumns.put(columnKey, carvedColumn);
            return carvedColumn;
        }

        private int getSurfaceHeight(int x, int z) {
            long columnKey = Cache.key(x, z);
            int surfaceY = surfaceHeights.get(columnKey);
            if (surfaceY != Integer.MIN_VALUE) {
                return surfaceY;
            }

            surfaceY = getEngineMantle().trueHeight(x, z);
            surfaceHeights.put(columnKey, surfaceY);
            return surfaceY;
        }
    }

    @FunctionalInterface
    interface SourceChunkConsumer {
        void accept(int chunkX, int chunkZ);
    }

}
