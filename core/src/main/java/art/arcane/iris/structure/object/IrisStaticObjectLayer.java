package art.arcane.iris.structure.object;

import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.image.LandmarkTransform;
import art.arcane.iris.generation.mantle.ObjectContinuationBundle;
import art.arcane.iris.generation.mantle.ObjectContinuationPersistence;
import art.arcane.iris.world.storage.matter.IrisMatterSupport;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.value.IrisPosition;

import art.arcane.iris.integration.Identifier;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.world.history.GenerationHistoryRuntimeRouter;
import art.arcane.iris.generation.decoration.StandingWater;
import art.arcane.iris.generation.decoration.tree.TreeBlockMaterial;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.iris.world.storage.matter.TileWrapper;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.IrisMatter;
import art.arcane.volmlib.util.matter.MatterMarker;
import art.arcane.volmlib.util.matter.MatterSlice;
import art.arcane.volmlib.util.matter.MatterStructurePOI;
import art.arcane.volmlib.util.stream.ProceduralStream;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Compiles the fixed placements of a dimension once per terrain and writes only the current chunk's cells.
 * Stored Y coordinates are offsets from the dimension floor; configured positions use absolute world Y.
 */
public final class IrisStaticObjectLayer {
    private static final IrisStaticObjectLayer EMPTY = new IrisStaticObjectLayer(List.of());
    private static final List<Class<?>> REPLACED_METADATA = List.of(
            TileWrapper.class, Identifier.class, String.class, TreeBlockMaterial.class,
            MatterMarker.class, MatterStructurePOI.class);

    private final List<Placement> placements;
    private final Map<Long, List<Placement>> placementsByChunk;
    private volatile TransitionLayer transitionLayer;

    private IrisStaticObjectLayer(List<Placement> placements) {
        this.placements = List.copyOf(placements);
        Map<Long, List<Placement>> indexed = new HashMap<>();
        for (Placement placement : placements) {
            for (long chunk : placement.chunks().keySet()) {
                indexed.computeIfAbsent(chunk, key -> new ArrayList<>()).add(placement);
            }
        }
        indexed.replaceAll((chunk, entries) -> List.copyOf(entries));
        this.placementsByChunk = Map.copyOf(indexed);
    }

    /** @param regions the region at world X and Z, asked only for entries that name regions */
    public static IrisStaticObjectLayer compile(IrisDimension dimension, IrisData data, ProceduralStream<IrisRegion> regions) {
        Objects.requireNonNull(dimension.getStaticObjects(), "staticObjects must be a list");
        return compile(dimension, data, dimension.getStaticObjects(), null, regions);
    }

    public static IrisStaticObjectLayer compile(IrisDimension dimension, IrisData data,
                                                List<IrisStaticObject> objects, LandmarkTransform transform) {
        for (IrisStaticObject entry : objects) {
            if (entry != null && entry.getRegions() != null && !entry.getRegions().isEmpty()) {
                throw new IllegalArgumentException("Landmark object '" + entry.getObject() + "' cannot name regions");
            }
        }
        return compile(dimension, data, objects, transform, null);
    }

    private static IrisStaticObjectLayer compile(IrisDimension dimension, IrisData data, List<IrisStaticObject> objects,
                                                 LandmarkTransform transform, ProceduralStream<IrisRegion> regions) {
        if (objects.isEmpty()) {
            return EMPTY;
        }
        List<Placement> placements = new ArrayList<>(objects.size());
        for (int index = 0; index < objects.size(); index++) {
            IrisStaticObject entry = objects.get(index);
            try {
                Objects.requireNonNull(entry, "entry must not be null");
                entry.validate(dimension.getMinHeight(), dimension.getMaxHeight());
                IrisPosition position = entry.getPosition();
                if (!IrisStaticObject.isInRegion(position, entry.getRegions(), regions)) {
                    continue;
                }
                if (entry.evaluateCompat(data, dimension.getLoadKey(), index).excluded()) {
                    // The pack report already names the entry; the rest of the layer compiles as authored.
                    continue;
                }
                IrisObject object = data.getObjectLoader().load(entry.getObject());
                if (object == null) {
                    throw new IllegalArgumentException("Object '" + entry.getObject() + "' could not be loaded");
                }
                double scale = entry.resolveScale(dimension);
                if (scale != 1D) {
                    object = object.scaledAroundOrigin(scale, entry.getScaleInterpolation());
                } else if (entry.isSmartBore()) {
                    object = object.copy();
                }
                Compilation compilation = new Compilation(dimension.getMaxHeight() - dimension.getMinHeight());
                IrisObjectPlacement placement = entry.toPlacement();
                if (transform != null) {
                    position = transform.position(position);
                    placement.setRotation(transform.orientation(entry.getRotation()));
                }
                object.place(position.getX(), position.getY() - dimension.getMinHeight(),
                        position.getZ(), compilation, placement, new RNG(entry.getSeed()), data);
                placements.add(compilation.freeze(new ObjectContinuationBundle.PlacementKey(
                        ObjectContinuationBundle.Kind.STATIC, position.getX() >> 4, position.getZ() >> 4, index)));
            } catch (RuntimeException failure) {
                throw new IllegalArgumentException("Invalid staticObjects[" + index + "] in dimension '"
                        + dimension.getLoadKey() + "': " + failure.getMessage(), failure);
            }
        }
        return of(placements);
    }

    private static IrisStaticObjectLayer of(List<Placement> placements) {
        return placements.isEmpty() ? EMPTY : new IrisStaticObjectLayer(placements);
    }

    public void requireWithin(int radius) {
        for (Placement placement : placements) {
            Footprint bounds = placement.footprint();
            if (bounds != null && (bounds.minimumX() < -radius || bounds.maximumX() > radius
                    || bounds.minimumZ() < -radius || bounds.maximumZ() > radius)) {
                throw new IllegalArgumentException("Attached object extends outside the landmark radius " + radius);
            }
        }
    }

    /** A landmark origin is chunk aligned. Share the compiled cells and translate only the index and history. */
    public IrisStaticObjectLayer atLandmark(int chunkX, int chunkZ) {
        if (placements.isEmpty()) {
            return EMPTY;
        }
        List<Placement> moved = new ArrayList<>(placements.size());
        for (Placement placement : placements) {
            Footprint f = placement.footprint();
            if (f == null) {
                continue;
            }
            Footprint bounds = new Footprint(f.minimumX() + chunkX * 16, f.minimumZ() + chunkZ * 16,
                    f.maximumX() + chunkX * 16, f.maximumZ() + chunkZ * 16);
            var key = new ObjectContinuationBundle.PlacementKey(ObjectContinuationBundle.Kind.LANDMARK,
                    chunkX, chunkZ, placement.key().ordinal());
            moved.add(new Placement(key, translate(placement.chunks(), chunkX, chunkZ), bounds));
        }
        return of(moved);
    }

    private static Map<Long, Chunk> translate(Map<Long, Chunk> source, int chunkX, int chunkZ) {
        Map<Long, Chunk> result = new HashMap<>();
        source.forEach((key, chunk) -> result.put(chunkKey((int) (key >> 32) + chunkX, key.intValue() + chunkZ), chunk));
        return Map.copyOf(result);
    }

    public IrisStaticObjectLayer forTransition(Engine engine) {
        if (engine == null || placements.isEmpty()) {
            return this;
        }
        IrisComplex complex = engine.getComplex();
        if (complex.getTransitionGenerationPlan() == null) {
            return this;
        }
        GenerationHistoryRuntimeRouter router = engine instanceof IrisEngine irisEngine
                ? irisEngine.getGenerationHistoryRuntimeRouter().orElse(null) : null;
        boolean cacheable = !(engine instanceof IrisEngine) || router != null;
        TransitionLayer cached = transitionLayer;
        if (cacheable && cached != null && cached.complex() == complex && cached.router() == router) {
            return cached.layer();
        }
        List<Placement> accepted = new ArrayList<>(placements.size());
        for (Placement placement : placements) {
            Footprint footprint = placement.footprint();
            if (footprint == null || complex.allowsNewGenerationFootprint(
                    footprint.minimumX(), footprint.minimumZ(), footprint.maximumX(), footprint.maximumZ())) {
                accepted.add(placement);
            }
        }
        IrisStaticObjectLayer filtered = accepted.size() == placements.size() ? this : of(accepted);
        if (cacheable) {
            transitionLayer = new TransitionLayer(complex, router, filtered);
        }
        return filtered;
    }

    public List<Block> blocks(int chunkX, int chunkZ) {
        List<Placement> present = placementsByChunk.getOrDefault(chunkKey(chunkX, chunkZ), List.of());
        List<Chunk> parts = new ArrayList<>(present.size());
        for (Placement placement : present) {
            parts.add(placement.chunks().get(chunkKey(chunkX, chunkZ)));
        }
        List<Block> blocks = new ArrayList<>();
        for (int part = 0; part < parts.size(); part++) {
            Chunk chunk = parts.get(part);
            List<Chunk> later = parts.subList(part + 1, parts.size());
            for (int index = 0; index < chunk.keys().length; index++) {
                int key = chunk.keys()[index];
                if (later.isEmpty() || later.stream().noneMatch(other -> other.contains(key))) {
                    blocks.add(chunk.block(index));
                }
            }
        }
        return blocks;
    }

    /** Tests world X/Z and internal Y, with the dimension minimum already subtracted. */
    public boolean contains(int x, int y, int z) {
        if (y < 0) {
            return false;
        }
        long chunk = chunkKey(x >> 4, z >> 4);
        int key = Compilation.blockKey(x, y, z);
        for (Placement placement : placementsByChunk.getOrDefault(chunk, List.of())) {
            if (placement.chunks().get(chunk).contains(key)) {
                return true;
            }
        }
        return false;
    }

    public boolean isEmpty() {
        return placementsByChunk.isEmpty();
    }

    public void apply(Engine engine, int x, int z, Hunk<NativeBlockState> output) {
        List<Block> blocks = blocks(x >> 4, z >> 4);
        if (blocks.isEmpty()) {
            return;
        }
        persistContinuations(engine, x >> 4, z >> 4, output.getHeight());
        StandingWater water = new StandingWater(output);
        MantleChunk<Matter> chunk = engine.getMantle().getMantle().useChunk(x >> 4, z >> 4);
        try {
            for (Block block : blocks) {
                Matter section = chunk.getOrCreate(block.y() >> 4);
                for (Class<?> type : REPLACED_METADATA) {
                    MatterSlice<?> slice = section.getSlice(type);
                    if (slice != null) {
                        slice.set(block.x(), block.y() & 15, block.z(), null);
                    }
                }
                NativeBlockState state = block.state();
                if (state.isCustom()) {
                    section.slice(Identifier.class).set(block.x(), block.y() & 15, block.z(),
                            Identifier.fromString(state.deferredPlacementKey()));
                    engine.getMantle().getMantle().flag(x >> 4, z >> 4, MantleFlag.CUSTOM_ACTIVE, true);
                }
                if (block.tile() != null) {
                    section.slice(TileWrapper.class).set(block.x(), block.y() & 15, block.z(),
                            new TileWrapper(block.tile().clone()));
                }
                for (Object value : block.data()) {
                    section.slice(section.getClass(value)).set(block.x(), block.y() & 15, block.z(), value);
                }
                water.set(block.x(), block.y(), block.z(), state.placementBaseState());
            }
            water.settle();
        } finally {
            chunk.release();
        }
    }

    private void persistContinuations(Engine engine, int chunkX, int chunkZ, int height) {
        for (Placement placement : placementsByChunk.getOrDefault(chunkKey(chunkX, chunkZ), List.of())) {
            if (placement.chunks().size() < 2) {
                continue;
            }
            Map<ObjectContinuationBundle.ChunkPosition, Supplier<Matter>> fragments = new HashMap<>();
            for (Map.Entry<Long, Chunk> destination : placement.chunks().entrySet()) {
                long key = destination.getKey();
                fragments.put(new ObjectContinuationBundle.ChunkPosition((int) (key >> 32), (int) key),
                        () -> continuationPayload(destination.getValue(), height));
            }
            Footprint footprint = placement.footprint();
            ObjectContinuationPersistence.persist(engine.getMantle().getMantle(), placement.key(),
                    new ObjectContinuationBundle.Bounds(footprint.minimumX(), footprint.minimumZ(),
                            footprint.maximumX(), footprint.maximumZ()), fragments);
        }
    }

    private static Matter continuationPayload(Chunk chunk, int height) {
        IrisMatterSupport.ensureRegistered();
        Matter payload = new IrisMatter(16, height, 16);
        for (int index = 0; index < chunk.keys().length; index++) {
            Block block = chunk.block(index);
            ObjectContinuationPersistence.put(payload, block.x(), block.y(), block.z(), block.state());
            if (block.tile() != null) {
                ObjectContinuationPersistence.put(payload, block.x(), block.y(), block.z(), block.tile().clone());
            }
            for (Object value : block.data()) {
                ObjectContinuationPersistence.put(payload, block.x(), block.y(), block.z(), value);
            }
        }
        return payload;
    }

    private static long chunkKey(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    /** @param data the spawn marker and the loot of the block, for when its chunk loads */
    public record Block(int x, int y, int z, NativeBlockState state, TileData tile, List<Object> data) {
    }

    /**
     * The blocks of one placement in one chunk.
     *
     * @param keys   packed positions in ascending order
     * @param states for each position its index into the palette
     * @param extras tiles and data by position, only where a block has some
     */
    private record Chunk(int[] keys, char[] states, NativeBlockState[] palette, Map<Integer, Block> extras) {
        private static Chunk of(Map<Integer, Block> blocks) {
            int[] keys = blocks.keySet().stream().mapToInt(Integer::intValue).sorted().toArray();
            char[] states = new char[keys.length];
            Map<NativeBlockState, Integer> palette = new LinkedHashMap<>();
            Map<Integer, Block> extras = new HashMap<>();
            for (int index = 0; index < keys.length; index++) {
                Block block = blocks.get(keys[index]);
                Integer known = palette.putIfAbsent(block.state(), palette.size());
                states[index] = (char) (known == null ? palette.size() - 1 : known);
                if (block.tile() != null || !block.data().isEmpty()) {
                    extras.put(keys[index], block);
                }
            }
            return new Chunk(keys, states, palette.keySet().toArray(NativeBlockState[]::new), Map.copyOf(extras));
        }

        private boolean contains(int key) {
            return Arrays.binarySearch(keys, key) >= 0;
        }

        private Block block(int index) {
            int key = keys[index];
            Block extra = extras.get(key);
            return extra != null ? extra : new Block(key & 15, key >> 8, key >> 4 & 15, palette[states[index]], null, List.of());
        }
    }

    private record Footprint(int minimumX, int minimumZ, int maximumX, int maximumZ) {
    }

    private record Placement(ObjectContinuationBundle.PlacementKey key, Map<Long, Chunk> chunks, Footprint footprint) {
    }

    private record TransitionLayer(IrisComplex complex, GenerationHistoryRuntimeRouter router, IrisStaticObjectLayer layer) {
    }

    private static final class Compilation implements IObjectPlacer {
        private final int height;
        private final Map<Long, Map<Integer, Block>> chunks = new HashMap<>();
        private int minimumX = Integer.MAX_VALUE;
        private int minimumZ = Integer.MAX_VALUE;
        private int maximumX = Integer.MIN_VALUE;
        private int maximumZ = Integer.MIN_VALUE;

        private Compilation(int height) {
            this.height = height;
        }

        private Placement freeze(ObjectContinuationBundle.PlacementKey key) {
            Map<Long, Chunk> frozen = new HashMap<>(chunks.size());
            chunks.forEach((chunk, blocks) -> frozen.put(chunk, Chunk.of(blocks)));
            return new Placement(key, Map.copyOf(frozen), chunks.isEmpty() ? null
                    : new Footprint(minimumX, minimumZ, maximumX, maximumZ));
        }

        @Override
        public void set(int x, int y, int z, NativeBlockState state) {
            if (y < 0 || y >= height) {
                throw new IllegalArgumentException("Transformed object extends outside the dimension height");
            }
            if (Math.max(Math.abs((long) x), Math.abs((long) z)) > IrisStaticObject.MAXIMUM_HORIZONTAL_POSITION) {
                throw new IllegalArgumentException("Transformed object extends outside the world coordinate limits");
            }
            Objects.requireNonNull(state, "Object block must not be null");
            if (state.isCustom() && (state.deferredPlacementKey() == null || state.placementBaseState() == null)) {
                throw new IllegalArgumentException("Custom object block has no placement data: " + state.key());
            }
            minimumX = Math.min(minimumX, x);
            minimumZ = Math.min(minimumZ, z);
            maximumX = Math.max(maximumX, x);
            maximumZ = Math.max(maximumZ, z);
            Map<Integer, Block> chunk = chunks.computeIfAbsent(chunkKey(x >> 4, z >> 4), key -> new HashMap<>());
            chunk.put(blockKey(x, y, z), new Block(x & 15, y, z & 15, state, null, List.of()));
        }

        @Override
        public NativeBlockState waterlogged(int x, int y, int z, NativeBlockState state) {
            return state;
        }

        @Override
        public NativeBlockState getTerrain(int x, int y, int z) {
            return null;
        }

        @Override
        public NativeBlockState get(int x, int y, int z) {
            Block block = block(x, y, z);
            return block == null ? IrisObject.States.air() : block.state();
        }

        @Override
        public void setTile(int x, int y, int z, TileData tile) {
            Block block = block(x, y, z);
            if (block != null) {
                chunks.get(chunkKey(x >> 4, z >> 4)).put(blockKey(x, y, z),
                        new Block(block.x(), block.y(), block.z(), block.state(), tile.clone(), block.data()));
            }
        }

        @Override
        public int getHighest(int x, int z, IrisData data) {
            throw new IllegalStateException("Static objects cannot sample terrain");
        }

        @Override
        public int getHighest(int x, int z, IrisData data, boolean ignoreFluid) {
            return getHighest(x, z, data);
        }

        @Override
        public boolean isPreventingDecay() {
            return false;
        }

        @Override
        public boolean isCarved(int x, int y, int z) {
            return false;
        }

        @Override
        public boolean isSolid(int x, int y, int z) {
            return get(x, y, z).isSolid();
        }

        @Override
        public boolean isUnderwater(int x, int z) {
            return false;
        }

        @Override
        public int getFluidHeight() {
            return 0;
        }

        @Override
        public boolean isDebugSmartBore() {
            return false;
        }

        @Override
        public <T> void setData(int x, int y, int z, T data) {
            Block block = block(x, y, z);
            if (block != null) {
                List<Object> values = new ArrayList<>(block.data());
                values.removeIf(value -> value.getClass() == data.getClass());
                values.add(data);
                chunks.get(chunkKey(x >> 4, z >> 4)).put(blockKey(x, y, z),
                        new Block(block.x(), block.y(), block.z(), block.state(), block.tile(), List.copyOf(values)));
            }
        }

        @Override
        public <T> T getData(int x, int y, int z, Class<T> type) {
            Block block = block(x, y, z);
            return block == null ? null : block.data().stream().filter(type::isInstance).map(type::cast).findFirst().orElse(null);
        }

        @Override
        public Engine getEngine() {
            return null;
        }

        private Block block(int x, int y, int z) {
            Map<Integer, Block> chunk = chunks.get(chunkKey(x >> 4, z >> 4));
            return chunk == null ? null : chunk.get(blockKey(x, y, z));
        }

        private static int blockKey(int x, int y, int z) {
            return (y << 8) | ((z & 15) << 4) | (x & 15);
        }
    }
}
