package art.arcane.iris.diagnostics;

import art.arcane.iris.localization.C;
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

        assertEquals(C.LIGHT_PURPLE + "\u25c6 " + C.LIGHT_PURPLE + "System", lines.get(0));
        assertEquals(C.LIGHT_PURPLE + "\u251c " + C.GRAY + C.GRAY + "CPU" + " ".repeat(13)
                + C.GOLD + "8 of 32 threads available" + C.GRAY + ", " + C.GOLD + "limited", lines.get(1));
        assertEquals(C.LIGHT_PURPLE + "\u2514 " + C.GRAY + C.GRAY + "Disk" + " ".repeat(12) + C.WHITE + "world folder 212G free",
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
