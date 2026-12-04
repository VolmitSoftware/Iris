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

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.cache.Cache;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveCell;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainRasterizer;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.MatterCavern;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/**
 * Picks random cave anchors inside one source chunk. Columns, surface heights and anchor lists are memoised for
 * the lifetime of the search, so the placers of one scope that scan the same columns pay for each scan once.
 */
final class CaveAnchorSearch {
    private static final int CHUNK_WIDTH = 16;
    private static final int CARVED_COLUMN_HEADROOM_BLOCKS = 3;
    private static final int UNKNOWN_SURFACE = Integer.MIN_VALUE;

    private final EngineMantle engineMantle;
    private final ObjectPassPlacer writer;
    private final Long2ObjectOpenHashMap<Long2ObjectOpenHashMap<KList<Integer>>> anchorsBySettings;
    private final Long2ObjectOpenHashMap<byte[]> carvedColumns;
    private final Long2IntOpenHashMap surfaceHeights;

    CaveAnchorSearch(EngineMantle engineMantle, ObjectPassPlacer writer) {
        this.engineMantle = engineMantle;
        this.writer = writer;
        this.anchorsBySettings = new Long2ObjectOpenHashMap<>();
        this.carvedColumns = new Long2ObjectOpenHashMap<>();
        this.surfaceHeights = new Long2IntOpenHashMap();
        this.surfaceHeights.defaultReturnValue(UNKNOWN_SURFACE);
    }

    CavePlacementAnchor find(
            RNG rng,
            int minX,
            int minZ,
            CaveAnchorSettings settings,
            String expectedCaveBiomeKey,
            boolean underwater
    ) {
        for (int search = 0; search < settings.searchAttempts(); search++) {
            int candidateX = rng.i(minX, minX + CHUNK_WIDTH);
            int candidateZ = rng.i(minZ, minZ + CHUNK_WIDTH);
            int candidateY = pickAnchorY(rng, candidateX, candidateZ, settings);
            if (candidateY < 0) {
                continue;
            }
            HydrologyCaveCell hydrology = writer.getDataIfPresent(candidateX, candidateY, candidateZ, HydrologyCaveCell.class);
            MatterCavern cavern = writer.getDataIfPresent(candidateX, candidateY, candidateZ, MatterCavern.class);
            if (caveAnchorBiomeConflicts(candidateX, candidateY, candidateZ, expectedCaveBiomeKey)
                    || !acceptsCaveAnchorAt(candidateX, candidateY, candidateZ, underwater, cavern, hydrology)) {
                continue;
            }
            return new CavePlacementAnchor(candidateX, candidateY, candidateZ);
        }
        return null;
    }

    boolean acceptsCaveAnchorAt(int x, int y, int z, boolean underwater,
                                MatterCavern cavern, HydrologyCaveCell hydrology) {
        Engine engine = engineMantle.getEngine();
        SubterrainCell feature = engine.getSubterrainCell(x, y, z);
        if (feature != null && feature.owned()) {
            return !SubterrainRasterizer.protectsPlacement(feature)
                    && (underwater ? feature.fluid() : feature.kind() == SubterrainCell.Kind.AIR);
        }
        return acceptsCaveAnchorFluid(underwater, hydrology == null ? cavern : hydrology.asCavern(),
                hydrology, y, engine.getDimension().getCaveLavaHeight());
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
        if (underwater || cavern.getLiquid() == CaveObjectPlacementTransaction.LIQUID_FORCED_AIR) {
            return true;
        }
        return cavern.isAir() && y > lavaHeight;
    }

    static boolean caveAnchorBiomeConflicts(IrisBiome at, IrisBiome surface, String expectedCaveBiomeKey) {
        if (expectedCaveBiomeKey == null || at == null) {
            return false;
        }
        String atKey = at.getLoadKey();
        if (atKey == null || atKey.equals(expectedCaveBiomeKey)) {
            return false;
        }
        return surface == null || !atKey.equals(surface.getLoadKey());
    }

    static int caveAnchorScanUpperBound(int worldHeight, int surfaceY, int minDepthBelowSurface) {
        int maxAnchorY = CaveObjectPlacementTransaction.maxBuriedY(worldHeight, surfaceY, minDepthBelowSurface);
        if (maxAnchorY <= 1) {
            return 0;
        }
        return maxAnchorY + 1;
    }

    private boolean caveAnchorBiomeConflicts(int x, int y, int z, String expectedCaveBiomeKey) {
        if (expectedCaveBiomeKey == null) {
            return false;
        }
        Engine engine = engineMantle.getEngine();
        IrisBiome at = engine.getCaveBiome(x, y, z);
        IrisBiome surface = engine.getComplex().getTrueBiomeStream().get(x, z);
        return caveAnchorBiomeConflicts(at, surface, expectedCaveBiomeKey);
    }

    private int pickAnchorY(RNG rng, int x, int z, CaveAnchorSettings settings) {
        KList<Integer> anchors = anchorsFor(settings, x, z);
        if (anchors.isEmpty()) {
            return -1;
        }
        if (anchors.size() == 1) {
            return anchors.get(0);
        }
        return anchors.get(rng.i(anchors.size()));
    }

    private KList<Integer> anchorsFor(CaveAnchorSettings settings, int x, int z) {
        if (!settings.cacheable()) {
            return scanColumn(settings, x, z);
        }
        long settingsKey = settings.cacheKey();
        Long2ObjectOpenHashMap<KList<Integer>> columnAnchors = anchorsBySettings.get(settingsKey);
        if (columnAnchors == null) {
            columnAnchors = new Long2ObjectOpenHashMap<>();
            anchorsBySettings.put(settingsKey, columnAnchors);
        }
        long columnKey = Cache.key(x, z);
        KList<Integer> anchors = columnAnchors.get(columnKey);
        if (anchors != null) {
            return anchors;
        }
        anchors = scanColumn(settings, x, z);
        columnAnchors.put(columnKey, anchors);
        return anchors;
    }

    private KList<Integer> scanColumn(CaveAnchorSettings settings, int x, int z) {
        int height = engineMantle.getEngine().getHeight();
        int step = Math.max(1, settings.scanStep());
        int surfaceY = surfaceHeight(x, z);
        int maxAnchorExclusive = caveAnchorScanUpperBound(height, surfaceY, settings.minDepthBelowSurface());
        if (maxAnchorExclusive == 0) {
            return new KList<>();
        }
        int carvedHeight = Math.min(height, maxAnchorExclusive + CARVED_COLUMN_HEADROOM_BLOCKS);
        byte[] carvedColumn = carvedColumn(x, z, carvedHeight);
        return CaveAnchorColumn.anchors(settings.mode(), step, carvedHeight, maxAnchorExclusive, carvedColumn);
    }

    private byte[] carvedColumn(int x, int z, int height) {
        long columnKey = Cache.key(x, z);
        byte[] carvedColumn = carvedColumns.get(columnKey);
        if (carvedColumn != null && carvedColumn.length == height) {
            return carvedColumn;
        }
        carvedColumn = writer.getCarvedColumn(x, z, height);
        carvedColumns.put(columnKey, carvedColumn);
        return carvedColumn;
    }

    private int surfaceHeight(int x, int z) {
        long columnKey = Cache.key(x, z);
        int surfaceY = surfaceHeights.get(columnKey);
        if (surfaceY != UNKNOWN_SURFACE) {
            return surfaceY;
        }
        surfaceY = engineMantle.trueHeight(x, z);
        surfaceHeights.put(columnKey, surfaceY);
        return surfaceY;
    }
}
