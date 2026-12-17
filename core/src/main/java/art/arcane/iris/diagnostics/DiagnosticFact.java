package art.arcane.iris.diagnostics;

import art.arcane.iris.localization.ChatReport.ValuePart;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/** One labelled line of a diagnostics section, such as "Jar" or "Memory". */
public record DiagnosticFact(String label, List<ValuePart> value) {
    public DiagnosticFact {
        value = List.copyOf(value);
    }

    public String plainValue() {
        return value.stream().map(ValuePart::text).collect(Collectors.joining());
    }

    /** A fact's value as a comma separated list; the separators stay muted so the items carry the color. */
    static final class Items {
        private static final String SEPARATOR = ", ";

        private final List<ValuePart> parts = new ArrayList<>();

        Items plain(String text) {
            return add(ValuePart.plain(text));
        }

        Items muted(String text) {
            return add(ValuePart.muted(text));
        }

        Items warning(String text) {
            return add(ValuePart.warning(text));
        }

        Items flagged(String text, boolean needsLook) {
            return needsLook ? warning(text) : plain(text);
        }

        Optional<DiagnosticFact> fact(String label) {
            return parts.isEmpty() ? Optional.empty() : Optional.of(new DiagnosticFact(label, parts));
        }

        private Items add(ValuePart part) {
            if (!parts.isEmpty()) {
                parts.add(ValuePart.muted(SEPARATOR));
            }
            parts.add(part);
            return this;
        }
    }
}
