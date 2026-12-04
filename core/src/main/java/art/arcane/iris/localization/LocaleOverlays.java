package art.arcane.iris.localization;

import art.arcane.volmlib.util.localization.LanguageDirectory;
import art.arcane.volmlib.util.localization.LanguageMeta;
import art.arcane.volmlib.util.localization.LocaleOverlay;
import art.arcane.volmlib.util.localization.LocalizationCandidate;
import art.arcane.volmlib.util.localization.LocalizationValidator;
import art.arcane.volmlib.util.localization.MessageCatalog;
import art.arcane.volmlib.util.localization.MessageValue;
import art.arcane.volmlib.util.localization.PluralSelector;
import art.arcane.volmlib.util.localization.TomlLanguageParser;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Builds a locale's message candidate from its language file and the chain of base languages its [meta] names, each
 * overlaying the built-in English catalog.
 */
final class LocaleOverlays {
    private static final MessageCatalog CATALOG = IrisMessages.catalog();
    private static final Pattern LOCALE_NAME = LanguageDirectory.LOCALE_PATTERN;
    private static final int MAXIMUM_BASE_DEPTH = 4;

    private LocaleOverlays() {
    }

    static LocalizationCandidate candidate(File root, String locale, LocaleHotloadSnapshot snapshot) throws IOException {
        List<LocaleOverlay> overlays = new ArrayList<>(2);
        if (!snapshot.missing()) {
            overlays.add(parse(snapshot.file().getPath(), locale, snapshot.content()));
            overlays.addAll(baseOverlays(root, locale, snapshot.content()));
        }
        return new LocalizationCandidate(CATALOG, overlays, PluralSelector.oneOther());
    }

    static LocaleOverlay parse(String source, String locale, String raw) {
        LocaleOverlay.Builder builder = LocaleOverlay.builder(source, locale);
        try {
            for (Map.Entry<String, MessageValue> entry : TomlLanguageParser.parseValidValues(raw, CATALOG).entrySet()) {
                builder.put(entry.getKey(), entry.getValue());
            }
        } catch (IOException failure) {
            throw new IllegalArgumentException("Invalid TOML language file: " + source, failure);
        }
        return LocalizationValidator.validValues(CATALOG, builder.build());
    }

    private static List<LocaleOverlay> baseOverlays(File root, String locale, String content) throws IOException {
        List<LocaleOverlay> overlays = new ArrayList<>(1);
        Set<String> visited = new HashSet<>();
        visited.add(comparableLocale(locale));
        LanguageMeta meta = metaFromContent(locale, content);
        int depth = 0;
        while (meta.base().isPresent() && depth < MAXIMUM_BASE_DEPTH) {
            String base = meta.base().get();
            if (!LOCALE_NAME.matcher(base).matches() || !visited.add(comparableLocale(base))
                    || LanguageDirectory.sameLocale(base, CATALOG.englishLocale())) {
                break;
            }
            File baseFile = LocaleFiles.overrideFile(root, base);
            if (!Files.isRegularFile(baseFile.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                break;
            }
            String baseContent = LanguageDirectory.readContent(baseFile.toPath());
            overlays.add(parse(baseFile.getPath(), base, baseContent));
            meta = metaFromContent(base, baseContent);
            depth++;
        }
        return overlays;
    }

    private static LanguageMeta metaFromContent(String locale, String content) {
        try {
            return LanguageMeta.parse(content).withoutSelfBase(locale);
        } catch (IOException invalid) {
            return LanguageMeta.empty();
        }
    }

    private static String comparableLocale(String locale) {
        return locale.replace('-', '_').toLowerCase(Locale.ROOT);
    }
}
