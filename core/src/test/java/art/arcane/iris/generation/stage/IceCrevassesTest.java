package art.arcane.iris.generation.stage;

import art.arcane.iris.testsupport.KeyedBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import org.junit.Test;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class IceCrevassesTest {
    private final NativeBlockState air = new KeyedBlockState("minecraft:cave_air");
    private final NativeBlockState water = new KeyedBlockState("minecraft:water");
    private final NativeBlockState cap = new KeyedBlockState("minecraft:brittle_ice[age=1]");
    private final NativeBlockState stone = mock(NativeBlockState.class);

    private Hunk<NativeBlockState> shelf(boolean opening, boolean protectedFloor) {
        when(stone.isSolid()).thenReturn(true);
        var cracks = new IceCrevasses(21, -14, 23);
        Hunk<NativeBlockState> blocks = Hunk.newArrayHunk(16, 32, 16);
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            for (int y = 0; y < 20; y++) blocks.setRaw(x, y, z, stone);
            blocks.setRaw(x, 20, z, cap);
            cracks.floor(x, 20, z, cap, x == 8 && z == 8 ? 1 : 0);
        }
        if (opening) blocks.setRaw(8, 16, 9, air);
        cracks.carve(blocks, air, water, (x, y, z) -> protectedFloor && y == 16);
        return blocks;
    }

    @Test
    public void brittleRoofCoversAirAndASealedPool() {
        var blocks = shelf(false, false);
        int columns = 0;
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            assertSame(cap, blocks.getRaw(x, 20, z));
            if (blocks.getRaw(x, 19, z) != air) continue;
            columns++;
            assertTrue(x > 0 && z > 0 && x < 15 && z < 15);
            int depth = 0;
            for (int y = 10; y <= 19; y++) if (blocks.getRaw(x, y, z) == water) depth++;
            assertTrue(depth >= 4 && depth <= 6);
            assertSame(stone, blocks.getRaw(x, 9, z));
        }
        assertTrue(columns >= 6);
    }

    @Test
    public void rejectsOpenSidesAndProtectedRock() {
        assertSame(stone, shelf(true, false).getRaw(8, 19, 8));
        assertSame(stone, shelf(false, true).getRaw(8, 19, 8));
    }
}
