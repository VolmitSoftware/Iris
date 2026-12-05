package art.arcane.iris.generation.decoration;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class IrisSurfaceGroundTest {
    private static final SpawnGround STONE = ground(true, false, false, false);
    private static final SpawnGround GRASS = ground(true, true, false, false);
    private static final SpawnGround LAVA = ground(false, false, true, false);
    private static final SpawnGround WATER = ground(false, false, false, true);
    private static final SpawnGround AIR = ground(false, false, false, false);

    @Test
    public void eachSurfaceAcceptsItsGround() {
        assertAccepts(IrisSurface.LAND, true, true, false, false, false);
        assertAccepts(IrisSurface.OVERWORLD, true, true, false, true, false);
        assertAccepts(IrisSurface.ANIMAL, false, true, false, false, false);
        assertAccepts(IrisSurface.WATER, false, false, false, true, false);
        assertAccepts(IrisSurface.LAVA, false, false, true, false, false);
    }

    private static void assertAccepts(IrisSurface surface, boolean stone, boolean grass, boolean lava, boolean water, boolean air) {
        assertEquals(surface + " on stone", stone, surface.accepts(STONE));
        assertEquals(surface + " on grass", grass, surface.accepts(GRASS));
        assertEquals(surface + " in lava", lava, surface.accepts(LAVA));
        assertEquals(surface + " in water", water, surface.accepts(WATER));
        assertEquals(surface + " in air", air, surface.accepts(AIR));
    }

    private static SpawnGround ground(boolean solid, boolean animalGround, boolean lava, boolean water) {
        return new SpawnGround() {
            @Override
            public boolean solid() {
                return solid;
            }

            @Override
            public boolean animalGround() {
                return animalGround;
            }

            @Override
            public boolean lava() {
                return lava;
            }

            @Override
            public boolean water() {
                return water;
            }
        };
    }
}
