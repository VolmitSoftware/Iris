package art.arcane.iris.generation.mantle;

import art.arcane.iris.world.storage.matter.IrisMatterSupport;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.IrisMatter;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import org.junit.Before;
import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class CaveCellBufferTest {
    private static final int HEIGHT = 48;

    private Matter[] sections;
    private MantleChunk<Matter> chunk;

    @Before
    @SuppressWarnings("unchecked")
    public void createChunk() {
        IrisMatterSupport.ensureRegistered();
        sections = new Matter[HEIGHT >> 4];
        chunk = mock(MantleChunk.class);
        when(chunk.get(anyInt())).thenAnswer(call -> sections[call.<Integer>getArgument(0)]);
        when(chunk.getOrCreate(anyInt())).thenAnswer(call -> {
            int index = call.getArgument(0);
            if (sections[index] == null) {
                sections[index] = new IrisMatter(16, 16, 16);
            }
            return sections[index];
        });
    }

    @Test
    public void readsAndEndsLikeASinkThatWritesBlockByBlock() {
        Random random = new Random(5L);
        MatterCavern[] cells = new MatterCavern[9];
        for (int index = 0; index < cells.length; index++) {
            cells[index] = new MatterCavern(true, index < 5 ? "" : "biome-" + index, (byte) (index % 4));
        }
        MatterCavern[] expected = new MatterCavern[HEIGHT << 8];
        for (int cave = 0; cave < 3; cave++) {
            CaveCellBuffer buffer = new CaveCellBuffer(chunk, HEIGHT);
            for (int step = 0; step < 20_000; step++) {
                int block = random.nextInt(expected.length);
                int x = block >> 4 & 15;
                int y = block >> 8;
                int z = block & 15;
                int action = random.nextInt(8);
                if (action == 0) {
                    buffer.fill(x, y, z);
                    expected[block] = null;
                } else if (action < 6) {
                    expected[block] = cells[random.nextInt(cave == 0 ? 1 : cells.length)];
                    buffer.set(x, y, z, expected[block]);
                }
                assertEquals(expected[block], buffer.cell(x, y, z));
                assertEquals(expected[block] != null, buffer.isOpen(x, y, z));
            }
            buffer.flush();
            CaveCellSink written = new MantleCaveCellSink(chunk, HEIGHT);
            for (int block = 0; block < expected.length; block++) {
                assertEquals(expected[block], written.cell(block >> 4 & 15, block >> 8, block & 15));
            }
        }
    }

    @Test
    public void sectionsWithoutCarvedBlocksStayUntouched() {
        CaveCellBuffer buffer = new CaveCellBuffer(chunk, HEIGHT);
        buffer.set(3, 20, 4, new MatterCavern(true, "", (byte) 3));

        buffer.flush();

        assertNull(sections[0]);
        assertNull(sections[2]);
    }
}
