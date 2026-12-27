package art.arcane.iris.structure.placement;

import art.arcane.iris.generation.datapack.terrain.LandBend;
import art.arcane.iris.generation.land.SampleLand;
import art.arcane.iris.structure.layout.LayoutTerrain;
import art.arcane.iris.structure.layout.NaturalGround;
import art.arcane.iris.testsupport.LandScene;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.nativelib.terrain.structure.StructureStrata;
import art.arcane.volmlib.util.math.RNG;
import org.junit.ClassRule;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class LandStructureGroundTest {
    private static final int LOW_X = SampleLand.LOW_X + 8;
    private static final int SEA_X = SampleLand.SEA_X + 8;
    private static final int Z = 40;

    @ClassRule
    public static final PlatformBinding PLATFORM = LandScene.platform();

    @Test
    public void groundThatAStructureMovesKeepsTheSoilOfTheLand() {
        LandScene scene = new LandScene((x, z) -> 0);
        int ground = LandScene.MIN_HEIGHT + scene.ground(50, Z);
        for (int surface : new int[]{ground - 6, ground, ground + 9}) {
            StructureStrata.Column column = IrisStructureStrata.world(scene.engine).column(50, Z, surface, false);
            int dirt = column.soilDepth() - 1;
            assertTrue("dirt " + dirt, dirt > 0);
            assertSame(LandScene.state("grass_block"), column.block(surface));
            assertSame(LandScene.state("dirt"), column.block(surface - dirt));
            assertSame(LandScene.state("stone"), column.block(surface - dirt - 1));
            assertSame(LandScene.state("stone"), column.block(surface - 40));
        }
    }

    @Test
    public void groundThatAStructureMovesHasNoBedrockOfTheLand() {
        for (LandBend bend : new LandBend[]{(x, z) -> 0, (x, z) -> -15, (x, z) -> 60}) {
            LandScene scene = new LandScene(bend).withBedrock();
            int ground = LandScene.MIN_HEIGHT + scene.ground(50, Z);
            for (int surface : new int[]{ground - 6, ground, ground + 9}) {
                StructureStrata.Column column = IrisStructureStrata.world(scene.engine).column(50, Z, surface, false);
                for (int y = surface; y > LandScene.MIN_HEIGHT; y--) {
                    assertSame("Y " + y + " under " + surface, LandScene.state("stone"), column.block(y));
                }
            }
        }
    }

    @Test
    public void dryGroundBelowTheSeaIsNotWater() {
        LandScene scene = new LandScene((x, z) -> -10);
        LayoutTerrain terrain = new NaturalGround(scene.engine, "camp", ground -> true);
        assertEquals(69 - 10 + SampleLand.OFFSET, terrain.ground(LOW_X, Z));
        assertTrue(terrain.ground(LOW_X, Z) < SampleLand.FLUID_HEIGHT);
        assertEquals(LayoutTerrain.DRY, terrain.waterSurface(LOW_X, Z));
        assertEquals(SampleLand.FLUID_HEIGHT, terrain.waterSurface(SEA_X, Z));

        assertFalse(isSubmerged(scene, terrain, LOW_X));
        assertTrue(isSubmerged(scene, terrain, SEA_X));
    }

    private static boolean isSubmerged(LandScene scene, LayoutTerrain terrain, int x) {
        return IrisStructureLocator.isNaturallySubmerged(scene.engine, new IrisStructurePlacement(),
                new IrisStructureLocator.Start("camp", null, new RNG(1L), 1L, x, terrain.ground(x, Z), Z));
    }
}
