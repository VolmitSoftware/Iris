package art.arcane.iris.structure.nativegen;

import art.arcane.iris.generation.context.IrisContext;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.terrain.IrisDimension;
import org.junit.Test;

import java.util.function.IntBinaryOperator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class NativeStructureGroundTest {
    private static final int BOTTOM = -64;
    private static final int GROUND = 150;
    private static final int FLUID = 127;

    @Test
    public void aStartIsRefusedWhereTheLandFallsFurtherThanItCanBeFitted() {
        for (double angle = 0D; angle < Math.PI; angle += 0.3D) {
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            assertFalse("gentle at " + angle, refuses((x, z) -> GROUND + (int) Math.round((x * dx + z * dz) * 0.3D), GROUND + 1));
            assertTrue("steep at " + angle, refuses((x, z) -> GROUND + (int) Math.round((x * dx + z * dz) * 0.8D), GROUND + 1));
        }
        assertTrue("a cliff beside it", refuses((x, z) -> x > 9 ? GROUND - 30 : GROUND, GROUND + 1));
        assertFalse("a cliff far away", refuses((x, z) -> x > 14 ? GROUND - 30 : GROUND, GROUND + 1));
    }

    @Test
    public void aStartOnACliffIsRefusedWhereverItLiesInItsBiomeCell() {
        IntBinaryOperator cliff = (x, z) -> GROUND + (x + z) * 3;
        for (int x = 0; x < 4; x++) {
            for (int z = 0; z < 4; z++) {
                assertTrue("at " + x + ", " + z, refuses(cliff, cliff.applyAsInt(x, z) + 1));
            }
        }
    }

    @Test
    public void onlyStartsOnTheGroundAreRefused() {
        IntBinaryOperator steep = (x, z) -> GROUND + x * 2;
        assertFalse("a mineshaft below the hill", refuses(steep, GROUND - 60));
        assertFalse("a ship on the sea", refuses((x, z) -> FLUID - 20 + x * 2, FLUID));
    }

    @Test
    public void theSeaBesideABeachIsNoSlope() {
        assertFalse(refuses((x, z) -> x > 4 ? FLUID - 40 : FLUID + 2, FLUID + 3));
    }

    @Test
    public void aQuestionFromOutsideTheGeneratorGetsTheBiomeItself() {
        assertFalse(NativeStructureGround.refuses(engine((x, z) -> GROUND + x * 2), 0, GROUND + 1 + BOTTOM, 0));
    }

    private static boolean refuses(IntBinaryOperator land, int internalY) {
        Engine engine = engine(land);
        try (IrisContext.Scope ignored = IrisContext.open(engine, 1L, null)) {
            return NativeStructureGround.refuses(engine, 0, internalY + BOTTOM, 0);
        }
    }

    private static Engine engine(IntBinaryOperator land) {
        Engine engine = mock(Engine.class);
        IrisDimension dimension = mock(IrisDimension.class);
        when(dimension.getFluidHeight()).thenReturn(FLUID);
        when(engine.getDimension()).thenReturn(dimension);
        when(engine.getMinHeight()).thenReturn(BOTTOM);
        when(engine.getHeight(anyInt(), anyInt(), anyBoolean())).thenAnswer(call -> land.applyAsInt(call.getArgument(0), call.getArgument(1)));
        assertEquals(land.applyAsInt(3, 4), Engine.hostHeight(engine, 3, 4, true));
        return engine;
    }
}
