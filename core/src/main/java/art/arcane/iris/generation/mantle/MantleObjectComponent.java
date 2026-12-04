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

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cache.Cache;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.UpperDimensionContext;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.volmlib.util.collection.KSet;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.noise.NoiseType;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The object layer of the mantle. Each destination chunk replays the object placement of every source chunk
 * whose placements can reach it, sharing built source plans between destinations; a source chunk places its
 * authored biome and region objects, then its procedural objects, then the upper dimension's inverted objects.
 */
@ComponentFlag(ReservedFlag.OBJECT)
public class MantleObjectComponent extends IrisMantleComponent {
    private static final long SOURCE_PLAN_STATS_INTERVAL_MS = 30_000L;
    private static final int CHUNK_CENTER_OFFSET = 8;
    private static final int DIAGNOSTIC_CHUNK_MASK = 31;
    private static final int DIAGNOSTIC_SURFACE_CLEARANCE_BLOCKS = 14;
    private static final int LEGACY_CAVE_BIOME_DEPTH_BLOCKS = 48;
    private static final int[] CAVE_BIOME_SAMPLE_DEPTHS_BLOCKS = {48, 80, 112};
    private static final String REGEN_THREAD_PREFIX = "Iris-Regen-";

    private final Object collisionRuleLock;
    private final ObjectSourcePlanCache sourcePlans;
    private final AtomicLong lastSourcePlanStatsLog = new AtomicLong();
    private final ObjectPlacerScopes placerScopes;
    private final ProceduralObjectPlacer proceduralPlacer;
    private final UpperObjectPlacer upperPlacer;
    private volatile Boolean collisionRules;
    private volatile int inputReach;

    public MantleObjectComponent(EngineMantle engineMantle) {
        super(engineMantle, ReservedFlag.OBJECT, 2);
        this.collisionRuleLock = new Object();
        this.sourcePlans = new ObjectSourcePlanCache();
        ObjectPlacementResolver resolver = new ObjectPlacementResolver(engineMantle);
        ContainedCaveObjectPlacer containedPlacer = new ContainedCaveObjectPlacer(engineMantle);
        this.placerScopes = new ObjectPlacerScopes(engineMantle, resolver, containedPlacer);
        this.proceduralPlacer = new ProceduralObjectPlacer(engineMantle, resolver, containedPlacer);
        this.upperPlacer = new UpperObjectPlacer(engineMantle);
    }

    @Override
    public int getOutputRadius() {
        return 0;
    }

    @Override
    public int getInputRadius() {
        return ObjectSourceReplay.calculateInputRadius(getRadius(), inputReach, hasCollisionRules());
    }

    @Override
    public int getEagerInputRadius(int inputRadius) {
        return Math.min(inputRadius, ObjectSourceReplay.calculateEagerInputRadius(getRadius(), hasCollisionRules()));
    }

    @Override
    public void hotload() {
        super.hotload();
        synchronized (collisionRuleLock) {
            collisionRules = null;
            sourcePlans.clear();
        }
    }

    @Override
    public void generateLayer(MantleWriter writer, int x, int z, ChunkContext context) {
        ObjectDestinationTransaction transaction = new ObjectDestinationTransaction(writer, x, z);
        int radius = getRadius();
        int sourceChunkRadius = ObjectSourceReplay.sourceChunkRadius(radius);
        int side = (sourceChunkRadius * 2) + 1;
        ObjectSourcePlan[] plans = new ObjectSourcePlan[side * side];
        int[] slot = new int[1];
        ObjectSourceReplay.replaySourceChunks(x, z, radius, (sourceX, sourceZ) -> plans[slot[0]++] = sourcePlans.tryAcquire(
                sourceX, sourceZ, x, z, sourceChunkRadius, () -> buildSourcePlan(writer, sourceX, sourceZ, context)));
        slot[0] = 0;
        ObjectSourceReplay.replaySourceChunks(x, z, radius, (sourceX, sourceZ) -> {
            ObjectSourcePlan plan = plans[slot[0]++];
            if (plan == ObjectSourcePlanCache.BUSY) {
                plan = sourcePlans.acquire(sourceX, sourceZ, x, z, sourceChunkRadius,
                        () -> buildSourcePlan(writer, sourceX, sourceZ, context));
            }
            if (plan != null) {
                transaction.apply(plan);
                plan.persistContinuations(writer, sourceX, sourceZ, x, z);
            }
        });
        transaction.commit();
        logSourcePlanStats();
    }

    void generateOrigin(ObjectPassPlacer writer, int x, int z, ChunkContext context) {
        IrisComplex complex = context.getComplex();
        if (!complex.allowsNewGenerationChunk(x, z)) {
            return;
        }
        boolean traceRegen = isRegenTraceThread();
        RNG rng = originRng(x, z);
        int centerX = CHUNK_CENTER_OFFSET + (x << 4);
        int centerZ = CHUNK_CENTER_OFFSET + (z << 4);
        IrisRegion region = complex.getRegionStream().get(centerX, centerZ);
        IrisBiome surfaceBiome = complex.getTrueBiomeStream().get(centerX, centerZ);
        int surfaceY = complex.getRoundedHeighteightStream().get(centerX, centerZ);
        IrisBiome caveBiome = resolveCaveObjectBiome(centerX, centerZ, surfaceY, surfaceBiome);
        ObjectOrigin origin = new ObjectOrigin(writer, rng, x, z, complex, traceRegen);
        logCaveObjectDiagnostics(origin, surfaceY, surfaceBiome, caveBiome, region);
        traceLayerStart(origin, surfaceBiome, caveBiome, region);
        ObjectPlacementTally tally = placerScopes.place(origin, surfaceBiome, caveBiome, region);
        proceduralPlacer.place(origin, surfaceBiome, caveBiome, region);
        UpperDimensionContext upperContext = getEngineMantle().getEngine().getUpperContext();
        IrisDimension dimension = getDimension();
        if (upperContext != null && dimension.isUpperDimensionObjects()) {
            upperPlacer.place(origin, centerX, centerZ, upperContext, dimension);
        }
        traceLayerDone(origin, tally);
    }

    public Set<String> guess(int x, int z) {
        // todo The guess doesnt bring into account that the placer may return -1
        RNG rng = originRng(x, z);
        int blockX = (x << 4) + CHUNK_CENTER_OFFSET;
        int blockZ = (z << 4) + CHUNK_CENTER_OFFSET;
        IrisBiome biome = getComplex().getTrueBiomeStream().get(blockX, blockZ);
        IrisRegion region = getComplex().getRegionStream().get(blockX, blockZ);
        Set<String> keys = new KSet<>();
        for (IrisObjectPlacement placement : biome.getSurfaceObjects()) {
            if (ObjectPlacementChance.rollsSurface(rng, placement) && !placement.isCompatExcluded(getData())) {
                keys.addAll(guessPlacedKeys(rng, x, z, placement));
            }
        }
        for (IrisObjectPlacement placement : region.getSurfaceObjects()) {
            if (ObjectPlacementChance.rollsSurface(rng, placement) && !placement.isCompatExcluded(getData())) {
                keys.addAll(guessPlacedKeys(rng, x, z, placement));
            }
        }
        return keys;
    }

    @Override
    protected int computeRadius() {
        KSet<String> warnedLargeObjects = new KSet<>();
        PlacementReach reach = new ObjectPlacementReachScan(getDimension(), this::getData, warnedLargeObjects).dimension();
        UpperDimensionContext upperContext = activeUpperContext();
        if (upperContext != null) {
            reach = reach.union(new ObjectPlacementReachScan(upperContext.getDimension(), upperContext, warnedLargeObjects).upperDimension());
        }
        inputReach = reach.input();
        return reach.horizontal();
    }

    private ObjectSourcePlan buildSourcePlan(MantleWriter writer, int sourceChunkX, int sourceChunkZ, ChunkContext context) {
        ObjectDestinationTransaction scratch = new ObjectDestinationTransaction(writer, sourceChunkX, sourceChunkZ);
        if (hasCollisionRules()) {
            ObjectSourceReplay.replaySourcePredecessors(sourceChunkX, sourceChunkZ, getRadius(),
                    (predecessorX, predecessorZ) -> generateOrigin(scratch, predecessorX, predecessorZ, context));
        }
        int checkpoint = scratch.mutationCheckpoint();
        generateOrigin(scratch, sourceChunkX, sourceChunkZ, context);
        return scratch.sourcePlanSince(checkpoint);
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
                + " budgetMiB=" + (stats.budgetBytes() >> 20));
    }

    private boolean hasCollisionRules() {
        Boolean known = collisionRules;
        if (known != null) {
            return known;
        }
        synchronized (collisionRuleLock) {
            if (collisionRules == null) {
                collisionRules = scanCollisionRules();
            }
            return collisionRules;
        }
    }

    private boolean scanCollisionRules() {
        if (ObjectCollisionRules.declaredIn(getDimension(), this::getData)) {
            return true;
        }
        UpperDimensionContext upperContext = activeUpperContext();
        return upperContext != null && ObjectCollisionRules.declaredIn(upperContext.getDimension(), upperContext);
    }

    private UpperDimensionContext activeUpperContext() {
        if (!getDimension().isUpperDimensionObjects()) {
            return null;
        }
        UpperDimensionContext upperContext = getEngineMantle().getEngine().getUpperContext();
        return upperContext == null || upperContext.isSelfReferencing() ? null : upperContext;
    }

    private RNG originRng(int x, int z) {
        long seed = Cache.key(x, z) + seed();
        CNG noise = CNG.signatureFast(new RNG(seed), NoiseType.WHITE, NoiseType.GLOB);
        return new RNG((long) (seed * noise.noise(x, z)));
    }

    /**
     * The deepest of three cave biome samples under the chunk centre that differs from the surface biome and has
     * carving objects, else the biome 48 blocks down.
     */
    private IrisBiome resolveCaveObjectBiome(int x, int z, int surfaceY, IrisBiome surfaceBiome) {
        IrisBiome legacyCaveBiome = getEngineMantle().getEngine().getCaveBiome(x, Math.max(1, surfaceY - LEGACY_CAVE_BIOME_DEPTH_BLOCKS), z);
        if (legacyCaveBiome == null) {
            legacyCaveBiome = surfaceBiome;
        }
        IrisBiome ladderChoice = null;
        for (int sampleDepth : CAVE_BIOME_SAMPLE_DEPTHS_BLOCKS) {
            IrisBiome sampled = getEngineMantle().getEngine().getCaveBiome(x, Math.max(1, surfaceY - sampleDepth), z);
            if (sampled == null || isSameBiome(sampled, surfaceBiome)) {
                continue;
            }
            if (!sampled.getCarvingObjects().isEmpty()) {
                ladderChoice = sampled;
            }
        }
        return ladderChoice != null ? ladderChoice : legacyCaveBiome;
    }

    private static boolean isSameBiome(IrisBiome sampled, IrisBiome surfaceBiome) {
        if (sampled == surfaceBiome) {
            return true;
        }
        if (surfaceBiome == null) {
            return false;
        }
        String sampledKey = sampled.getLoadKey();
        return sampledKey != null && sampledKey.equals(surfaceBiome.getLoadKey());
    }

    private Set<String> guessPlacedKeys(RNG rng, int x, int z, IrisObjectPlacement objectPlacement) {
        Set<String> keys = new KSet<>();
        for (int i = 0; i < objectPlacement.getDensity(rng, x, z, PackRuntime.of(getEngineMantle().getEngine(), getData())); i++) {
            IrisObject object = objectPlacement.scaleObject(rng, objectPlacement.getObject(getComplex(), rng), getDimension());
            if (object != null) {
                keys.add(object.getLoadKey());
            }
        }
        return keys;
    }

    private boolean isRegenTraceThread() {
        return Thread.currentThread().getName().startsWith(REGEN_THREAD_PREFIX)
                && IrisSettings.get().getGeneral().isDebug();
    }

    private void logCaveObjectDiagnostics(ObjectOrigin origin, int surfaceY, IrisBiome surfaceBiome, IrisBiome caveBiome, IrisRegion region) {
        int x = origin.chunkX();
        int z = origin.chunkZ();
        if (!IrisSettings.get().getGeneral().isDebug() || (x & DIAGNOSTIC_CHUNK_MASK) != 0 || (z & DIAGNOSTIC_CHUNK_MASK) != 0) {
            return;
        }
        int maxY = Math.min(getEngineMantle().getEngine().getHeight() - 1, surfaceY - DIAGNOSTIC_SURFACE_CLEARANCE_BLOCKS);
        int carvedBlocks = 0;
        for (int y = 1; y < maxY; y++) {
            if (origin.writer().isCarved(CHUNK_CENTER_OFFSET + (x << 4), y, CHUNK_CENTER_OFFSET + (z << 4))) {
                carvedBlocks++;
            }
        }
        IrisLogging.debug("Cave object diag: chunk=" + x + "," + z
                + " surfaceBiome=" + surfaceBiome.getLoadKey()
                + " caveBiome=" + caveBiome.getLoadKey()
                + " surfaceY=" + surfaceY
                + " maxAnchorY=" + maxY
                + " carvedAtCenter=" + carvedBlocks
                + " biomeCarvingObjects=" + caveBiome.getCarvingObjects().size()
                + " regionCarvingObjects=" + region.getCarvingObjects().size()
                + " sameBiome=" + (caveBiome == surfaceBiome || Objects.equals(caveBiome.getLoadKey(), surfaceBiome.getLoadKey())));
    }

    private static void traceLayerStart(ObjectOrigin origin, IrisBiome surfaceBiome, IrisBiome caveBiome, IrisRegion region) {
        if (!origin.traceRegen()) {
            return;
        }
        IrisLogging.debug("Regen object layer start: chunk=" + origin.chunkX() + "," + origin.chunkZ()
                + " surfaceBiome=" + surfaceBiome.getLoadKey()
                + " caveBiome=" + caveBiome.getLoadKey()
                + " region=" + region.getLoadKey()
                + " biomeSurfacePlacers=" + surfaceBiome.getSurfaceObjects().size()
                + " biomeCavePlacers=" + caveBiome.getCarvingObjects().size()
                + " regionSurfacePlacers=" + region.getSurfaceObjects().size()
                + " regionCavePlacers=" + region.getCarvingObjects().size());
    }

    private static void traceLayerDone(ObjectOrigin origin, ObjectPlacementTally tally) {
        if (!origin.traceRegen()) {
            return;
        }
        IrisLogging.debug("Regen object layer done: chunk=" + origin.chunkX() + "," + origin.chunkZ() + tally.describe());
    }
}
