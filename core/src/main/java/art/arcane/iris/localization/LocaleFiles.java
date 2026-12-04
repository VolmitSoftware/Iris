package art.arcane.iris.localization;

import art.arcane.volmlib.util.localization.LanguageDirectory;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;

/** Where Iris keeps its editable language files, and how one is read without catching it half-written. */
final class LocaleFiles {
    static final long MAX_LOCALE_BYTES = LanguageDirectory.MAXIMUM_BYTES;
    private static final Pattern LOCALE_NAME = LanguageDirectory.LOCALE_PATTERN;
    private static final String LANGUAGES_FOLDER = "languages";
    private static final String LANGUAGE_FILE_SUFFIX = ".toml";

    private LocaleFiles() {
    }

    static String normalize(String locale) {
        String value = locale == null || locale.isBlank() ? IrisMessages.catalog().englishLocale() : locale.trim();
        if (!LOCALE_NAME.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid locale name: " + value);
        }
        return value;
    }

    static File overrideFile(File root, String locale) {
        return new File(new File(root, LANGUAGES_FOLDER), normalize(locale) + LANGUAGE_FILE_SUFFIX).getAbsoluteFile();
    }

    /**
     * Reads the file only if it stays the same file of the same size and age while it is read; returns null when it
     * changed underneath.
     */
    static LocaleHotloadSnapshot capture(File file, String locale) throws IOException {
        File resolvedFile = Objects.requireNonNull(file, "Language file cannot be null").getAbsoluteFile();
        String resolvedLocale = normalize(locale);
        BasicFileAttributes before;
        try {
            before = Files.readAttributes(resolvedFile.toPath(), BasicFileAttributes.class);
        } catch (NoSuchFileException failure) {
            return LocaleHotloadSnapshot.missing(resolvedFile, resolvedLocale);
        }
        if (!before.isRegularFile()) {
            throw new IllegalArgumentException("Language file is not a regular file: " + resolvedFile.getPath());
        }
        if (before.size() > MAX_LOCALE_BYTES) {
            throw new IllegalArgumentException("Language file is too large: " + resolvedFile.getPath());
        }

        byte[] bytes;
        try (InputStream input = Files.newInputStream(resolvedFile.toPath())) {
            bytes = input.readNBytes((int) MAX_LOCALE_BYTES + 1);
        } catch (NoSuchFileException failure) {
            return null;
        }
        if (bytes.length > MAX_LOCALE_BYTES) {
            throw new IllegalArgumentException("Language file is too large: " + resolvedFile.getPath());
        }

        BasicFileAttributes after;
        try {
            after = Files.readAttributes(resolvedFile.toPath(), BasicFileAttributes.class);
        } catch (NoSuchFileException failure) {
            return null;
        }
        if (!sameIdentity(before, after) || bytes.length != after.size()) {
            return null;
        }

        String content;
        try {
            content = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException failure) {
            throw new IOException("Language file is not valid UTF-8: " + resolvedFile.getPath(), failure);
        }
        return LocaleHotloadSnapshot.present(resolvedFile, resolvedLocale, content, sha256(bytes));
    }

    static boolean isLanguageFile(File folder, File file) {
        if (file == null || folder == null || !file.getName().endsWith(LANGUAGE_FILE_SUFFIX)) {
            return false;
        }
        File target = file.getAbsoluteFile();
        String locale = target.getName().substring(0, target.getName().length() - LANGUAGE_FILE_SUFFIX.length());
        return folder.getAbsoluteFile().equals(target.getParentFile()) && LOCALE_NAME.matcher(locale).matches();
    }

    static LocaleHotloadSnapshot present(File file, String locale, String content) {
        return LocaleHotloadSnapshot.present(file, locale, content, sha256(content.getBytes(StandardCharsets.UTF_8)));
    }

    private static boolean sameIdentity(BasicFileAttributes before, BasicFileAttributes after) {
        return before.isRegularFile() == after.isRegularFile()
                && before.size() == after.size()
                && before.lastModifiedTime().equals(after.lastModifiedTime())
                && Objects.equals(before.fileKey(), after.fileKey());
    }

    private static String sha256(byte[] content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is unavailable", failure);
        }
    }
}
