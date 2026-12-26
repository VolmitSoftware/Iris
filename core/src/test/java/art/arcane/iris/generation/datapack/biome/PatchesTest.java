package art.arcane.iris.generation.datapack.biome;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class PatchesTest {
    /** The numbers are those of TerraBlender 26.3.0.0.11, over 16,384 cells each. */
    @Test
    public void patchesLieWhereTerraBlenderHasThem() {
        assertEquals(2360610103574999643L, hash(new Patches(1337L, 3, 10, 10, 8, 2)));
        assertEquals(2147832635441822537L, hash(new Patches(-8123456789012345678L, 0, 10, 13, 2)));
    }

    private static long hash(Patches patches) {
        long hash = 0L;
        for (int choice : patches.fill(-64, 32, 128)) {
            hash = hash * 31L + choice;
        }
        return hash;
    }

    @Test
    public void aRectangleHoldsWhatEachCellHasAlone() {
        for (int size : new int[]{0, 2, 5}) {
            Patches patches = new Patches(-7L, size, 10, 8, 2);
            for (int corner = -9; corner < 9; corner++) {
                int[] cells = patches.fill(corner, 3 - corner, 6);
                for (int x = 0; x < 6; x++) {
                    for (int z = 0; z < 6; z++) {
                        assertEquals(patches.at(corner + x, 3 - corner + z), cells[x * 6 + z]);
                    }
                }
            }
        }
    }

    @Test
    public void heavierChoicesCoverMore() {
        Patches patches = new Patches(1337L, 0, 6, 0, 3, 1);
        int[] cells = new int[4];
        for (int cell : patches.fill(-800, -800, 1600)) {
            cells[cell]++;
        }
        double all = 1600D * 1600D;
        assertEquals(0.6D, cells[0] / all, 0.05D);
        assertEquals(0, cells[1]);
        assertEquals(0.3D, cells[2] / all, 0.05D);
        assertEquals(0.1D, cells[3] / all, 0.03D);
    }

    @Test
    public void eachSizeDoublesThePatches() {
        int before = Integer.MAX_VALUE;
        for (int size = 0; size < 4; size++) {
            int borders = 0;
            int[] cells = new Patches(5L, size, 1, 1).fill(0, 0, 512);
            for (int i = 1; i < cells.length; i++) {
                borders += cells[i] == cells[i - 1] ? 0 : 1;
            }
            assertTrue(borders + " after " + before, borders * 1.5D < before);
            before = borders;
        }
    }
}
