package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.testsupport.KeyedBlockState;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.decoration.IrisDepositBiomeScope;
import art.arcane.iris.generation.decoration.IrisDepositGenerator;
import art.arcane.iris.generation.decoration.IrisDepositHeightDistribution;
import art.arcane.iris.generation.decoration.IrisDepositPlacementScope;
import art.arcane.iris.generation.decoration.IrisDepositShape;
import art.arcane.iris.generation.decoration.IrisDepositVariant;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.iris.generation.block.BlockStates;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.context.ChunkedDataCache;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.math.RNG;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;
import org.mockito.MockedStatic;
import art.arcane.iris.pack.loading.ResourceLoader;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

public class IrisDepositModifierParityTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    private final Map<String, NativeBlockState> states = new HashMap<>();

    @Before
    public void bindPlatform() {
        IrisPlatforms.unbind();
        PlatformRegistries registries = mock(PlatformRegistries.class, withSettings().stubOnly());
        when(registries.block(anyString())).thenAnswer(invocation -> state(invocation.getArgument(0)));
        IrisPlatform platform = mock(IrisPlatform.class, withSettings().stubOnly());
        when(platform.registries()).thenReturn(registries);
        IrisPlatforms.bind(platform);
    }

    @After
    public void unbindPlatform() {
        IrisPlatforms.unbind();
    }

    @Test
    public void configuredShapesKeepRecordedBlocksAcrossScopesAndCavePolicies() {
        long[] seeds = {101L, -73L, 90181L};
        long[][] expected = {
                {-681153659952315909L, 784L, 2118L, 53L, 67L, 10L},
                {9111006654067022779L, 818L, 2414L, 93L, 49L, 20L},
                {831979810025539302L, 641L, 2340L, 58L, 45L, 28L}
        };
        long[][] actual = new long[seeds.length][];
        for (int i = 0; i < seeds.length; i++) {
            actual[i] = generateConfigured(seeds[i], false);
            assertArrayEquals("seed=" + seeds[i], actual[i], generateConfigured(seeds[i], true));
        }
        assertEquals(Arrays.deepToString(expected), Arrays.deepToString(actual));
    }

    @Test
    public void variantFreePacksSkipPerBlockCaveBiomeLookupsWithIdenticalOutput() {
        for (long seed : new long[]{101L, -73L, 90181L}) {
            AtomicInteger scannedLookups = new AtomicInteger();
            AtomicInteger unscannedLookups = new AtomicInteger();
            long[] scanned = generateConfigured(seed, false, false, true, scannedLookups);
            long[] unscanned = generateConfigured(seed, false, false, false, unscannedLookups);
            assertArrayEquals("seed=" + seed, unscanned, scanned);
            assertTrue(scannedLookups.get() < unscannedLookups.get());
        }
    }

    @Test
    public void unscaledPacksSkipOreCaveBiomeLookupsWithIdenticalOutput() {
        for (long seed : new long[]{101L, -73L, 90181L}) {
            AtomicInteger scannedLookups = new AtomicInteger();
            AtomicInteger unscannedLookups = new AtomicInteger();
            long[] scanned = generateConfigured(seed, false, true, true, scannedLookups, null, false);
            long[] unscanned = generateConfigured(seed, false, true, false, unscannedLookups, null, false);
            assertArrayEquals("seed=" + seed, unscanned, scanned);
            assertTrue(scannedLookups.get() < unscannedLookups.get());
        }
    }

    @Test
    public void unmatchableSurfaceBiomeFiltersSkipClumpsWithoutChangingOutput() {
        long[] expected = {-681153659952315909L, 784L, 2118L, 53L, 67L, 10L};
        AtomicInteger clumps = new AtomicInteger();
        long[] filtered = generateConfigured(101L, false, true, false, new AtomicInteger(), clumps);
        assertArrayEquals(generateConfigured(101L, false), filtered);
        assertEquals(Arrays.toString(expected), Arrays.toString(filtered));
        assertEquals(0, clumps.get());
    }

    @Test
    public void terrainFootprintsAboveTheHighestSurfaceAreSkippedWithoutChangingOutput() {
        long[] expected = {-681153659952315909L, 784L, 2118L, 53L, 67L, 10L};
        for (boolean multicore : new boolean[]{false, true}) {
            AtomicInteger skipped = new AtomicInteger();
            long[] withSkipped = generateConfigured(101L, multicore, true, false, new AtomicInteger(), null, true,
                    skyDeposit(47, skipped));
            assertEquals(Arrays.toString(expected), Arrays.toString(withSkipped));
            assertEquals(0, skipped.get());
            AtomicInteger sampled = new AtomicInteger();
            long[] withSampled = generateConfigured(101L, multicore, true, false, new AtomicInteger(), null, true,
                    skyDeposit(46, sampled));
            assertEquals(Arrays.toString(expected), Arrays.toString(withSampled));
            assertTrue(sampled.get() > 0);
        }
    }

    @Test
    public void aboveTerrainDepositsWithoutHostsAreSkippedWithoutChangingOutput() {
        long[] expected = {-681153659952315909L, 784L, 2118L, 53L, 67L, 10L};
        for (boolean multicore : new boolean[]{false, true}) {
            AtomicInteger vacant = new AtomicInteger();
            long[] withoutHosts = generateConfigured(101L, multicore, true, false, new AtomicInteger(), null, true,
                    floatingDeposit(vacant), false);
            assertEquals(Arrays.toString(expected), Arrays.toString(withoutHosts));
            assertEquals(0, vacant.get());
            AtomicInteger hosted = new AtomicInteger();
            generateConfigured(101L, multicore, true, false, new AtomicInteger(), null, true,
                    floatingDeposit(hosted), true);
            assertTrue(hosted.get() > 0);
        }
    }

    private IrisDepositGenerator floatingDeposit(AtomicInteger clumps) {
        return new CountingPaletteGenerator(state("andesite"), clumps)
                .setShape(IrisDepositShape.VANILLA_ELLIPSOID).setMinSize(9).setMaxSize(9)
                .setMinPerChunk(40).setMaxPerChunk(40).setMinHeight(0).setMaxHeight(47)
                .setHeightDistribution(IrisDepositHeightDistribution.UNIFORM).setSurfaceClearance(0)
                .setPlacementScope(IrisDepositPlacementScope.ABOVE_TERRAIN)
                .setPerClumpSpawnChance(1D).setReplaceableBlocks(new KList<>("stone"));
    }

    private IrisDepositGenerator skyDeposit(int minimumHeight, AtomicInteger clumps) {
        return new CountingPaletteGenerator(state("andesite"), clumps)
                .setShape(IrisDepositShape.VANILLA_ELLIPSOID).setMinSize(17).setMaxSize(17)
                .setMinPerChunk(60).setMaxPerChunk(60).setMinHeight(minimumHeight).setMaxHeight(400)
                .setHeightDistribution(IrisDepositHeightDistribution.UNIFORM).setSurfaceClearance(0)
                .setPerClumpSpawnChance(1D).setReplaceableBlocks(new KList<>("stone"));
    }

    private long[] generateConfigured(long seed, boolean multicore) {
        return generateConfigured(seed, multicore, true, false, new AtomicInteger());
    }

    private long[] generateConfigured(long seed, boolean multicore, boolean caveVariant, boolean enumerablePack,
                                      AtomicInteger caveBiomeLookups) {
        return generateConfigured(seed, multicore, caveVariant, enumerablePack, caveBiomeLookups, null);
    }

    private long[] generateConfigured(long seed, boolean multicore, boolean caveVariant, boolean enumerablePack,
                                      AtomicInteger caveBiomeLookups, AtomicInteger unmatchableClumps) {
        return generateConfigured(seed, multicore, caveVariant, enumerablePack, caveBiomeLookups, unmatchableClumps, true);
    }

    private long[] generateConfigured(long seed, boolean multicore, boolean caveVariant, boolean enumerablePack,
                                      AtomicInteger caveBiomeLookups, AtomicInteger unmatchableClumps,
                                      boolean oreScaling) {
        return generateConfigured(seed, multicore, caveVariant, enumerablePack, caveBiomeLookups, unmatchableClumps,
                oreScaling, null, false);
    }

    private long[] generateConfigured(long seed, boolean multicore, boolean caveVariant, boolean enumerablePack,
                                      AtomicInteger caveBiomeLookups, AtomicInteger unmatchableClumps,
                                      boolean oreScaling, IrisDepositGenerator extraSurfaceDeposit) {
        return generateConfigured(seed, multicore, caveVariant, enumerablePack, caveBiomeLookups, unmatchableClumps,
                oreScaling, extraSurfaceDeposit, false);
    }

    @SuppressWarnings("unchecked")
    private long[] generateConfigured(long seed, boolean multicore, boolean caveVariant, boolean enumerablePack,
                                      AtomicInteger caveBiomeLookups, AtomicInteger unmatchableClumps,
                                      boolean oreScaling, IrisDepositGenerator extraSurfaceDeposit,
                                      boolean floatingHost) {
        Engine engine = mock(Engine.class, withSettings().stubOnly().defaultAnswer(RETURNS_DEEP_STUBS));
        ChunkContext context = mock(ChunkContext.class, withSettings().stubOnly().defaultAnswer(RETURNS_DEEP_STUBS));
        IrisDimension dimension = new IrisDimension();
        IrisRegion region = new IrisRegion();
        IrisBiome surface = new IrisBiome();
        IrisBiome cave = new IrisBiome();
        cave.setLoadKey("allowed");
        if (oreScaling) {
            cave.setOreDepositFrequencyMultiplier(0.65D);
            cave.setOreDepositSizeMultiplier(1.5D);
        }
        IrisBiome denied = new IrisBiome();
        denied.setLoadKey("denied");
        IrisDepositVariant variant = new IrisDepositVariant().setMinHeight(-64).setMaxHeight(64);
        variant.getRemap().put("minecraft:gold_ore", "minecraft:redstone_ore");
        if (caveVariant) {
            cave.getDepositVariants().add(variant);
        }
        dimension.getDeposits().add(generator("granite", IrisDepositShape.IRIS, 25, 70,
                IrisDepositHeightDistribution.CLIPPED_UNIFORM, "stone", "deepslate"));
        region.getDeposits().add(generator("iron_ore", IrisDepositShape.VANILLA_ELLIPSOID, 20, 110,
                IrisDepositHeightDistribution.TRIANGLE, "stone", "granite", "deepslate"));
        IrisDepositGenerator diamond = generator("diamond_ore", IrisDepositShape.VANILLA_SCATTERED, 12, 100,
                IrisDepositHeightDistribution.UNIFORM, "iron_ore", "deepslate_iron_ore", "granite");
        diamond.setIncludedBiomes(new KList<>("allowed"));
        diamond.setDiscardChanceOnAirExposure(0.5D);
        surface.getDeposits().add(diamond);
        IrisDepositGenerator gold = generator("gold_ore", IrisDepositShape.VANILLA_ELLIPSOID, 9, 70,
                IrisDepositHeightDistribution.TRIANGLE, "stone", "granite");
        gold.setExcludedBiomes(new KList<>("allowed"));
        gold.setDiscardChanceOnAirExposure(0.3D);
        surface.getDeposits().add(gold);
        if (unmatchableClumps != null) {
            IrisDepositGenerator unmatchable = new CountingPaletteGenerator(state("emerald_ore"), unmatchableClumps)
                    .setShape(IrisDepositShape.VANILLA_ELLIPSOID).setMinSize(9).setMaxSize(9)
                    .setMinPerChunk(90).setMaxPerChunk(90).setMinHeight(-4).setMaxHeight(44)
                    .setHeightDistribution(IrisDepositHeightDistribution.UNIFORM).setSurfaceClearance(0)
                    .setReplaceableBlocks(new KList<>("stone"))
                    .setBiomeScope(IrisDepositBiomeScope.SURFACE)
                    .setIncludedBiomes(new KList<>("elsewhere"));
            surface.getDeposits().add(unmatchable);
        }
        if (extraSurfaceDeposit != null) {
            surface.getDeposits().add(extraSurfaceDeposit);
        }
        when(engine.getHeight()).thenReturn(48);
        when(engine.getMinHeight()).thenReturn(-64);
        when(engine.getSeedManager().getDeposit()).thenReturn(seed);
        when(engine.getDimension()).thenReturn(dimension);
        if (enumerablePack) {
            IrisData data = mock(IrisData.class, withSettings().stubOnly());
            ResourceLoader<IrisBiome> biomes = mock(ResourceLoader.class, withSettings().stubOnly());
            ResourceLoader<IrisRegion> regions = mock(ResourceLoader.class, withSettings().stubOnly());
            when(data.getBiomeLoader()).thenReturn(biomes);
            when(data.getRegionLoader()).thenReturn(regions);
            when(biomes.getPossibleKeys()).thenReturn(new String[]{"allowed", "denied", "surface"});
            when(biomes.load("allowed")).thenReturn(cave);
            when(biomes.load("denied")).thenReturn(denied);
            when(biomes.load("surface")).thenReturn(surface);
            when(regions.getPossibleKeys()).thenReturn(new String[]{"region"});
            when(regions.load("region")).thenReturn(region);
            when(engine.getData()).thenReturn(data);
            when(engine.getDimensionStackContext()).thenReturn(null);
        }
        PackRuntime runtime = PackRuntime.forEngine(engine, engine.getData());
        when(engine.getPackRuntime()).thenReturn(runtime);
        when(engine.getCaveBiome(anyInt(), anyInt(), anyInt(), any())).thenAnswer(invocation -> {
            caveBiomeLookups.incrementAndGet();
            int x = invocation.getArgument(0);
            int y = invocation.getArgument(1);
            int z = invocation.getArgument(2);
            return ((Math.floorDiv(x, 8) + Math.floorDiv(z, 8) + Math.floorDiv(y, 8)) & 1) == 0 ? cave : denied;
        });
        when(context.getRoundedHeight(anyInt(), anyInt())).thenReturn(40);
        ChunkedDataCache<IrisBiome> biomes = new ChunkedDataCache<>(
                ProceduralStream.of((x, z) -> surface, Interpolated.of(value -> 0D, value -> null)), 0, 0);
        ChunkedDataCache<IrisRegion> regions = new ChunkedDataCache<>(
                ProceduralStream.of((x, z) -> region, Interpolated.of(value -> 0D, value -> null)), 0, 0);
        when(context.getBiome()).thenReturn(biomes);
        when(context.getRegion()).thenReturn(regions);
        MantleChunk<Matter> chunk = mock(MantleChunk.class, withSettings().stubOnly());
        Mantle<Matter> mantle = engine.getMantle().getMantle();
        doReturn(chunk).when(mantle).useChunk(-3, 5);
        MatterCavern cavern = new MatterCavern(true, "allowed", (byte) 0);
        when(chunk.get(anyInt(), anyInt(), anyInt(), any())).thenAnswer(invocation -> {
            int x = invocation.getArgument(0);
            int y = invocation.getArgument(1);
            return x == 4 && y % 7 == 0 ? cavern : null;
        });
        Hunk<NativeBlockState> terrain = Hunk.newArrayHunk(16, 48, 16);
        for (int y = 0; y < 48; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    terrain.set(x, y, z, state(y >= 40 ? "air" : y == 0 ? "bedrock"
                            : x == 7 && z % 4 == 0 && y % 9 == 0 ? "cave_air"
                            : y < 12 ? "deepslate" : "stone"));
                }
            }
        }
        if (floatingHost) {
            terrain.set(8, 44, 8, state("stone"));
        }
        MultiBurst burst = new MultiBurst("Deposit parity", () -> 4);
        when(engine.burst()).thenReturn(burst);
        try (MockedStatic<BlockStates> blocks = mockStatic(BlockStates.class, withSettings().stubOnly().defaultAnswer(CALLS_REAL_METHODS))) {
            blocks.when(() -> BlockStates.getStateOrNull(anyString(), anyBoolean()))
                    .thenAnswer(invocation -> state(invocation.getArgument(0)));
            blocks.when(() -> BlockStates.toDeepSlateOre(any(), any())).thenAnswer(invocation -> {
                NativeBlockState host = invocation.getArgument(0);
                NativeBlockState ore = invocation.getArgument(1);
                return host.isDeepSlate() && ore.isOre()
                        ? state("deepslate_" + ore.key().substring(10)) : ore;
            });
            new IrisDepositModifier(engine).generateDeposits(terrain, -3, 5, multicore, context);
        } finally {
            burst.close();
        }
        long[] result = {0xcbf29ce484222325L, 0L, 0L, 0L, 0L, 0L};
        for (int y = 0; y < 48; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    NativeBlockState block = terrain.get(x, y, z);
                    result[0] = (result[0] ^ block.key().hashCode()) * 0x100000001b3L;
                    if (block.key().endsWith("granite")) {
                        result[1]++;
                    }
                    if (block.key().endsWith("iron_ore")) {
                        result[2]++;
                    }
                    if (block.key().endsWith("diamond_ore")) {
                        result[3]++;
                    }
                    if (block.key().endsWith("gold_ore")) {
                        result[4]++;
                    }
                    if (block.key().endsWith("redstone_ore")) {
                        result[5]++;
                    }
                    if (x == 4 && y % 7 == 0 && y > 0 && y < 40) {
                        assertEquals(y < 12 ? "minecraft:deepslate" : "minecraft:stone", block.key());
                    }
                }
            }
        }
        return result;
    }

    private IrisDepositGenerator generator(String block, IrisDepositShape shape, int size, int attempts,
                                          IrisDepositHeightDistribution distribution, String... hosts) {
        IrisDepositGenerator generator = new PaletteGenerator(state(block));
        return generator.setShape(shape).setMinSize(size).setMaxSize(size)
                .setMinPerChunk(attempts).setMaxPerChunk(attempts)
                .setMinHeight(-4).setMaxHeight(44).setHeightDistribution(distribution)
                .setSurfaceClearance(0).setPerClumpSpawnChance(0.7D)
                .setReplaceableBlocks(new KList<>(hosts));
    }

    private NativeBlockState state(String block) {
        String key = block.contains(":") ? block : "minecraft:" + block;
        return states.computeIfAbsent(key, KeyedBlockState::new);
    }

    private static final class KeyedBlockState implements NativeBlockState {
        private final String key;
        private final boolean ore;
        private final boolean deepSlate;
        private final boolean air;

        private KeyedBlockState(String key) {
            this.key = key;
            this.ore = key.endsWith("_ore");
            this.deepSlate = key.contains("deepslate");
            this.air = key.endsWith("air");
        }

        @Override
        public String key() {
            return key;
        }

        @Override
        public String namespace() {
            return null;
        }

        @Override
        public String materialKey() {
            return key;
        }

        @Override
        public boolean isAir() {
            return air;
        }

        @Override
        public boolean isSolid() {
            return false;
        }

        @Override
        public boolean isOccluding() {
            return false;
        }

        @Override
        public boolean isCustom() {
            return false;
        }

        @Override
        public String deferredPlacementKey() {
            return null;
        }

        @Override
        public NativeBlockState placementBaseState() {
            return null;
        }

        @Override
        public boolean isFluid() {
            return false;
        }

        @Override
        public boolean isWater() {
            return false;
        }

        @Override
        public boolean isWaterLogged() {
            return false;
        }

        @Override
        public boolean isLit() {
            return false;
        }

        @Override
        public boolean isUpdatable() {
            return false;
        }

        @Override
        public boolean isFoliage() {
            return false;
        }

        @Override
        public boolean isTreeBlock() {
            return false;
        }

        @Override
        public boolean isLog() {
            return false;
        }

        @Override
        public boolean isLeaves() {
            return false;
        }

        @Override
        public boolean isFoliagePlantable() {
            return false;
        }

        @Override
        public boolean isDecorant() {
            return false;
        }

        @Override
        public boolean isStorage() {
            return false;
        }

        @Override
        public boolean isStorageChest() {
            return false;
        }

        @Override
        public boolean isOre() {
            return ore;
        }

        @Override
        public boolean isDeepSlate() {
            return deepSlate;
        }

        @Override
        public boolean isVineBlock() {
            return false;
        }

        @Override
        public boolean canPlaceOnto(NativeBlockState onto) {
            return false;
        }

        @Override
        public boolean matches(NativeBlockState state) {
            return false;
        }

        @Override
        public boolean isAirOrFluid() {
            return false;
        }

        @Override
        public boolean hasTileEntity() {
            return false;
        }

        @Override
        public NativeBlockState withProperty(String name, String value) {
            return null;
        }

        @Override
        public Object nativeHandle() {
            return null;
        }
    }

    private static class PaletteGenerator extends IrisDepositGenerator {
        private final KList<NativeBlockState> blocks;

        private PaletteGenerator(NativeBlockState block) {
            blocks = new KList<>(block);
        }

        @Override
        public KList<NativeBlockState> getBlockData(IrisData data) {
            return blocks;
        }
    }

    private static final class CountingPaletteGenerator extends PaletteGenerator {
        private final AtomicInteger clumps;

        private CountingPaletteGenerator(NativeBlockState block, AtomicInteger clumps) {
            super(block);
            this.clumps = clumps;
        }

        @Override
        public IrisObject getClump(PackRuntime runtime, RNG rng) {
            clumps.incrementAndGet();
            return super.getClump(runtime, rng);
        }

        @Override
        public ClumpFootprint sampleClumpFootprint(RNG rng, IrisData data) {
            clumps.incrementAndGet();
            return super.sampleClumpFootprint(rng, data);
        }
    }
}
