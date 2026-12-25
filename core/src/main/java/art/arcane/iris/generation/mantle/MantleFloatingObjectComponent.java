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

import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.runtime.PackRuntime;
import java.io.UncheckedIOException;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.GenerationMeter;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.cache.Cache;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.biome.FloatingIslandSample;
import art.arcane.iris.generation.stage.FloatingIslandColumnPainter;
import art.arcane.iris.structure.object.FloatingObjectFootprint;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.IrisObjectTranslate;
import art.arcane.iris.generation.decoration.IrisProceduralBlocks;
import art.arcane.iris.structure.object.ObjectPlaceMode;
import art.arcane.iris.structure.object.ObjectWaterRule;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.ChunkCoordinates;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.volmlib.util.math.RNG;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;

@ComponentFlag(ReservedFlag.FLOATING_OBJECT)
public class MantleFloatingObjectComponent extends IrisMantleComponent {
    private static final int MINIMUM_PLACEMENT_RADIUS = 16;
    private static final int INVERTED_PICK_ATTEMPTS = 8;
    private static final IrisObjectRotation ROTATION_NONE = IrisObjectRotation.of(0, 0, 0);

    private final ObjectSourcePlanCache sourcePlans;
    private final IslandChunks islandChunks;
    private volatile boolean collisionRules;

    public MantleFloatingObjectComponent(EngineMantle engineMantle) {
        super(engineMantle, ReservedFlag.FLOATING_OBJECT, 4);
        this.sourcePlans = new ObjectSourcePlanCache("Floating object source plans", ObjectContinuationBundle.Kind.FLOATING, MemoryBudget.get());
        this.islandChunks = new IslandChunks(MemoryBudget.get());
    }

    @Override
    public int getOutputRadius() {
        return 0;
    }

    @Override
    public int getInputRadius() {
        int radius = getRadius();
        return radius == 0 ? 0 : MantleObjectComponent.calculateInputRadius(radius, 0, collisionRules);
    }

    /** The passes before this one only have to be done where it writes; the terrain its plans read is generated on first access. */
    @Override
    public int getEagerInputRadius(int inputRadius) {
        return 0;
    }

    @Override
    public void hotload() {
        super.hotload();
        sourcePlans.clear();
        islandChunks.clear();
    }

    /** Only islands get objects here, and most chunks are out of reach of one. */
    @Override
    public @Nullable ChunkArea getBusyArea(ChunkArea area, IrisComplex complex) {
        int radius = getRadius();
        if (radius == 0) {
            return null;
        }
        int reach = MantleObjectComponent.sourceChunkRadius(radius);
        ChunkArea sources = area.grown(reach);
        ChunkArea busy = null;
        for (int sourceX = sources.minX(); sourceX <= sources.maxX(); sourceX++) {
            for (int sourceZ = sources.minZ(); sourceZ <= sources.maxZ(); sourceZ++) {
                ChunkArea reached = unfinished(area, ChunkArea.around(sourceX, sourceZ, reach), busy);
                if (reached != null && complex.allowsNewGenerationChunk(sourceX, sourceZ) && islandChunks.has(complex, sourceX, sourceZ)) {
                    busy = busy == null ? reached : busy.union(reached);
                }
            }
        }
        return busy;
    }

    /** The chunks both areas share that still lack their objects and are not in the known area, null when there are none. */
    private @Nullable ChunkArea unfinished(ChunkArea area, ChunkArea reached, @Nullable ChunkArea known) {
        ChunkArea unfinished = null;
        for (int chunkX = Math.max(area.minX(), reached.minX()); chunkX <= Math.min(area.maxX(), reached.maxX()); chunkX++) {
            for (int chunkZ = Math.max(area.minZ(), reached.minZ()); chunkZ <= Math.min(area.maxZ(), reached.maxZ()); chunkZ++) {
                if ((known == null || !known.contains(chunkX, chunkZ)) && !getMantle().hasLoadedFlag(chunkX, chunkZ, getFlag())) {
                    ChunkArea chunk = ChunkArea.around(chunkX, chunkZ, 0);
                    unfinished = unfinished == null ? chunk : unfinished.union(chunk);
                }
            }
        }
        return unfinished;
    }

    static boolean hasIslands(IrisComplex complex, int chunkX, int chunkZ) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                IrisBiome biome = complex.getTrueBiomeStream().get((chunkX << 4) + x, (chunkZ << 4) + z);
                if (biome != null && biome.getFloatingChildBiomes() != null && !biome.getFloatingChildBiomes().isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public GenerationMeter.Stage getStage() {
        return GenerationMeter.Stage.FLOATING_OBJECTS;
    }

    @Override
    public void generateLayer(MantleWriter writer, int x, int z, ChunkContext context) {
        int radius = getRadius();
        if (radius > 0) {
            sourcePlans.write(writer, x, z, radius, collisionRules, (plan, sourceX, sourceZ) -> placeObjects(plan, sourceX, sourceZ, context));
        }
    }

    private void placeObjects(ObjectPassPlacer plan, int x, int z, ChunkContext context) {
        IrisComplex complex = context.getComplex();
        if (!complex.allowsNewGenerationChunk(x, z)) {
            return;
        }
        IrisData data = getData();
        int minX = x << 4;
        int minZ = z << 4;
        RNG chunkRng = new RNG(Cache.key(x, z) + seed() + 0x0FA710BEL);
        FloatingIslandSampleResolver sampleResolver = new FloatingIslandSampleResolver(getEngineMantle(), context.getFloatingIslandBoundarySampler());
        FloatingIslandTerrain islandTerrain = new FloatingIslandTerrain(
                new FloatingIslandColumnPainter(getEngineMantle().getEngine()), context.getFloatingIslandBoundarySampler(),
                sampleResolver.runtime(), getEngineMantle().getEngine().getHeight());

        FloatingIslandSample.clearChunkMemo(sampleResolver.runtime());

        FloatingIslandSample[] samples = new FloatingIslandSample[256];
        for (int xf = 0; xf < 16; xf++) {
            for (int zf = 0; zf < 16; zf++) {
                int wx = minX + xf;
                int wz = minZ + zf;
                FloatingIslandSample sample = sampleResolver.sample(wx, wz);
                if (sample != null) {
                    samples[(zf << 4) | xf] = sample;
                }
            }
        }

        // The IdentityHashMaps are lookup indices only. Iteration MUST follow the encounter
        // order of the deterministic 0..255 column scan: identity-hash order changes per JVM
        // run, and the shared chunkRng makes placement output depend on iteration order.
        IdentityHashMap<IrisFloatingChildBiomes, KList<Integer>> entryColumns = new IdentityHashMap<>();
        IdentityHashMap<IrisFloatingChildBiomes, KList<Integer>> bottomEntryColumns = new IdentityHashMap<>();
        KList<IrisFloatingChildBiomes> entryOrder = new KList<>();
        KList<IrisFloatingChildBiomes> bottomEntryOrder = new KList<>();
        for (int i = 0; i < 256; i++) {
            FloatingIslandSample s = samples[i];
            if (s == null || s.entry == null) {
                continue;
            }
            entryColumns.computeIfAbsent(s.entry, e -> {
                entryOrder.add(e);
                return new KList<>();
            }).add(i);
            IrisFloatingChildBiomes bottomEntry = s.bottomEntry();
            if (bottomEntry != null) {
                bottomEntryColumns.computeIfAbsent(bottomEntry, e -> {
                    bottomEntryOrder.add(e);
                    return new KList<>();
                }).add(i);
            }
        }

        for (IrisFloatingChildBiomes entry : entryOrder) {
            KList<Integer> columns = entryColumns.get(entry);
            if (columns.isEmpty()) {
                continue;
            }

            int firstKey = columns.get(0);
            IrisBiome parent = sampleResolver.parent(minX + (firstKey & 15), minZ + (firstKey >> 4));
            IrisBiome target = entry.getRealBiome(parent, data);

            KList<IrisObjectPlacement> floating = entry.getFloatingObjects();
            if (floating != null && !floating.isEmpty()) {
                for (IrisObjectPlacement placement : floating) {
                    tryPlaceFloatingChunk(plan, complex, chunkRng, data, placement, columns, minX, minZ, entry);
                }
            }

            KList<IrisObjectPlacement> surface = target != null ? entry.resolveTopObjects(target) : null;
            KList<IrisObjectPlacement> extras = entry.getExtraObjects();
            boolean hasSurface = surface != null && !surface.isEmpty();
            boolean hasExtras = extras != null && !extras.isEmpty();
            KList<Integer> interior = null;
            if (hasSurface || hasExtras) {
                interior = interiorColumns(sampleResolver, columns, minX, minZ, entry, IslandObjectPlacer.AnchorFace.TOP);
                if (hasSurface) {
                    for (IrisObjectPlacement placement : surface) {
                        tryPlaceAnchoredChunk(plan, complex, chunkRng, data, placement, samples, sampleResolver, islandTerrain, columns, interior, minX, minZ, entry);
                    }
                }
                if (hasExtras) {
                    for (IrisObjectPlacement placement : extras) {
                        tryPlaceAnchoredChunk(plan, complex, chunkRng, data, placement, samples, sampleResolver, islandTerrain, columns, interior, minX, minZ, entry);
                    }
                }
            }
        }

        for (IrisFloatingChildBiomes entry : bottomEntryOrder) {
            KList<Integer> columns = bottomEntryColumns.get(entry);
            if (columns.isEmpty()) {
                continue;
            }

            int firstKey = columns.get(0);
            IrisBiome parent = sampleResolver.parent(minX + (firstKey & 15), minZ + (firstKey >> 4));
            IrisBiome target = entry.getRealBiome(parent, data);
            KList<IrisObjectPlacement> bottom = target != null ? entry.resolveBottomObjects(target) : null;
            if (bottom != null && !bottom.isEmpty()) {
                KList<Integer> interior = interiorColumns(sampleResolver, columns, minX, minZ, entry, IslandObjectPlacer.AnchorFace.BOTTOM);
                for (IrisObjectPlacement placement : bottom) {
                    tryPlaceInvertedChunk(plan, complex, chunkRng, data, placement, samples, sampleResolver, islandTerrain, columns, interior, minX, minZ, entry);
                }
            }
        }
    }

    @ChunkCoordinates
    private void tryPlaceFloatingChunk(ObjectPassPlacer plan, IrisComplex complex, RNG rng, IrisData data, IrisObjectPlacement placement, KList<Integer> columns, int minX, int minZ, IrisFloatingChildBiomes entry) {
        if (placement == null || columns == null || columns.isEmpty()) {
            return;
        }

        if (placement.isCompatExcluded(data)) {
            return;
        }
        int density = placement.getDensity(rng, minX, minZ, PackRuntime.of(getEngineMantle().getEngine(), data));
        double perAttempt = placement.getChance();
        for (int i = 0; i < density; i++) {
            if (!rng.chance(perAttempt + rng.d(-0.005, 0.005))) {
                continue;
            }
            IrisObject raw = placement.getObject(complex, rng);
            if (raw == null) {
                continue;
            }
            IrisObject obj0 = placement.scaleObject(rng, raw, getDimension());
            if (obj0 == null) {
                continue;
            }
            if (entry != null && entry.hasObjectShrink()) {
                obj0 = entry.getShrinkScale().get(rng, obj0);
                if (obj0 == null) {
                    continue;
                }
            }
            final IrisObject obj = obj0;

            int key = columns.get(rng.i(columns.size()));
            int xx = minX + (key & 15);
            int zz = minZ + (key >> 4);
            IrisObjectPlacement floatingPlacement = placement.toPlacement(obj.getLoadKey());
            if (!MantleObjectComponent.allowsObjectPlacement(
                    complex,
                    obj,
                    floatingPlacement,
                    xx,
                    zz)) {
                continue;
            }
            int id = rng.i(0, Integer.MAX_VALUE);

            FloatingObjectPlacementTransaction transaction = new FloatingObjectPlacementTransaction(
                    plan, plan, placement.waterRule());
            try (GenerationMeter.Section ignored = GenerationMeter.part(GenerationMeter.Stage.FLOATING_OBJECTS, obj.getLoadKey())) {
                int resultY = obj.place(xx, zz, transaction, floatingPlacement, rng, (b, bd) -> {
                    String marker = placementMarker(obj, id);
                    if (marker != null && shouldWritePlacementMarker(transaction, bd, b.getX(), b.getY(), b.getZ())) {
                        transaction.setData(b.getX(), b.getY(), b.getZ(), marker);
                    }
                }, null, data);
                if (resultY < 0) {
                    transaction.discard();
                } else {
                    transaction.commit();
                }
            } catch (UncheckedIOException failure) {
                transaction.discard();
                throw failure;
            } catch (Throwable e) {
                transaction.discard();
                GenerationFailures.skipPlacement(e, "floating object", obj.getLoadKey(), xx, -1, zz, "floating");
            }
        }
    }

    @ChunkCoordinates
    private void tryPlaceAnchoredChunk(ObjectPassPlacer plan, IrisComplex complex, RNG rng, IrisData data, IrisObjectPlacement placement, FloatingIslandSample[] samples, IslandObjectPlacer.SampleProvider sampleProvider, IslandObjectPlacer.IslandTerrain islandTerrain, KList<Integer> columns, KList<Integer> interior, int minX, int minZ, IrisFloatingChildBiomes entry) {
        if (placement == null || columns.isEmpty()) {
            return;
        }

        if (placement.isCompatExcluded(data)) {
            return;
        }
        int density = placement.getDensity(rng, minX, minZ, PackRuntime.of(getEngineMantle().getEngine(), data));
        double perAttempt = placement.getChance();

        for (int i = 0; i < density; i++) {
            if (!rng.chance(perAttempt + rng.d(-0.005, 0.005))) {
                continue;
            }

            IrisObject raw = placement.getObject(complex, rng);
            if (raw == null) {
                continue;
            }
            IrisObject obj0 = placement.scaleObject(rng, raw, getDimension());
            if (obj0 == null) {
                continue;
            }
            if (entry != null && entry.hasObjectShrink()) {
                obj0 = entry.getShrinkScale().get(rng, obj0);
                if (obj0 == null) {
                    continue;
                }
            }
            final IrisObject obj = obj0;

            FloatingObjectFootprint fp = FloatingObjectFootprint.compute(obj);

            KList<Integer> pool = interior.isEmpty() ? columns : interior;

            int pickedKey = pool.get(rng.i(pool.size()));
            int pickedXf = pickedKey & 15;
            int pickedZf = pickedKey >> 4;
            FloatingIslandSample pickedSample = samples[(pickedZf << 4) | pickedXf];
            if (pickedSample == null) {
                continue;
            }
            int pickTopY = pickedSample.topY();

            int pickedX = minX + pickedXf;
            int pickedZ = minZ + pickedZf;
            if (!isFootprintFlat(fp, pickedX, pickedZ, pickTopY, sampleProvider, entry, 2)) {
                if (!isFootprintFlat(fp, pickedX, pickedZ, pickTopY, sampleProvider, entry, 4)) {
                    continue;
                }
            }

            int wx = minX + pickedXf - fp.getTallestKx();
            int wz = minZ + pickedZf - fp.getTallestKz();

            IrisObjectPlacement anchored = placement.toPlacement(obj.getLoadKey());
            anchored.setMode(translateStiltModeForFloating(anchored.getMode()));
            anchored.setTranslate(new IrisObjectTranslate());
            anchored.setRotation(ROTATION_NONE);
            anchored.setForcePlace(true);
            anchored.setBottom(false);
            if (!MantleObjectComponent.allowsObjectPlacement(complex, obj, anchored, wx, wz)) {
                continue;
            }

            int yv = pickTopY + 1 - fp.getLowestSolidKeyY();

            IslandObjectPlacer islandPlacer = IslandObjectPlacer.top(plan, sampleProvider, islandTerrain, entry, pickTopY);
            placeOnIsland(obj, wx, yv, wz, islandPlacer, anchored, placement.waterRule(),
                    plan, rng, data);
        }
    }

    @ChunkCoordinates
    private void tryPlaceInvertedChunk(ObjectPassPlacer plan, IrisComplex complex, RNG rng, IrisData data, IrisObjectPlacement placement, FloatingIslandSample[] samples, IslandObjectPlacer.SampleProvider sampleProvider, IslandObjectPlacer.IslandTerrain islandTerrain, KList<Integer> columns, KList<Integer> interior, int minX, int minZ, IrisFloatingChildBiomes entry) {
        if (placement == null || columns.isEmpty()) {
            return;
        }

        if (placement.isCompatExcluded(data)) {
            return;
        }
        int density = placement.getDensity(rng, minX, minZ, PackRuntime.of(getEngineMantle().getEngine(), data));
        double perAttempt = placement.getChance();

        for (int i = 0; i < density; i++) {
            if (!rng.chance(perAttempt + rng.d(-0.005, 0.005))) {
                continue;
            }

            IrisObject raw = placement.getObject(complex, rng);
            if (raw == null) {
                continue;
            }
            IrisObject obj0 = placement.scaleObject(rng, raw, getDimension());
            if (obj0 == null) {
                continue;
            }
            if (entry != null && entry.hasObjectShrink()) {
                obj0 = entry.getShrinkScale().get(rng, obj0);
                if (obj0 == null) {
                    continue;
                }
            }
            final IrisObject obj = obj0;

            FloatingObjectFootprint fp = FloatingObjectFootprint.compute(obj);
            int invertedYRotation = rng.i(4) * 90;
            IrisObjectRotation invertedRotation = IrisObjectRotation.xFlip180WithY(invertedYRotation);

            KList<Integer> pool = interior.isEmpty() ? columns : interior;

            int pickedXf = -1;
            int pickedZf = -1;
            int pickBottomY = -1;
            boolean foundBottomAnchor = false;
            for (int attempt = 0; attempt < INVERTED_PICK_ATTEMPTS; attempt++) {
                int pickedKey = pool.get(rng.i(pool.size()));
                int candidateXf = pickedKey & 15;
                int candidateZf = pickedKey >> 4;
                FloatingIslandSample candidateSample = samples[(candidateZf << 4) | candidateXf];
                if (candidateSample == null) {
                    continue;
                }
                int candidateBottomY = candidateSample.bottomY();
                if (candidateBottomY < 0) {
                    continue;
                }
                int candidateX = minX + candidateXf;
                int candidateZ = minZ + candidateZf;
                if (!isFootprintFlatBottom(fp, invertedRotation, candidateX, candidateZ, candidateBottomY, sampleProvider, entry, 2)
                        && !isFootprintFlatBottom(fp, invertedRotation, candidateX, candidateZ, candidateBottomY, sampleProvider, entry, 4)) {
                    continue;
                }
                pickedXf = candidateXf;
                pickedZf = candidateZf;
                pickBottomY = candidateBottomY;
                foundBottomAnchor = true;
                break;
            }
            if (!foundBottomAnchor) {
                continue;
            }

            int wx = invertedBaseX(minX, pickedXf, fp, invertedRotation);
            int wz = invertedBaseZ(minZ, pickedZf, fp, invertedRotation);

            IrisObjectPlacement inverted = placement.toPlacement(obj.getLoadKey());
            inverted.setMode(translateStiltModeForFloating(inverted.getMode()));
            inverted.setTranslate(new IrisObjectTranslate());
            inverted.setRotation(invertedRotation);
            inverted.setForcePlace(true);
            inverted.setBottom(false);
            if (!MantleObjectComponent.allowsObjectPlacement(complex, obj, inverted, wx, wz)) {
                continue;
            }

            int yv = invertedBaseY(pickBottomY, fp, invertedRotation);

            IslandObjectPlacer islandPlacer = IslandObjectPlacer.bottom(plan, sampleProvider, islandTerrain, entry, pickBottomY);
            placeOnIsland(obj, wx, yv, wz, islandPlacer, inverted, placement.waterRule(),
                    plan, rng, data);
        }
    }

    /** @return the placed height, or -1 when the object was rejected or failed */
    static int placeOnIsland(IrisObject obj, int wx, int yv, int wz, IslandObjectPlacer islandPlacer,
                             IrisObjectPlacement config, ObjectWaterRule waterRule,
                             ObjectPassPlacer plan, RNG rng, IrisData data) {
        FloatingObjectPlacementTransaction transaction = new FloatingObjectPlacementTransaction(
                islandPlacer, plan, waterRule);
        int id = rng.i(0, Integer.MAX_VALUE);
        BiConsumer<BlockPosition, NativeBlockState> listener = (b, bd) -> {
            String marker = placementMarker(obj, id);
            if (marker != null && shouldWritePlacementMarker(transaction, bd, b.getX(), b.getY(), b.getZ())) {
                transaction.setData(b.getX(), b.getY(), b.getZ(), marker);
            }
        };

        try (GenerationMeter.Section ignored = GenerationMeter.part(GenerationMeter.Stage.FLOATING_OBJECTS, obj.getLoadKey())) {
            int resultY = islandPlacer.face() == IslandObjectPlacer.AnchorFace.BOTTOM
                    ? obj.placeOverhead(wx, yv, wz, transaction, config, rng, listener, data)
                    : obj.place(wx, yv, wz, transaction, config, rng, listener, null, data);
            if (resultY < 0) {
                transaction.discard();
            } else {
                transaction.commit();
            }
            return resultY;
        } catch (UncheckedIOException failure) {
            transaction.discard();
            throw failure;
        } catch (Throwable e) {
            transaction.discard();
            GenerationFailures.skipPlacement(e, "floating object", obj.getLoadKey(), wx, yv, wz, "floating");
            return -1;
        }
    }

    static boolean isFootprintFlatBottom(FloatingObjectFootprint fp, IrisObjectRotation rotation,
                                         int pickedX, int pickedZ, int pickBottomY,
                                         IslandObjectPlacer.SampleProvider samples,
                                         IrisFloatingChildBiomes entry, int tolerance) {
        IrisBlockVector anchor = invertedFootprintAnchor(fp, rotation);
        long[] cells = fp.footprintXZ();
        if (cells.length == 0) {
            return false;
        }
        for (int i = 0, n = cells.length; i < n; i++) {
            long encoded = cells[i];
            int kx = (int) (encoded >> 32);
            int kz = (int) (encoded & 0xFFFFFFFFL);
            IrisBlockVector cell = rotation.rotate(new IrisBlockVector(kx, 0, kz), 0, 0, 0);
            int columnX = pickedX + cell.getBlockX() - anchor.getBlockX();
            int columnZ = pickedZ + cell.getBlockZ() - anchor.getBlockZ();
            FloatingIslandSample sample = samples.sample(columnX, columnZ);
            if (!IslandObjectPlacer.matchesAnchor(sample, entry, IslandObjectPlacer.AnchorFace.BOTTOM)) {
                return false;
            }
            int bottomY = sample.bottomY();
            if (bottomY < 0 || Math.abs(bottomY - pickBottomY) > tolerance) {
                return false;
            }
        }
        return true;
    }

    static int invertedBaseX(int minX, int pickedXf, FloatingObjectFootprint fp) {
        return invertedBaseX(minX, pickedXf, fp, IrisObjectRotation.xFlip180());
    }

    static int invertedBaseY(int pickBottomY, FloatingObjectFootprint fp) {
        return invertedBaseY(pickBottomY, fp, IrisObjectRotation.xFlip180());
    }

    static int invertedBaseZ(int minZ, int pickedZf, FloatingObjectFootprint fp) {
        return invertedBaseZ(minZ, pickedZf, fp, IrisObjectRotation.xFlip180());
    }

    static int invertedBaseX(int minX, int pickedXf, FloatingObjectFootprint fp, IrisObjectRotation rotation) {
        return minX + pickedXf - invertedFootprintAnchor(fp, rotation).getBlockX();
    }

    static int invertedBaseY(int pickBottomY, FloatingObjectFootprint fp, IrisObjectRotation rotation) {
        return pickBottomY - 1 - invertedSolidAnchor(fp, rotation).getBlockY();
    }

    static int invertedBaseZ(int minZ, int pickedZf, FloatingObjectFootprint fp, IrisObjectRotation rotation) {
        return minZ + pickedZf - invertedFootprintAnchor(fp, rotation).getBlockZ();
    }

    private static IrisBlockVector invertedFootprintAnchor(FloatingObjectFootprint fp, IrisObjectRotation rotation) {
        return rotation.rotate(new IrisBlockVector(fp.getTallestKx(), 0, fp.getTallestKz()), 0, 0, 0);
    }

    private static IrisBlockVector invertedSolidAnchor(FloatingObjectFootprint fp, IrisObjectRotation rotation) {
        return rotation.rotate(new IrisBlockVector(fp.getTallestKx(), fp.getLowestSolidKeyY(), fp.getTallestKz()), 0, 0, 0);
    }

    private static boolean shouldWritePlacementMarker(IObjectPlacer placer, NativeBlockState state, int x, int y, int z) {
        if (state == null) {
            return false;
        }
        NativeBlockState existingState = placer.get(x, y, z);
        boolean wouldReplace = B.isSolid(existingState) && B.isVineBlock(state);
        String material = IrisProceduralBlocks.materialKey(state);
        boolean placesBlock = !material.equals("minecraft:air") && !material.equals("minecraft:cave_air") && !wouldReplace;
        return state.isCustom() || placesBlock;
    }

    static boolean isFootprintFlat(FloatingObjectFootprint fp, int pickedX, int pickedZ, int pickTopY,
                                   IslandObjectPlacer.SampleProvider samples,
                                   IrisFloatingChildBiomes entry, int tolerance) {
        int tallestKx = fp.getTallestKx();
        int tallestKz = fp.getTallestKz();
        long[] cells = fp.footprintXZ();
        if (cells.length == 0) {
            return false;
        }
        for (int i = 0, n = cells.length; i < n; i++) {
            long encoded = cells[i];
            int kx = (int) (encoded >> 32);
            int kz = (int) (encoded & 0xFFFFFFFFL);
            int columnX = pickedX + (kx - tallestKx);
            int columnZ = pickedZ + (kz - tallestKz);
            FloatingIslandSample sample = samples.sample(columnX, columnZ);
            if (!IslandObjectPlacer.matchesAnchor(sample, entry, IslandObjectPlacer.AnchorFace.TOP)
                    || Math.abs(sample.topY() - pickTopY) > tolerance) {
                return false;
            }
        }
        return true;
    }

    private static KList<Integer> interiorColumns(IslandObjectPlacer.SampleProvider samples,
                                                  KList<Integer> columns, int minX, int minZ,
                                                  IrisFloatingChildBiomes entry,
                                                  IslandObjectPlacer.AnchorFace face) {
        KList<Integer> interior = new KList<>();
        for (int key : columns) {
            int x = minX + (key & 15);
            int z = minZ + (key >> 4);
            if (!IslandObjectPlacer.matchesAnchor(samples.sample(x + 1, z), entry, face)) {
                continue;
            }
            if (!IslandObjectPlacer.matchesAnchor(samples.sample(x - 1, z), entry, face)) {
                continue;
            }
            if (!IslandObjectPlacer.matchesAnchor(samples.sample(x, z + 1), entry, face)) {
                continue;
            }
            if (!IslandObjectPlacer.matchesAnchor(samples.sample(x, z - 1), entry, face)) {
                continue;
            }
            interior.add(key);
        }
        return interior;
    }

    private static String placementMarker(IrisObject object, int id) {
        if (object == null) {
            return null;
        }
        String key = object.getLoadKey();
        if (key == null || key.isEmpty() || key.equals("null")) {
            return null;
        }
        return key + "@" + id;
    }

    private static ObjectPlaceMode translateStiltModeForFloating(ObjectPlaceMode m) {
        return switch (m) {
            case STILT -> ObjectPlaceMode.MAX_HEIGHT;
            case FAST_STILT -> ObjectPlaceMode.FAST_MAX_HEIGHT;
            case MIN_STILT -> ObjectPlaceMode.MIN_HEIGHT;
            case FAST_MIN_STILT -> ObjectPlaceMode.FAST_MIN_HEIGHT;
            case CENTER_STILT -> ObjectPlaceMode.CENTER_HEIGHT;
            case ERODE_STILT -> ObjectPlaceMode.MAX_HEIGHT;
            case STRUCTURE_PIECE -> ObjectPlaceMode.CENTER_HEIGHT;
            default -> m;
        };
    }

    @Override
    protected int computeRadius() {
        int maxObjectExtent = 0;
        collisionRules = false;
        Map<String, List<PlacementReach.Extent>> extents = new HashMap<>();
        Set<String> warnedLargeObjects = new HashSet<>();
        try {
            IrisData data = getData();
            for (IrisBiome biome : getDimension().getReachableBiomes(this::getData)) {
                KList<IrisFloatingChildBiomes> entries = biome.getFloatingChildBiomes();
                if (entries == null || entries.isEmpty()) {
                    continue;
                }
                for (IrisFloatingChildBiomes entry : entries) {
                    PlacementScan scan = new PlacementScan(data, extents, warnedLargeObjects,
                            entry.hasObjectShrink() ? entry.getShrinkScale().getMaxScale() : 1D);
                    maxObjectExtent = Math.max(maxObjectExtent, scan.radius(entry.getFloatingObjects(), false));
                    maxObjectExtent = Math.max(maxObjectExtent, scan.radius(entry.getExtraObjects(), true));
                    maxObjectExtent = Math.max(maxObjectExtent, scan.radius(entry.getTopObjectOverrides(), true));
                    maxObjectExtent = Math.max(maxObjectExtent, scan.radius(entry.getBottomObjectOverrides(), true));
                    try {
                        IrisBiome target = entry.getRealBiome(biome, data);
                        if (target != null) {
                            maxObjectExtent = Math.max(maxObjectExtent, scan.radius(entry.resolveTopObjects(target), true));
                            maxObjectExtent = Math.max(maxObjectExtent, scan.radius(entry.resolveBottomObjects(target), true));
                        } else {
                            maxObjectExtent = Math.max(maxObjectExtent, MINIMUM_PLACEMENT_RADIUS);
                        }
                    } catch (Throwable e) {
                        GenerationFailures.rethrowEngineFailure(e);
                        IrisLogging.reportError(e);
                        maxObjectExtent = Math.max(maxObjectExtent, MINIMUM_PLACEMENT_RADIUS);
                    }
                }
            }
        } catch (Throwable e) {
            GenerationFailures.rethrowEngineFailure(e);
            IrisLogging.reportError(e);
            maxObjectExtent = Math.max(maxObjectExtent, MINIMUM_PLACEMENT_RADIUS);
        }
        return maxObjectExtent;
    }

    private final class PlacementScan {
        private final IrisData data;
        private final Map<String, List<PlacementReach.Extent>> extents;
        private final Set<String> warnedLargeObjects;
        private final double shrink;

        private PlacementScan(IrisData data, Map<String, List<PlacementReach.Extent>> extents, Set<String> warnedLargeObjects,
                              double shrink) {
            this.data = data;
            this.extents = extents;
            this.warnedLargeObjects = warnedLargeObjects;
            this.shrink = shrink;
        }

        private int radius(KList<IrisObjectPlacement> placements, boolean anchored) {
            if (placements == null) {
                return MINIMUM_PLACEMENT_RADIUS;
            }
            if (placements.isEmpty()) {
                return 0;
            }
            int radius = MINIMUM_PLACEMENT_RADIUS;
            for (IrisObjectPlacement placement : placements) {
                if (placement == null || placement.getPlace() == null) {
                    continue;
                }
                if (!anchored && MantleObjectComponent.hasCollisionRules(placement)) {
                    collisionRules = true;
                }
                PlacementReach.Profile profile = PlacementReach.profile(placement);
                double scale = placement.getMaximumScale(getDimension());
                for (String objectKey : placement.getPlace()) {
                    try {
                        for (PlacementReach.Extent extent : extents(objectKey)) {
                            PlacementReach.Extent scaled = extent.scaled(scale).scaled(shrink);
                            int reach = anchored ? profile.anchored(scaled).horizontal() : profile.of(scaled).horizontal();
                            if (reach > 128 && warnedLargeObjects.add(objectKey)) {
                                IrisLogging.warn("Floating object " + objectKey + " has a large placement reach (" + reach + " blocks) and may increase memory usage!");
                            }
                            radius = Math.max(radius, reach);
                        }
                    } catch (Throwable e) {
                        GenerationFailures.rethrowEngineFailure(e);
                        IrisLogging.reportError(e);
                    }
                }
            }
            return radius;
        }

        private List<PlacementReach.Extent> extents(String objectKey) {
            return extents.computeIfAbsent(objectKey, key -> {
                if (ProceduralObjectCatalog.isProceduralKey(key)) {
                    return data.objectVariants(key).stream().map(PlacementReach.Extent::of).toList();
                }
                IrisObject object = data.getObjectLoader().load(key);
                return object == null ? List.of() : List.of(PlacementReach.Extent.of(object));
            });
        }
    }
}
