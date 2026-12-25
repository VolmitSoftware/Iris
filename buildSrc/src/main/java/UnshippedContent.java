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

/** Fails when a jar has desktop libraries or asset data that only Iris Studio needs. */
public final class UnshippedContent {
    private static final List<String> LIBRARIES = List.of("flatlaf", "jsvg", "dom4j", "jaxen", "lwjgl");
    // Window icons, block textures and the vanilla data packs.
    private static final List<String> DATA = List.of("iris/icons/", "iris/studio/", "iris/vanilla/");
    // The server downloads the libraries these two files name.
    private static final Set<String> DEPENDENCY_LISTS = Set.of("plugin.yml", "slimjar.dat");
    private static final String OWN_CLASSES = "art/arcane/";
    private static final String SWING = "javax/swing/";

    private UnshippedContent() {
    }

    public static void verify(File artifact, JarFile jar) throws IOException {
        Set<String> found = new TreeSet<>();
        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            if (!entry.isDirectory() && isUnshipped(jar, entry)) {
                found.add(entry.getName());
            }
        }
        if (!found.isEmpty()) {
            throw new GradleException(artifact.getName() + " ships desktop libraries or data that belong to Iris Studio: "
                    + String.join(", ", found.stream().limit(12).toList()) + " (" + found.size() + " entries)");
        }
    }

    private static boolean isUnshipped(JarFile jar, JarEntry entry) throws IOException {
        String name = entry.getName();
        if (DATA.stream().anyMatch(name::startsWith)
                || LIBRARIES.stream().anyMatch((String library) -> name.contains("/" + library))) {
            return true;
        }
        if (DEPENDENCY_LISTS.contains(name)) {
            String list = new String(read(jar, entry), StandardCharsets.UTF_8);
            return LIBRARIES.stream().anyMatch(list::contains);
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
