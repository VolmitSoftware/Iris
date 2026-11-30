package art.arcane.iris.diagnostics;

import art.arcane.iris.localization.ChatReport;
import art.arcane.iris.spi.IrisLogging;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/** A titled block of facts, printed as a console or chat report or written as plain text into the debug dump. */
public record DiagnosticSection(String title, List<DiagnosticFact> facts) {
    private static final String PLAIN_INDENT = "  ";

    public DiagnosticSection {
        facts = List.copyOf(facts);
    }

    /** Gathers each fact on its own, so a fact that cannot be determined is left out instead of failing the section. */
    static DiagnosticSection gather(String title, List<Supplier<Optional<DiagnosticFact>>> gatherers) {
        List<DiagnosticFact> facts = new ArrayList<>(gatherers.size());
        for (Supplier<Optional<DiagnosticFact>> gatherer : gatherers) {
            try {
                gatherer.get().ifPresent(facts::add);
            } catch (RuntimeException | LinkageError undeterminable) {
                IrisLogging.debug("Diagnostics left out a fact of '" + title + "': " + undeterminable);
            }
        }
        return new DiagnosticSection(title, facts);
    }

    public ChatReport report() {
        ChatReport.Builder report = ChatReport.of(ChatReport.Tone.DIAGNOSTIC, title).unlimited();
        facts.forEach(fact -> report.entry(fact.label(), fact.value()));
        return report.build();
    }

    public String plainText() {
        StringBuilder text = new StringBuilder(title);
        for (DiagnosticFact fact : facts) {
            text.append('\n').append(PLAIN_INDENT).append(fact.label()).append(": ").append(fact.plainValue());
        }
        return text.toString();
    }
}
