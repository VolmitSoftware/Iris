package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.IrisCaveFieldModule;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.IrisStyledRange;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineMetrics;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.iris.world.IrisWorld;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;
import art.arcane.volmlib.util.matter.slices.CavernMatter;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

public class IrisCaveCarver3DScratchEquivalenceTest {
    private static final int WORLD_HEIGHT = 128;
    private static final long[] SEEDS = {-54_777_863_784_492_918L, 7_340_119_802_557L, 1_234_567_890_123L};
    private static final int[][] CHUNKS = {{0, 0}, {-17, 19}, {9, -7}};
    private static final long[] EXPECTED_SERIAL = {
            -8474748408818788618L, -7104374161895136455L, -4313727451360537882L, 1541989407924297026L,
            4251739574248082192L, -738448130735760089L, -8780964110830130L, -1488627084892729032L,
            -1725673977941295044L, -5743031925120340144L, 278269463003660589L, 1925770143663808569L,
            1220560320524951008L, -7982271117610778236L, 4065821212300152939L, -8024947372452292225L,
            6593728062520179722L, 1190097047060987103L, -738448130735760089L, 4251739574248082192L,
            1541989407924297026L, -4313727451360537882L, -7104374161895136455L, -8474748408818788618L,
            2671581827578672067L, 3472421798968080461L, -1597262266540676579L, -9152696714037936846L,
            -3522309701084243157L, -1572230475601193061L, 3988425774895559754L, -559753216539323334L,
            -6546896874690610199L, 6191764989762975904L, -9189142992594083740L, -6991694130202794019L,
            4242620540313128718L, -3347525974661808383L, 4126292952691947L, 8111665818707889063L,
            -7874556347171364526L, 3680515237587929242L, -1572230475601193061L, -3522309701084243157L,
            -9152696714037936846L, -1597262266540676579L, 3472421798968080461L, 2671581827578672067L,
            4417675038914748431L, 4572367527782020080L, -811403717593963675L, 4358853462186640039L,
            7203649485940349431L, 5214198174208554687L, 5024144103517738357L, 4327052453086583287L,
            1786928618240459795L, -636365542313018951L, 2910299882983084357L, 8108137526614498058L,
            975003776154286158L, 8679092948767832386L, 4719025798482793519L, 1576306090636906370L,
            309292556509199943L, 5158953469412174073L, 5214198174208554687L, 7203649485940349431L,
            4358853462186640039L, -811403717593963675L, 4572367527782020080L, 4417675038914748431L
    };
    private static final long[] EXPECTED_PARALLEL = {
            -7215061187533776762L, -7104374161895136455L, -2065401386467620768L, 1356789571810222702L,
            4251739574248082192L, 2358287918288262847L, -3326241030173317568L, -1488627084892729032L,
            3754992199968776786L, 3661046532100641572L, 278269463003660589L, 3628208626118182815L,
            326093183593654758L, -7982271117610778236L, -6489065339958005749L, 668455474541300185L,
            6593728062520179722L, 2462729708675961923L, 2358287918288262847L, 4251739574248082192L,
            1356789571810222702L, -2065401386467620768L, -7104374161895136455L, -7215061187533776762L,
            -8767915774234080408L, 3472421798968080461L, 6349080503103255766L, 8648148887477347625L,
            -3522309701084243157L, -2097398261327861549L, -8953352730968627337L, -559753216539323334L,
            -2832742528780922243L, 1872776561026554850L, -9189142992594083740L, -3551383352443411190L,
            -5634486269528244529L, -3347525974661808383L, -3224090954310393193L, 1174304055714462643L,
            -7874556347171364526L, 2739060296696291696L, -2097398261327861549L, -3522309701084243157L,
            8648148887477347625L, 6349080503103255766L, 3472421798968080461L, -8767915774234080408L,
            -6887174135582525358L, 4572367527782020080L, 8236072070023314724L, 6626966313539126717L,
            7203649485940349431L, -6481121489741952229L, 4858126338172940683L, 4327052453086583287L,
            6825354975269756706L, -6766163336730168231L, 2910299882983084357L, 7741374193946905630L,
            -4925777458398344353L, 8679092948767832386L, 2317437842392820847L, 234060293466505616L,
            309292556509199943L, -8499505875836191422L, -6481121489741952229L, 7203649485940349431L,
            6626966313539126717L, 8236072070023314724L, 4572367527782020080L, -6887174135582525358L
    };

    @Test
    public void sequentialCarversAcrossSeedsAndChunksMatchRecordedOutput() {
        assertFingerprints(EXPECTED_SERIAL, carveAll(false));
    }

    @Test
    public void parallelDensityCarvesMatchRecordedOutput() throws Exception {
        try (ForkJoinPool pool = new ForkJoinPool(4)) {
            long[] actual = pool.submit(() -> carveAll(true)).get(120, TimeUnit.SECONDS);
            assertFingerprints(EXPECTED_PARALLEL, actual);
        }
    }

    @Test
    public void aCaveBiomePaintsEveryCarvedCellWithoutMovingOne() {
        Engine engine = createEngine(SEEDS[0], 1);
        IrisCaveProfile painted = profiles().getFirst();
        painted.setBiome("carving/ice");
        Capture plainCells = new Capture();
        Capture paintedCells = new Capture();

        new IrisCaveCarver3D(engine, profiles().getFirst()).carve(plainCells.writer, 0, 0, fullWeights(), 0D, 0D, null, filledHeights(110));
        new IrisCaveCarver3D(engine, painted).carve(paintedCells.writer, 0, 0, fullWeights(), 0D, 0D, null, filledHeights(110));

        assertEquals(plainCells.cells, paintedCells.cells);
        assertEquals(Set.of(""), plainCells.biomes);
        assertEquals(Set.of("carving/ice"), paintedCells.biomes);
    }

    private static void assertFingerprints(long[] expected, long[] actual) {
        assertEquals(Arrays.toString(expected), Arrays.toString(actual));
    }

    private static long[] carveAll(boolean verticalSampling) {
        List<Long> fingerprints = new ArrayList<>();
        for (long seed : SEEDS) {
            Engine engine = createEngine(seed, verticalSampling ? 4 : 1);
            List<IrisCaveCarver3D> carvers = new ArrayList<>();
            for (IrisCaveProfile profile : profiles()) {
                carvers.add(new IrisCaveCarver3D(engine, profile));
            }
            for (int[] chunk : CHUNKS) {
                for (IrisCaveCarver3D carver : carvers) {
                    fingerprints.add(carve(carver, chunk[0], chunk[1]));
                }
            }
            for (int index = carvers.size() - 1; index >= 0; index--) {
                fingerprints.add(carve(carvers.get(index), CHUNKS[0][0], CHUNKS[0][1]));
            }
        }
        long[] result = new long[fingerprints.size()];
        for (int index = 0; index < result.length; index++) {
            result[index] = fingerprints.get(index);
        }
        return result;
    }

    static long carve(IrisCaveCarver3D carver, int chunkX, int chunkZ) {
        Capture capture = new Capture();
        int carved = carver.carve(capture.writer, chunkX, chunkZ, fullWeights(), 0D, 0D, null, filledHeights(110));
        long hash = 1469598103934665603L ^ carved;
        for (Map.Entry<Integer, Byte> cell : capture.cells.entrySet()) {
            hash = (hash ^ cell.getKey()) * 1099511628211L;
            hash = (hash ^ cell.getValue()) * 1099511628211L;
        }
        return hash ^ ((long) capture.cells.size() << 40);
    }

    static List<IrisCaveProfile> profiles() {
        return List.of(
                profile(true, true).setAdaptiveSampling(true),
                profile(true, true).setAdaptiveSampling(false),
                profile(false, false).setAdaptiveSampling(true),
                profile(false, true).setSampleStep(2),
                profile(true, false).setSampleStep(4),
                profile(true, true).setDensityThreshold(new IrisStyledRange(0.6D, 1.2D,
                        new IrisGeneratorStyle(NoiseStyle.SIMPLEX).zoomed(0.5D)))
        );
    }

    private static IrisCaveProfile profile(boolean warp, boolean modules) {
        IrisCaveProfile profile = new IrisCaveProfile();
        profile.setEnabled(true);
        profile.setVerticalRange(new IrisRange(0D, 120D));
        profile.setVerticalEdgeFade(14);
        profile.setVerticalEdgeFadeStrength(0.21D);
        profile.setBaseDensityStyle(new IrisGeneratorStyle(NoiseStyle.SIMPLEX).zoomed(0.109375D));
        profile.setDetailDensityStyle(new IrisGeneratorStyle(NoiseStyle.SIMPLEX).zoomed(0.265625D));
        profile.setWarpStyle(new IrisGeneratorStyle(NoiseStyle.SIMPLEX).zoomed(0.1875D));
        profile.setSurfaceBreakStyle(new IrisGeneratorStyle(NoiseStyle.SIMPLEX).zoomed(0.140625D));
        profile.setBaseWeight(1D);
        profile.setDetailWeight(0.48D);
        profile.setWarpStrength(warp ? 0.37D : 0D);
        profile.setDensityThreshold(new IrisStyledRange(1D, 1D, new IrisGeneratorStyle(NoiseStyle.FLAT)));
        profile.setThresholdBias(0D);
        profile.setSampleStep(1);
        profile.setSurfaceClearance(5);
        profile.setAllowSurfaceBreak(true);
        profile.setSurfaceBreakNoiseThreshold(0.16D);
        profile.setSurfaceBreakDepth(12);
        profile.setSurfaceBreakThresholdBoost(0.17D);
        profile.setAllowFluid(true);
        profile.setFluidMinDepthBelowSurface(8);
        profile.setFluidRequiresFloor(false);
        profile.setAllowLava(true);
        KList<IrisCaveFieldModule> caveModules = new KList<>();
        if (modules) {
            caveModules.add(new IrisCaveFieldModule(new IrisGeneratorStyle(NoiseStyle.SIMPLEX).zoomed(0.171875D),
                    0.23D, 0.04D, new IrisRange(0D, 72D), false));
            caveModules.add(new IrisCaveFieldModule(new IrisGeneratorStyle(NoiseStyle.SIMPLEX).zoomed(0.296875D),
                    0.17D, -0.06D, new IrisRange(24D, 120D), true));
        }
        profile.setModules(caveModules);
        return profile;
    }

    static Engine createEngine(long seed, int densitySamplingStep) {
        Engine engine = mock(Engine.class, withSettings().stubOnly());
        IrisData data = mock(IrisData.class, withSettings().stubOnly());
        IrisDimension dimension = mock(IrisDimension.class, withSettings().stubOnly());
        SeedManager seedManager = mock(SeedManager.class, withSettings().stubOnly());
        doReturn(data).when(engine).getData();
        doReturn(PackRuntime.forEngine(engine, data)).when(engine).getPackRuntime();
        doReturn(dimension).when(engine).getDimension();
        doReturn(seedManager).when(engine).getSeedManager();
        doReturn(seed).when(seedManager).getCarve();
        doReturn(new EngineMetrics(16)).when(engine).getMetrics();
        doReturn(IrisWorld.builder().minHeight(0).maxHeight(WORLD_HEIGHT).build()).when(engine).getWorld();
        doReturn(WORLD_HEIGHT).when(engine).getHeight();
        doReturn(110).when(engine).getHeight(anyInt(), anyInt());
        doReturn(110).when(engine).getHeight(anyInt(), anyInt(), anyBoolean());
        doReturn(18).when(dimension).getCaveLavaHeight();
        doReturn(64).when(dimension).getFluidHeight();
        doReturn(densitySamplingStep).when(dimension).getCaveDensitySamplingStep();
        return engine;
    }

    private static double[] fullWeights() {
        double[] weights = new double[256];
        Arrays.fill(weights, 1D);
        return weights;
    }

    private static int[] filledHeights(int height) {
        int[] heights = new int[256];
        Arrays.fill(heights, height);
        return heights;
    }

    private static final class Capture {
        private final MantleWriter writer = mock(MantleWriter.class, withSettings().stubOnly());
        private final TreeMap<Integer, Byte> cells = new TreeMap<>();
        private final Set<String> biomes = new HashSet<>();

        @SuppressWarnings("unchecked")
        private Capture() {
            Mantle<Matter> mantle = mock(Mantle.class, withSettings().stubOnly());
            MantleChunk<Matter> chunk = mock(MantleChunk.class, withSettings().stubOnly());
            Map<Integer, Matter> sections = new HashMap<>();
            doReturn(mantle).when(writer).getMantle();
            doReturn(WORLD_HEIGHT).when(mantle).getWorldHeight();
            doReturn(chunk).when(writer).acquireChunk(anyInt(), anyInt());
            doAnswer(invocation -> sections.get(invocation.getArgument(0, Integer.class))).when(chunk).get(anyInt());
            doAnswer(invocation -> sections.computeIfAbsent(invocation.getArgument(0, Integer.class), this::section))
                    .when(chunk).getOrCreate(anyInt());
        }

        private Matter section(int sectionIndex) {
            Matter matter = mock(Matter.class, withSettings().stubOnly());
            MatterSlice<MatterCavern> slice = new CavernMatter(16, 16, 16) {
                @Override
                public void set(int x, int y, int z, MatterCavern value) {
                    super.set(x, y, z, value);
                    cells.put(((sectionIndex << 4) + y) << 8 | x << 4 | z, value.getLiquid());
                    biomes.add(value.getCustomBiome());
                }
            };
            doReturn(slice).when(matter).slice(MatterCavern.class);
            doReturn(slice).when(matter).getSlice(MatterCavern.class);
            return matter;
        }
    }
}
