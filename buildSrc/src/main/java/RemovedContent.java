import org.gradle.api.GradleException;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** Fails when code or libraries that moved out of the shipped jars come back. */
public final class RemovedContent {
    private static final List<String> REMOVED_PREFIXES = List.of(
            "art/arcane/iris/pack/datapack/export/",
            "art/arcane/iris/pack/schema/Schema",
            "iris/vanilla/",
            "art/arcane/iris/studio/map/",
            "art/arcane/iris/studio/view/",
            "iris/icons/",
            "iris/studio/"
    );
    private static final List<String> REMOVED_LIBRARIES = List.of("flatlaf", "jsvg", "dom4j", "jaxen", "lwjgl");
    // The server downloads the libraries these two files name.
    private static final Set<String> DEPENDENCY_LISTS = Set.of("plugin.yml", "slimjar.dat");
    private static final String OWN_CLASSES = "art/arcane/";
    private static final String SWING = "javax/swing/";

    private RemovedContent() {
    }

    public static void verify(File artifact, JarFile jar) throws IOException {
        Set<String> found = new TreeSet<>();
        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            if (!entry.isDirectory() && isRemoved(jar, entry)) {
                found.add(entry.getName());
            }
        }
        if (!found.isEmpty()) {
            throw new GradleException(artifact.getName() + " ships content that Iris no longer has: "
                    + String.join(", ", found.stream().limit(12).toList()) + " (" + found.size() + " entries)");
        }
    }

    private static boolean isRemoved(JarFile jar, JarEntry entry) throws IOException {
        String name = entry.getName();
        if (REMOVED_PREFIXES.stream().anyMatch(name::startsWith)
                || REMOVED_LIBRARIES.stream().anyMatch((String library) -> name.contains("/" + library))) {
            return true;
        }
        if (DEPENDENCY_LISTS.contains(name)) {
            String list = new String(read(jar, entry), StandardCharsets.UTF_8);
            return REMOVED_LIBRARIES.stream().anyMatch(list::contains);
        }
        return name.startsWith(OWN_CLASSES) && name.endsWith(".class")
                && ClassReferences.read(read(jar, entry)).stream().anyMatch((String type) -> type.startsWith(SWING));
    }

    private static byte[] read(JarFile jar, JarEntry entry) throws IOException {
        try (InputStream input = jar.getInputStream(entry)) {
            return input.readAllBytes();
        }
    }
}
