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

import art.arcane.iris.generation.runtime.PackRuntime;
import java.io.UncheckedIOException;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.GenerationFailures;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.cache.Cache;
import art.arcane.iris.generation.biome.FloatingIslandSample;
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
import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.BlockStates;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.ChunkCoordinates;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.math.RNG;

import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

@ComponentFlag(ReservedFlag.FLOATING_OBJECT)
public class MantleFloatingObjectComponent extends IrisMantleComponent {
    private static final int MINIMUM_PLACEMENT_RADIUS = 16;
    private static final int INVERTED_PICK_ATTEMPTS = 8;
    private static final IrisObjectRotation ROTATION_NONE = IrisObjectRotation.of(0, 0, 0);

    public MantleFloatingObjectComponent(EngineMantle engineMantle) {
        super(engineMantle, ReservedFlag.FLOATING_OBJECT, 3);
    }

    @Override
    public void generateLayer(MantleWriter writer, int x, int z, ChunkContext context) {
        if (getRadius() == 0) {
            return;
        }
        IrisComplex complex = context.getComplex();
        if (!complex.allowsNewGenerationChunk(x, z)) {
            return;
        }
        IrisData data = getData();
        PlacementSequence placements = new PlacementSequence();
        int minX = x << 4;
        int minZ = z << 4;
        RNG chunkRng = new RNG(Cache.key(x, z) + seed() + 0x0FA710BEL);
        FloatingIslandSampleResolver sampleResolver = new FloatingIslandSampleResolver(getEngineMantle(), context.getFloatingIslandBoundarySampler());

        FloatingIslandSample.clearChunkMemo(sampleResolver.runtime());

        FloatingIslandSample[] samples = sampleChunk(sampleResolver, minX, minZ);
        ChunkPlacement chunk = new ChunkPlacement(writer, complex, chunkRng, data, minX, minZ, placements);

        // The IdentityHashMaps are lookup indices only. Iteration MUST follow the encounter
        // order of the deterministic 0..255 column scan: identity-hash order changes per JVM
        // run, and the shared chunkRng makes placement output depend on iteration order.
        EntryColumns topEntries = new EntryColumns();
        EntryColumns bottomEntries = new EntryColumns();
        for (int i = 0; i < 256; i++) {
            FloatingIslandSample s = samples[i];
            if (s == null || s.entry == null) {
                continue;
            }
            topEntries.add(s.entry, i);
            IrisFloatingChildBiomes bottomEntry = s.bottomEntry();
            if (bottomEntry != null) {
                bottomEntries.add(bottomEntry, i);
            }
        }

        for (IrisFloatingChildBiomes entry : topEntries.order) {
            placeTopObjects(chunk, sampleResolver, samples, entry, topEntries.columns.get(entry));
        }
        for (IrisFloatingChildBiomes entry : bottomEntries.order) {
            placeBottomObjects(chunk, sampleResolver, samples, entry, bottomEntries.columns.get(entry));
        }
    }

    private static FloatingIslandSample[] sampleChunk(FloatingIslandSampleResolver sampleResolver, int minX, int minZ) {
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
        return samples;
    }

    private void placeTopObjects(ChunkPlacement chunk, FloatingIslandSampleResolver sampleResolver, FloatingIslandSample[] samples,
                                 IrisFloatingChildBiomes entry, KList<Integer> columns) {
        if (columns.isEmpty()) {
            return;
        }

        int minX = chunk.minX();
        int minZ = chunk.minZ();
        int firstKey = columns.get(0);
        IrisBiome parent = sampleResolver.parent(minX + (firstKey & 15), minZ + (firstKey >> 4));
        IrisBiome target = entry.getRealBiome(parent, chunk.data());

        KList<IrisObjectPlacement> floating = entry.getFloatingObjects();
        if (floating != null && !floating.isEmpty()) {
            for (IrisObjectPlacement placement : floating) {
                tryPlaceFloatingChunk(chunk, placement, columns, entry);
            }
        }

        KList<IrisObjectPlacement> surface = target != null ? entry.resolveTopObjects(target) : null;
        KList<IrisObjectPlacement> extras = entry.getExtraObjects();
        boolean hasSurface = surface != null && !surface.isEmpty();
        boolean hasExtras = extras != null && !extras.isEmpty();
        if (hasSurface || hasExtras) {
            KList<Integer> interior = interiorColumns(sampleResolver, columns, minX, minZ, entry, IslandObjectPlacer.AnchorFace.TOP);
            IslandColumns island = new IslandColumns(samples, sampleResolver, columns, interior);
            if (hasSurface) {
                for (IrisObjectPlacement placement : surface) {
                    tryPlaceAnchoredChunk(chunk, placement, island, entry);
                }
            }
            if (hasExtras) {
                for (IrisObjectPlacement placement : extras) {
                    tryPlaceAnchoredChunk(chunk, placement, island, entry);
                }
            }
        }
    }

    private void placeBottomObjects(ChunkPlacement chunk, FloatingIslandSampleResolver sampleResolver, FloatingIslandSample[] samples,
                                    IrisFloatingChildBiomes entry, KList<Integer> columns) {
        if (columns.isEmpty()) {
            return;
        }

        int minX = chunk.minX();
        int minZ = chunk.minZ();
        int firstKey = columns.get(0);
        IrisBiome parent = sampleResolver.parent(minX + (firstKey & 15), minZ + (firstKey >> 4));
        IrisBiome target = entry.getRealBiome(parent, chunk.data());
        KList<IrisObjectPlacement> bottom = target != null ? entry.resolveBottomObjects(target) : null;
        if (bottom != null && !bottom.isEmpty()) {
            KList<Integer> interior = interiorColumns(sampleResolver, columns, minX, minZ, entry, IslandObjectPlacer.AnchorFace.BOTTOM);
            IslandColumns island = new IslandColumns(samples, sampleResolver, columns, interior);
            for (IrisObjectPlacement placement : bottom) {
                tryPlaceInvertedChunk(chunk, placement, island, entry);
            }
        }
    }

    /** How many placement attempts this placement gets in the chunk; 0 when the pack excludes it. */
    private int attempts(ChunkPlacement chunk, IrisObjectPlacement placement) {
        if (placement.isCompatExcluded(chunk.data())) {
            return 0;
        }
        return placement.getDensity(chunk.rng(), chunk.minX(), chunk.minZ(), PackRuntime.of(getEngineMantle().getEngine(), chunk.data()));
    }

    /** Rolls one attempt's chance and object; null when the attempt places nothing. */
    private IrisObject rollObject(ChunkPlacement chunk, IrisObjectPlacement placement, double perAttempt, IrisFloatingChildBiomes entry) {
        RNG rng = chunk.rng();
        if (!rng.chance(perAttempt + rng.d(-0.005, 0.005))) {
            return null;
        }
        IrisObject raw = placement.getObject(chunk.complex(), rng);
        if (raw == null) {
            return null;
        }
        IrisObject obj0 = placement.scaleObject(rng, raw, getDimension());
        if (obj0 == null) {
            return null;
        }
        if (entry != null && entry.hasObjectShrink()) {
            obj0 = entry.getShrinkScale().get(rng, obj0);
        }
        return obj0;
    }

    @ChunkCoordinates
    private void tryPlaceFloatingChunk(ChunkPlacement chunk, IrisObjectPlacement placement, KList<Integer> columns, IrisFloatingChildBiomes entry) {
        if (placement == null || columns == null || columns.isEmpty()) {
            return;
        }

        RNG rng = chunk.rng();
        int density = attempts(chunk, placement);
        double perAttempt = placement.getChance();
        for (int i = 0; i < density; i++) {
            IrisObject obj = rollObject(chunk, placement, perAttempt, entry);
            if (obj == null) {
                continue;
            }

            int key = columns.get(rng.i(columns.size()));
            int xx = chunk.minX() + (key & 15);
            int zz = chunk.minZ() + (key >> 4);
            IrisObjectPlacement floatingPlacement = placement.toPlacement(obj.getLoadKey());
            if (!ObjectTransitionGuard.allowsObjectPlacement(
                    chunk.complex(),
                    obj,
                    floatingPlacement,
                    xx,
                    zz)) {
                continue;
            }
            int id = rng.i(0, Integer.MAX_VALUE);

            FloatingObjectPlacementTransaction transaction = new FloatingObjectPlacementTransaction(
                    chunk.writer(), chunk.placements().next(chunk.minX() >> 4, chunk.minZ() >> 4), placement.waterRule());
            placeOrDiscard(obj, id, transaction,
                    listener -> obj.place(xx, zz, transaction, floatingPlacement, rng, listener, null, chunk.data()),
                    xx, -1, zz);
        }
    }

    @ChunkCoordinates
    private void tryPlaceAnchoredChunk(ChunkPlacement chunk, IrisObjectPlacement placement, IslandColumns island, IrisFloatingChildBiomes entry) {
        if (placement == null || island.columns().isEmpty()) {
            return;
        }

        RNG rng = chunk.rng();
        int density = attempts(chunk, placement);
        double perAttempt = placement.getChance();

        for (int i = 0; i < density; i++) {
            IrisObject obj = rollObject(chunk, placement, perAttempt, entry);
            if (obj == null) {
                continue;
            }

            FloatingObjectFootprint fp = FloatingObjectFootprint.compute(obj);

            KList<Integer> pool = island.interior().isEmpty() ? island.columns() : island.interior();

            int pickedKey = pool.get(rng.i(pool.size()));
            int pickedXf = pickedKey & 15;
            int pickedZf = pickedKey >> 4;
            FloatingIslandSample pickedSample = island.samples()[(pickedZf << 4) | pickedXf];
            if (pickedSample == null) {
                continue;
            }
            int pickTopY = pickedSample.topY();

            int pickedX = chunk.minX() + pickedXf;
            int pickedZ = chunk.minZ() + pickedZf;
            if (!isFootprintFlat(fp, pickedX, pickedZ, pickTopY, island.sampleProvider(), entry, 2)) {
                if (!isFootprintFlat(fp, pickedX, pickedZ, pickTopY, island.sampleProvider(), entry, 4)) {
                    continue;
                }
            }

            int wx = chunk.minX() + pickedXf - fp.getTallestKx();
            int wz = chunk.minZ() + pickedZf - fp.getTallestKz();

            IrisObjectPlacement anchored = placement.toPlacement(obj.getLoadKey());
            anchored.setMode(translateStiltModeForFloating(anchored.getMode()));
            anchored.setTranslate(new IrisObjectTranslate());
            anchored.setRotation(ROTATION_NONE);
            anchored.setForcePlace(true);
            anchored.setBottom(false);
            if (!ObjectTransitionGuard.allowsObjectPlacement(chunk.complex(), obj, anchored, wx, wz)) {
                continue;
            }

            int yv = pickTopY + 1 - fp.getLowestSolidKeyY();

            IslandObjectPlacer islandPlacer = IslandObjectPlacer.top(chunk.writer(), island.sampleProvider(), entry, pickTopY);
            FloatingObjectPlacementTransaction transaction = new FloatingObjectPlacementTransaction(
                    islandPlacer, chunk.placements().next(chunk.minX() >> 4, chunk.minZ() >> 4), placement.waterRule());
            int id = rng.i(0, Integer.MAX_VALUE);

            placeOrDiscard(obj, id, transaction,
                    listener -> obj.place(wx, yv, wz, transaction, anchored, rng, listener, null, chunk.data()),
                    wx, yv, wz);
        }
    }

    @ChunkCoordinates
    private void tryPlaceInvertedChunk(ChunkPlacement chunk, IrisObjectPlacement placement, IslandColumns island, IrisFloatingChildBiomes entry) {
        if (placement == null || island.columns().isEmpty()) {
            return;
        }

        RNG rng = chunk.rng();
        int density = attempts(chunk, placement);
        double perAttempt = placement.getChance();

        for (int i = 0; i < density; i++) {
            IrisObject obj = rollObject(chunk, placement, perAttempt, entry);
            if (obj == null) {
                continue;
            }

            FloatingObjectFootprint fp = FloatingObjectFootprint.compute(obj);
            int invertedYRotation = rng.i(4) * 90;
            IrisObjectRotation invertedRotation = IrisObjectRotation.xFlip180WithY(invertedYRotation);

            BottomAnchor anchor = pickBottomAnchor(chunk, island, fp, invertedRotation, entry);
            if (anchor == null) {
                continue;
            }

            int wx = invertedBaseX(chunk.minX(), anchor.xf(), fp, invertedRotation);
            int wz = invertedBaseZ(chunk.minZ(), anchor.zf(), fp, invertedRotation);

            IrisObjectPlacement inverted = placement.toPlacement(obj.getLoadKey());
            inverted.setMode(translateStiltModeForFloating(inverted.getMode()));
            inverted.setTranslate(new IrisObjectTranslate());
            inverted.setRotation(invertedRotation);
            inverted.setForcePlace(true);
            inverted.setBottom(false);
            if (!ObjectTransitionGuard.allowsObjectPlacement(chunk.complex(), obj, inverted, wx, wz)) {
                continue;
            }

            int yv = invertedBaseY(anchor.bottomY(), fp, invertedRotation);

            IslandObjectPlacer islandPlacer = IslandObjectPlacer.bottom(chunk.writer(), island.sampleProvider(), entry, anchor.bottomY());
            FloatingObjectPlacementTransaction transaction = new FloatingObjectPlacementTransaction(
                    islandPlacer, chunk.placements().next(chunk.minX() >> 4, chunk.minZ() >> 4), placement.waterRule());
            int id = rng.i(0, Integer.MAX_VALUE);

            placeOrDiscard(obj, id, transaction,
                    listener -> obj.place(wx, yv, wz, transaction, inverted, rng, listener, null, chunk.data()),
                    wx, yv, wz);
        }
    }

    /** Tries up to {@value #INVERTED_PICK_ATTEMPTS} island columns for a bottom face flat enough to hang the object from. */
    private static BottomAnchor pickBottomAnchor(ChunkPlacement chunk, IslandColumns island, FloatingObjectFootprint fp,
                                                 IrisObjectRotation invertedRotation, IrisFloatingChildBiomes entry) {
        KList<Integer> pool = island.interior().isEmpty() ? island.columns() : island.interior();
        for (int attempt = 0; attempt < INVERTED_PICK_ATTEMPTS; attempt++) {
            int pickedKey = pool.get(chunk.rng().i(pool.size()));
            int candidateXf = pickedKey & 15;
            int candidateZf = pickedKey >> 4;
            FloatingIslandSample candidateSample = island.samples()[(candidateZf << 4) | candidateXf];
            if (candidateSample == null) {
                continue;
            }
            int candidateBottomY = candidateSample.bottomY();
            if (candidateBottomY < 0) {
                continue;
            }
            int candidateX = chunk.minX() + candidateXf;
            int candidateZ = chunk.minZ() + candidateZf;
            if (!isFootprintFlatBottom(fp, invertedRotation, candidateX, candidateZ, candidateBottomY, island.sampleProvider(), entry, 2)
                    && !isFootprintFlatBottom(fp, invertedRotation, candidateX, candidateZ, candidateBottomY, island.sampleProvider(), entry, 4)) {
                continue;
            }
            return new BottomAnchor(candidateXf, candidateZf, candidateBottomY);
        }
        return null;
    }

    /** Places through the transaction, marking placed blocks, and commits only a placement that landed. */
    private static void placeOrDiscard(IrisObject obj, int id, FloatingObjectPlacementTransaction transaction, ObjectDrop drop,
                                       int x, int y, int z) {
        try {
            int resultY = drop.place((b, bd) -> {
                String marker = placementMarker(obj, id);
                if (marker != null && shouldWritePlacementMarker(transaction, bd, b.getX(), b.getY(), b.getZ())) {
                    transaction.setData(b.getX(), b.getY(), b.getZ(), marker);
                }
            });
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
            GenerationFailures.skipPlacement(e, "floating object", obj.getLoadKey(), x, y, z, "floating");
        }
    }

    @FunctionalInterface
    private interface ObjectDrop {
        int place(BiConsumer<BlockPosition, NativeBlockState> listener);
    }

    /** The chunk-wide inputs every placement attempt in a chunk shares, including the one RNG they draw from in order. */
    private record ChunkPlacement(MantleWriter writer, IrisComplex complex, RNG rng, IrisData data, int minX, int minZ,
                                  PlacementSequence placements) {
    }

    /** The island columns of one entry in a chunk: all of them, and the interior ones placements prefer. */
    private record IslandColumns(FloatingIslandSample[] samples, IslandObjectPlacer.SampleProvider sampleProvider,
                                 KList<Integer> columns, KList<Integer> interior) {
    }

    private record BottomAnchor(int xf, int zf, int bottomY) {
    }

    /** Columns grouped by entry, in the order the column scan first met each entry. */
    private static final class EntryColumns {
        private final IdentityHashMap<IrisFloatingChildBiomes, KList<Integer>> columns = new IdentityHashMap<>();
        private final KList<IrisFloatingChildBiomes> order = new KList<>();

        private void add(IrisFloatingChildBiomes entry, int column) {
            columns.computeIfAbsent(entry, e -> {
                order.add(e);
                return new KList<>();
            }).add(column);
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
        boolean wouldReplace = BlockStates.isSolid(existingState) && BlockStates.isVineBlock(state);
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
        Map<String, PlacementReach.Extent> extents = new HashMap<>();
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
                    } catch (Exception e) {
                        GenerationFailures.rethrowEngineFailure(e);
                        IrisLogging.reportError(e);
                        maxObjectExtent = Math.max(maxObjectExtent, MINIMUM_PLACEMENT_RADIUS);
                    }
                }
            }
        } catch (Exception e) {
            GenerationFailures.rethrowEngineFailure(e);
            IrisLogging.reportError(e);
            maxObjectExtent = Math.max(maxObjectExtent, MINIMUM_PLACEMENT_RADIUS);
        }
        return maxObjectExtent;
    }

    private final class PlacementScan {
        private final IrisData data;
        private final Map<String, PlacementReach.Extent> extents;
        private final Set<String> warnedLargeObjects;
        private final double shrink;

        private PlacementScan(IrisData data, Map<String, PlacementReach.Extent> extents, Set<String> warnedLargeObjects,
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
                PlacementReach.Profile profile = PlacementReach.profile(placement);
                double scale = placement.getMaximumScale(getDimension());
                for (String objectKey : placement.getPlace()) {
                    try {
                        PlacementReach.Extent extent = extent(objectKey);
                        if (extent == null) {
                            continue;
                        }
                        PlacementReach.Extent scaled = extent.scaled(scale).scaled(shrink);
                        int reach = anchored ? profile.anchored(scaled).horizontal() : profile.of(scaled).horizontal();
                        if (reach > 128 && warnedLargeObjects.add(objectKey)) {
                            IrisLogging.warn("Floating object " + objectKey + " has a large placement reach (" + reach + " blocks) and may increase memory usage!");
                        }
                        radius = Math.max(radius, reach);
                    } catch (Exception e) {
                        GenerationFailures.rethrowEngineFailure(e);
                        IrisLogging.reportError(e);
                    }
                }
            }
            return radius;
        }

        private PlacementReach.Extent extent(String objectKey) {
            if (extents.containsKey(objectKey)) {
                return extents.get(objectKey);
            }
            IrisObject object = data.getObjectLoader().load(objectKey);
            PlacementReach.Extent extent = object == null ? null : PlacementReach.Extent.of(object);
            extents.put(objectKey, extent);
            return extent;
        }
    }

    private static final class PlacementSequence {
        private int ordinal;

        private ObjectContinuationBundle.PlacementKey next(int sourceX, int sourceZ) {
            return new ObjectContinuationBundle.PlacementKey(ObjectContinuationBundle.Kind.FLOATING, sourceX, sourceZ, ordinal++);
        }
    }

}

