import org.gradle.api.GradleException;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Pins the VolmLib noise natives the Bukkit jar leaves out. The runtime downloads the binary for its platform from
 * the VolmLib release named here and accepts it only when the size and SHA-256 match.
 */
public final class NoiseNativeArtifacts {
    public static final String MANIFEST = "META-INF/iris/noise-natives.properties";
    public static final String RESOURCE_PREFIX = "art/arcane/volmlib/native/";

    private NoiseNativeArtifacts() {
    }

    public static void generate(Collection<File> jars, String volmLibVersion, File output) throws IOException {
        Map<String, NativeFile> natives = collect(jars);
        if (natives.isEmpty()) {
            throw new GradleException("No VolmLib noise natives under " + RESOURCE_PREFIX + " in " + jars);
        }
        Properties manifest = new Properties();
        manifest.setProperty("version", volmLibVersion);
        manifest.setProperty("platforms", String.join(",", natives.keySet()));
        for (NativeFile file : natives.values()) {
            manifest.setProperty(file.platform() + ".file", file.name());
            manifest.setProperty(file.platform() + ".size", String.valueOf(file.size()));
            manifest.setProperty(file.platform() + ".sha256", file.sha256());
        }
        Files.createDirectories(output.toPath().getParent());
        try (Writer writer = Files.newBufferedWriter(output.toPath(), StandardCharsets.UTF_8)) {
            manifest.store(writer, null);
        }
    }

    public static void verify(File artifact) throws IOException {
        try (JarFile jar = new JarFile(artifact)) {
            if (jar.getJarEntry(MANIFEST) == null) {
                throw new GradleException(artifact.getName() + " is missing " + MANIFEST);
            }
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name.startsWith(RESOURCE_PREFIX) && !name.endsWith("/")) {
                    throw new GradleException(artifact.getName() + " bundles " + name
                            + "; the Bukkit jar downloads noise natives through " + MANIFEST);
                }
            }
        }
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    private static Map<String, NativeFile> collect(Collection<File> jars) throws IOException {
        Map<String, NativeFile> natives = new TreeMap<>();
        for (File file : jars) {
            if (!file.isFile()) {
                continue;
            }
            try (JarFile jar = new JarFile(file)) {
                Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (entry.isDirectory() || !name.startsWith(RESOURCE_PREFIX)) {
                        continue;
                    }
                    String[] parts = name.substring(RESOURCE_PREFIX.length()).split("/");
                    if (parts.length != 2) {
                        continue;
                    }
                    byte[] bytes;
                    try (InputStream input = jar.getInputStream(entry)) {
                        bytes = input.readAllBytes();
                    }
                    NativeFile resolved = new NativeFile(parts[0], parts[1], bytes.length, sha256(bytes));
                    NativeFile previous = natives.putIfAbsent(parts[0], resolved);
                    if (previous != null && !previous.equals(resolved)) {
                        throw new GradleException("Conflicting noise natives for " + parts[0] + " in " + jars);
                    }
                }
            }
        }
        return natives;
    }

    private record NativeFile(String platform, String name, long size, String sha256) {
    }
}
