import org.tukaani.xz.XZInputStream;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Every entry a packed plugin jar loads at runtime, read from the layout the packaging plugin actually wrote. The
 * compact container format belongs to the plugin, so its reader is passed in from the build script that has the
 * plugin on its classpath.
 */
public final class PackedRuntimeEntries {
    private static final String COMPACT_CONTAINER_ENTRY = "META-INF/volmit/runtime.xz";
    private static final String NESTED_JAR_ENTRY = "META-INF/volmit/runtime.jar.xz";

    private PackedRuntimeEntries() {
    }

    public static Map<String, byte[]> read(File artifact, CompactContainerReader compactReader) throws IOException {
        try (JarFile jar = new JarFile(artifact)) {
            return switch (Layout.of(jar)) {
                case COMPACT_CONTAINER -> compactReader.read(artifact.toPath());
                case NESTED_JAR -> nestedJar(jar);
                case ORDINARY_JAR -> entries(Files.newInputStream(artifact.toPath()));
            };
        }
    }

    private static Map<String, byte[]> nestedJar(JarFile jar) throws IOException {
        try (InputStream nested = new XZInputStream(jar.getInputStream(jar.getJarEntry(NESTED_JAR_ENTRY)))) {
            return entries(nested);
        }
    }

    private static Map<String, byte[]> entries(InputStream source) throws IOException {
        Map<String, byte[]> contents = new TreeMap<>();
        try (ZipInputStream archive = new ZipInputStream(source)) {
            for (ZipEntry entry = archive.getNextEntry(); entry != null; entry = archive.getNextEntry()) {
                if (!entry.isDirectory()) {
                    contents.put(entry.getName(), archive.readAllBytes());
                }
            }
        }
        return contents;
    }

    enum Layout {
        COMPACT_CONTAINER,
        NESTED_JAR,
        ORDINARY_JAR;

        static Layout of(JarFile jar) {
            if (jar.getJarEntry(COMPACT_CONTAINER_ENTRY) != null) {
                return COMPACT_CONTAINER;
            }
            return jar.getJarEntry(NESTED_JAR_ENTRY) != null ? NESTED_JAR : ORDINARY_JAR;
        }
    }

    /** Reads the compact container and the outer entries it leaves out, as the plugin rebuilds them on first start. */
    @FunctionalInterface
    public interface CompactContainerReader {
        Map<String, byte[]> read(Path packedJar) throws IOException;
    }
}
