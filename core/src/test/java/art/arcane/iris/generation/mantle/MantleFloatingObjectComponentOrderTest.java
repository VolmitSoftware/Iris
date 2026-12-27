package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.biome.FloatingIslandBoundarySampler;
import art.arcane.iris.generation.biome.FloatingIslandSample;
import art.arcane.iris.generation.biome.FloatingIslandSamples;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.pack.validation.PackCompatReport;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.testsupport.MantleChunks;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.mantle.flag.MantleFlag;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class MantleFloatingObjectComponentOrderTest {
    private static final int BASE_Y = 100;
    private static final int THICKNESS = 10;
    private static final String TREE = "test/tree";

    @Rule
    public final PlatformBinding platform = PlatformBinding.mockPlatform();

    @Test
    public void overlappingObjectsOfTwoChunksDoNotDependOnTheOrder() {
        Fixture forward = new Fixture(32);
        forward.generate(0, 1);
        Fixture backward = new Fixture(32);
        backward.generate(1, 0);

        Map<String, String> placed = forward.blocks();
        assertTrue("both chunks place objects", owners(placed, 0).stream().anyMatch(owners(placed, 1)::contains));
        assertEquals(placed, backward.blocks());
    }

    @Test
    public void aChunkWithoutIslandsGetsTheObjectsOfItsNeighbour() {
        Fixture both = new Fixture(16);
        both.generate(0, 1);
        Map<String, String> expected = both.blocks();
        assertFalse("an object hangs over the border", owners(expected, 1).isEmpty());

        Fixture alone = new Fixture(16);
        assertEquals(ChunkArea.around(1, 0, 0), alone.component.getBusyArea(ChunkArea.around(1, 0, 0), alone.complex));
        assertNull(alone.component.getBusyArea(ChunkArea.around(3, 0, 0), alone.complex));
        alone.generate(1);

        assertEquals(chunk(expected, 1), alone.blocks());
    }

    @Test
    public void chunksWithoutIslandsAreNotSearchedForPlaces() {
        Fixture fixture = new Fixture(16);
        fixture.generate(1);

        assertFalse(fixture.sampled.isEmpty());
        assertTrue(fixture.sampled.toString(), fixture.sampled.stream().allMatch(chunk -> Math.abs(chunk) <= 1));
    }

    @Test
    public void aNeighbourStillToComeKeepsTheRestOfTheObjects() {
        Fixture fixture = new Fixture(32);
        fixture.generate(0);

        List<ObjectContinuationBundle.PlacementKey> kept = fixture.kept(1);
        assertFalse(kept.isEmpty());
        for (ObjectContinuationBundle.PlacementKey key : kept) {
            assertEquals(ObjectContinuationBundle.Kind.FLOATING, key.kind());
        }
        assertTrue(fixture.kept(0).isEmpty());

        fixture.generate(0);
        assertEquals(kept, fixture.kept(1));

        fixture.chunks.mantle().getChunk(0, 0).flag(MantleFlag.REAL, true);
        fixture.generate(1);
        assertTrue(fixture.kept(0).isEmpty());
    }

    private static Map<String, String> chunk(Map<String, String> blocks, int chunkX) {
        return new TreeMap<>(blocks.entrySet().stream().filter(entry -> chunkX == Integer.parseInt(entry.getKey().split(",")[0]) >> 4)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
    }

    /** The markers in a chunk; each names the object it belongs to. */
    private static Set<String> owners(Map<String, String> blocks, int chunkX) {
        return chunk(blocks, chunkX).values().stream().map(value -> value.split(" ")[1]).collect(Collectors.toSet());
    }

    private static final class Fixture {
        private final MantleChunks chunks = new MantleChunks(256);
        private final EngineMantle engineMantle = mock(EngineMantle.class);
        private final IrisComplex complex = mock(IrisComplex.class);
        private final ChunkContext context = mock(ChunkContext.class);
        private final IrisBiome islands;
        private final FloatingIslandBoundarySampler boundary;
        private final FloatingIslandSample sample;
        private final int islandEnd;
        /** The chunks along x a parent biome was asked for in. */
        private final Set<Integer> sampled = new TreeSet<>();
        private final MantleFloatingObjectComponent component;

        /** Islands from x 0 up to the given one, without it. */
        @SuppressWarnings("unchecked")
        private Fixture(int islandEnd) {
            this.islandEnd = islandEnd;
            IrisObjectPlacement placement = new IrisObjectPlacement().setPlace(new KList<>(TREE)).setDensity(60).setChance(1D);
            IrisFloatingChildBiomes entry = new IrisFloatingChildBiomes().setBiome("").setExtraObjects(new KList<>(placement));
            islands = new IrisBiome().setFloatingChildBiomes(new KList<>(entry));
            IrisBiome sea = new IrisBiome();
            boolean[] mask = new boolean[THICKNESS];
            Arrays.fill(mask, true);
            sample = FloatingIslandSamples.of(entry, BASE_Y, mask);

            IrisData data = MockPackData.create();
            ResourceLoader<IrisObject> objects = mock(ResourceLoader.class);
            IrisObject tree = tree();
            when(objects.load(TREE)).thenReturn(tree);
            when(data.getObjectLoader()).thenReturn(objects);
            when(data.getCompatReport()).thenReturn(mock(PackCompatReport.class));
            IrisDimension dimension = mock(IrisDimension.class);
            when(dimension.getReachableBiomes(any())).thenReturn(new KList<>(islands));
            when(dimension.getAllObjectScaleFactor()).thenReturn(1D);

            ProceduralStream<IrisBiome> biomes = mock(ProceduralStream.class);
            when(biomes.get(anyDouble(), anyDouble())).thenAnswer(call -> biome(((Number) call.getArgument(0)).intValue(),
                    ((Number) call.getArgument(1)).intValue(), sea));
            when(complex.getTrueBiomeStream()).thenReturn(biomes);
            when(complex.hasFloatingIslands(anyInt(), anyInt())).thenAnswer(call ->
                    biome(call.<Integer>getArgument(0) << 4, call.<Integer>getArgument(1) << 4, sea) == islands);
            when(complex.getData()).thenReturn(data);
            when(complex.allowsNewGenerationChunk(anyInt(), anyInt())).thenReturn(true);
            when(complex.allowsNewGenerationFootprint(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(true);
            when(complex.allowsNewDiscreteContentAt(anyInt(), anyInt())).thenReturn(true);
            when(complex.getWaterRoleStream()).thenReturn(ProceduralStream.of((x, z) -> WaterRole.NONE,
                    Interpolated.of(value -> 0D, value -> WaterRole.NONE)));

            Engine engine = mock(Engine.class);
            Mantle<Matter> mantle = chunks.mantle();
            when(engine.getDimension()).thenReturn(dimension);
            when(engine.getComplex()).thenReturn(complex);
            when(engine.getHeight()).thenReturn(256);
            when(engine.getSeedManager()).thenReturn(mock(SeedManager.class));
            when(engine.getMantle()).thenReturn(engineMantle);
            when(engine.getData()).thenReturn(data);
            when(engine.getPackRuntime()).thenReturn(PackRuntime.forEngine(engine, data));
            when(engineMantle.getEngine()).thenReturn(engine);
            when(engineMantle.getData()).thenReturn(data);
            when(engineMantle.getComplex()).thenReturn(complex);
            when(engineMantle.getMantle()).thenReturn(mantle);

            boundary = new FloatingIslandBoundarySampler((x, z) -> {
                sampled.add(x >> 4);
                return biome(x, z, sea);
            });
            when(context.getComplex()).thenReturn(complex);
            when(context.getFloatingIslandBoundarySampler()).thenReturn(boundary);
            component = new MantleFloatingObjectComponent(engineMantle);
        }

        private IrisBiome biome(int x, int z, IrisBiome sea) {
            return x >= 0 && x < islandEnd && z >= 0 && z < 16 ? islands : sea;
        }

        private void generate(int... chunkXs) {
            try (MockedStatic<FloatingIslandSample> sampling = mockStatic(FloatingIslandSample.class)) {
                sampling.when(() -> FloatingIslandSample.sample(eq(islands), anyInt(), anyInt(), anyInt(), anyLong(),
                        any(PackRuntime.class), eq(boundary))).thenReturn(sample);
                for (int chunkX : chunkXs) {
                    try (MantleWriter writer = new MantleWriter(engineMantle, chunks.mantle(), chunkX, 0, 3, false)) {
                        writer.withComponentPriority(component.getPriority(), () -> component.generateLayer(writer, chunkX, 0, context));
                    }
                }
            }
        }

        private Map<String, String> blocks() {
            Map<String, String> blocks = new TreeMap<>();
            for (int x = -16; x < 48; x++) {
                for (int z = -16; z < 32; z++) {
                    for (int y = BASE_Y; y < BASE_Y + 32; y++) {
                        NativeBlockState state = chunks.at(x, y, z, NativeBlockState.class);
                        if (state != null) {
                            blocks.put(x + "," + y + "," + z, state.key() + " " + chunks.at(x, y, z, String.class));
                        }
                    }
                }
            }
            return blocks;
        }

        private List<ObjectContinuationBundle.PlacementKey> kept(int chunkX) {
            ObjectContinuationBundle bundle = chunks.at(chunkX << 4, 0, 0, ObjectContinuationBundle.class);
            return bundle == null ? List.of() : bundle.fragments().stream().map(ObjectContinuationBundle.Fragment::key).toList();
        }

        /** A trunk under leaves that reach two blocks past it. */
        private static IrisObject tree() {
            IrisObject object = new IrisObject(5, 3, 5);
            object.setLoadKey(TREE);
            NativeBlockState log = state("minecraft:oak_log", true);
            NativeBlockState leaves = state("minecraft:oak_leaves", false);
            object.setUnsigned(2, 0, 2, log);
            object.setUnsigned(2, 1, 2, log);
            for (int x = 0; x < 5; x++) {
                for (int z = 0; z < 5; z++) {
                    object.setUnsigned(x, 2, z, leaves);
                }
            }
            return object;
        }

        private static NativeBlockState state(String key, boolean solid) {
            NativeBlockState state = mock(NativeBlockState.class);
            when(state.key()).thenReturn(key);
            when(state.materialKey()).thenReturn(key);
            when(state.isSolid()).thenReturn(solid);
            return state;
        }
    }
}
