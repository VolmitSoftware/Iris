package art.arcane.iris.localization;

import art.arcane.volmlib.util.localization.MessageArgument;
import art.arcane.volmlib.util.localization.MessageArgumentKind;
import art.arcane.volmlib.util.localization.ResolvedText;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Renders resolved messages to legacy section-sign text: authored {@code &} codes and {@code [RRGGBB]} or
 * {@code &#RRGGBB} hex colours become section codes, trusted arguments are coloured the same way, and untrusted
 * arguments are stripped of anything that could colour or format.
 */
final class LegacyTextRenderer {
    private static final Pattern LEGACY_COLOR = Pattern.compile("(?i)\\u00a7[0-9A-FK-ORX]");
    private static final char TOKEN_START = '\uE000';
    private static final char TOKEN_END = '\uE001';
    private static final char SECTION = '\u00a7';
    private static final int HEX_DIGITS = 6;
    private static final int BRACKET_HEX_LENGTH = 8;
    private static final int SHORT_HEX_LENGTH = 8;
    private static final int EXPANDED_HEX_LENGTH = 14;
    private static final int COLOR_CODE_LENGTH = 2;
    private static final int ESCAPE_LENGTH = 2;
    private static final int NO_CODE = 0;

    private LegacyTextRenderer() {
    }

    static String render(ResolvedText resolved) {
        String prepared = resolved.template();
        List<RenderedArgument> replacements = new ArrayList<>(resolved.arguments().size());
        int index = 0;
        for (MessageArgument argument : resolved.arguments().arguments().values()) {
            String token = TOKEN_START + Integer.toString(index) + TOKEN_END;
            prepared = prepared.replace("{" + argument.name() + "}", token);
            replacements.add(new RenderedArgument(token, argument));
            index++;
        }

        String rendered = translateColors(prepared);
        StringBuilder output = new StringBuilder(rendered.length());
        int cursor = 0;
        while (cursor < rendered.length()) {
            cursor = appendReplacementOrCharacter(rendered, cursor, replacements, output);
        }
        return output.toString();
    }

    static String translateColors(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        if (value.indexOf('&') < 0 && value.indexOf('[') < 0) {
            return value;
        }
        StringBuilder output = new StringBuilder(value.length() + 16);
        int index = 0;
        while (index < value.length()) {
            index += appendTranslated(value, index, output);
        }
        return output.toString();
    }

    static String escapeUntrusted(String value) {
        return LEGACY_COLOR.matcher(value).replaceAll("")
                .replace("&", "\uff06")
                .replace("<", "\u2039")
                .replace(">", "\u203a");
    }

    private static int appendReplacementOrCharacter(String rendered, int cursor, List<RenderedArgument> replacements,
                                                    StringBuilder output) {
        RenderedArgument replacement = rendered.charAt(cursor) == TOKEN_START ? replacementAt(rendered, cursor, replacements) : null;
        if (replacement == null) {
            output.append(rendered.charAt(cursor));
            return cursor + 1;
        }
        MessageArgument argument = replacement.argument();
        String value = String.valueOf(argument.value());
        output.append(argument.kind() == MessageArgumentKind.TRUSTED
                ? translateColors(value)
                : escapeUntrusted(value));
        return cursor + replacement.token().length();
    }

    private static RenderedArgument replacementAt(String rendered, int cursor, List<RenderedArgument> replacements) {
        int end = rendered.indexOf(TOKEN_END, cursor + 1);
        int replacementIndex = end < 0 ? -1 : parseReplacementIndex(rendered, cursor + 1, end);
        if (replacementIndex < 0 || replacementIndex >= replacements.size()) {
            return null;
        }
        RenderedArgument replacement = replacements.get(replacementIndex);
        if (replacement.token().length() != end - cursor + 1
                || !rendered.regionMatches(cursor, replacement.token(), 0, replacement.token().length())) {
            return null;
        }
        return replacement;
    }

    private static int parseReplacementIndex(String value, int start, int end) {
        if (start >= end) {
            return -1;
        }
        int result = 0;
        for (int index = start; index < end; index++) {
            char character = value.charAt(index);
            if (character < '0' || character > '9') {
                return -1;
            }
            int digit = character - '0';
            if (result > (Integer.MAX_VALUE - digit) / 10) {
                return -1;
            }
            result = result * 10 + digit;
        }
        return result;
    }

    /** Appends what the text at index stands for and returns how many characters it used. */
    private static int appendTranslated(String value, int index, StringBuilder output) {
        char current = value.charAt(index);
        if (isEscapedMarker(value, index)) {
            output.append(value.charAt(index + 1));
            return ESCAPE_LENGTH;
        }
        if (current == '[' && isBracketHex(value, index)) {
            appendHexColor(output, value.substring(index + 1, index + 1 + HEX_DIGITS));
            return BRACKET_HEX_LENGTH;
        }
        if (current == '&' && index + 1 < value.length()) {
            int used = appendAmpersandCode(value, index, output);
            if (used != NO_CODE) {
                return used;
            }
        }
        output.append(current);
        return 1;
    }

    private static boolean isEscapedMarker(String value, int index) {
        return value.charAt(index) == '\\' && index + 1 < value.length()
                && (value.charAt(index + 1) == '&' || value.charAt(index + 1) == '[');
    }

    private static boolean isBracketHex(String value, int index) {
        return index + 7 < value.length() && value.charAt(index + 7) == ']' && isHex(value, index + 1);
    }

    private static int appendAmpersandCode(String value, int index, StringBuilder output) {
        char code = Character.toLowerCase(value.charAt(index + 1));
        if ((code == '#' || code == 'x') && isHex(value, index + 2)) {
            appendHexColor(output, value.substring(index + 2, index + 2 + HEX_DIGITS));
            return SHORT_HEX_LENGTH;
        }
        if (code == 'x') {
            String expanded = expandedHex(value, index);
            if (expanded != null) {
                appendHexColor(output, expanded);
                return EXPANDED_HEX_LENGTH;
            }
        }
        if (isColorCode(code)) {
            output.append(SECTION).append(code);
            return COLOR_CODE_LENGTH;
        }
        return NO_CODE;
    }

    private static boolean isHex(String value, int offset) {
        if (offset + HEX_DIGITS > value.length()) {
            return false;
        }
        for (int index = offset; index < offset + HEX_DIGITS; index++) {
            if (Character.digit(value.charAt(index), 16) < 0) {
                return false;
            }
        }
        return true;
    }

    private static String expandedHex(String value, int offset) {
        if (offset + EXPANDED_HEX_LENGTH > value.length()) {
            return null;
        }
        StringBuilder hex = new StringBuilder(HEX_DIGITS);
        for (int index = 0; index < HEX_DIGITS; index++) {
            int marker = offset + 2 + index * 2;
            char digit = value.charAt(marker + 1);
            if (value.charAt(marker) != '&' || Character.digit(digit, 16) < 0) {
                return null;
            }
            hex.append(digit);
        }
        return hex.toString();
    }

    private static void appendHexColor(StringBuilder output, String hex) {
        output.append(SECTION).append('x');
        for (int index = 0; index < hex.length(); index++) {
            output.append(SECTION).append(Character.toLowerCase(hex.charAt(index)));
        }
    }

    private static boolean isColorCode(char value) {
        char lowered = Character.toLowerCase(value);
        return lowered >= '0' && lowered <= '9' || lowered >= 'a' && lowered <= 'f'
                || lowered >= 'k' && lowered <= 'o' || lowered == 'r';
    }

    private record RenderedArgument(String token, MessageArgument argument) {
    }
}
