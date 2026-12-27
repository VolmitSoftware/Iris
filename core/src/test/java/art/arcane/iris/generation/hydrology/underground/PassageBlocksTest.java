package art.arcane.iris.generation.hydrology.underground;

import art.arcane.iris.generation.hydrology.grid.CavePassages;
import art.arcane.iris.generation.hydrology.grid.DemGrid;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PassageBlocksTest {
    private static final int WORLD = 384;

    private final Set<String> carved = new HashSet<>();

    private PassageBlocks blocks() {
        CavePassages passages = (chunkX, chunkZ, surface, lowest, highest, opened) -> {
            assertEquals(90, surface[0]);
            for (int y = lowest; y <= highest; y++) {
                assertTrue("carved twice " + chunkX + " " + y + " " + chunkZ, carved.add(chunkX + " " + y + " " + chunkZ));
                for (int column = 0; column < 256; column++) {
                    if (hollow((chunkX << 4) + (column >> 4), y, (chunkZ << 4) + (column & 15))) {
                        opened.open(column >> 4, y, column & 15);
                    }
                }
            }
        };
        DemGrid ground = new DemGrid(-512, -512, 8, 129, 129);
        Arrays.fill(ground.values(), 90.7f);
        return new PassageBlocks(passages, new RockCover(ground, List.of(), List.of()), WORLD);
    }

    private static boolean hollow(int x, int y, int z) {
        return y >= 40 && y < 60 && Math.floorMod(x * 7 + y * 3 + z * 5, 11) == 0;
    }

    @Test
    public void everyBlockIsWhatThePackCarves() {
        PassageBlocks blocks = blocks();
        for (int block = 0; block < 60_000; block++) {
            int x = block * 31 % 97 - 48;
            int y = block * 17 % 70 + 10;
            int z = block * 13 % 89 - 44;
            assertEquals(hollow(x, y, z), blocks.open(x, y, z));
        }
        assertFalse(blocks.open(0, -1, 0));
        assertFalse(blocks.open(0, 5000, 0));
    }

    @Test
    public void onlyTheHeightsInQuestionAreCarved() {
        PassageBlocks blocks = blocks();
        assertFalse(blocks.any(0, 0, 64, 90));
        assertEquals(32, carved.size());
        assertTrue(blocks.any(0, 0, 50, 90));
        assertEquals(48, carved.size());
        assertFalse(blocks.any(0, 0, -20, -1));
        assertTrue(blocks.any(0, 0, 0, 400));
        assertEquals(WORLD + 16, carved.size());
    }

    @Test
    public void groundPastTheMapHasNoPassages() {
        PassageBlocks blocks = blocks();
        assertFalse(blocks.any(40, 0, 0, 100));
        assertFalse(blocks.open(700, 50, 0));
        assertTrue(carved.isEmpty());
    }
}
