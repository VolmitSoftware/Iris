package art.arcane.iris.generation.decoration;

import art.arcane.iris.testsupport.PlantBlockState;
import art.arcane.iris.testsupport.PlantPlatform;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Set;

import static org.junit.Assert.assertEquals;

public class StandingWaterTest {
    private static final int GROUND = 4;
    private static final int SURFACE = 9;
    private static final String AIR = "minecraft:air";
    private static final String WATER = "minecraft:water";
    private static final String STONE = "minecraft:stone";
    private static final String SEAGRASS = "minecraft:seagrass";
    private static final String DRY_STAIRS = "minecraft:oak_stairs[facing=north,waterlogged=false]";
    private static final String WET_STAIRS = "minecraft:oak_stairs[facing=north,waterlogged=true]";
    private static final String DRY_PICKLE = "minecraft:sea_pickle[pickles=2,waterlogged=false]";
    private static final String WET_PICKLE = "minecraft:sea_pickle[pickles=2,waterlogged=true]";

    private final Hunk<NativeBlockState> blocks = Hunk.newArrayHunk(16, 24, 16);
    private final StandingWater water = new StandingWater(blocks);
    private PlantPlatform platform;

    @Before
    public void fillSea() {
        platform = PlantPlatform.bind(Set.of(AIR, WATER));
        fill(WATER);
    }

    @After
    public void unbind() {
        platform.close();
    }

    @Test
    public void whatCanHoldWaterHoldsItUpToTheSurface() {
        for (int y = GROUND; y <= SURFACE + 2; y++) {
            put(3, y, 3, DRY_STAIRS);
            put(5, y, 5, WET_STAIRS);
        }

        water.settle();

        for (int y = GROUND; y <= SURFACE + 2; y++) {
            boolean wet = y > GROUND && y <= SURFACE;
            assertEquals("drawn dry at " + y, wet ? WET_STAIRS : DRY_STAIRS, at(3, y, 3));
            assertEquals("drawn wet at " + y, wet || y == GROUND ? WET_STAIRS : DRY_STAIRS, at(5, y, 5));
        }
    }

    @Test
    public void waterPlantsStandInWaterOrNotAtAll() {
        for (int y : new int[]{SURFACE, SURFACE + 1, SURFACE + 5}) {
            put(2, y, 2, SEAGRASS);
            put(4, y, 4, DRY_PICKLE);
            put(6, y, 6, WET_PICKLE);
            put(8, y, 8, "minecraft:tube_coral_fan[waterlogged=true]");
            put(10, y, 10, "minecraft:tube_coral_block");
        }

        water.settle();

        assertEquals(SEAGRASS, at(2, SURFACE, 2));
        assertEquals(WET_PICKLE, at(4, SURFACE, 4));
        assertEquals(WET_PICKLE, at(6, SURFACE, 6));
        for (int y : new int[]{SURFACE + 1, SURFACE + 5}) {
            for (int spot : new int[]{2, 4, 6, 8}) {
                assertEquals(AIR, at(spot, y, spot));
            }
            assertEquals("minecraft:tube_coral_block", at(10, y, 10));
        }
    }

    @Test
    public void waterDrawnWithTheObjectKeepsWhatStandsBesideAndUnderIt() {
        int pool = SURFACE + 6;
        put(4, pool, 4, WATER);
        put(5, pool, 4, SEAGRASS);
        put(6, pool, 4, WET_PICKLE);
        put(6, pool - 1, 4, WET_STAIRS);
        put(4, pool, 5, DRY_STAIRS);
        put(4, pool + 1, 4, WET_STAIRS);
        put(9, pool, 4, SEAGRASS);

        water.settle();

        assertEquals(SEAGRASS, at(5, pool, 4));
        assertEquals("the pickle is fed by the plant beside it", WET_PICKLE, at(6, pool, 4));
        assertEquals("water runs down", WET_STAIRS, at(6, pool - 1, 4));
        assertEquals("drawn dry beside the pool", DRY_STAIRS, at(4, pool, 5));
        assertEquals("water does not climb", DRY_STAIRS, at(4, pool + 1, 4));
        assertEquals(AIR, at(9, pool, 4));
    }

    @Test
    public void aRoomWithAirUnderWaterStaysDry() {
        put(6, SURFACE - 1, 6, DRY_STAIRS);
        put(7, SURFACE - 1, 6, "minecraft:void_air");
        put(7, SURFACE - 2, 6, DRY_STAIRS);
        put(9, SURFACE - 1, 6, DRY_STAIRS);
        put(7, SURFACE - 1, 9, DRY_STAIRS);
        put(7, SURFACE, 9, DRY_STAIRS);
        put(7, SURFACE - 1, 5, WET_STAIRS);

        water.settle();

        assertEquals("beside the air", DRY_STAIRS, at(6, SURFACE - 1, 6));
        assertEquals("under the air", DRY_STAIRS, at(7, SURFACE - 2, 6));
        assertEquals("drawn wet", WET_STAIRS, at(7, SURFACE - 1, 5));
        assertEquals("outside", WET_STAIRS, at(9, SURFACE - 1, 6));
        assertEquals(WET_STAIRS, at(7, SURFACE - 1, 9));
        assertEquals("the air over the sea dries nothing", WET_STAIRS, at(7, SURFACE, 9));
    }

    @Test
    public void whatWaterWashesOffIsLeftOutUnderWater() {
        String[] loose = {"minecraft:moss_carpet", "minecraft:short_grass", "minecraft:wall_torch[facing=north]", "minecraft:tall_grass[half=lower]"};
        String[] firm = {"minecraft:sugar_cane", "minecraft:mossy_cobblestone", "minecraft:oak_door[half=lower]"};
        for (int y : new int[]{GROUND, GROUND + 1, SURFACE, SURFACE + 1, SURFACE + 5}) {
            for (int spot = 0; spot < loose.length; spot++) {
                put(2 * spot, y, 2, loose[spot]);
            }
            for (int spot = 0; spot < firm.length; spot++) {
                put(2 * spot, y, 6, firm[spot]);
            }
        }

        water.settle();

        for (int y : new int[]{GROUND, GROUND + 1, SURFACE, SURFACE + 1, SURFACE + 5}) {
            for (int spot = 0; spot < loose.length; spot++) {
                assertEquals(loose[spot] + " at " + y, y == GROUND ? STONE : y <= SURFACE ? WATER : loose[spot], at(2 * spot, y, 2));
            }
            for (int spot = 0; spot < firm.length; spot++) {
                assertEquals(firm[spot] + " at " + y, firm[spot], at(2 * spot, y, 6));
            }
        }
    }

    @Test
    public void whatWaterWashesOffStandsInARoomWithAirUnderWater() {
        String carpet = "minecraft:moss_carpet";
        String torch = "minecraft:wall_torch[facing=north]";
        put(7, SURFACE - 3, 6, carpet);
        put(7, SURFACE - 2, 6, "minecraft:void_air");
        put(6, SURFACE - 2, 6, torch);
        put(12, SURFACE - 3, 6, carpet);

        water.settle();

        assertEquals("under the air", carpet, at(7, SURFACE - 3, 6));
        assertEquals("beside the air", torch, at(6, SURFACE - 2, 6));
        assertEquals("outside", WATER, at(12, SURFACE - 3, 6));
    }

    @Test
    public void aTallPlantLosesBothHalves() {
        for (int y : new int[]{SURFACE - 1, SURFACE, SURFACE + 1}) {
            put(2 * y - 10, y, 3, "minecraft:tall_grass[half=lower]");
            put(2 * y - 10, y + 1, 3, "minecraft:tall_grass[half=upper]");
        }

        water.settle();

        assertEquals("below", WATER, at(6, SURFACE - 1, 3));
        assertEquals("below", WATER, at(6, SURFACE, 3));
        assertEquals("on the surface", WATER, at(8, SURFACE, 3));
        assertEquals("on the surface", AIR, at(8, SURFACE + 1, 3));
        assertEquals("above", "minecraft:tall_grass[half=lower]", at(10, SURFACE + 1, 3));
        assertEquals("above", "minecraft:tall_grass[half=upper]", at(10, SURFACE + 2, 3));
    }

    @Test
    public void whatWaterWashesOffLeavesTheSeaFloorWhole() {
        put(4, GROUND, 4, "minecraft:fern");
        put(6, GROUND, 6, "minecraft:fern");
        put(6, GROUND + 1, 6, "minecraft:short_grass");
        put(8, GROUND, 8, "minecraft:fern");
        put(8, GROUND + 1, 8, "minecraft:mossy_cobblestone");
        put(10, GROUND - 1, 10, "minecraft:fern");

        water.settle();

        assertEquals("under water", STONE, at(4, GROUND, 4));
        assertEquals("under a plant in water", STONE, at(6, GROUND, 6));
        assertEquals("under a stone", "minecraft:fern", at(8, GROUND, 8));
        assertEquals("in the ground", "minecraft:fern", at(10, GROUND - 1, 10));
    }

    @Test
    public void whatIsWrittenOverALooseBlockStays() {
        put(4, SURFACE, 4, "minecraft:moss_carpet");
        put(4, SURFACE, 4, "minecraft:mossy_cobblestone");

        water.settle();

        assertEquals("minecraft:mossy_cobblestone", at(4, SURFACE, 4));
    }

    @Test
    public void lavaIsNoWater() {
        fill("minecraft:lava");

        put(3, SURFACE, 3, DRY_STAIRS);
        put(5, SURFACE, 5, WET_STAIRS);
        put(7, SURFACE, 7, SEAGRASS);
        put(9, SURFACE, 9, "minecraft:moss_carpet");
        water.settle();

        assertEquals("minecraft:moss_carpet", at(9, SURFACE, 9));
        assertEquals(DRY_STAIRS, at(3, SURFACE, 3));
        assertEquals(DRY_STAIRS, at(5, SURFACE, 5));
        assertEquals("minecraft:lava", at(7, SURFACE, 7));
    }

    private void fill(String fluid) {
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 0; y < blocks.getHeight(); y++) {
                    blocks.set(x, y, z, PlantBlockState.of(y <= GROUND ? STONE : y <= SURFACE ? fluid : AIR));
                }
            }
        }
    }

    private void put(int x, int y, int z, String state) {
        water.set(x, y, z, PlantBlockState.of(state));
    }

    private String at(int x, int y, int z) {
        return blocks.get(x, y, z).key();
    }
}
