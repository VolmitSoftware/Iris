package art.arcane.iris.studio.bridge;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class WorldCaveTileTest {
    private static final int PLUS_X = 1;
    private static final int MINUS_X = 2;
    private static final int PLUS_Y = 4;
    private static final int MINUS_Y = 8;
    private static final int PLUS_Z = 16;
    private static final int MINUS_Z = 32;
    private static final int EVERY_FACE = 63;
    private static final int CELLS_HIGH = 8;

    @Test
    public void aCellBesideCarvedSpaceDrawsOnlyItsFacesAgainstRock() {
        WorldCaveTile tile = anchoredTile();
        for (int x = 5; x < 8; x++) {
            for (int y = 1; y < 4; y++) {
                for (int z = 5; z < 8; z++) {
                    tile.mark(x, y, z);
                }
            }
        }

        Map<List<Integer>, Integer> faces = drawnFaces(tile);

        assertFalse("a cell with carved space all around is not sent", faces.containsKey(List.of(6, 2, 6)));
        assertEquals(Integer.valueOf(PLUS_Y), faces.get(List.of(6, 3, 6)));
        assertEquals(Integer.valueOf(PLUS_X | PLUS_Y | PLUS_Z), faces.get(List.of(7, 3, 7)));
    }

    @Test
    public void aCellOnTheTilesSideAlsoDrawsThatSide() {
        WorldCaveTile tile = anchoredTile();
        tile.mark(0, 2, 9);

        assertEquals(Integer.valueOf(EVERY_FACE), drawnFaces(tile).get(List.of(0, 2, 9)));
    }

    @Test
    public void theDimensionsBottomCountsAsRock() {
        WorldCaveTile tile = anchoredTile();
        tile.mark(4, 0, 4);
        tile.mark(4, 1, 4);

        assertEquals(Integer.valueOf(PLUS_X | MINUS_X | MINUS_Y | PLUS_Z | MINUS_Z), drawnFaces(tile).get(List.of(4, 0, 4)));
    }

    /** A level 0 tile with a cell carved in its corner, so the encoded positions are the tile's own. */
    private static WorldCaveTile anchoredTile() {
        WorldCaveTile tile = new WorldCaveTile(0, 0, 0, -64, CELLS_HIGH);
        tile.mark(0, 0, 0);
        return tile;
    }

    private static Map<List<Integer>, Integer> drawnFaces(WorldCaveTile tile) {
        ByteBuffer bytes = ByteBuffer.wrap(tile.outside().encode(new Gson())).order(ByteOrder.LITTLE_ENDIAN);
        int headerLength = bytes.getInt();
        byte[] header = new byte[headerLength];
        bytes.get(header);
        int blockCount = JsonParser.parseString(new String(header, StandardCharsets.UTF_8)).getAsJsonObject().get("blockCount").getAsInt();
        bytes.position((Integer.BYTES + headerLength + Integer.BYTES - 1) / Integer.BYTES * Integer.BYTES);
        int[][] positions = new int[blockCount][];
        for (int cell = 0; cell < blockCount; cell++) {
            positions[cell] = new int[]{bytes.getInt(), bytes.getInt(), bytes.getInt(), bytes.getInt()};
        }
        Map<List<Integer>, Integer> faces = new HashMap<>();
        for (int[] position : positions) {
            faces.put(List.of(position[0], position[1], position[2]), bytes.get() & 0xFF);
        }
        assertEquals("one byte of faces per cell", 0, bytes.remaining());
        return faces;
    }
}
