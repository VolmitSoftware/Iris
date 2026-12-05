import org.gradle.api.GradleException;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collection;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Packaging gate for the CraftBukkit artifact. Every shadowJar exclude is silent at build time, so
 * this re-derives the class reference graph over the shipped jar and fails on anything the excludes
 * left dangling, plus asserts the entries that are only ever reached by name.
 */
public final class BukkitArtifactVerifier {
    // Packages the artifact is expected to ship in full. A CONSTANT_Class entry naming a missing
    // class under one of these is a NoClassDefFoundError waiting for the right code path.
    private static final List<String> SHIPPED_PREFIXES = List.of(
            "art/arcane/iris/",
            "art/arcane/volmlib/"
    );
    private static final String MATTER_SLICE_PACKAGE = "art/arcane/volmlib/util/matter/slices/";
    private static final String LANGUAGE_DIRECTORY = "languages/";
    private static final String LANGUAGE_SOURCE_MANIFEST = "iris-language-source.properties";

    private BukkitArtifactVerifier() {
    }

    /**
     * @param runtimeDownloadedPrefixes relocation targets for the libraries slimjar downloads and
     *                                  relocates at runtime, derived from the single relocation
     *                                  declaration in gradle/runtime-relocations.gradle. Compiled
     *                                  references to them are correct and the classes are correctly
     *                                  absent from the jar.
     */
    public static void verify(File artifact, List<String> requiredEntries,
                              int minimumMatterSlices, Collection<String> runtimeDownloadedPrefixes,
                              Map<String, String> languageSource) {
        if (!artifact.isFile()) {
            throw new GradleException("Missing Bukkit Iris artifact: " + artifact.getAbsolutePath());
        }

        try (JarFile jar = new JarFile(artifact)) {
            for (String requiredEntry : requiredEntries) {
                if (jar.getJarEntry(requiredEntry) == null) {
                    throw new GradleException(artifact.getName() + " is missing " + requiredEntry
                            + ". If this run also requested a task whose name contains \"test\", :core:processResources"
                            + " was disabled for it and the artifact is incomplete by construction - build the jar in"
                            + " its own invocation.");
                }
            }

            Set<String> shippedClasses = new LinkedHashSet<>();
            int locales = 0;
            int matterSlices = 0;
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }

                String name = entry.getName();
                if (name.startsWith(LANGUAGE_DIRECTORY) && (name.endsWith(".toml") || name.endsWith(".json"))) {
                    locales++;
                }
                if (!name.endsWith(".class")) {
                    continue;
                }

                String internalName = name.substring(0, name.length() - ".class".length());
                shippedClasses.add(internalName);
                if (internalName.startsWith(MATTER_SLICE_PACKAGE)) {
                    matterSlices++;
                }
            }

            if (locales != 0) {
                throw new GradleException(artifact.getName() + " ships " + locales + " locale files; translations must download on demand");
            }
            verifyLanguageSource(artifact, jar, languageSource);
            // Matter.read() resolves slice types from the canonical name stored in the payload.
            if (matterSlices < minimumMatterSlices) {
                throw new GradleException(artifact.getName() + " ships " + matterSlices
                        + " Matter slice types; expected at least " + minimumMatterSlices
                        + ". Matter payloads name these types directly");
            }

            TreeMap<String, String> dangling = new TreeMap<>();
            entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (entry.isDirectory() || !entry.getName().endsWith(".class")) {
                    continue;
                }

                for (String reference : ClassReferences.read(readEntryBytes(jar, entry))) {
                    if (shippedClasses.contains(reference)
                            || !startsWithAny(reference, SHIPPED_PREFIXES)
                            || startsWithAny(reference, runtimeDownloadedPrefixes)) {
                        continue;
                    }
                    dangling.putIfAbsent(reference, entry.getName());
                }
            }

            if (!dangling.isEmpty()) {
                StringBuilder message = new StringBuilder(artifact.getName())
                        .append(" references classes it does not ship. A shadowJar exclude removed a class that is")
                        .append(" still in use:");
                dangling.entrySet().stream().limit(12).forEach(missing -> message.append("\n  ")
                        .append(missing.getKey())
                        .append(" (referenced by ")
                        .append(missing.getValue())
                        .append(')'));
                if (dangling.size() > 12) {
                    message.append("\n  ... and ").append(dangling.size() - 12).append(" more");
                }
                throw new GradleException(message.toString());
            }
        } catch (IOException e) {
            throw new GradleException("Unable to verify Bukkit Iris artifact " + artifact.getAbsolutePath(), e);
        }
    }

    /**
     * Fails when a shipped Iris class links to a library under its original package although the build relocates
     * that library: the class skipped relocation and cannot link at runtime. Only the server-linked classes, which
     * call server APIs typed with the server's own copy of such a library, may do that.
     */
    public static void verifyRelocated(File artifact, Collection<String> relocatedLibraryPrefixes,
                                       Collection<String> serverLinkedClasses) {
        TreeMap<String, String> unrelocated = new TreeMap<>();
        try (JarFile jar = new JarFile(artifact)) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (!isShippedClass(entry) || serverLinkedClasses.contains(outerClassOf(entry.getName()))) {
                    continue;
                }
                for (String reference : ClassReferences.read(readEntryBytes(jar, entry))) {
                    if (startsWithAny(reference, relocatedLibraryPrefixes)) {
                        unrelocated.putIfAbsent(entry.getName(), reference);
                    }
                }
            }
        } catch (IOException e) {
            throw new GradleException("Unable to verify relocation in Bukkit Iris artifact " + artifact.getAbsolutePath(), e);
        }

        if (!unrelocated.isEmpty()) {
            StringBuilder message = new StringBuilder(artifact.getName())
                    .append(" ships classes that skipped library relocation:");
            unrelocated.forEach((type, reference) -> message.append("\n  ").append(type)
                    .append(" links to ").append(reference));
            throw new GradleException(message.toString());
        }
    }

    private static boolean isShippedClass(JarEntry entry) {
        return !entry.isDirectory() && entry.getName().endsWith(".class") && startsWithAny(entry.getName(), SHIPPED_PREFIXES);
    }

    private static String outerClassOf(String classFileName) {
        String withoutSuffix = classFileName.substring(0, classFileName.length() - ".class".length());
        int nested = withoutSuffix.indexOf('$');
        return nested < 0 ? withoutSuffix : withoutSuffix.substring(0, nested);
    }

    private static void verifyLanguageSource(File artifact, JarFile jar, Map<String, String> expected) throws IOException {
        JarEntry entry = jar.getJarEntry(LANGUAGE_SOURCE_MANIFEST);
        if (entry == null) {
            throw new GradleException(artifact.getName() + " is missing " + LANGUAGE_SOURCE_MANIFEST);
        }
        Properties manifest = new Properties();
        try (InputStream input = jar.getInputStream(entry)) {
            manifest.load(input);
        }
        for (String key : manifest.stringPropertyNames()) {
            if (key.equals("revision") || key.equals("mode") || key.startsWith("sha256.")) {
                throw new GradleException(artifact.getName() + " pins its language source with " + key
                        + "; the manifest must track the repository branch");
            }
        }
        for (Map.Entry<String, String> required : expected.entrySet()) {
            if (!required.getValue().equals(manifest.getProperty(required.getKey()))) {
                throw new GradleException(artifact.getName() + " language source " + required.getKey() + " is "
                        + manifest.getProperty(required.getKey()) + "; the build expects " + required.getValue());
            }
        }
        if (!manifest.stringPropertyNames().equals(expected.keySet())) {
            throw new GradleException(artifact.getName() + " language source keys " + manifest.stringPropertyNames()
                    + " do not match " + expected.keySet());
        }
    }

    private static byte[] readEntryBytes(JarFile jar, JarEntry entry) throws IOException {
        try (InputStream input = jar.getInputStream(entry)) {
            return input.readAllBytes();
        }
    }

    private static boolean startsWithAny(String value, Collection<String> prefixes) {
        for (String prefix : prefixes) {
            if (value.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
