import org.gradle.api.GradleException;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Checks the game distributions, including nested mods and the decoded Bukkit runtime. */
public final class UnshippedContent {
    private static final List<String> LIBRARIES = List.of("flatlaf", "jsvg", "dom4j", "jaxen", "lwjgl", "ztzip");
    // The editor link, Studio worlds and Vision renderer are live server features.
    private static final List<String> EXCLUDED = List.of(
            "iris/icons/", "iris/studio/", "iris/vanilla/", "studio-assets/",
            "assets/minecraft/textures/", "assets/minecraft/atlases/", "assets/minecraft/models/",
            "art/arcane/iris/studio/map/", "art/arcane/iris/probe/", "art/arcane/iris/pack/datapack/export/",
            "org/zeroturnaround/zip/", "com/fulcrumgenomics/jlibdeflate/LibdeflateBenchmark");
    private static final Set<String> PREVIEW_CLASSES = Set.of(
            "art/arcane/iris/generation/mantle/CaveDesign.class",
            "art/arcane/iris/generation/datapack/pack/PackVersions.class");
    private static final Set<String> DEPENDENCY_LISTS = Set.of(
            "plugin.yml", "paper-plugin.yml", "slimjar.dat", "slimjar-resolutions.dat");

    private final Set<String> found = new TreeSet<>();

    private UnshippedContent() {
    }

    public static void verify(File artifact, JarFile jar) throws IOException {
        UnshippedContent check = new UnshippedContent();
        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            if (!entry.isDirectory()) {
                try (InputStream input = jar.getInputStream(entry)) {
                    check.inspect("", entry.getName(), input);
                }
            }
        }
        check.finish(artifact);
    }

    public static void verify(File artifact, Map<String, byte[]> entries) throws IOException {
        UnshippedContent check = new UnshippedContent();
        for (var entry : entries.entrySet()) {
            check.inspect("", entry.getKey(), new ByteArrayInputStream(entry.getValue()));
        }
        check.finish(artifact);
    }

    private void inspect(String parent, String name, InputStream input) throws IOException {
        if (EXCLUDED.stream().anyMatch(name::startsWith) || PREVIEW_CLASSES.contains(name)
                || name.endsWith("minecraft-blocks.zip") || name.endsWith("/preview-models.json")
                || LIBRARIES.stream().anyMatch(library -> name.contains("/" + library))) {
            found.add(parent + name);
        } else if (name.endsWith(".jar") || name.endsWith(".zip")) {
            try (ZipInputStream archive = new ZipInputStream(new ByteArrayInputStream(input.readAllBytes()))) {
                for (ZipEntry entry; (entry = archive.getNextEntry()) != null;) {
                    if (!entry.isDirectory()) {
                        inspect(parent + name + "!/", entry.getName(), archive);
                    }
                }
            }
        } else if (DEPENDENCY_LISTS.contains(name)) {
            String list = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            if (LIBRARIES.stream().anyMatch(list::contains) || list.contains("org.zeroturnaround") || list.contains("zt-zip")) {
                found.add(parent + name);
            }
        } else if (name.startsWith("art/arcane/") && name.endsWith(".class")) {
            for (String type : ClassReferences.read(input.readAllBytes())) {
                if (type.startsWith("javax/swing/") || type.startsWith("javafx/") || type.startsWith("org/zeroturnaround/zip/")) {
                    found.add(parent + name + " -> " + type);
                }
            }
        }
    }

    private void finish(File artifact) {
        if (!found.isEmpty()) {
            throw new GradleException(artifact.getName() + " ships desktop libraries or data that belong to Iris Studio: "
                    + String.join(", ", found.stream().limit(12).toList()) + " (" + found.size() + " entries)");
        }
    }
}
