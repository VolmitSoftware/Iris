package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.datapack.material.BlockStates;
import art.arcane.iris.generation.datapack.terrain.LandBend;
import art.arcane.iris.generation.land.SampleLand;
import art.arcane.iris.testsupport.LandScene;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import org.junit.ClassRule;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ObjectTerrainSamplerLandTest {
    private static final LandBend SLOPE = (x, z) -> (x - 60) / 4 + z / 16;
    private static final int LOWEST_COMPARED = 190;
    private static final int HIGHEST_COMPARED = 380;
    /** The land Y of the lowest block of an island. */
    private static final int UNDERSIDE = 40;

    @ClassRule
    public static final PlatformBinding PLATFORM = LandScene.platform();

    @Test
    public void everyBlockIsTheOneThatTheFinishedLandHas() {
        LandScene scene = new LandScene(SLOPE);
        ObjectTerrainSampler sampler = new ObjectTerrainSampler(scene.engine);
        for (int[] chunk : new int[][]{{1, 2}, {2, 2}, {4, 5}, {6, 3}}) {
            Hunk<NativeBlockState> terrain = scene.terrain(chunk[0], chunk[1]);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = LOWEST_COMPARED; y < HIGHEST_COMPARED; y++) {
                        assertSame("chunk " + chunk[0] + ", " + chunk[1] + " at " + x + ", " + y + ", " + z, terrain.get(x, y, z),
                                sampler.block((chunk[0] << 4) + x, y, (chunk[1] << 4) + z, false, false));
                    }
                }
            }
        }
    }

    @Test
    public void theGroundIsGrassOnDirtOnTheSlopeToo() {
        for (LandBend bend : new LandBend[]{(x, z) -> 0, SLOPE}) {
            LandScene scene = new LandScene(bend);
            ObjectTerrainSampler sampler = new ObjectTerrainSampler(scene.engine);
            for (int x = SampleLand.FIRST; x < SampleLand.SEA_X; x += 3) {
                int ground = scene.ground(x, 16);
                assertSame(LandScene.state("grass_block"), sampler.block(x, ground, 16, true, false));
                assertSame(LandScene.state("dirt"), sampler.block(x, ground - 1, 16, false, true));
                assertNull(sampler.block(x, ground + 1, 16, false, false));
            }
        }
    }

    @Test
    public void theLowestRockGoesOnToTheBottomOfTheWorld() {
        LandScene scene = new LandScene((x, z) -> 0);
        ObjectTerrainSampler sampler = new ObjectTerrainSampler(scene.engine);
        int bottom = SampleLand.MIN_Y + SampleLand.OFFSET - LandScene.MIN_HEIGHT;
        for (int y : new int[]{1, bottom - 1, bottom, bottom + 1}) {
            assertSame(LandScene.state("stone"), sampler.block(50, y, 50, false, false));
        }
    }

    @Test
    public void onlyOpenBlocksUnderTheGroundAreCaves() {
        LandScene scene = new LandScene((x, z) -> 0);
        ObjectTerrainSampler sampler = new ObjectTerrainSampler(scene.engine);
        int ground = scene.ground(SampleLand.POND_X, SampleLand.POND_Z);
        assertEquals(LandScene.state("water"), sampler.block(SampleLand.POND_X, ground + 1, SampleLand.POND_Z, false, false));
        assertFalse("water over the ground", sampler.isLandCave(SampleLand.POND_X, ground + 1, SampleLand.POND_Z));
        assertFalse("the ground", sampler.isLandCave(SampleLand.POND_X, ground, SampleLand.POND_Z));
        assertFalse("Iris' own ground", sampler.isLandCave(0, 10, 0));
        assertTrue(scene.isLand(SampleLand.POND_X, SampleLand.POND_Z));
    }

    @Test
    public void belowAnIslandIsTheVoid() {
        LandScene scene = new LandScene((x, z) -> 0).with((landY, block) -> landY < UNDERSIDE ? BlockStates.AIR : block);
        ObjectTerrainSampler sampler = new ObjectTerrainSampler(scene.engine);
        int underside = UNDERSIDE + SampleLand.OFFSET - LandScene.MIN_HEIGHT;
        assertSame(LandScene.state("stone"), sampler.block(50, underside, 50, false, false));
        assertFalse(sampler.isLandCave(50, underside, 50));
        for (int y : new int[]{1, SampleLand.MIN_Y + SampleLand.OFFSET - LandScene.MIN_HEIGHT, underside - 1}) {
            assertNull("Y " + y, sampler.block(50, y, 50, false, false));
            assertTrue("Y " + y, sampler.isLandCave(50, y, 50));
        }
    }

    @Test
    public void bedrockOfTheLandIsWhatTheWorldShowsInItsPlace() {
        for (LandBend bend : new LandBend[]{(x, z) -> 0, SLOPE}) {
            LandScene scene = new LandScene(bend).withBedrock();
            ObjectTerrainSampler sampler = new ObjectTerrainSampler(scene.engine);
            Hunk<NativeBlockState> world = scene.painted(3, 3);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = 1; y < HIGHEST_COMPARED; y++) {
                        assertSame("at " + x + ", " + y + ", " + z, world.get(x, y, z), sampler.block(48 + x, y, 48 + z, false, false));
                    }
                }
            }
        }
    }
}
