package art.arcane.iris.localization;

import art.arcane.iris.spi.IrisLogging;
import art.arcane.volmlib.util.localization.LanguageDirectory;
import art.arcane.volmlib.util.localization.LanguageMeta;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** The [meta] tables of the installed language files, reread only when a file's size or modification time changes. */
final class LanguageMetaCache {
    private static final Pattern LOCALE_NAME = LanguageDirectory.LOCALE_PATTERN;

    private final Map<String, CachedMeta> metas = new ConcurrentHashMap<>();

    LanguageMeta meta(File folder, String locale) {
        String normalized = locale == null ? "" : locale.trim();
        if (folder == null || !LOCALE_NAME.matcher(normalized).matches()) {
            return LanguageMeta.empty();
        }
        Path file = folder.toPath().resolve(normalized + ".toml").toAbsolutePath().normalize();
        BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException missing) {
            metas.remove(normalized);
            return LanguageMeta.empty();
        }
        CachedMeta cached = metas.get(normalized);
        if (cached != null && cached.matches(file, attributes)) {
            return cached.meta();
        }
        LanguageMeta meta = read(file, normalized, attributes);
        metas.put(normalized, new CachedMeta(file, attributes.lastModifiedTime(), attributes.size(), meta));
        return meta;
    }

    void clear() {
        metas.clear();
    }

    private static LanguageMeta read(Path file, String locale, BasicFileAttributes attributes) {
        if (!attributes.isRegularFile() || attributes.size() > LocaleFiles.MAX_LOCALE_BYTES) {
            return LanguageMeta.empty();
        }
        try {
            return LanguageMeta.parse(LanguageDirectory.readContent(file)).withoutSelfBase(locale);
        } catch (IOException invalid) {
            IrisLogging.debug("Ignoring unreadable [meta] in " + file + ": " + invalid.getMessage());
            return LanguageMeta.empty();
        }
    }

    private record CachedMeta(Path file, FileTime modified, long size, LanguageMeta meta) {
        boolean matches(Path candidate, BasicFileAttributes attributes) {
            return file.equals(candidate) && modified.equals(attributes.lastModifiedTime()) && size == attributes.size();
        }
    }
}
