package art.arcane.iris.world.history;

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.runtime.IrisEngineMantle;
import art.arcane.iris.world.storage.matter.IrisMatterSupport;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.mantle.runtime.MantleHooks;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

public class ChunkCellsTest {
    private static final int SECTIONS = 24;

    @BeforeClass
    public static void initializeMantleBlockState() throws Exception {
        NativeBlockState air = mock(NativeBlockState.class);
        try (MockedStatic<B> blocks = mockStatic(B.class)) {
            blocks.when(() -> B.getState("AIR")).thenReturn(air);
            Class.forName(EngineMantle.class.getName());
        }
        IrisMatterSupport.ensureRegistered();
    }

    @Test
    public void everyCellIsVisitedOnce() {
        for (int kinds : new int[]{1, 3, 40, 255, 256, 700}) {
            Map<Integer, MatterCavern> written = new HashMap<>();
            ChunkCells cells = new ChunkCells(chunk(kinds, written));
            for (int pass = 0; pass < 2; pass++) {
                Map<Integer, MatterCavern> visited = new HashMap<>();
                cells.forEach(MatterCavern.class, (int x, int y, int z, MatterCavern cavern) ->
                        assertNull(visited.put(y << 8 | z << 4 | x, cavern)));
                assertEquals(kinds + " kinds", written, visited);
            }
            cells.forEach(String.class, (int x, int y, int z, String marker) -> fail("Nothing of this kind was written"));
        }
    }

    private static MantleChunk<Matter> chunk(int kinds, Map<Integer, MatterCavern> written) {
        MantleChunk<Matter> chunk = new MantleChunk<>(SECTIONS, 1, 2, IrisEngineMantle.createRuntimeDataAdapter(null), MantleHooks.NONE);
        Random random = new Random(kinds);
        for (int cell = 0; cell < 9_000; cell++) {
            int x = random.nextInt(16);
            int z = random.nextInt(16);
            int y = random.nextInt(3) * 80 + random.nextInt(40);
            MatterCavern cavern = random.nextInt(9) == 0 ? null : new MatterCavern(true, "iris:cave_" + random.nextInt(kinds), (byte) 0);
            chunk.getOrCreate(y >> 4).<MatterCavern>slice(MatterCavern.class).set(x, y & 15, z, cavern);
            if (cavern == null) {
                written.remove(y << 8 | z << 4 | x);
            } else {
                written.put(y << 8 | z << 4 | x, cavern);
            }
        }
        return chunk;
    }
}
