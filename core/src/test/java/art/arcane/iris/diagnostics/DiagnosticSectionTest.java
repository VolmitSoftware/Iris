package art.arcane.iris.diagnostics;

import art.arcane.iris.localization.LegacyChatColor;
import art.arcane.iris.localization.ChatReport.ValuePart;
import org.junit.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;

public class DiagnosticSectionTest {
    private static final DiagnosticSection SECTION = new DiagnosticSection("System", List.of(
            new DiagnosticFact("CPU", List.of(ValuePart.warning("8 of 32 threads available"), ValuePart.muted(", "),
                    ValuePart.warning("limited"))),
            new DiagnosticFact("Disk", List.of(ValuePart.plain("world folder 212G free")))));

    @Test
    public void consoleReportAlignsLabelsAndColorsEachValuePart() {
        List<String> lines = SECTION.report().consoleLines();

        assertEquals(LegacyChatColor.LIGHT_PURPLE + "\u25c6 " + LegacyChatColor.LIGHT_PURPLE + "System", lines.get(0));
        assertEquals(LegacyChatColor.LIGHT_PURPLE + "\u251c " + LegacyChatColor.GRAY + LegacyChatColor.GRAY + "CPU" + " ".repeat(13)
                + LegacyChatColor.GOLD + "8 of 32 threads available" + LegacyChatColor.GRAY + ", " + LegacyChatColor.GOLD + "limited", lines.get(1));
        assertEquals(LegacyChatColor.LIGHT_PURPLE + "\u2514 " + LegacyChatColor.GRAY + LegacyChatColor.GRAY + "Disk" + " ".repeat(12) + LegacyChatColor.WHITE + "world folder 212G free",
                lines.get(2));
    }

    @Test
    public void plainTextIndentsLabelledFacts() {
        assertEquals("System\n  CPU: 8 of 32 threads available, limited\n  Disk: world folder 212G free", SECTION.plainText());
    }

    @Test
    public void factThatCannotBeDeterminedIsLeftOut() {
        DiagnosticSection gathered = DiagnosticSection.gather("System", List.of(
                () -> { throw new IllegalStateException("no host"); },
                () -> Optional.of(new DiagnosticFact("Disk", List.of(ValuePart.plain("world folder 1G free"))))));

        assertEquals(List.of("Disk"), gathered.facts().stream().map(DiagnosticFact::label).toList());
    }
}
