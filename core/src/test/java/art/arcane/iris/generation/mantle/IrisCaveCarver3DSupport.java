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
import art.arcane.iris.generation.runtime.ThreadSlots;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.iris.generation.runtime.IrisWorld;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterSlice;
import art.arcane.volmlib.util.matter.slices.CavernMatter;
import art.arcane.volmlib.util.noise.CNG;
import art.arcane.volmlib.util.noise.program.NoiseProgram;
import org.junit.BeforeClass;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

public abstract class IrisCaveCarver3DSupport {
    static final long CARVE_SEED = -54_777_863_784_492_918L;

    static Field scratchCacheField;
    static Field baseDensityField;
    static Field detailDensityField;
    static Field moduleDensityField;

    @BeforeClass
    public static void setupReflection() throws Exception {
        scratchCacheField = IrisCaveCarver3D.class.getDeclaredField("scratchCache");
        scratchCacheField.setAccessible(true);
        baseDensityField = CaveDensityField.class.getDeclaredField("baseDensity");
        baseDensityField.setAccessible(true);
        detailDensityField = CaveDensityField.class.getDeclaredField("detailDensity");
        detailDensityField.setAccessible(true);
        moduleDensityField = CaveFieldModuleState.class.getDeclaredField("density");
        moduleDensityField.setAccessible(true);
    }

    static CaveCarveScratch carverScratch(IrisCaveCarver3D carver) throws Exception {
        return (CaveCarveScratch) ((ThreadSlots<?>) scratchCacheField.get(carver)).get();
    }

    Engine createEngine(int worldHeight, int sampledHeight) {
        Engine engine = mock(Engine.class, withSettings().stubOnly());
        IrisData data = mock(IrisData.class, withSettings().stubOnly());
        IrisDimension dimension = mock(IrisDimension.class, withSettings().stubOnly());
        SeedManager seedManager = mock(SeedManager.class, withSettings().stubOnly());
        EngineMetrics metrics = new EngineMetrics(16);
        IrisWorld world = IrisWorld.builder().minHeight(0).maxHeight(worldHeight).build();

        doReturn(data).when(engine).getData();
        doReturn(PackRuntime.forEngine(engine, data)).when(engine).getPackRuntime();
        doReturn(dimension).when(engine).getDimension();
        doReturn(seedManager).when(engine).getSeedManager();
        doReturn(CARVE_SEED).when(seedManager).getCarve();
        doReturn(metrics).when(engine).getMetrics();
        doReturn(world).when(engine).getWorld();
        doReturn(sampledHeight).when(engine).getHeight(anyInt(), anyInt());

        doReturn(18).when(dimension).getCaveLavaHeight();
        doReturn(64).when(dimension).getFluidHeight();

        return engine;
    }

    IrisCaveProfile createProfile(boolean warp, boolean modules) {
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
        if (modules) {
            KList<IrisCaveFieldModule> caveModules = new KList<>();
            caveModules.add(new IrisCaveFieldModule(
                    new IrisGeneratorStyle(NoiseStyle.SIMPLEX).zoomed(0.171875D),
                    0.23D,
                    0.04D,
                    new IrisRange(0D, 72D),
                    false
            ));
            caveModules.add(new IrisCaveFieldModule(
                    new IrisGeneratorStyle(NoiseStyle.SIMPLEX).zoomed(0.296875D),
                    0.17D,
                    -0.06D,
                    new IrisRange(24D, 120D),
                    true
            ));
            profile.setModules(caveModules);
        } else {
            profile.setModules(new KList<>());
        }
        return profile;
    }

    IrisCaveProfile createFluidProfile() {
        return createProfile(false, false)
                .setVerticalRange(new IrisRange(20D, 70D))
                .setVerticalEdgeFade(0)
                .setVerticalEdgeFadeStrength(0D)
                .setDensityThreshold(new IrisStyledRange(2D, 2D, new IrisGeneratorStyle(NoiseStyle.FLAT)))
                .setAdaptiveSampling(false)
                .setSurfaceClearance(5)
                .setAllowSurfaceBreak(true)
                .setSurfaceBreakNoiseThreshold(-1D)
                .setSurfaceBreakThresholdBoost(0D)
                .setAllowFluid(true)
                .setFluidRequiresFloor(false)
                .setAllowLava(true);
    }

    WriterCapture createWriterCapture(int worldHeight) {
        MantleWriter writer = mock(MantleWriter.class, withSettings().stubOnly());
        @SuppressWarnings("unchecked")
        Mantle<Matter> mantle = mock(Mantle.class, withSettings().stubOnly());
        @SuppressWarnings("unchecked")
        MantleChunk<Matter> chunk = mock(MantleChunk.class, withSettings().stubOnly());
        Map<Integer, Matter> sections = new HashMap<>();
        Set<String> carvedCells = new HashSet<>();
        Map<String, Byte> carvedLiquids = new HashMap<>();
        WriterCapture capture = new WriterCapture(writer, carvedCells, carvedLiquids);

        doReturn(mantle).when(writer).getMantle();
        doReturn(worldHeight).when(mantle).getWorldHeight();
        doReturn(chunk).when(writer).acquireChunk(anyInt(), anyInt());
        doAnswer(invocation -> sections.get(invocation.getArgument(0, Integer.class))).when(chunk).get(anyInt());
        doAnswer(invocation -> {
            int sectionIndex = invocation.getArgument(0);
            Matter section = sections.get(sectionIndex);
            if (section != null) {
                return section;
            }

            Matter created = createSection(sectionIndex, carvedCells, carvedLiquids);
            sections.put(sectionIndex, created);
            return created;
        }).when(chunk).getOrCreate(anyInt());

        return capture;
    }

    Matter createSection(int sectionIndex, Set<String> carvedCells, Map<String, Byte> carvedLiquids) {
        Matter matter = mock(Matter.class, withSettings().stubOnly());
        MatterSlice<MatterCavern> slice = new CapturingCavernMatter(sectionIndex, carvedCells, carvedLiquids);
        doReturn(slice).when(matter).slice(MatterCavern.class);
        doReturn(slice).when(matter).getSlice(MatterCavern.class);
        return matter;
    }

    double[] fullWeights() {
        double[] columnWeights = new double[256];
        Arrays.fill(columnWeights, 1D);
        return columnWeights;
    }

    int[] filledHeights(int height) {
        int[] heights = new int[256];
        Arrays.fill(heights, height);
        return heights;
    }

    int countLiquid(WriterCapture capture, byte liquid) {
        int count = 0;
        for (byte value : capture.carvedLiquids.values()) {
            if (value == liquid) {
                count++;
            }
        }
        return count;
    }

    int coordinate(String cell, int index) {
        return Integer.parseInt(cell.split(":")[index]);
    }

    String cellKey(int x, int y, int z) {
        return x + ":" + y + ":" + z;
    }

    int maxY(Set<String> carvedCells) {
        int max = Integer.MIN_VALUE;
        for (String cell : carvedCells) {
            String[] split = cell.split(":");
            int y = Integer.parseInt(split[1]);
            if (y > max) {
                max = y;
            }
        }
        return max;
    }

    int minY(Set<String> carvedCells) {
        int min = Integer.MAX_VALUE;
        for (String cell : carvedCells) {
            String[] split = cell.split(":");
            int y = Integer.parseInt(split[1]);
            if (y < min) {
                min = y;
            }
        }
        return min;
    }

    static final class CountingCNG extends CNG {
        final NoiseProgram delegate;
        final AtomicLong samples;

        CountingCNG(NoiseProgram delegate, AtomicLong samples) {
            super(new RNG(41_117L));
            this.delegate = delegate;
            this.samples = samples;
        }

        @Override
        public double noiseFastSigned3D(double x, double y, double z) {
            samples.incrementAndGet();
            return delegate.sampleSigned3D(x, y, z);
        }
    }

    final class CapturingCavernMatter extends CavernMatter {
        final int sectionIndex;
        final Set<String> carvedCells;
        final Map<String, Byte> carvedLiquids;

        CapturingCavernMatter(int sectionIndex, Set<String> carvedCells, Map<String, Byte> carvedLiquids) {
            super(16, 16, 16);
            this.sectionIndex = sectionIndex;
            this.carvedCells = carvedCells;
            this.carvedLiquids = carvedLiquids;
        }

        @Override
        public void set(int x, int y, int z, MatterCavern value) {
            super.set(x, y, z, value);
            String cell = cellKey(x, (sectionIndex << 4) + y, z);
            carvedCells.add(cell);
            carvedLiquids.put(cell, value.getLiquid());
        }
    }

    static final class WriterCapture {
        final MantleWriter writer;
        final Set<String> carvedCells;
        final Map<String, Byte> carvedLiquids;

        WriterCapture(MantleWriter writer, Set<String> carvedCells, Map<String, Byte> carvedLiquids) {
            this.writer = writer;
            this.carvedCells = carvedCells;
            this.carvedLiquids = carvedLiquids;
        }
    }
}
