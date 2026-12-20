package art.arcane.iris.localization;

import art.arcane.iris.pack.PackValidationResult;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class ChatReportTest {
    @Test
    public void severitySurvivesPlainConsoleAndPlayerRendering() {
        var blocked = new PackValidationResult("mountains", List.of("bad reference"), List.of(), 0);
        var warning = new PackValidationResult("hills", List.of(), List.of("old key"), 0);
        for (var result : List.of(blocked, warning)) {
            String console = ChatReport.packSummary(result, false);
            assertTrue(console, console.startsWith(result.isLoadable() ? "[Warning]" : "[Error]"));
            assertTrue(console, console.contains(result.getPackName()));
            assertEquals(console, C.stripColor(ChatReport.packSummary(result, true)));
            assertTrue(console.chars().allMatch(c -> c >= 32 && c <= 126));
        }
    }
}
