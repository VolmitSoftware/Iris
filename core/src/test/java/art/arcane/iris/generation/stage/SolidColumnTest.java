package art.arcane.iris.generation.stage;

import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

public class SolidColumnTest {
    private static final int HEIGHT = 200;
    private final NativeBlockState stone = state(true);
    private final NativeBlockState ore = state(true);
    private final NativeBlockState air = state(false);

    @Test
    public void openingsAndCeilingsAreTheOnesABlockByBlockScanFinds() {
        Random random = new Random(3L);
        for (int round = 0; round < 60; round++) {
            Hunk<NativeBlockState> output = column(random, 1 + random.nextInt(40));
            int top = round % 5 == 0 ? HEIGHT - 1 : random.nextInt(HEIGHT);
            for (int start = 1; start < HEIGHT; start += 1 + random.nextInt(9)) {
                SolidColumn column = new SolidColumn(output);
                CarveColumnMask passed = new CarveColumnMask();
                column.begin(0, 0, top, passed);
                int opening = start;
                while (opening <= top && (isSolid(output, opening) || !isSolid(output, opening - 1))) {
                    opening++;
                }
                assertEquals(Math.max(start, Math.min(opening, top + 1)), Math.max(start, column.nextOpening(start)));
                int ceiling = opening + 1;
                while (ceiling <= top && !isSolid(output, ceiling)) {
                    ceiling++;
                }
                if (opening <= top) {
                    assertEquals(Math.min(ceiling, top + 1), column.nextSolid(opening + 1));
                }
                for (int y = 0; y < HEIGHT; y++) {
                    assertEquals("y=" + y + " start=" + start + " top=" + top,
                            y >= start && y <= Math.min(ceiling, top) && isSolid(output, y), passed.contains(y));
                }
            }
        }
    }

    @Test
    public void aChangedColumnIsReadAgain() {
        Hunk<NativeBlockState> output = Hunk.newArrayHunk(1, HEIGHT, 1);
        for (int y = 0; y < HEIGHT; y++) {
            output.setRaw(0, y, 0, y == 10 ? air : stone);
        }
        SolidColumn column = new SolidColumn(output);
        column.begin(0, 0, HEIGHT - 1, null);
        assertEquals(10, column.nextOpening(1));
        assertEquals(11, column.nextSolid(11));

        output.setRaw(0, 12, 0, air);
        column.changed(12);

        assertEquals(12, column.nextOpening(12));
        assertEquals(13, column.nextSolid(13));
    }

    private Hunk<NativeBlockState> column(Random random, int longest) {
        Hunk<NativeBlockState> output = Hunk.newArrayHunk(1, HEIGHT, 1);
        NativeBlockState state = stone;
        int left = 0;
        for (int y = 0; y < HEIGHT; y++) {
            if (left-- == 0) {
                state = state == air ? random.nextBoolean() ? stone : ore : air;
                left = random.nextInt(longest);
            }
            output.setRaw(0, y, 0, state);
        }
        return output;
    }

    private static boolean isSolid(Hunk<NativeBlockState> output, int y) {
        return output.getRaw(0, y, 0).isSolid();
    }

    private static NativeBlockState state(boolean solid) {
        NativeBlockState state = mock(NativeBlockState.class);
        doReturn(solid).when(state).isSolid();
        return state;
    }
}
