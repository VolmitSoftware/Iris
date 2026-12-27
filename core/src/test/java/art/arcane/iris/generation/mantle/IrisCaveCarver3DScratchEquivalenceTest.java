package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.cave.IrisCaveFieldModule;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.cave.field.HeightBand;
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
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
            1975014164808620213L, -8282356057481482710L, 2123175546065746216L, 7990916524464535020L,
            -765249216144566889L, -483773772609455470L, 7289825242949128378L, -6509162624909611199L,
            -7384457657562897701L, 1856738404994554909L, -8952872888083275033L, -6083565426884154398L,
            -502366523398756819L, -2156526625627676628L, 7411988786490963341L, 6171754395779869175L,
            2717320014952375581L, -6527952555345172466L, -483773772609455470L, -765249216144566889L,
            7990916524464535020L, 2123175546065746216L, -8282356057481482710L, 1975014164808620213L,
            8430547634188429911L, -6638699385918628787L, 8729583258653163455L, 5069296831940997600L,
            -7563506096191319134L, 6626182817367806907L, -5035596558832014651L, 6194636796450235105L,
            -2384809212468603235L, 8924812389130897482L, -466716113320646314L, -7757195165683873813L,
            5195217878299933649L, -2643037917271100499L, 834340905992000297L, -5489587502726332252L,
            610211112607076359L, -3372710469724260443L, 6626182817367806907L, -7563506096191319134L,
            5069296831940997600L, 8729583258653163455L, -6638699385918628787L, 8430547634188429911L,
            -1029664029584901144L, 4532922717987490761L, -496084091758801302L, -4104789891048919678L,
            7631994164612517467L, -8355809685387244156L, -8489212948860620688L, 8186547138118304645L,
            -6015631816454448525L, -157013448778289598L, -7586641024524880210L, -1053437412648982728L,
            3081450019734574100L, -3037030837322177974L, -4090938481999205309L, 2044905497811044908L,
            2926824379859663017L, -2270842908589721705L, -8355809685387244156L, 7631994164612517467L,
            -4104789891048919678L, -496084091758801302L, 4532922717987490761L, -1029664029584901144L
    };
    private static final long[] EXPECTED_PARALLEL = {
            -5533494491987399658L, -8282356057481482710L, 8476795803465529373L, 1671150735457044241L,
            -765249216144566889L, -7638824714216406994L, 4018593258971156280L, -6509162624909611199L,
            -8840446675068509209L, 7499773897691613325L, -8952872888083275033L, -438701862372566997L,
            -5328172202711935523L, -2156526625627676628L, 454732364281380252L, -8055336777207357753L,
            2717320014952375581L, -1061867222234186770L, -7638824714216406994L, -765249216144566889L,
            1671150735457044241L, 8476795803465529373L, -8282356057481482710L, -5533494491987399658L,
            8137839463159502933L, -6638699385918628787L, -8379542697874039440L, -792776903623803999L,
            -7563506096191319134L, -6717070449852527108L, 4612278253406818485L, 6194636796450235105L,
            -1828767534373951517L, -6734637980388424195L, -466716113320646314L, -2558187707111928088L,
            1116307347318846755L, -2643037917271100499L, 4700296323695816662L, 8889266411756662987L,
            610211112607076359L, -512859942275860449L, -6717070449852527108L, -7563506096191319134L,
            -792776903623803999L, -8379542697874039440L, -6638699385918628787L, 8137839463159502933L,
            -1909878025597608715L, 4532922717987490761L, 8153314800128771042L, 4402675368626059730L,
            7631994164612517467L, 375112669257333050L, -3546404768064781615L, 8186547138118304645L,
            -6680854953675827976L, -2822499096888588841L, -7586641024524880210L, 5339084793833951626L,
            3501785615262475807L, -3037030837322177974L, -7186592303622801357L, 8473971150087657583L,
            2926824379859663017L, 4946279058725784729L, 375112669257333050L, 7631994164612517467L,
            4402675368626059730L, 8153314800128771042L, 4532922717987490761L, -1909878025597608715L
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

    @Test
    public void everySampleStepOpensAllLayersBetweenItsSamples() {
        Engine engine = createEngine(SEEDS[0], 1);
        TreeMap<Integer, Byte> everyLayer = carveOpenProfile(engine, 1);

        assertEquals(256 * 111, everyLayer.size());
        for (int step = 2; step <= 8; step++) {
            assertEquals("sample step " + step, everyLayer, carveOpenProfile(engine, step));
        }
    }

    @Test
    public void aBandCutsTheCaveOffWithoutChangingIt() {
        Engine engine = createEngine(SEEDS[0], 1);
        List<IrisCaveProfile> profiles = new ArrayList<>(profiles());
        profiles.add(profile(true, true).setSampleStep(3));
        profiles.add(profile(true, true).setFluidRequiresFloor(true));
        profiles.add(profile(true, true).setSampleStep(4).setDensityThreshold(
                new IrisStyledRange(-0.55D, -0.55D, new IrisGeneratorStyle(NoiseStyle.FLAT))));
        for (int index = 0; index < profiles.size(); index++) {
            IrisCaveCarver3D carver = new IrisCaveCarver3D(engine, profiles.get(index));
            for (int[] chunk : CHUNKS) {
                Capture whole = new Capture();
                carver.carve(whole.writer, chunk[0], chunk[1], fullWeights(), 0D, 0D, null, filledHeights(110));
                assertFalse(whole.cells.isEmpty());
                for (int lowest = -1; lowest < 120; lowest += 23) {
                    HeightBand band = new HeightBand(lowest, lowest + 22);
                    Capture cut = new Capture();
                    carver.carve(new MantleCaveCellSink(cut.writer.acquireChunk(chunk[0], chunk[1]), WORLD_HEIGHT), chunk[0], chunk[1],
                            fullWeights(), filledHeights(110), new HeightBand(band.lowestY() - 2, band.highestY() + 1));
                    assertEquals("profile " + index + " from " + lowest, inside(band, whole.cells), inside(band, cut.cells));
                }
            }
        }
    }

    private static SortedMap<Integer, Byte> inside(HeightBand band, TreeMap<Integer, Byte> cells) {
        return cells.subMap(Math.max(0, band.lowestY()) << 8, band.highestY() + 1 << 8);
    }

    private static TreeMap<Integer, Byte> carveOpenProfile(Engine engine, int sampleStep) {
        IrisCaveProfile open = profile(false, false)
                .setSampleStep(sampleStep)
                .setVerticalEdgeFade(0)
                .setSurfaceBreakNoiseThreshold(-2D)
                .setAllowFluid(false)
                .setDensityThreshold(new IrisStyledRange(3D, 3D, new IrisGeneratorStyle(NoiseStyle.FLAT)));
        Capture capture = new Capture();
        new IrisCaveCarver3D(engine, open).carve(capture.writer, 0, 0, fullWeights(), 0D, 0D, null, filledHeights(110));
        return capture.cells;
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
            // The answers must not hold this object, or Mockito keeps it and its writer for good.
            TreeMap<Integer, Byte> cells = this.cells;
            Set<String> biomes = this.biomes;
            doReturn(mantle).when(writer).getMantle();
            doReturn(WORLD_HEIGHT).when(mantle).getWorldHeight();
            doReturn(chunk).when(writer).acquireChunk(anyInt(), anyInt());
            doAnswer(invocation -> sections.get(invocation.getArgument(0, Integer.class))).when(chunk).get(anyInt());
            doAnswer(invocation -> sections.computeIfAbsent(invocation.getArgument(0, Integer.class),
                    (Integer sectionIndex) -> section(sectionIndex, cells, biomes)))
                    .when(chunk).getOrCreate(anyInt());
        }

        private static Matter section(int sectionIndex, TreeMap<Integer, Byte> cells, Set<String> biomes) {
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
