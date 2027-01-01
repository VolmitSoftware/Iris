package art.arcane.iris.structure.object;

import java.util.Map;
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.block.VectorMap;
import art.arcane.iris.generation.decoration.tree.TreeGrounding;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

final class ObjectPlacementBake {
    private static final int MAXIMUM_VARIANTS_PER_OBJECT = 32;

    private final Layout layout;
    private final Key key;
    private final PackedOffsets offsets;
    private final int[] layerY;
    private final short[] paletteIndexes;
    private final long[] canopy;
    private final int[] tileBlocks;
    private final TileData[] tileValues;
    private final int[] sources;
    private final Map<Integer, Attachment> attachments;
    private final Map<Integer, ObjectFixture> fixtures;
    private final PackedOffsets cleared;

    record Attachment(int dx, int dy, int dz, boolean ground) {
        boolean adjacent() {
            return Math.abs(dx) + Math.abs(dy) + Math.abs(dz) == 1;
        }

        boolean liesOnGround() {
            return ground && dy == -1 && adjacent();
        }
    }

    Map<Integer, Attachment> attachments() {
        return attachments;
    }
    private volatile double[] exact;

    private ObjectPlacementBake(Layout layout, Key key, Cells cells, Map<Integer, Attachment> attachments,
                                PlacementContents contents) {
        this.layout = layout;
        this.key = key;
        this.offsets = PackedOffsets.of(cells.offsetX(), cells.offsetY(), cells.offsetZ());
        this.layerY = cells.layerY();
        this.paletteIndexes = cells.paletteIndexes();
        this.canopy = cells.canopy();
        this.tileBlocks = cells.tileBlocks();
        this.tileValues = cells.tileValues();
        this.sources = cells.sources();
        this.attachments = attachments;
        this.fixtures = contents.fixtures().isEmpty() ? Map.of() : contents.fixtures();
        this.cleared = PackedOffsets.ofTriples(contents.cleared());
    }

    static ObjectPlacementBake of(IrisObject object, SpinKernel spin, boolean ceilingHang, IrisBlockVector translateOffset) {
        Key key = Key.of(spin, ceilingHang, translateOffset);
        object.readLock.lock();
        try {
            Layout layout = Layout.of(object);
            ConcurrentHashMap<Key, ObjectPlacementBake> variants = object.placementBakes;
            ObjectPlacementBake cached = variants.get(key);
            if (cached != null && cached.layout == layout) {
                return cached;
            }
            PlacementContents.Turn turn = new PlacementContents.Turn(spin, ceilingHang, translateOffset);
            PlacementContents contents = PlacementContents.NONE;
            Cells cells;
            if (spin.axisAligned) {
                cells = transformed(object, layout, spin, ceilingHang, translateOffset);
                if (layout.details != null) {
                    contents = PlacementContents.turned(layout.details, layout.held, turn);
                }
            } else {
                RotationResampler.Targets targets = turn.resample(layout.resampler(object));
                if (layout.details != null) {
                    PlacementContents.Kept kept = PlacementContents.resampled(layout.details, layout.held, targets,
                            layout.clearedResampler(object), turn);
                    targets = kept.targets();
                    contents = kept.contents();
                }
                cells = gather(layout, targets.x(), targets.y(), targets.z(), targets.sources());
            }
            ObjectPlacementBake built = new ObjectPlacementBake(layout, key, cells,
                    attachments(object, cells, spin, ceilingHang, translateOffset), contents);
            if (cached != null) {
                variants.replace(key, cached, built);
            } else if (variants.size() < MAXIMUM_VARIANTS_PER_OBJECT) {
                variants.putIfAbsent(key, built);
            }
            return built;
        } finally {
            object.readLock.unlock();
        }
    }

    /** Resolve the support after rotation. A resampled attachment must still share a face with it. */
    private static Map<Integer, Attachment> attachments(IrisObject object, Cells cells, SpinKernel spin,
                                                         boolean ceilingHang, IrisBlockVector translate) {
        var supports = object.getAttachmentSupports();
        if (supports == null || supports.isEmpty()) return Map.of();
        var bySource = new java.util.HashMap<Integer, IrisBlockVector>();
        var cursor = object.blocks.cursor();
        int source = 0;
        while (cursor.next()) {
            if (supports.containsKey(cursor.key())) bySource.put(source, cursor.key().clone());
            source++;
        }
        var targets = new java.util.HashMap<IrisBlockVector, List<Integer>>();
        for (int i = 0; i < cells.offsetX().length; i++) {
            var original = bySource.get(cells.sources() == null ? i : cells.sources()[i]);
            if (original != null) targets.computeIfAbsent(original, ignored -> new ArrayList<>()).add(i);
        }
        Map<Integer, Attachment> result = new java.util.LinkedHashMap<>();
        Map<Attachment, Attachment> shared = new HashMap<>();
        IrisBlockVector transformed = new IrisBlockVector(0, 0, 0);
        supports.forEach((key, support) -> {
            RotationResampler.transform(support, transformed, spin, ceilingHang, translate);
            for (int i : targets.getOrDefault(key, List.of())) {
                Attachment attachment = new Attachment((int) Math.round(transformed.getX()) - cells.offsetX()[i],
                        (int) Math.round(transformed.getY()) - cells.offsetY()[i],
                        (int) Math.round(transformed.getZ()) - cells.offsetZ()[i], !object.blocks.containsKey(support));
                result.put(i, shared.computeIfAbsent(attachment, same -> same));
            }
        });
        return result;
    }

    private static Cells transformed(IrisObject object, Layout layout, SpinKernel spin, boolean ceilingHang,
                                     IrisBlockVector translateOffset) {
        int count = layout.count;
        int[] x = new int[count];
        int[] y = new int[count];
        int[] z = new int[count];
        int[] layer = new int[count];
        boolean layerDiffers = false;
        IrisBlockVector rotated = new IrisBlockVector(0, 0, 0);
        VectorMap<NativeBlockState>.Cursor cursor = object.blocks.cursor();
        int index = 0;
        while (cursor.next() && index < count) {
            RotationResampler.transform(cursor.key(), rotated, spin, ceilingHang, translateOffset);
            int roundedY = (int) Math.round(rotated.getY());
            int floorY = rotated.getBlockY();
            x[index] = (int) Math.round(rotated.getX());
            y[index] = roundedY;
            z[index] = (int) Math.round(rotated.getZ());
            layer[index] = floorY;
            layerDiffers |= floorY != roundedY;
            index++;
        }
        if (index != count) {
            throw new IllegalStateException("Object " + object.getLoadKey() + " changed while its placement bake was built");
        }
        return new Cells(x, y, z, layerDiffers ? layer : null, layout.paletteIndexes, layout.canopy, layout.tileBlocks,
                layout.tileValues, null);
    }

    private static Cells gather(Layout layout, int[] x, int[] y, int[] z, int[] sources) {
        int count = sources.length;
        short[] paletteIndexes = new short[count];
        long[] canopy = layout.canopy == null ? null : new long[(count + 63) >>> 6];
        IntArrayList tileBlocks = layout.tileBlocks == null ? null : new IntArrayList();
        List<TileData> tileValues = layout.tileBlocks == null ? null : new ArrayList<>();
        for (int index = 0; index < count; index++) {
            int source = sources[index];
            paletteIndexes[index] = layout.paletteIndexes[source];
            if (canopy != null && (layout.canopy[source >>> 6] & (1L << (source & 63))) != 0L) {
                canopy[index >>> 6] |= 1L << (index & 63);
            }
            if (tileBlocks != null) {
                int slot = Arrays.binarySearch(layout.tileBlocks, source);
                if (slot >= 0) {
                    tileBlocks.add(index);
                    tileValues.add(layout.tileValues[slot]);
                }
            }
        }
        boolean tiled = tileBlocks != null && !tileBlocks.isEmpty();
        return new Cells(x, y, z, null, paletteIndexes, canopy, tiled ? tileBlocks.toIntArray() : null,
                tiled ? tileValues.toArray(new TileData[0]) : null, sources);
    }

    int count() {
        return offsets.count();
    }

    int sourceCount() {
        return layout.count;
    }

    int offsetX(int index) {
        return offsets.x(index);
    }

    int offsetY(int index) {
        return offsets.y(index);
    }

    int offsetZ(int index) {
        return offsets.z(index);
    }

    int layerY(int index) {
        return layerY == null ? offsets.y(index) : layerY[index];
    }

    int paletteIndex(int index) {
        return paletteIndexes[index];
    }

    NativeBlockState[] palette() {
        return layout.palette;
    }

    TileData tile(int index) {
        int slot = tileBlocks == null ? -1 : Arrays.binarySearch(tileBlocks, index);
        return slot < 0 ? null : tileValues[slot];
    }

    /** What blocks hold, by their index here. */
    Map<Integer, ObjectFixture> fixtures() {
        return fixtures;
    }

    /** Every cell to empty before the blocks are placed. */
    PackedOffsets cleared() {
        return cleared;
    }

    boolean canopy(int index) {
        return canopy != null && (canopy[index >>> 6] & (1L << (index & 63))) != 0L;
    }

    /** Which block of the object the one at {@code index} was turned from. */
    int source(int index) {
        return sources == null ? index : sources[index];
    }

    String[] markers(String[] sourceMarkers) {
        if (sources == null) {
            return sourceMarkers;
        }
        String[] unclaimed = sourceMarkers.clone();
        String[] resolved = new String[sources.length];
        for (int index = 0; index < sources.length; index++) {
            int source = sources[index];
            resolved[index] = unclaimed[source];
            unclaimed[source] = null;
        }
        return resolved;
    }

    double[] exact(IrisObject object, SpinKernel spin) {
        double[] resolved = exact;
        if (resolved != null) {
            return resolved;
        }
        resolved = sources == null ? transformedExact(object, spin) : targetExact();
        exact = resolved;
        return resolved;
    }

    private double[] transformedExact(IrisObject object, SpinKernel spin) {
        int count = layout.count;
        object.readLock.lock();
        try {
            double[] resolved = new double[count * 3];
            IrisBlockVector rotated = new IrisBlockVector(0, 0, 0);
            VectorMap<NativeBlockState>.Cursor cursor = object.blocks.cursor();
            int index = 0;
            while (cursor.next() && index < count) {
                RotationResampler.transform(cursor.key(), rotated, spin, key.ceilingHang(), key.translateOffset());
                resolved[index * 3] = rotated.getX();
                resolved[index * 3 + 1] = rotated.getY();
                resolved[index * 3 + 2] = rotated.getZ();
                index++;
            }
            if (index != count) {
                throw new IllegalStateException("Object " + object.getLoadKey() + " changed while its placement bake was read");
            }
            return resolved;
        } finally {
            object.readLock.unlock();
        }
    }

    private double[] targetExact() {
        double[] resolved = new double[count() * 3];
        for (int index = 0; index < count(); index++) {
            resolved[index * 3] = offsetX(index);
            resolved[index * 3 + 1] = offsetY(index);
            resolved[index * 3 + 2] = offsetZ(index);
        }
        return resolved;
    }

    static final class Layout {
        private final long blocksRevision;
        private final long statesRevision;
        private final TreeGrounding grounding;
        private final int count;
        private final short[] paletteIndexes;
        private final NativeBlockState[] palette;
        private final int[] tileBlocks;
        private final TileData[] tileValues;
        private final long[] canopy;
        private final ObjectDetails details;
        private final Map<Integer, PlacementContents.Source> held;
        private volatile RotationResampler resampler;
        private volatile RotationResampler clearedResampler;

        private Layout(long blocksRevision, long statesRevision, TreeGrounding grounding, int count, short[] paletteIndexes,
                       NativeBlockState[] palette, int[] tileBlocks, TileData[] tileValues, long[] canopy,
                       ObjectDetails details, Map<Integer, PlacementContents.Source> held) {
            this.blocksRevision = blocksRevision;
            this.statesRevision = statesRevision;
            this.grounding = grounding;
            this.count = count;
            this.paletteIndexes = paletteIndexes;
            this.palette = palette;
            this.tileBlocks = tileBlocks;
            this.tileValues = tileValues;
            this.canopy = canopy;
            this.details = details;
            this.held = held;
        }

        private static Layout of(IrisObject object) {
            Layout current = object.placementLayout;
            if (current != null && current.matches(object)) {
                return current;
            }
            Layout built = build(object);
            if (!built.matches(object)) {
                return built;
            }
            object.placementLayout = built;
            if (current != null) {
                object.placementBakes.clear();
            }
            return built;
        }

        private static Layout build(IrisObject object) {
            VectorMap<NativeBlockState> blocks = object.blocks;
            VectorMap<TileData> states = object.states;
            long blocksRevision = blocks.modificationRevision();
            long statesRevision = states.modificationRevision();
            TreeGrounding grounding = object.getTreeGrounding();
            ObjectDetails details = object.getDetails();
            Map<IrisBlockVector, ObjectFixture> fixtures = details == null ? Map.of() : details.fixtures();
            Map<IrisBlockVector, IrisBlockVector> supports = object.getAttachmentSupports();
            Map<Integer, PlacementContents.Source> held = new HashMap<>();
            boolean hasStates = !states.isEmpty();
            int size = blocks.size();
            short[] paletteIndexes = new short[size];
            IntArrayList tileBlocks = new IntArrayList();
            List<TileData> tileValues = new ArrayList<>();
            List<NativeBlockState> palette = new ArrayList<>();
            IdentityHashMap<NativeBlockState, Integer> paletteSlots = new IdentityHashMap<>();
            long[] canopy = null;
            VectorMap<NativeBlockState>.Cursor cursor = blocks.cursor();
            int index = 0;
            while (cursor.next()) {
                IrisBlockVector source = cursor.key();
                NativeBlockState state = cursor.value();
                if (state == null) {
                    state = IrisObject.States.air();
                }
                Integer slot = paletteSlots.get(state);
                if (slot == null) {
                    slot = palette.size();
                    if (slot >= Short.MAX_VALUE) {
                        throw new IllegalStateException("Object " + object.getLoadKey() + " has more than "
                                + Short.MAX_VALUE + " distinct block states");
                    }
                    palette.add(state);
                    paletteSlots.put(state, slot);
                }
                if (index == paletteIndexes.length) {
                    throw new IllegalStateException("Object " + object.getLoadKey() + " changed while its placement layout was built");
                }
                paletteIndexes[index] = (short) slot.intValue();
                if (hasStates) {
                    TileData tile = states.get(source);
                    if (tile != null) {
                        tileBlocks.add(index);
                        tileValues.add(tile);
                    }
                }
                ObjectFixture fixture = fixtures.isEmpty() ? null : fixtures.get(source);
                if (fixture != null) {
                    held.put(index, new PlacementContents.Source(source.clone(),
                            supports == null ? null : supports.get(source), fixture));
                }
                if (grounding != null && grounding.isCanopy(source.getBlockX(), source.getBlockY(), source.getBlockZ())) {
                    if (canopy == null) {
                        canopy = new long[(size + 63) >>> 6];
                    }
                    canopy[index >>> 6] |= 1L << (index & 63);
                }
                index++;
            }
            if (index != size) {
                throw new IllegalStateException("Object " + object.getLoadKey() + " changed while its placement layout was built");
            }
            return new Layout(blocksRevision, statesRevision, grounding, index, paletteIndexes,
                    palette.toArray(new NativeBlockState[0]), tileBlocks.isEmpty() ? null : tileBlocks.toIntArray(),
                    tileValues.isEmpty() ? null : tileValues.toArray(new TileData[0]), canopy,
                    details, held);
        }

        private boolean matches(IrisObject object) {
            return object.blocks.modificationRevision() == blocksRevision
                    && object.states.modificationRevision() == statesRevision
                    && object.getTreeGrounding() == grounding
                    && object.getDetails() == details;
        }

        private RotationResampler resampler(IrisObject object) {
            RotationResampler resolved = resampler;
            if (resolved == null) {
                resolved = RotationResampler.of(object, count);
                resampler = resolved;
            }
            return resolved;
        }

        private RotationResampler clearedResampler(IrisObject object) {
            RotationResampler resolved = clearedResampler;
            if (resolved == null) {
                List<IrisBlockVector> cleared = details.cleared();
                int[] x = new int[cleared.size()];
                int[] y = new int[cleared.size()];
                int[] z = new int[cleared.size()];
                int index = 0;
                for (IrisBlockVector cell : cleared) {
                    x[index] = cell.getBlockX();
                    y[index] = cell.getBlockY();
                    z[index++] = cell.getBlockZ();
                }
                resolved = RotationResampler.of("Object " + object.getLoadKey(), x, y, z);
                clearedResampler = resolved;
            }
            return resolved;
        }
    }

    record Key(boolean rotates, int xMode, int yMode, int zMode, long xCos, long xSin, long yCos, long ySin,
               long zCos, long zSin, boolean ceilingHang, boolean translating, long translateX, long translateY,
               long translateZ) {
        static Key of(SpinKernel spin, boolean ceilingHang, IrisBlockVector translateOffset) {
            boolean translating = translateOffset != null;
            return new Key(spin.rotates, spin.xMode, spin.yMode, spin.zMode,
                    Double.doubleToLongBits(spin.xCos), Double.doubleToLongBits(spin.xSin),
                    Double.doubleToLongBits(spin.yCos), Double.doubleToLongBits(spin.ySin),
                    Double.doubleToLongBits(spin.zCos), Double.doubleToLongBits(spin.zSin), ceilingHang, translating,
                    translating ? Double.doubleToLongBits(translateOffset.getX()) : 0L,
                    translating ? Double.doubleToLongBits(translateOffset.getY()) : 0L,
                    translating ? Double.doubleToLongBits(translateOffset.getZ()) : 0L);
        }

        IrisBlockVector translateOffset() {
            return translating ? new IrisBlockVector(Double.longBitsToDouble(translateX),
                    Double.longBitsToDouble(translateY), Double.longBitsToDouble(translateZ)) : null;
        }
    }

    private record Cells(int[] offsetX, int[] offsetY, int[] offsetZ, int[] layerY, short[] paletteIndexes, long[] canopy,
                         int[] tileBlocks, TileData[] tileValues, int[] sources) {
    }
}
