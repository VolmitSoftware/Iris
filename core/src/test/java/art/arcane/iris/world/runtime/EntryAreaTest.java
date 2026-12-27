package art.arcane.iris.world.runtime;

import art.arcane.iris.generation.mantle.ChunkArea;
import art.arcane.volmlib.util.math.Position2;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class EntryAreaTest {
    @Test
    public void aPlayerNeedsTheChunksAroundTheEntryAndTheirTerrain() {
        EntryArea area = EntryArea.seenFrom(0, 0);

        assertEquals(9, area.finishedChunks().size());
        assertEquals(new ChunkArea(-3, -3, 3, 3), area.terrain());
        assertEquals(49, area.terrainChunks());
    }

    @Test
    public void aWorldNobodyEntersOnlyNeedsItsSpawnChunk() {
        EntryArea area = EntryArea.under(-1, 17);

        assertEquals(List.of("-1,1"), names(area));
        assertEquals(new ChunkArea(-3, -1, 1, 3), area.terrain());
        assertEquals(25, area.terrainChunks());
    }

    @Test
    public void theEntryChunkComesFirstAndTheCornersLast() {
        EntryArea area = EntryArea.seenFrom(170, -200);
        List<String> chunks = names(area);

        assertEquals("10,-13", chunks.getFirst());
        assertEquals(Set.of("9,-13", "11,-13", "10,-12", "10,-14"), new HashSet<>(chunks.subList(1, 5)));
        assertTrue(chunks.subList(5, 9).containsAll(List.of("9,-14", "9,-12", "11,-14", "11,-12")));
    }

    private static List<String> names(EntryArea area) {
        return area.finishedChunks().stream().map((Position2 chunk) -> chunk.getX() + "," + chunk.getZ()).toList();
    }
}
