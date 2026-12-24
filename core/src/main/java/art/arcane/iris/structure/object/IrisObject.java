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

package art.arcane.iris.structure.object;

import art.arcane.iris.generation.procedural.ProceduralVariants;
import art.arcane.iris.structure.object.FloatingObjectFootprint;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.decoration.tree.TreeGrounding;
import art.arcane.iris.generation.cave.CarveResult;
import art.arcane.iris.pack.value.IrisPosition;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.validation.CompatStatus;
import art.arcane.iris.pack.validation.ContentGate;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.integration.ExternalDataSVC;
import art.arcane.iris.generation.cache.HeapBytes;
import art.arcane.volmlib.util.cache.AtomicCache;
import art.arcane.iris.platform.bukkit.BukkitBlockState;
import art.arcane.iris.spi.IrisLogging;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.block.IrisCustomData;
import art.arcane.iris.generation.block.VectorMap;
import art.arcane.iris.generation.geometry.AxisAlignedBB;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.geometry.IrisVector;
import art.arcane.volmlib.util.math.Vector3i;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.volmlib.util.math.RNG;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Accessors;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.BiConsumer;

/**
 * A voxel volume loaded from a .iob file. Instances are loader cached and shared across generation threads, so all
 * volume access goes through the read/write lock pair below.
 * <p>
 * The heavy behaviour lives in package-private collaborators that read this state directly:
 * {@link IrisObjectIO} (binary persistence), {@link IrisObjectShaping} (boring, shrinkwrap, block classification),
 * {@link IrisObjectTransforms} (rotation, scaling, interpolated upscaling) and {@link IrisObjectPlacementRunner}
 * (world placement).
 */
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = false)
public class IrisObject extends IrisRegistrant {
    protected static final IrisVector HALF = new IrisVector(0.5, 0.5, 0.5);
    static final class States {
        private static volatile Bound bound;

        private record Bound(
                IrisPlatform platform,
                NativeBlockState air,
                NativeBlockState stone,
                NativeBlockState vair,
                NativeBlockState vairDebug,
                NativeBlockState dirt,
                NativeBlockState[] snowLayers) {
        }

        private static Bound bound() {
            IrisPlatform platform = IrisPlatforms.get();
            Bound current = bound;
            if (current != null && current.platform() == platform) {
                return current;
            }

            Bound resolved = new Bound(
                    platform,
                    B.getState("CAVE_AIR"),
                    B.getState("STONE"),
                    B.getState("VOID_AIR"),
                    B.getState("COBWEB"),
                    B.getState("minecraft:dirt"),
                    new NativeBlockState[]{B.getState("minecraft:snow[layers=1]"), B.getState("minecraft:snow[layers=2]"), B.getState("minecraft:snow[layers=3]"), B.getState("minecraft:snow[layers=4]"), B.getState("minecraft:snow[layers=5]"), B.getState("minecraft:snow[layers=6]"), B.getState("minecraft:snow[layers=7]"), B.getState("minecraft:snow[layers=8]")});
            bound = resolved;
            return resolved;
        }

        static NativeBlockState air() {
            return bound().air();
        }

        static NativeBlockState stone() {
            return bound().stone();
        }

        static NativeBlockState vair() {
            return bound().vair();
        }

        static NativeBlockState vairDebug() {
            return bound().vairDebug();
        }

        static NativeBlockState dirt() {
            return bound().dirt();
        }

        static NativeBlockState snowLayer(int layerIndex) {
            return bound().snowLayers()[layerIndex];
        }
    }
    protected transient final Lock readLock;
    protected transient final Lock writeLock;
    @Getter
    @Setter
    protected transient volatile boolean smartBored = false;
    transient volatile IrisObjectShaping.SmartBoreVariant smartBoreVariant;
    @Setter
    protected transient AtomicCache<AxisAlignedBB> aabb = new AtomicCache<>();
    transient final AtomicCache<KList<IrisBlockVector>> surfaceSupportOffsets = new AtomicCache<>();
    transient final AtomicCache<StandingParts> standingParts = new AtomicCache<>();
    transient final AtomicCache<FloatingObjectFootprint> floatingFootprint = new AtomicCache<>();
    transient final AtomicCache<KList<IrisBlockVector>> footprintOffsets = new AtomicCache<>();
    transient final ConcurrentHashMap<ObjectPlacementBake.Key, ObjectPlacementBake> placementBakes = new ConcurrentHashMap<>();
    transient volatile ObjectPlacementBake.Layout placementLayout;
    @Getter
    @Setter
    private transient TreeGrounding treeGrounding;
    @Getter
    @Setter
    private transient ProceduralVariants recipe;
    @Getter
    @Setter
    private transient java.util.Map<IrisBlockVector, IrisBlockVector> attachmentSupports = java.util.Map.of();
    /** The copy standing on the ground each block belongs to, for the blocks that are not the object's own. */
    @Getter
    @Setter
    private transient java.util.Map<IrisBlockVector, Integer> stands = java.util.Map.of();
    /** What a baked object carries besides its blocks; null for a saved object. */
    @Getter
    @Setter
    private transient ObjectDetails details;
    @Getter
    VectorMap<NativeBlockState> blocks;
    @Getter
    VectorMap<TileData> states;
    @Getter
    @Setter
    int w;
    @Getter
    @Setter
    int d;
    @Getter
    @Setter
    int h;
    @Getter
    @Setter
    transient Vector3i center;
    @Getter
    transient Vector3i shrinkOffset;

    public IrisObject(int w, int h, int d) {
        blocks = new VectorMap<>();
        states = new VectorMap<>();
        this.w = w;
        this.h = h;
        this.d = d;
        center = new Vector3i(w / 2, h / 2, d / 2);
        shrinkOffset = new Vector3i(0, 0, 0);
        ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
        readLock = lock.readLock();
        writeLock = lock.writeLock();
    }

    public IrisObject() {
        this(0, 0, 0);
    }

    public static AxisAlignedBB getAABBFor(IrisBlockVector size) {
        IrisBlockVector center = new IrisBlockVector(size.getX() / 2, size.getY() / 2, size.getZ() / 2);
        IrisVector min = new IrisBlockVector(0, 0, 0).subtract(center);
        IrisVector max = new IrisBlockVector(size.getX() - 1, size.getY() - 1, size.getZ() - 1).subtract(center);
        return new AxisAlignedBB(new IrisPosition(min.getBlockX(), min.getBlockY(), min.getBlockZ()),
                new IrisPosition(max.getBlockX(), max.getBlockY(), max.getBlockZ()));
    }

    /**
     * Estimated heap held by this object's block and tile maps, the bulk of a generated or scaled object.
     */
    public long retainedBytes() {
        VectorMap<NativeBlockState> currentBlocks = blocks;
        VectorMap<TileData> currentStates = states;
        return HeapBytes.object(15L * HeapBytes.REFERENCE + 3L * Integer.BYTES + 1L)
                + (currentBlocks == null ? 0L : currentBlocks.retainedBytes())
                + (currentStates == null ? 0L : currentStates.retainedBytes())
                + (attachmentSupports == null ? 0L : attachmentSupports.size() * 128L)
                + (details == null ? 0L : details.cleared().size() * 48L + details.fixtures().size() * 160L);
    }

    public static IrisBlockVector sampleSize(File file) throws IOException {
        return IrisObjectIO.sampleSize(file);
    }

    public AxisAlignedBB getAABB() {
        return aabb.aquire(() -> getAABBFor(new IrisBlockVector(w, h, d)));
    }

    public IrisObject copy() {
        readLock.lock();
        try {
            IrisObject copy = new IrisObject(w, h, d);
            copy.setLoadKey(getLoadKey());
            copy.setLoader(getLoader());
            copy.setLoadFile(getLoadFile());
            copy.setCenter(getCenter().clone());
            copy.setTreeGrounding(treeGrounding);
            copy.setRecipe(recipe);
            copy.setAttachmentSupports(attachmentSupports);
            copy.setStands(stands);
            copy.setDetails(details);

            blocks.forEach(copy.blocks::put);
            states.forEach((position, tile) -> copy.states.put(position, tile.clone()));

            return copy;
        } finally {
            readLock.unlock();
        }
    }

    public void readLegacy(InputStream in) throws IOException {
        IrisObjectIO.readLegacy(this, in);
    }

    public void read(InputStream in) throws Throwable {
        IrisObjectIO.read(this, in);
    }

    public void read(File file) throws IOException {
        IrisObjectIO.read(this, file);
    }

    public void write(OutputStream o) throws IOException {
        IrisObjectIO.write(this, o);
    }

    public void write(OutputStream o, VolmitSender sender) throws IOException {
        IrisObjectIO.write(this, o, sender);
    }

    public void write(File file) throws IOException {
        IrisObjectIO.write(this, file);
    }

    public void write(File file, VolmitSender sender) throws IOException {
        IrisObjectIO.write(this, file, sender);
    }

    public void shrinkwrap() {
        // Instances are loader cached and shared across generation threads; mutating the
        // volume without the write lock let a concurrent placement mix pre-shrink anchors
        // with post-shrink blocks. Rotation paths call the package-private statics while
        // already holding this (reentrant) lock.
        writeLock.lock();
        try {
            IrisObjectShaping.shrinkwrap(this);
        } finally {
            writeLock.unlock();
        }
    }

    public void clean() {
        writeLock.lock();
        try {
            IrisObjectShaping.clean(this);
        } finally {
            writeLock.unlock();
        }
    }

    public IrisBlockVector getSigned(int x, int y, int z) {
        if (x >= w || y >= h || z >= d) {
            throw new RuntimeException(x + " " + y + " " + z + " exceeds limit of " + w + " " + h + " " + d);
        }

        return new IrisBlockVector(x - center.getX(), y - center.getY(), z - center.getZ());
    }

    public void setUnsigned(int x, int y, int z, NativeBlockState block) {
        IrisBlockVector v = getSigned(x, y, z);

        if (block == null) {
            blocks.remove(v);
            states.remove(v);
        } else {
            blocks.put(v, block);
        }

        surfaceSupportOffsets.reset();
        standingParts.reset();
        floatingFootprint.reset();
        footprintOffsets.reset();
    }

    public void setUnsignedTile(int x, int y, int z, TileData tile) {
        IrisBlockVector v = getSigned(x, y, z);

        if (tile == null) {
            states.remove(v);
        } else {
            states.put(v, tile);
        }
    }

    public void setUnsigned(int x, int y, int z, Block block, boolean legacy) {
        IrisBlockVector v = getSigned(x, y, z);

        if (block == null) {
            blocks.remove(v);
            states.remove(v);
        } else {
            BlockData data = block.getBlockData();
            ExternalDataSVC externalData = IrisServices.getOrNull(ExternalDataSVC.class);
            if (externalData != null) {
                data = externalData.captureBlockData(data);
            }
            blocks.put(v, BukkitBlockState.of(data));
            TileData state = TileData.getTileState(block, legacy);
            if (state != null) {
                IrisLogging.debug("Saved State " + v);
                states.put(v, state);
            }
        }

        surfaceSupportOffsets.reset();
        standingParts.reset();
        floatingFootprint.reset();
        footprintOffsets.reset();
    }

    public int place(int x, int z, IObjectPlacer placer, IrisObjectPlacement config, RNG rng, IrisData rdata) {
        return place(x, z, placer, config, rng, null, null, rdata);
    }

    public int place(int x, int z, IObjectPlacer placer, IrisObjectPlacement config, RNG rng, CarveResult c, IrisData rdata) {
        return place(x, z, placer, config, rng, null, c, rdata);
    }

    public int place(int x, int z, IObjectPlacer oplacer, IrisObjectPlacement config, RNG rng, BiConsumer<BlockPosition, NativeBlockState> listener, CarveResult c, IrisData rdata) {
        IrisObject placedObject = config.isSmartBore() ? IrisObjectShaping.smartBoredVariant(this) : this;
        return new IrisObjectPlacementRunner(placedObject, IrisObjectPlacementAlignment.CENTER).placeAutomatic(x, z, oplacer, config, rng, listener, c, rdata);
    }

    public int place(int x, int yv, int z, IObjectPlacer placer, IrisObjectPlacement config, RNG rng, IrisData rdata) {
        return place(x, yv, z, placer, config, rng, null, null, rdata);
    }

    public int place(Location loc, IObjectPlacer placer, IrisObjectPlacement config, RNG rng, IrisData rdata) {
        return place(loc.getBlockX(), loc.getBlockY(), loc.getBlockZ(), placer, config, rng, rdata);
    }

    public int place(int x, int yv, int z, IObjectPlacer oplacer, IrisObjectPlacement config, RNG rng, BiConsumer<BlockPosition, NativeBlockState> listener, CarveResult c, IrisData rdata) {
        IrisObject placedObject = config.isSmartBore() ? IrisObjectShaping.smartBoredVariant(this) : this;
        return new IrisObjectPlacementRunner(placedObject, IrisObjectPlacementAlignment.CENTER).place(x, yv, z, oplacer, config, rng, listener, c, rdata);
    }

    /** Places at an explicit Y for an object whose ground lies above it. */
    public int placeOverhead(int x, int yv, int z, IObjectPlacer placer, IrisObjectPlacement config,
                             RNG rng, BiConsumer<BlockPosition, NativeBlockState> listener, IrisData data) {
        IrisObject placedObject = config.isSmartBore() ? IrisObjectShaping.smartBoredVariant(this) : this;
        return new IrisObjectPlacementRunner(placedObject, IrisObjectPlacementAlignment.CENTER)
                .placeOverhead(x, yv, z, placer, config, rng, listener, data);
    }

    public int placeOnFloor(int x, int firstAirY, int z, IObjectPlacer placer, IrisObjectPlacement config,
                            RNG rng, BiConsumer<BlockPosition, NativeBlockState> listener, IrisData data) {
        IrisObject placedObject = config.isSmartBore() ? IrisObjectShaping.smartBoredVariant(this) : this;
        return new IrisObjectPlacementRunner(placedObject, IrisObjectPlacementAlignment.FLOOR)
                .place(x, firstAirY, z, placer, config, rng, listener, null, data);
    }

    /** One offset per column that holds any block, canopy included. */
    KList<IrisBlockVector> getFootprintOffsets() {
        return footprintOffsets.aquire(() -> {
            readLock.lock();
            try {
                Set<Long> seen = new HashSet<>();
                KList<IrisBlockVector> offsets = new KList<>();
                for (Map.Entry<IrisBlockVector, NativeBlockState> entry : blocks) {
                    NativeBlockState state = entry.getValue();
                    if (state == null || state.isAir()) {
                        continue;
                    }
                    IrisBlockVector position = entry.getKey();
                    if (seen.add((((long) position.getBlockX()) << 32) | (position.getBlockZ() & 0xFFFFFFFFL))) {
                        offsets.add(new IrisBlockVector(position.getBlockX(), 0, position.getBlockZ()));
                    }
                }
                return offsets;
            } finally {
                readLock.unlock();
            }
        });
    }

    StandingParts getStandingParts() {
        return standingParts.aquire(() -> StandingParts.of(this));
    }

    KList<IrisBlockVector> getSurfaceSupportOffsets() {
        return surfaceSupportOffsets.aquire(() -> {
            if (treeGrounding != null) {
                return treeGrounding.supportOffsets();
            }
            readLock.lock();
            try {
                int lowestY = Integer.MAX_VALUE;
                KList<IrisBlockVector> offsets = new KList<>();
                for (Map.Entry<IrisBlockVector, NativeBlockState> entry : blocks) {
                    NativeBlockState state = entry.getValue();
                    if (state == null || !state.isSolid() || state.isFoliage()) {
                        continue;
                    }
                    IrisBlockVector position = entry.getKey();
                    int blockY = position.getBlockY();
                    if (blockY < lowestY) {
                        lowestY = blockY;
                        offsets.clear();
                    }
                    if (blockY == lowestY) {
                        offsets.add(position.clone());
                    }
                }
                return offsets;
            } finally {
                readLock.unlock();
            }
        });
    }

    public IrisObject scaled(double scale, IrisObjectPlacementScaleInterpolator interpolation) {
        return IrisObjectTransforms.scaled(this, scale, interpolation);
    }

    public IrisObject scaledAroundOrigin(double scale, IrisObjectPlacementScaleInterpolator interpolation) {
        return IrisObjectTransforms.scaledAroundOrigin(this, scale, interpolation);
    }

    public void place(Location at) {
        readLock.lock();
        try {
            for (Map.Entry<IrisBlockVector, NativeBlockState> entry : blocks) {
                IrisBlockVector i = entry.getKey();
                Block b = at.clone().add(0, getCenter().getY(), 0).add(i.getX(), i.getY(), i.getZ()).getBlock();
                placeBlock(b, (BlockData) Objects.requireNonNull(entry.getValue()).nativeHandle());

                if (states.containsKey(i)) {
                    IrisLogging.info(Objects.requireNonNull(states.get(i)).toString());
                    Objects.requireNonNull(states.get(i)).toBukkitTry(b);
                }
            }
        } finally {
            readLock.unlock();
        }
    }

    public void placeCenterY(Location at) {
        readLock.lock();
        try {
            for (Map.Entry<IrisBlockVector, NativeBlockState> entry : blocks) {
                IrisBlockVector i = entry.getKey();
                Block b = at.clone().add(getCenter().getX(), getCenter().getY(), getCenter().getZ()).add(i.getX(), i.getY(), i.getZ()).getBlock();
                placeBlock(b, (BlockData) Objects.requireNonNull(entry.getValue()).nativeHandle());

                if (states.containsKey(i)) {
                    Objects.requireNonNull(states.get(i)).toBukkitTry(b);
                }
            }
        } finally {
            readLock.unlock();
        }
    }

    public void unplaceCenterY(Location at) {
        readLock.lock();
        try {
            for (IrisBlockVector i : blocks.keys()) {
                at.clone().add(getCenter().getX(), getCenter().getY(), getCenter().getZ()).add(i.getX(), i.getY(), i.getZ()).getBlock().setBlockData((BlockData) States.air().nativeHandle(), false);
            }
        } finally {
            readLock.unlock();
        }
    }


    public int volume() {
        return blocks.size();
    }

    @Override
    public String getFolderName() {
        return "objects";
    }

    @Override
    public String getTypeName() {
        return "Object";
    }

    /**
     * Objects are never gated on their own: whether a palette key that is missing on this server matters depends on
     * the placement that stamps it (its {@code edit} rules may rewrite it), so the verdict is made per placement and
     * per jigsaw piece. Overridden to keep the generic walker out of the block map as well.
     */
    @Override
    public CompatStatus evaluateCompat(ContentGate gate) {
        return CompatStatus.OK;
    }
    private static void placeBlock(Block block, BlockData data) {
        if (data instanceof IrisCustomData custom) {
            ExternalDataSVC external = IrisServices.getOrNull(ExternalDataSVC.class);
            if (external != null && external.placeBlock(block, custom.getCustom())) {
                return;
            }
            block.setBlockData(custom.getBase(), false);
            IrisLogging.warnOnce("object-paste:external:" + custom.getCustom(),
                    "Direct placement of %s is unavailable; only its base block was placed.", custom.getCustom());
            return;
        }
        block.setBlockData(data, false);
    }

}
