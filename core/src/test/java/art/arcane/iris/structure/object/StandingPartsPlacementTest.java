package art.arcane.iris.structure.object;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.testsupport.CompatTestPlatform;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.IntBinaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StandingPartsPlacementTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    private static final int LAND = 100;

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private IrisSettings previousSettings;
    private CompatTestPlatform platform;
    private IrisData data;

    @Before
    public void openPack() throws Exception {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        platform = CompatTestPlatform.bind(folder.newFolder("data"), List.of("minecraft:air", "minecraft:stone", "minecraft:pink_petals"));
        File pack = folder.newFolder("pack");
        CompatTestPlatform.write(pack, "procedural/posts.json", recipe("""
                {"role":"rock","blocks":[{},{"up":1},{"up":2},{"right":5},{"right":5,"up":1},{"right":5,"up":3},{"right":-5},{"right":-5,"up":1}]}"""));
        CompatTestPlatform.write(pack, "procedural/bridge.json", recipe("""
                {"role":"rock","blocks":[{},{"up":1},{"right":1,"up":1},{"right":2,"up":1},{"right":3,"up":1},{"right":3}]}"""));
        CompatTestPlatform.write(pack, "procedural/pair.json", recipe("""
                {"role":"rock","blocks":[{"right":-3},{"right":-3,"up":1},{"right":3},{"right":3,"up":1}]}"""));
        String mushroom = """
                {"role":"rock","blocks":[{},{"up":1},{"up":2},{"up":2,"right":1},{"up":2,"right":-1}]}""";
        CompatTestPlatform.write(pack, "procedural/mushrooms.json", recipe(mushroom + "," + """
                {"cluster":{"layout":"LINE","count":2,"radius":3,"facing":90,"part":%s}}""".formatted(mushroom)));
        CompatTestPlatform.write(pack, "procedural/crowded.json", recipe(mushroom + "," + """
                {"cluster":{"layout":"LINE","count":2,"radius":2,"facing":90,"part":%s}}""".formatted(mushroom)));
        CompatTestPlatform.write(pack, "procedural/crown.json", recipe("""
                {"role":"rock","blocks":[{},{"up":1},{"up":2},{"up":3}]},
                {"cluster":{"layout":"LINE","count":2,"radius":1,"facing":90,"part":{"role":"rock","blocks":[{"up":3}]}}},
                {"cluster":{"layout":"LINE","count":2,"radius":4,"facing":90,"part":{"role":"rock","blocks":[{}]}}}"""));
        CompatTestPlatform.write(pack, "procedural/tower.json", recipe("""
                {"role":"rock","box":{"width":3,"height":32,"depth":3}}"""));
        CompatTestPlatform.write(pack, "procedural/hull.json", recipe("""
                {"role":"rock","box":{"width":17,"height":5,"depth":5}}"""));
        CompatTestPlatform.write(pack, "procedural/ship.json", recipe("""
                {"role":"rock","box":{"width":17,"height":12,"depth":5}}"""));
        CompatTestPlatform.write(pack, "procedural/petals.json", """
                {"variants":1,"seed":3,"materials":[{"role":"rock","block":"minecraft:stone"}],"parts":[{"role":"rock","blocks":[{},{"up":1}]}],
                "decorations":[{"at":"GROUND","block":"minecraft:pink_petals","chance":1,"radius":4}]}""");
        data = IrisData.openRuntime(pack);
    }

    @After
    public void closePack() {
        data.close();
        platform.unbind();
        IrisSettings.settings = previousSettings;
    }

    @Test
    public void onLevelGroundEveryPartStandsAtTheSameHeight() {
        Map<Integer, List<Integer>> columns = columns(place("procedural/posts", (x, z) -> LAND));
        assertEquals(Map.of(-5, List.of(101, 102), 0, List.of(101, 102, 103), 5, List.of(101, 102, 104)), columns);
    }

    @Test
    public void onASlopeEverySeparatePartRestsOnItsOwnGround() {
        Map<Integer, List<Integer>> columns = columns(place("procedural/posts", (x, z) -> LAND + x));
        assertEquals("the loose block goes with the post it is over",
                Map.of(-5, List.of(96, 97), 0, List.of(101, 102, 103), 5, List.of(106, 107, 109)), columns);
    }

    @Test
    public void partsThatTouchStayTogether() {
        IntBinaryOperator slope = (x, z) -> LAND - x;
        Map<Integer, List<Integer>> columns = columns(place("procedural/bridge", slope));
        assertEquals("the deck is level", 1, columns.values().stream().map(List::getLast).distinct().count());
        assertEquals("the lower end is on the ground", slope.applyAsInt(1, 0) + 1, (int) columns.get(1).getFirst());
        assertEquals("the upper end is in it", columns.get(1), columns.get(-2));
    }

    @Test
    public void copiesThatOnlyTouchStandAlone() {
        IntBinaryOperator slope = (x, z) -> LAND + x + z;
        Slope land = place("procedural/mushrooms", slope);
        Map<Cell, NativeBlockState> written = land.written;
        assertEquals(15, written.size());
        List<Cell> stems = written.keySet().stream().filter(cell -> written.containsKey(new Cell(cell.x(), cell.y() + 2, cell.z()))).toList();
        assertEquals(3, stems.size());
        stems.forEach(stem -> assertEquals(slope.applyAsInt(stem.x(), stem.z()) + 1, stem.y()));
    }

    @Test
    public void copiesThatGrowIntoEachOtherStayOne() {
        Slope land = place("procedural/crowded", (x, z) -> LAND + x + z);
        assertEquals("one height for all caps", 1, land.written.keySet().stream()
                .filter(cell -> !land.written.containsKey(new Cell(cell.x(), cell.y() + 1, cell.z()))).map(Cell::y).distinct().count());
    }

    @Test
    public void copiesUpInTheCrownStayWithTheStem() {
        IntBinaryOperator slope = (x, z) -> LAND + 2 * (x + z);
        Set<Cell> written = place("procedural/crown", slope).written.keySet();
        assertEquals(3, written.stream().filter(cell -> cell.y() == LAND + 4).count());
        assertEquals("two copies on the ground and the stem", 3,
                written.stream().filter(cell -> cell.y() == slope.applyAsInt(cell.x(), cell.z()) + 1).count());
    }

    @Test
    public void aFlippedObjectSettlesTheSame() {
        IrisObject flipped = MirrorImages.of(data.getObjectLoader().load("procedural/mushrooms"));
        IntBinaryOperator hill = (x, z) -> LAND + x + z;
        Slope slope = new Slope(hill, x -> false);
        assertTrue(flipped.place(0, 0, slope, placement(), new RNG(1), data) >= 0);
        assertEquals(3, slope.written.keySet().stream().filter(cell -> cell.y() == hill.applyAsInt(cell.x(), cell.z()) + 1
                && slope.written.containsKey(new Cell(cell.x(), cell.y() + 2, cell.z()))).count());
    }

    @Test
    public void nothingInTheMiddleStillPutsBothPartsOnTheGround() {
        IntBinaryOperator hill = (x, z) -> LAND - Math.abs(x);
        Map<Integer, List<Integer>> columns = columns(place("procedural/pair", hill));
        columns.forEach((x, blocks) -> assertEquals(hill.applyAsInt(x, 0) + 1, (int) blocks.getFirst()));
        assertEquals(2, columns.size());
    }

    @Test
    public void aPartOverWaterIsLeftOut() {
        Slope slope = new Slope((x, z) -> x > 3 ? LAND - 1 : LAND, x -> x > 3);
        place("procedural/posts", slope);
        assertEquals(new TreeSet<>(List.of(-5, 0)), new TreeSet<>(columns(slope).keySet()));
    }

    @Test
    public void underWaterOnlyThePartsWithWaterAboveThemStand() {
        Slope sea = new Slope((x, z) -> LAND, x -> true, LAND + 4);

        assertTrue(sink("procedural/posts", sea));

        assertEquals("the tallest part would reach the surface", Map.of(-5, List.of(101, 102), 0, List.of(101, 102, 103)), columns(sea));
    }

    @Test
    public void anObjectThatWouldMostlyBeLeftOutIsNotSunkAtAll() {
        for (int surface = LAND + 1; surface <= LAND + 3; surface++) {
            Slope sea = new Slope((x, z) -> LAND, x -> true, surface);
            assertFalse(sink("procedural/posts", sea));
            assertTrue(sea.written.isEmpty());
        }
    }

    @Test
    public void overATallObjectAreThreeBlocksOfWater() {
        assertFalse(sink("procedural/tower", new Slope((x, z) -> LAND, x -> true, LAND + 34)));
        assertTrue(sink("procedural/tower", new Slope((x, z) -> LAND, x -> true, LAND + 35)));
    }

    @Test
    public void aHullIsNeitherRunIntoASteepShoreNorHungOverAnEdge() {
        assertTrue(sink("procedural/hull", new Slope((x, z) -> LAND + Math.floorDiv(x, 8), x -> true, LAND + 40)));
        assertFalse(sink("procedural/hull", new Slope((x, z) -> LAND + Math.floorDiv(x, 2), x -> true, LAND + 40)));
        assertFalse("a cliff over half of it", sink("procedural/hull", new Slope((x, z) -> x > 3 ? LAND + 9 : LAND, x -> true, LAND + 40)));
        assertFalse("an edge under half of it", sink("procedural/hull", new Slope((x, z) -> x > 3 ? LAND - 9 : LAND, x -> true, LAND + 40)));
    }

    @Test
    public void aTallHullIsNotSunkToTheLowSideOfASlope() {
        Slope sea = new Slope((x, z) -> LAND + Math.floorDiv(x, 4), x -> true, LAND + 40);
        assertTrue(sink("procedural/ship", sea));
        assertEquals("one below the ground in its middle", LAND, sea.written.keySet().stream().mapToInt(Cell::y).min().orElseThrow());
    }

    @Test
    public void whatIsForcedStandsOutOfTheWater() {
        Slope sea = new Slope((x, z) -> LAND, x -> true, LAND + 1);
        assertTrue(data.getObjectLoader().load("procedural/posts").place(0, 0, sea, placement().setUnderwater(true).setForcePlace(true), new RNG(1), data) >= 0);
        assertEquals(3, columns(sea).size());
    }

    @Test
    public void petalsLieOnTheGroundOfTheirOwnColumn() {
        IntBinaryOperator hill = (x, z) -> LAND + x + z;
        Slope slope = place("procedural/petals", hill);
        List<Cell> petals = petals(slope);
        assertEquals("every column in the radius but the stem's", 48, petals.size());
        petals.forEach(petal -> assertEquals(hill.applyAsInt(petal.x(), petal.z()) + 1, petal.y()));
    }

    @Test
    public void petalsDoNotFallOffACliffOrIntoWater() {
        Slope slope = new Slope((x, z) -> x > 2 ? LAND - 30 : LAND, x -> x < -2);
        place("procedural/petals", slope);
        assertEquals(new TreeSet<>(List.of(-2, -1, 0, 1, 2)), petals(slope).stream().map(Cell::x).collect(java.util.stream.Collectors.toCollection(TreeSet::new)));
    }

    @Test
    public void aSavedObjectKeepsItsHeight() {
        IrisObject saved = data.getObjectLoader().load("procedural/posts").copy();
        saved.setRecipe(null);
        Slope slope = new Slope((x, z) -> LAND + x, x -> false);
        assertTrue(saved.place(0, 0, slope, placement(), new RNG(1), data) >= 0);
        assertEquals(1, columns(slope).values().stream().map(List::getFirst).distinct().count());
    }

    private Slope place(String key, IntBinaryOperator land) {
        return place(key, new Slope(land, x -> false));
    }

    private Slope place(String key, Slope slope) {
        assertTrue(data.getObjectLoader().load(key).place(0, 0, slope, placement(), new RNG(1), data) >= 0);
        return slope;
    }

    private boolean sink(String key, Slope sea) {
        return data.getObjectLoader().load(key).place(0, 0, sea, placement().setUnderwater(true), new RNG(1), data) >= 0;
    }

    private static List<Cell> petals(Slope slope) {
        return slope.written.entrySet().stream().filter(entry -> entry.getValue().key().contains("petals")).map(Map.Entry::getKey).toList();
    }

    private static IrisObjectPlacement placement() {
        return new IrisObjectPlacement().setPlace(new KList<>("procedural/posts"));
    }

    private static Map<Integer, List<Integer>> columns(Slope slope) {
        Map<Integer, List<Integer>> columns = new TreeMap<>();
        slope.written.forEach((position, state) -> columns.merge(position.x(), List.of(position.y()), StandingPartsPlacementTest::joined));
        return columns;
    }

    private static List<Integer> joined(List<Integer> one, List<Integer> other) {
        return java.util.stream.Stream.concat(one.stream(), other.stream()).sorted().toList();
    }

    private static String recipe(String part) {
        return """
                {"variants":1,"seed":3,"materials":[{"role":"rock","block":"minecraft:stone"}],"parts":[%s]}""".formatted(part);
    }

    private record Cell(int x, int y, int z) {
    }

    private static final class Slope implements IObjectPlacer {
        private final IntBinaryOperator land;
        private final java.util.function.IntPredicate water;
        private final int surface;
        private final Map<Cell, NativeBlockState> written = new java.util.HashMap<>();

        private Slope(IntBinaryOperator land, java.util.function.IntPredicate water) {
            this(land, water, 0);
        }

        private Slope(IntBinaryOperator land, java.util.function.IntPredicate water, int surface) {
            this.land = land;
            this.water = water;
            this.surface = surface;
        }

        @Override
        public int getHighest(int x, int z, IrisData data) {
            return land.applyAsInt(x, z);
        }

        @Override
        public int getHighest(int x, int z, IrisData data, boolean ignoreFluid) {
            return land.applyAsInt(x, z);
        }

        @Override
        public void set(int x, int y, int z, NativeBlockState state) {
            written.put(new Cell(x, y, z), state);
        }

        @Override
        public NativeBlockState get(int x, int y, int z) {
            return written.get(new Cell(x, y, z));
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
            return y <= land.applyAsInt(x, z);
        }

        @Override
        public boolean isUnderwater(int x, int z) {
            return water.test(x);
        }

        @Override
        public int getFluidHeight() {
            return surface;
        }

        @Override
        public boolean isDebugSmartBore() {
            return false;
        }

        @Override
        public void setTile(int x, int y, int z, art.arcane.iris.generation.block.TileData tile) {
        }

        @Override
        public <T> void setData(int x, int y, int z, T value) {
        }

        @Override
        public <T> T getData(int x, int y, int z, Class<T> type) {
            return null;
        }

        @Override
        public Engine getEngine() {
            return null;
        }
    }
}
