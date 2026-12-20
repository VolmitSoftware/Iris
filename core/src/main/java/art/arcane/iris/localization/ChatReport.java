package art.arcane.iris.localization;

import art.arcane.iris.pack.PackValidationResult;
import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.localization.TextKey;

import java.util.List;

/** Format one report for a player or a plain console without interpreting values as markup. */
public final class ChatReport {
    private ChatReport() {
    }

    public enum Tone {
        INFO(RuntimeUiMessages.REPORT_INFO, C.AQUA),
        WARNING(RuntimeUiMessages.REPORT_WARNING, C.GOLD),
        ERROR(RuntimeUiMessages.REPORT_ERROR, C.RED);

        private final TextKey key;
        private final C color;

        Tone(TextKey key, C color) {
            this.key = key;
            this.color = color;
        }

        public String line(String text, boolean player) {
            String label = "[" + IrisLanguage.plain(key) + "] ";
            return player ? color + label + C.WHITE + clean(text) + C.RESET : label + clean(text);
        }
    }

    public static String packSummary(PackValidationResult result, boolean player) {
        Tone tone = !result.isLoadable() ? Tone.ERROR : result.getWarnings().isEmpty() ? Tone.INFO : Tone.WARNING;
        return tone.line(IrisLanguage.plain(RuntimeUiMessages.PACK_COUNTS,
                MessageArgument.untrusted("pack", result.getPackName()),
                MessageArgument.untrusted("errors", result.getBlockingErrors().size()),
                MessageArgument.untrusted("warnings", result.getWarnings().size())), player);
    }

    public record ValuePart(String text, C color) {
        public ValuePart {
            text = clean(text);
        }

        public static ValuePart plain(String text) { return new ValuePart(text, C.WHITE); }
        public static ValuePart muted(String text) { return new ValuePart(text, C.GRAY); }
        public static ValuePart warning(String text) { return new ValuePart(text, C.GOLD); }
    }

    public static String entry(String label, List<ValuePart> parts, boolean player) {
        StringBuilder line = new StringBuilder(player ? C.AQUA.toString() : "  ");
        line.append(clean(label)).append(": ");
        for (ValuePart part : parts) {
            if (player) {
                line.append(part.color());
            }
            line.append(part.text());
        }
        return player ? line.append(C.RESET).toString() : line.toString();
    }

    public static String clean(String text) {
        return C.stripColor(text).replaceAll("[\\p{Cntrl}§]", " ").replaceAll("&(?=[0-9a-fk-orxA-FK-ORX])", "＆");
    }
}
