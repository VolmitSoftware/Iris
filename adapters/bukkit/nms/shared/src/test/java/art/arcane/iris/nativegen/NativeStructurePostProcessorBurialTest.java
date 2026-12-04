package art.arcane.iris.nativegen;

import art.arcane.volmlib.nativelib.v26_3_R1.terrain.NativeStructureVerticalPlacer;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class NativeStructurePostProcessorBurialTest extends NativeSurfaceTerrainSupport {
    @Test
    public void preserveSourceYSkipsBurialAndKeepsTheVanillaStartY() {
        StructureStart start = desertStart();
        int minY = start.getBoundingBox().minY();

        int offset = NativeStructureVerticalPlacer.applyVerticalShift(
                start, 0, -64, 320, true, true, null, (x, z) -> 40);

        assertEquals(0, offset);
        assertEquals(minY, start.getBoundingBox().minY());
    }

    @Test
    public void preserveSourceYStillAppliesAnExplicitShift() {
        StructureStart start = desertStart();
        int minY = start.getBoundingBox().minY();

        int offset = NativeStructureVerticalPlacer.applyVerticalShift(
                start, -8, -64, 320, true, true, null, (x, z) -> 40);

        assertEquals(-8, offset);
        assertEquals(minY - 8, start.getBoundingBox().minY());
    }

    @Test
    public void burialStillSinksTheStructureBelowTheLowestTerrainColumn() {
        StructureStart start = desertStart();
        int minY = start.getBoundingBox().minY();
        int maxY = start.getBoundingBox().maxY();
        int expected = 40 - 1 - maxY;

        int offset = NativeStructureVerticalPlacer.applyVerticalShift(
                start, 0, -64, 320, true, false, null, (x, z) -> 40);

        assertEquals(expected, offset);
        assertEquals(minY + expected, start.getBoundingBox().minY());
    }

    @Test
    public void unfittableBurialClampsToTheWorldFloorInsteadOfAborting() {
        StructureStart start = desertStart();
        int minY = start.getBoundingBox().minY();
        int worldMinY = minY - 4;

        int offset = NativeStructureVerticalPlacer.applyVerticalShift(
                start, 0, worldMinY, 320, true, false, null, (x, z) -> worldMinY);

        assertEquals(-4, offset);
        assertEquals(worldMinY, start.getBoundingBox().minY());
    }
}
