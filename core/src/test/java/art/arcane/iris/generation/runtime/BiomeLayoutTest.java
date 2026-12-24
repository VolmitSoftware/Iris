package art.arcane.iris.generation.runtime;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisBiomeEntry;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseRuntime;
import art.arcane.iris.generation.terrain.InferredType;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.generation.terrain.TerrainFiles;
import art.arcane.iris.pack.value.Weighted;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.Set;

import static art.arcane.iris.testsupport.PackCompatFixtures.biome;
import static art.arcane.iris.testsupport.PackCompatFixtures.region;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class BiomeLayoutTest {
    private static final int NOISE_STEPS = 1000;

    private final TerrainFiles files = mock(TerrainFiles.class);
    private final BiomePickFields pickNoise = mock(BiomePickFields.class);
    private final double[] noise = new double[1];

    @Before
    public void setUp() {
        when(pickNoise.get(any(IrisRegion.class), any(InferredType.class))).thenReturn(ProceduralStream.ofDouble((x, z) -> noise[0]));
        when(files.children(any(IrisBiome.class))).thenReturn(new KList<>());
        when(files.biomes(any(IrisRegion.class), any(InferredType.class))).thenReturn(new KList<>());
    }

    @Test
    public void parentSelectionStopsAfterOneIdenticalNoiseSample() {
        CountingBiome parent = new CountingBiome();
        select(parent, parent);

        assertSame(parent, layout().implode(parent, -17.25D, 8.5D));
        assertEquals(1, parent.noise.calls);
    }

    @Test
    public void cyclicChildrenRetainDepthLimit() {
        CountingBiome first = new CountingBiome();
        CountingBiome second = new CountingBiome();
        select(first, second);
        select(second, first);

        assertSame(first, layout().implode(first, -17.25D, 8.5D));
        assertEquals(2, first.noise.calls);
        assertEquals(2, second.noise.calls);
        assertSame(second, layout().child(first, -17.25D, 8.5D));
    }

    @Test
    public void leavesDoNotSelectChildren() {
        CountingBiome leaf = new CountingBiome();
        leaf.getChildren().clear();

        assertSame(leaf, layout().implode(leaf, -17.25D, 8.5D));
        assertEquals(0, leaf.noise.calls);
    }

    @Test
    public void expressionsRetainRepeatedEvaluationIncludingFractureLayers() {
        for (int fractureDepth = 0; fractureDepth < 3; fractureDepth++) {
            CountingBiome parent = new CountingBiome();
            IrisGeneratorStyle style = parent.getChildStyle();
            for (int level = 0; level < fractureDepth; level++) {
                IrisGeneratorStyle fracture = new IrisGeneratorStyle();
                style.setFracture(fracture);
                style = fracture;
            }
            style.setExpression("contextual-expression");
            select(parent, parent);

            assertSame(parent, layout().implode(parent, -17.25D, 8.5D));
            assertEquals(4, parent.noise.calls);
        }
    }

    @Test
    public void reachesEveryDescendantOnceEvenInACycle() {
        IrisBiome root = biome("root");
        IrisBiome child = biome("child");
        IrisBiome grandchild = biome("grandchild");
        when(files.children(same(root))).thenReturn(new KList<>(child));
        when(files.children(same(child))).thenReturn(new KList<>(grandchild, root));

        Set<IrisBiome> reached = layout().reachable(List.of(root));

        assertEquals(3, reached.size());
        assertTrue(reached.containsAll(List.of(root, child, grandchild)));
    }

    @Test
    public void weightedBiomesSplitTheNoiseByWeight() {
        IrisBiome wide = biome("wide");
        IrisBiome narrow = biome("narrow");
        IrisRegion lands = region("lands").setLandBiomes(new KList<>(new IrisBiomeEntry("wide", 2, true), IrisBiomeEntry.plain("narrow")));
        when(files.weightedBiomes(same(lands), eq(InferredType.LAND))).thenReturn(new KList<>(new Weighted<>(wide, 2), new Weighted<>(narrow, 1)));
        ProceduralStream<IrisBiome> selected = layout(lands).regions().stream(lands, InferredType.LAND);

        noise[0] = 0.6D;
        assertSame(wide, selected.get(0D, 0D));
        noise[0] = 0.7D;
        assertSame(narrow, selected.get(0D, 0D));
    }

    @Test
    public void biomeListsWithoutObjectsSplitTheNoiseByRarity() {
        IrisBiome first = biome("first").setRarity(4);
        IrisBiome second = biome("second").setRarity(1);
        IrisBiome third = biome("third").setRarity(3);
        IrisRegion lands = region("lands").setLandBiomes(IrisBiomeEntry.plainList("first", "second", "third"));
        when(files.biomes(same(lands), eq(InferredType.LAND))).thenReturn(new KList<>(first, second, third));
        ProceduralStream<IrisBiome> selected = layout(lands).regions().stream(lands, InferredType.LAND);
        ProceduralStream<IrisBiome> rarity = ProceduralStream.ofDouble((x, z) -> noise[0]).selectRarity(new KList<>(first, second, third));

        for (int step = -50; step <= NOISE_STEPS + 50; step++) {
            noise[0] = step / (double) NOISE_STEPS;
            assertSame("noise " + noise[0], rarity.get(1D, 2D), selected.get(1D, 2D));
        }
    }

    @Test
    public void emptyListsLeaveSeaAndShoreToTheColumnButNotLandOrCaves() {
        IrisBiome only = biome("only");
        IrisRegion lands = region("lands").setLandBiomes(IrisBiomeEntry.plainList("only"));
        when(files.biomes(same(lands), eq(InferredType.LAND))).thenReturn(new KList<>(only));
        RegionBiomes regions = layout(lands).regions();

        assertSame(only, regions.stream(lands, InferredType.LAND).get(0D, 0D));
        assertNull(regions.stream(lands, InferredType.SEA).get(0D, 0D));
        assertNull(regions.stream(lands, InferredType.SHORE).get(0D, 0D));
        assertSame(InferredType.CAVE, regions.stream(lands, InferredType.CAVE).get(0D, 0D).getInferredType());
        IrisRegion bare = region("bare").setLandBiomes(new KList<>(new IrisBiomeEntry("unavailable", 5, true)));
        when(files.weightedBiomes(same(bare), eq(InferredType.LAND))).thenReturn(new KList<>());
        assertThrows(IllegalStateException.class, () -> layout(bare));
    }

    private BiomeLayout layout(IrisRegion... regions) {
        return new BiomeLayout(new BiomeLayout.Source(files, PackRuntime.standalone(null), new RNG(7331L), pickNoise),
                List.of(regions), List.of(InferredType.values()));
    }

    private void select(IrisBiome parent, IrisBiome selected) {
        when(files.weightedChildren(same(parent))).thenReturn(new KList<>(new Weighted<>(selected, 1)));
    }

    private static final class CountingBiome extends IrisBiome {
        private final CountingNoise noise = new CountingNoise();

        private CountingBiome() {
            setChildren(new KList<>(new IrisBiomeEntry("child", 1, true)));
            setInferredType(InferredType.LAND);
        }

        @Override
        public CNG createChildrenGenerator(RNG parentSeedSource, NoiseRuntime runtime) {
            return noise;
        }
    }

    private static final class CountingNoise extends CNG {
        private int calls;

        private CountingNoise() {
            super(new RNG(7331L));
        }

        @Override
        public double noiseFast2D(double x, double z) {
            calls++;
            return 0D;
        }
    }
}
