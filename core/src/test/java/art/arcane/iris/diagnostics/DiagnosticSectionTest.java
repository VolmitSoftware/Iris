package art.arcane.iris.diagnostics;

import art.arcane.iris.localization.C;
import art.arcane.iris.localization.ChatReport;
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
    public void consoleAndPlayerSeeTheSameFacts() {
        DiagnosticFact cpu = SECTION.facts().getFirst();
        String console = ChatReport.entry(cpu.label(), cpu.value(), false);
        String player = ChatReport.entry(cpu.label(), cpu.value(), true);
        assertEquals("  CPU: 8 of 32 threads available, limited", console);
        assertEquals(console.trim(), C.stripColor(player));
        assertEquals(340 / 360F, C.spin(0, -20), 0.00001F);
        assertEquals(20 / 360F, C.spin(0, 740), 0.00001F);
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
