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

import art.arcane.iris.structure.layout.GroundFinish;
import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.DimensionStackContext;
import art.arcane.iris.generation.runtime.DimensionStackLayout;
import art.arcane.iris.generation.runtime.UpperDimensionContext;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineTarget;
import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.hydrology.cave.HydrologyCaveStorage;
import art.arcane.iris.pack.value.IrisPosition;
import art.arcane.iris.generation.block.BoundBlockState;
import art.arcane.iris.world.storage.matter.CoveredObjects;
import art.arcane.iris.world.storage.matter.PreObjectMatterCell;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.documentation.BlockCoordinates;
import art.arcane.volmlib.util.documentation.ChunkCoordinates;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterFluidBody;
import art.arcane.volmlib.util.matter.MatterMarker;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.slices.MarkerMatter;
import art.arcane.volmlib.util.matter.slices.UpdateMatter;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.jetbrains.annotations.UnmodifiableView;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public interface EngineMantle extends MatterGenerator {
    BoundBlockState AIR = BoundBlockState.of("AIR");

    Mantle<Matter> getMantle();

    Engine getEngine();

    int getRadius();

    int getRealRadius();

    /**
     * How many chunks around one have to be generated before what it stores may go. Structures reach farther than this;
     * {@link #isAwaited} holds the chunks a start still has to build in.
     */
    int getCoverRadius();

    /** How far around a chunk that is generated the structures have to be known, in chunks. */
    int getStructureQueryRadius();

    @UnmodifiableView
    List<MantlePass> getComponents();

    @UnmodifiableView
    Map<MantleFlag, MantleComponent> getRegisteredComponents();

    boolean registerComponent(MantleComponent c);

    @UnmodifiableView
    KList<MantleFlag> getComponentFlags();

    void hotload();

    default int getHighest(int x, int z) {
        return getHighest(x, z, getData());
    }

    @ChunkCoordinates
    default KList<IrisPosition> findMarkers(int x, int z, MatterMarker marker) {
        KList<IrisPosition> p = new KList<>();
        if (getEngine().getPlatformHooks().shouldSkipMantleMarkerRead(getEngine(), x, z)) {
            return p;
        }

        getMantle().iterateChunk(x, z, MatterMarker.class, (xx, yy, zz, mm) -> {
            if (marker.equals(mm)) {
                p.add(new IrisPosition(xx + (x << 4), yy + getEngine().getMinHeight(), zz + (z << 4)));
            }
        });

        return p;
    }

    default int getHighest(int x, int z, boolean ignoreFluid) {
        return getHighest(x, z, getData(), ignoreFluid);
    }

    default int getHighest(int x, int z, IrisData data) {
        return getHighest(x, z, data, false);
    }

    default int getHighest(int x, int z, IrisData data, boolean ignoreFluid) {
        IrisComplex complex = getComplex();
        int transformed = complex == null || complex.getTerrainTransform() == null ? Integer.MIN_VALUE
                : complex.transformedHeight(x, z, ignoreFluid);
        if (transformed != Integer.MIN_VALUE) {
            return transformed;
        }
        return ignoreFluid ? trueHeight(x, z) : Math.max(trueHeight(x, z), getFluidHeight(x, z));
    }

    default int trueHeight(int x, int z) {
        return getComplex().getRoundedHeighteightStream().get(x, z);
    }

    default boolean isCarved(int x, int h, int z) {
        return CarveOwnership.carved(
                getComplex().transformedColumn(x, z),
                h,
                HydrologyCaveStorage.getIfPresent(getMantle(), x, h, z),
                getEngine().getSubterrainCell(x, h, z),
                () -> getComplex().isTerrain3DOpening(x, h, z),
                () -> getMantle().get(x, h, z, MatterCavern.class) != null
        );
    }

    default NativeBlockState get(int x, int y, int z) {
        NativeBlockState block = getMantle().get(x, y, z, NativeBlockState.class);
        return block == null ? AIR.get() : block;
    }

    default boolean isPreventingDecay() {
        return getEngine().getDimension().isPreventLeafDecay();
    }

    default boolean isUnderwater(int x, int z) {
        return getHighest(x, z, true) < getFluidHeight(x, z);
    }

    default int getFluidHeight() {
        return getEngine().getDimension().getFluidHeight();
    }

    default int getFluidHeight(int x, int z) {
        IrisComplex complex = getComplex();
        int transformed = complex == null || complex.getTerrainTransform() == null ? Integer.MIN_VALUE
                : complex.transformedFluidHeight(x, z);
        if (transformed != Integer.MIN_VALUE) {
            return transformed;
        }
        return (int) Math.round(getComplex().getWaterHeadStream().getDouble(x, z));
    }

    default boolean isDebugSmartBore() {
        return getEngine().getDimension().isDebugSmartBore();
    }

    default void trim(long duration) {
        getMantle().trim(duration);
    }

    default void trim(long dur, int limit) {
        getMantle().trim(dur, limit);
    }

    default IrisData getData() {
        return getEngine().getData();
    }

    default EngineTarget getTarget() {
        return getEngine().getTarget();
    }

    default IrisDimension getDimension() {
        return getEngine().getDimension();
    }

    default IrisComplex getComplex() {
        return getEngine().getComplex();
    }

    default void close() {
        getMantle().close();
    }

    default void saveAllNow() {
        getMantle().saveAll();
    }

    default void save() {

    }

    default void trim(int limit) {
        getMantle().trim(TimeUnit.SECONDS.toMillis(IrisSettings.get().getPerformance().getMantleKeepAlive()), limit);
    }
    default int unloadTectonicPlate(int tectonicLimit){
        return getMantle().unloadTectonicPlate(tectonicLimit);
    }

    default MultiBurst burst() {
        return getEngine().burst();
    }

    @ChunkCoordinates
    default void insertMatter(
            int x,
            int z,
            Hunk<NativeBlockState> blocks,
            boolean multicore,
            ChunkContext context
    ) {
        if (!getEngine().getDimension().isUseMantle()) {
            return;
        }

        UpperDimensionContext upperCtx = getEngine().getUpperContext();
        boolean protectUpper = upperCtx != null;
        DimensionStackContext stackContext = getEngine().getDimensionStackContext();

        MantleChunk<Matter> chunk = getMantle().useChunk(x, z);
        try {
            if (stackContext != null) {
                DimensionStackLayout[] layouts = new DimensionStackLayout[256];
                for (int i = 0; i < layouts.length; i++) {
                    int localX = i >> 4;
                    int localZ = i & 15;
                    layouts[i] = context.getDimensionStackLayout(localX, localZ);
                }
                chunk.iterate(NativeBlockState.class, (localX, y, localZ, value) -> {
                    DimensionStackLayout layout = layouts[(localX << 4) | (localZ & 15)];
                    if (!layout.isHostFeatureProtectedY(y)) {
                        blocks.set(localX, y, localZ, value);
                    }
                });
            } else if (protectUpper) {
                int chunkBlockX = x << 4;
                int chunkBlockZ = z << 4;
                int[] upperYs = new int[256];
                for (int i = 0; i < 256; i++) {
                    int lx = i >> 4;
                    int lz = i & 15;
                    int worldX = chunkBlockX + lx;
                    int worldZ = chunkBlockZ + lz;
                    upperYs[i] = upperCtx.getEffectiveSurfaceY(worldX, worldZ);
                }
                chunk.iterate(NativeBlockState.class, (lx, y, lz, value) -> {
                    int colIdx = (lx << 4) | (lz & 15);
                    if (y < upperYs[colIdx]) {
                        blocks.set(lx, y, lz, value);
                    }
                });
            } else {
                chunk.iterate(NativeBlockState.class, (lx, y, lz, value) -> blocks.set(lx, y, lz, value));
            }
        } finally {
            chunk.release();
        }
    }

    @BlockCoordinates
    default void updateBlock(int x, int y, int z) {
        getMantle().set(x, y, z, UpdateMatter.ON);
    }

    default int getLoadedRegionCount() {
        return getMantle().getLoadedRegionCount();
    }

    MantleObjectComponent getObjectComponent();

    /** Whether a component that reaches past the cover radius still has to read or write what the chunk stores. */
    default boolean isAwaited(int x, int z) {
        for (MantleComponent component : getRegisteredComponents().values()) {
            if (shouldGenerateComponent(component) && component.awaits(x, z)) {
                return true;
            }
        }
        return false;
    }

    default boolean isCovered(int x, int z) {
        int s = getCoverRadius();

        for (int i = -s; i <= s; i++) {
            for (int j = -s; j <= s; j++) {
                int xx = i + x;
                int zz = j + z;
                if (!getMantle().hasFlag(xx, zz, MantleFlag.REAL)) {
                    return false;
                }
            }
        }

        return !isAwaited(x, z);
    }

    default boolean cleanupChunk(int x, int z) {
        return cleanupTargetIfCovered(x, z, false);
    }

    default boolean forceCleanupChunk(int x, int z) {
        return cleanupTargetIfCovered(x, z, true);
    }

    default void cleanupChunksCoveredBy(
            int newRealX,
            int newRealZ,
            boolean force,
            ChunkCleanupCallback callback
    ) {
        Objects.requireNonNull(callback, "callback");
        int radius = getCoverRadius();
        for (int offsetX = -radius; offsetX <= radius; offsetX++) {
            int candidateX = newRealX + offsetX;
            for (int offsetZ = -radius; offsetZ <= radius; offsetZ++) {
                int candidateZ = newRealZ + offsetZ;
                if (getMantle().hasFlag(candidateX, candidateZ, MantleFlag.CLEANED)) {
                    continue;
                }
                if (cleanupTargetIfCovered(candidateX, candidateZ, force)) {
                    callback.onChunkCleaned(candidateX, candidateZ);
                }
            }
        }
    }

    private boolean cleanupTargetIfCovered(int x, int z, boolean force) {
        if (getMantle().hasFlag(x, z, MantleFlag.CLEANED) || !isCovered(x, z)) {
            return false;
        }
        return cleanupCoveredChunk(x, z, force);
    }

    default boolean cleanupCoveredChunk(int x, int z, boolean force) {
        MantleChunk<Matter> chunk = getMantle().useChunk(x, z);
        try {
            return cleanupUsedChunk(chunk, force);
        } finally {
            chunk.release();
        }
    }

    default boolean cleanupCoveredChunk(MantleChunk<Matter> chunk, boolean force) {
        chunk.use();
        try {
            return cleanupUsedChunk(chunk, force);
        } finally {
            chunk.release();
        }
    }

    private boolean cleanupUsedChunk(MantleChunk<Matter> chunk, boolean force) {
        synchronized (chunk) {
            if (chunk.isFlagged(MantleFlag.CLEANED)) {
                return false;
            }
            chunk.raiseFlagUnchecked(MantleFlag.CLEANED, () -> cleanupSlices(chunk, force));
            return true;
        }
    }

    private void cleanupSlices(MantleChunk<Matter> chunk, boolean force) {
        MantleSliceRetention.deleteUnlessRetained(chunk, NativeBlockState.class);
        if (force) {
            MantleSliceRetention.deleteUnlessRetained(chunk, String.class);
        }
        MantleSliceRetention.deleteUnlessRetained(chunk, UpdateMatter.class);
        MantleSliceRetention.deleteUnlessRetained(chunk, MatterCavern.class);
        MantleSliceRetention.deleteUnlessRetained(chunk, MatterFluidBody.class);
        MantleSliceRetention.deleteUnlessRetained(chunk, GroundFinish.class);
        if (force) {
            if (!holdsPackMarker(chunk)) {
                MantleSliceRetention.deleteUnlessRetained(chunk, MatterMarker.class);
            }
            MantleSliceRetention.deleteUnlessRetained(chunk, TreeBlockMaterial.class);
        }
        chunk.deleteSlices(PreObjectMatterCell.class);
        chunk.deleteSlices(CoveredObjects.class);
        chunk.trimSlices();
    }

    /** A marker a pack wrote still has to bring its mobs when a player first loads the chunk. */
    private static boolean holdsPackMarker(MantleChunk<Matter> chunk) {
        AtomicBoolean held = new AtomicBoolean();
        chunk.iterate(MatterMarker.class, (x, y, z, marker) -> {
            if (!marker.equals(MarkerMatter.CAVE_FLOOR) && !marker.equals(MarkerMatter.CAVE_CEILING)) {
                held.set(true);
            }
        });
        return held.get();
    }

    default int getUnloadRegionCount() {
        return getMantle().getUnloadRegionCount();
    }

    default double getAdjustedIdleDuration() {
        return getMantle().getAdjustedIdleDuration();
    }

    @FunctionalInterface
    interface ChunkCleanupCallback {
        ChunkCleanupCallback NONE = (x, z) -> {
        };

        void onChunkCleaned(int x, int z);
    }
}
