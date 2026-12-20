package art.arcane.iris.generation.runtime;

import art.arcane.iris.localization.C;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class EngineMetricsReportTest {
    @Test
    public void timingsAreLocalToEachWorldAndNamesAreLiteral() {
        List<String> explored = new ArrayList<>();
        List<String> quiet = new ArrayList<>();
        EngineMetricsReport.printMetrics(explored::add, "test[2].east", 247, 10,
                Map.of("terrain", 3D, "decorations[0]", 1D));
        EngineMetricsReport.printMetrics(quiet::add, "quiet", 16, 0, Map.of("terrain", 0D, "empty", Double.NaN));

        String first = C.stripColor(String.join(" ", explored));
        String second = C.stripColor(String.join(" ", quiet));
        assertTrue(first, first.contains("test[2].east") && first.contains("247"));
        assertTrue(first, first.contains("terrain") && first.contains("75%") && first.contains("decorations[0]"));
        assertTrue(second, second.contains("quiet") && second.contains("16"));
        assertFalse(second, second.contains("247") || second.contains("NaN") || second.contains("terrain"));
    }
}
