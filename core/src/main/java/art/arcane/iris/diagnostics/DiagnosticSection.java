package art.arcane.iris.diagnostics;

import art.arcane.iris.localization.ChatReport;
import art.arcane.iris.localization.IrisLanguage;
import art.arcane.iris.localization.RuntimeUiMessages;
import art.arcane.iris.platform.bukkit.plugin.VolmitSender;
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

    public void send(VolmitSender sender) {
        boolean player = sender.isPlayer();
        String heading = IrisLanguage.plain(title.equals("System") ? RuntimeUiMessages.REPORT_SYSTEM : RuntimeUiMessages.REPORT_BUILD);
        sender.sendMessageBasic(ChatReport.Tone.INFO.line(heading, player));
        for (DiagnosticFact fact : facts) {
            sender.sendMessageBasic(ChatReport.entry(fact.label(), fact.value(), player));
        }
    }

    public String plainText() {
        StringBuilder text = new StringBuilder(title);
        for (DiagnosticFact fact : facts) {
            text.append('\n').append(PLAIN_INDENT).append(fact.label()).append(": ").append(fact.plainValue());
        }
        return text.toString();
    }
}
