package art.arcane.iris.probe.cave;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class CaveCensusRunsTest {
    @Test
    public void runsSplitWhereTheKeyChangesAndMarkTheOnesTheLineCuts() {
        assertEquals(List.of("7@0x2 cut", "3@2x3", "7@5x1", "3@6x2 cut"), scan(7, 7, 3, 3, 3, 7, 3, 3));
        assertEquals(List.of("5@0x3 cut"), scan(5, 5, 5));
        assertEquals(List.of(), scan());
    }

    @Test
    public void onlyTheRequestedPartOfTheLineIsRead() {
        List<String> found = new ArrayList<>();
        CaveRuns.scan(new int[]{1, 1, 2, 2, 9, 9}, 4, (int key, int start, int length, boolean cut) -> found.add(key + "x" + length));
        assertEquals(List.of("1x2", "2x2"), found);
    }

    @Test
    public void percentilesAreTheNearestRankAndIgnoreInsertionOrder() {
        CaveLengths lengths = lengths(9, 1, 3, 2, 40);
        assertEquals(5L, lengths.count());
        assertEquals(3, lengths.percentile(0.5D));
        assertEquals(40, lengths.percentile(0.95D));
        assertEquals(40, lengths.max());
        assertEquals(11D, lengths.mean(), 1.0E-9D);
    }

    @Test
    public void theCellWeightedMedianFollowsWhereTheOpenCellsAre() {
        CaveLengths lengths = lengths(1, 1, 1, 1, 1, 1, 30);
        assertEquals(1, lengths.percentile(0.5D));
        assertEquals("30 of the 36 cells sit in the tall run", 30, lengths.cellPercentile(0.5D));
    }

    @Test
    public void mergingAddsBothSamplesAndEmptySamplesReadAsZero() {
        CaveLengths merged = lengths(2, 2);
        merged.merge(lengths(8));
        assertEquals(3L, merged.count());
        assertEquals(8, merged.max());
        CaveLengths empty = new CaveLengths();
        assertEquals(0, empty.percentile(0.5D));
        assertEquals(0, empty.cellPercentile(0.5D));
        assertEquals(0, empty.max());
        assertEquals(0D, empty.mean(), 0D);
    }

    private static CaveLengths lengths(int... values) {
        CaveLengths lengths = new CaveLengths();
        for (int value : values) {
            lengths.add(value);
        }
        return lengths;
    }

    private static List<String> scan(int... keys) {
        List<String> found = new ArrayList<>();
        CaveRuns.scan(keys, keys.length, (int key, int start, int length, boolean cut) ->
                found.add(key + "@" + start + "x" + length + (cut ? " cut" : "")));
        return found;
    }
}
