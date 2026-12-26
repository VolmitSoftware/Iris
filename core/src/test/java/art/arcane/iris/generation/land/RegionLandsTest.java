package art.arcane.iris.generation.land;

import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.terrain.LandBlocks;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.memory.MemoryBudget;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisDimensionType;
import art.arcane.iris.generation.terrain.IrisDimensionTypeOptions;
import art.arcane.iris.pack.datapack.IDataFixer;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.stream.interpolation.Interpolated;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class RegionLandsTest {
    private static final String OTHER = "sample:other";
    private static final long SEED = 77L;
    private static final int BORDER = 40;
    private static final int FLUID = 66;
    private static final int CHUNKS = 6;
    private static final int PATCH = 36;

    private final List<IrisRegion> withLand = List.of(region("hills", SampleHills.DIMENSION, 24), region("same", SampleHills.DIMENSION, BORDER),
            region("other", OTHER, 16));
    private final IrisRegion own = new IrisRegion();
    private final List<String> asked = Collections.synchronizedList(new ArrayList<>());
    private final MemoryBudget budget = new MemoryBudget(() -> Long.MAX_VALUE);
    private DataFiles files = new SampleHills().named(OTHER);

    @Test
    public void plansWhatTheRegionsShow() {
        try (LandRuntime runtime = runtime(regions(), null)) {
            LandPlan plan = runtime.plan();
            for (int chunkX = -CHUNKS; chunkX < CHUNKS; chunkX++) {
                for (int chunkZ = -CHUNKS; chunkZ < CHUNKS; chunkZ++) {
                    int land = 0;
                    boolean near = false;
                    for (int column = 0; column < 256; column++) {
                        int blockX = chunkX * 16 + column / 16;
                        int blockZ = chunkZ * 16 + column % 16;
                        int owner = owner(blockX, blockZ);
                        assertEquals(owner, plan.owner(blockX, blockZ));
                        land += owner == LandPlan.IRIS ? 0 : 1;
                        near |= plan.distance(blockX, blockZ) != Integer.MAX_VALUE;
                        if (column % 37 == 0) {
                            assertEquals(blockX + " " + blockZ, distance(blockX, blockZ), plan.distance(blockX, blockZ));
                        }
                    }
                    assertEquals(land == 256 ? LandPlan.Reach.LAND : land > 0 ? LandPlan.Reach.MIXED : near ? LandPlan.Reach.BESIDE
                            : LandPlan.Reach.IRIS, plan.reach(chunkX, chunkZ));
                    assertEquals(land > 0, plan.touches(chunkX * 16, chunkZ * 16, chunkX * 16 + 15, chunkZ * 16 + 15));
                }
            }
        }
    }

    @Test
    public void columnsAreTheGroundOfTheDimensionAtTheIrisSea() {
        LandDimension hills = LandDimension.load(new SampleHills().named(OTHER), SampleHills.DIMENSION, LandDimension.NORMAL, SEED);
        int offset = FLUID - (SampleHills.SEA_LEVEL - 1);
        boolean hasWater = false;
        try (LandRuntime runtime = runtime(regions(), null)) {
            assertEquals(List.of(SampleHills.DIMENSION, OTHER), runtime.lands().stream().map(Land::dimension).toList());
            for (int chunk = 0; chunk < CHUNKS * CHUNKS; chunk++) {
                int chunkX = chunk / CHUNKS - 3;
                int chunkZ = chunk % CHUNKS - 3;
                LandColumns columns = runtime.columns(chunkX, chunkZ);
                LandBlocks blocks = hills.generator().chunk(chunkX, chunkZ);
                for (int column = 0; column < 256; column++) {
                    int x = column / 16;
                    int z = column % 16;
                    int owner = owner(chunkX * 16 + x, chunkZ * 16 + z);
                    if (owner == LandPlan.IRIS) {
                        assertTrue(columns == null || columns.owner(x, z) == LandPlan.IRIS);
                        continue;
                    }
                    assertEquals(owner, columns.owner(x, z));
                    int ground = highest(blocks, x, z);
                    assertEquals(ground + offset, columns.ground(x, z));
                    assertEquals(Math.max(ground, SampleHills.SEA_LEVEL - 1) + offset, columns.top(x, z));
                    assertEquals(columns.top(x, z), columns.fluid(x, z));
                    hasWater |= columns.fluid(x, z) == FLUID && columns.ground(x, z) < FLUID;
                }
            }
        }
        assertTrue(hasWater);
    }

    @Test
    public void columnsAreTheSameInAnyOrderAndFromManyThreads() {
        List<int[]> chunks = new ArrayList<>(IntStream.range(0, CHUNKS * CHUNKS).mapToObj(place -> new int[]{place / CHUNKS - 3, place % CHUNKS - 3}).toList());
        try (LandRuntime first = runtime(regions(), null); LandRuntime second = runtime(regions(), null)) {
            Map<String, List<Integer>> expected = chunks.stream().collect(Collectors.toMap(chunk -> chunk[0] + " " + chunk[1], chunk -> all(first, chunk)));
            Collections.shuffle(chunks, new Random(5L));
            Map<String, List<Integer>> found = new ConcurrentHashMap<>();
            chunks.parallelStream().forEach(chunk -> found.put(chunk[0] + " " + chunk[1], all(second, chunk)));
            assertEquals(expected, found);
        }
    }

    @Test
    public void aDimensionIsReadOnce() {
        try (LandRuntime first = runtime(regions(), null); LandRuntime second = runtime(regions(), first)) {
            assertEquals(List.of(SampleHills.DIMENSION, OTHER), asked);
            LandBlocks made = first.chunk(first.lands().getFirst(), 3, 3);
            second.close();
            assertEquals(made.floor(4, 4), first.chunk(first.lands().getFirst(), 3, 3).floor(4, 4));
        }
    }

    @Test
    public void sharedChunksAreFoundByTheirDimension() {
        LandRegions some = regions(withLand.subList(2, 3));
        LandRegions all = regions();
        try (LandRuntime first = runtime(some, null)) {
            int alone = budget.participants().size();
            LandRuntime second = runtime(all, first);
            assertEquals(List.of(SampleHills.DIMENSION, OTHER), second.lands().stream().map(Land::dimension).toList());
            assertEquals(List.of(OTHER, SampleHills.DIMENSION), asked);
            assertSame(first.chunk(first.lands().getFirst(), 3, 3), second.chunk(second.lands().getLast(), 3, 3));
            second.close();
            assertEquals(alone, budget.participants().size());
        }
    }

    @Test
    public void generatorsWithoutWorkLeaveWhenMemoryIsShort() {
        try (LandRuntime runtime = runtime(regions(withLand.subList(0, 1)), null)) {
            Land land = runtime.lands().getFirst();
            runtime.chunk(land, 3, 3);
            MemoryBudget.Participant generators = budget.participants().stream()
                    .filter(participant -> participant.name().equals("Land generators")).findFirst().orElseThrow();
            assertTrue(generators.weightBytes() + "", generators.weightBytes() > 1L << 20);
            runtime.chunk(land, 4, 3);
            assertEquals(1L, generators.meter().misses());
            generators.limit(0L);
            assertEquals(0L, generators.weightBytes());
            runtime.chunk(land, 5, 3);
            runtime.chunk(land, 6, 3);
            assertEquals(2L, generators.meter().misses());
        }
    }

    @Test
    public void generatorsThatNobodyUsedForTwoWindowsAreIdle() throws InterruptedException {
        try (LandRuntime runtime = runtime(regions(withLand.subList(0, 1)), null)) {
            Land land = runtime.lands().getFirst();
            CountDownLatch both = new CountDownLatch(2);
            LandGenerators generators = new LandGenerators(land.source(), budget);
            Runnable work = () -> generators.use(generator -> {
                both.countDown();
                await(both);
                return generator.chunk(0, 0).floor(0, 0);
            });
            Thread other = new Thread(work);
            other.start();
            work.run();
            other.join();
            long weight = generators.weightBytes();
            generators.startWindow();
            generators.use(generator -> generator.biome(0, 0, 0));
            assertEquals(0L, generators.idleBytes());
            generators.startWindow();
            generators.use(generator -> generator.biome(0, 0, 0));
            assertEquals(weight / 2D, generators.idleBytes(), weight / 10D);
            generators.close();
        }
    }

    @Test
    public void floorsForPlanningDoNotWaitForStructures() {
        assertEquals(0, emptyColumns());
    }

    /** Its noise starts at 0, 64 blocks above the bottom of the dimension. */
    @Test
    public void emptyColumnsOfNoiseThatStartsHigherHaveNoFloor() {
        files = new SampleHills(Map.of("worldgen/noise_settings/" + SampleHills.DIMENSION, """
                {"noise": {"min_y": 0, "height": 256}, "sea_level": -64, "legacy_random_source": false, "default_fluid": "minecraft:water",
                 "noise_router": {"temperature": 0, "vegetation": 0, "continents": 0, "erosion": 0, "depth": 0, "ridges": 0,
                  "chunk_surface_level": 0, "final_density": {"type": "minecraft:min",
                   "left": {"type": "minecraft:gradient", "axis": "y", "from_coordinate": 20, "to_coordinate": 140, "from_value": 1, "to_value": -1},
                   "right": {"type": "minecraft:noise", "noise": "sample:caves", "xz_scale": 1, "y_scale": 0}}},
                 "material_rule": {"type": "minecraft:block", "result_state": "minecraft:stone"}}""")).named(OTHER);
        assertTrue(emptyColumns() > 100);
    }

    /** How many columns have no ground. The floors for planning have to be those of the finished chunks. */
    private int emptyColumns() {
        int empty = 0;
        try (LandRuntime finished = runtime(regions(), null); LandRuntime planned = runtime(regions(), null)) {
            planned.beards((land, chunkX, chunkZ) -> {
                throw new AssertionError("A chunk was made");
            });
            Land land = planned.lands().getFirst();
            for (int blockX = -20; blockX < 20; blockX++) {
                for (int blockZ = 0; blockZ < 40; blockZ++) {
                    int floor = finished.chunk(finished.lands().getFirst(), blockX >> 4, blockZ >> 4).floor(blockX & 15, blockZ & 15);
                    assertEquals(blockX + " " + blockZ, floor, planned.floor(land, blockX, blockZ));
                    empty += floor == SampleHills.MIN_Y ? 1 : 0;
                }
            }
        }
        return empty;
    }

    @Test
    public void landThatDoesNotFitNamesTheHeightThatItNeeds() {
        IrisDimension dimension = dimension().setDimensionHeight(new IrisRange(-64, 304));
        IllegalStateException error = assertThrows(IllegalStateException.class, () -> LandRuntime.create(options(dimension, regions(), null)));
        assertTrue(error.getMessage(), error.getMessage().contains("Raise dimensionHeight.max to at least 336."));
        assertEquals(400, new IrisDimensionType(IDataFixer.Dimension.OVERWORLD, new IrisDimensionTypeOptions(), 384, 336 + 64, -64).height());
    }

    /** The sea of Iris lies four blocks above that of the land, so four blocks at its top do not fit. */
    @Test
    public void whatReachesAboveTheWorldIsCutOff() {
        files = SampleHills.high().named(OTHER);
        IrisDimension dimension = dimension().setDimensionHeight(new IrisRange(-64, 320));
        int cut = 0;
        try (LandRuntime runtime = LandRuntime.create(options(dimension, regions(), null))) {
            for (int blockX = -48; blockX < 48; blockX++) {
                for (int blockZ = -48; blockZ < 48; blockZ++) {
                    if (owner(blockX, blockZ) == LandPlan.IRIS) {
                        continue;
                    }
                    int x = blockX & 15;
                    int z = blockZ & 15;
                    LandBlocks blocks = runtime.chunk(runtime.lands().getFirst(), blockX >> 4, blockZ >> 4);
                    LandColumns columns = runtime.columns(blockX >> 4, blockZ >> 4);
                    int highest = Math.min(blocks.floor(x, z) - 1, 315);
                    while (blocks.block(x, highest, z) == 0) {
                        highest--;
                    }
                    String where = blockX + " " + blockZ;
                    assertEquals(where, highest + 4, columns.ground(x, z));
                    assertEquals(where, highest + 4, columns.top(x, z));
                    assertEquals(where, highest + 4, columns.fluid(x, z));
                    cut += blocks.floor(x, z) > 316 ? 1 : 0;
                }
            }
        }
        assertTrue(cut + "", cut > 100);
    }

    @Test
    public void aDimensionWithoutLandHasNoRuntime() {
        assertNull(LandRuntime.create(options(dimension(), null, null)));
    }

    @Test
    public void aSinglePlaceAnswersAsItsTile() {
        LandRegions regions = regions();
        try (LandRuntime runtime = runtime(regions, null)) {
            for (int block = -300; block < 300; block += 7) {
                assertSame(regions.at(block, 3 * block), regions.single(block, 3 * block));
                assertEquals(runtime.plan().owner(block, 3 * block), runtime.plan().single(block, 3 * block));
            }
        }
    }

    @Test
    public void groundIsMadeOnceItWasAskedFor() {
        try (LandRuntime runtime = runtime(regions(), null)) {
            LandPlan plan = runtime.plan();
            Set<LandPlan.Reach> seen = EnumSet.noneOf(LandPlan.Reach.class);
            for (int chunk = -CHUNKS; chunk < CHUNKS; chunk++) {
                LandPlan.Reach reach = plan.reach(chunk, chunk);
                assertFalse(runtime.isMade(chunk, chunk));
                runtime.columns(chunk, chunk);
                for (int column = 0; column < 256; column++) {
                    plan.irisHeight(chunk * 16 + column / 16, chunk * 16 + column % 16, 80D);
                }
                assertTrue(runtime.isMade(chunk, chunk));
                seen.add(reach);
            }
            assertEquals(EnumSet.of(LandPlan.Reach.BESIDE, LandPlan.Reach.MIXED, LandPlan.Reach.LAND), seen);
        }
    }

    @Test
    public void theBareRegionShowsNothing() {
        LandRegions regions = regions();
        for (int block = -200; block < 200; block += 8) {
            IrisRegion shown = regions.own(block, 8);
            assertNotNull(shown);
            assertNull(shown.getLand());
        }
    }

    private static int highest(LandBlocks blocks, int x, int z) {
        for (int y = blocks.minY() + blocks.height() - 1; ; y--) {
            if (y < blocks.minY() || blocks.block(x, y, z) != 0 && y < blocks.floor(x, z)) {
                return y;
            }
        }
    }

    private static List<Integer> all(LandRuntime runtime, int[] chunk) {
        LandColumns columns = runtime.columns(chunk[0], chunk[1]);
        List<Integer> all = new ArrayList<>();
        for (int column = 0; columns != null && column < 256; column++) {
            int x = column / 16;
            int z = column % 16;
            all.add(columns.owner(x, z));
            if (columns.owner(x, z) != LandPlan.IRIS) {
                all.addAll(List.of(columns.ground(x, z), columns.fluid(x, z), columns.top(x, z), columns.biome(x, z)));
            }
        }
        return all;
    }

    /** Patches of 36 blocks, which fit no cell, chunk or tile, in the order of the list and Iris around the middle and far out. */
    private static int number(int blockX, int blockZ) {
        int patchX = Math.floorDiv(blockX, PATCH);
        int patchZ = Math.floorDiv(blockZ, PATCH);
        return patchX < -2 || patchX == 0 && patchZ == 0 ? -1 : Math.floorMod(patchX * 5 + patchZ * 3 + patchX * patchZ, 5) - 1;
    }

    private static int owner(int blockX, int blockZ) {
        int number = number(blockX, blockZ);
        return number < 0 || number == 3 ? LandPlan.IRIS : number == 2 ? 1 : 0;
    }

    private static int distance(int blockX, int blockZ) {
        int owner = owner(blockX, blockZ);
        int best = Integer.MAX_VALUE;
        for (int x = -BORDER; x <= BORDER; x++) {
            for (int z = -BORDER; z <= BORDER; z++) {
                if (x * x + z * z < best && owner(blockX + x, blockZ + z) != owner) {
                    best = x * x + z * z;
                }
            }
        }
        return best > BORDER * BORDER ? Integer.MAX_VALUE : (int) Math.round(Math.sqrt(best));
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(20L, TimeUnit.SECONDS));
        } catch (InterruptedException error) {
            throw new AssertionError(error);
        }
    }

    private LandRegions regions() {
        return regions(withLand);
    }

    private LandRegions regions(List<IrisRegion> prepared) {
        ProceduralStream<IrisRegion> picked = ProceduralStream.of((x, z) -> {
            int number = number((int) Math.floor(x), (int) Math.floor(z));
            return number < 0 || number == 3 ? own : withLand.get(number);
        }, Interpolated.of(region -> 0D, value -> own));
        return new LandRegions(new LandRegions.Options(dimension(), null, null, picked, prepared, LandRegions.BareRegion.create(), budget));
    }

    private LandRuntime runtime(LandRegions regions, LandRuntime shared) {
        return LandRuntime.create(options(dimension(), regions, shared));
    }

    private LandRuntime.Options options(IrisDimension dimension, LandRegions regions, LandRuntime shared) {
        return new LandRuntime.Options(dimension, SEED, regions, (x, z) -> 80D, budget, name -> {
            asked.add(name);
            return files;
        }, shared);
    }

    private static IrisDimension dimension() {
        return new IrisDimension().setFluidHeight(FLUID).setDimensionHeight(new IrisRange(-96, 384));
    }

    private static IrisRegion region(String key, String dimension, int border) {
        IrisRegion region = new IrisRegion();
        region.setLoadKey(key);
        region.setName(key);
        return region.setLand(new IrisRegionLand().setDimension(dimension).setBorder(border).setBend(0D));
    }
}
