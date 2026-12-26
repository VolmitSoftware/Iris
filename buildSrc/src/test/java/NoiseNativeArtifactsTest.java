import org.gradle.api.GradleException;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class NoiseNativeArtifactsTest {
    private static final String VERSION = "9.8.7.6";
    private static final String LINUX = "art/arcane/volmlib/native/linux-x86_64/libvolmlib_noise.so";
    private static final String WINDOWS = "art/arcane/volmlib/native/windows-x86_64/volmlib_noise.dll";
    private static final byte[] LINUX_BYTES = "linux-native".getBytes(StandardCharsets.UTF_8);
    private static final byte[] WINDOWS_BYTES = "windows-native".getBytes(StandardCharsets.UTF_8);

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void generatePinsEveryPlatformOfTheVersion() throws Exception {
        File output = temporaryFolder.getRoot().toPath().resolve("out/noise-natives.properties").toFile();
        NoiseNativeArtifacts.generate(List.of(volmLibJar()), VERSION, output);

        assertEquals(Map.of("version", VERSION, "platforms", "linux-x86_64,windows-x86_64",
                "linux-x86_64.file", "libvolmlib_noise.so",
                "linux-x86_64.size", String.valueOf(LINUX_BYTES.length),
                "linux-x86_64.sha256", NoiseNativeArtifacts.sha256(LINUX_BYTES),
                "windows-x86_64.file", "volmlib_noise.dll",
                "windows-x86_64.size", String.valueOf(WINDOWS_BYTES.length),
                "windows-x86_64.sha256", NoiseNativeArtifacts.sha256(WINDOWS_BYTES)), read(output));
    }

    @Test
    public void generateRejectsJarsWithoutNatives() throws Exception {
        File empty = jar("empty.jar", Map.of("plugin.yml", new byte[]{1}));
        File output = temporaryFolder.newFile("none.properties");
        assertThrows(GradleException.class, () -> NoiseNativeArtifacts.generate(List.of(empty), VERSION, output));
    }

    @Test
    public void verifyRejectsBundledNativesAndMissingManifest() throws Exception {
        File manifest = temporaryFolder.newFile("manifest.properties");
        NoiseNativeArtifacts.generate(List.of(volmLibJar()), VERSION, manifest);
        byte[] manifestBytes = Files.readAllBytes(manifest.toPath());

        NoiseNativeArtifacts.verify(jar("clean.jar", Map.of(NoiseNativeArtifacts.MANIFEST, manifestBytes)));
        assertThrows(GradleException.class, () -> NoiseNativeArtifacts.verify(
                jar("bundled.jar", Map.of(NoiseNativeArtifacts.MANIFEST, manifestBytes, LINUX, LINUX_BYTES))));
        assertThrows(GradleException.class, () -> NoiseNativeArtifacts.verify(
                jar("unpinned.jar", Map.of("plugin.yml", new byte[]{1}))));
    }

    private File volmLibJar() throws IOException {
        return jar("volmlib-shared.jar", Map.of(LINUX, LINUX_BYTES, WINDOWS, WINDOWS_BYTES,
                "art/arcane/volmlib/util/Noise.class", new byte[]{(byte) 0xCA, (byte) 0xFE}));
    }

    private File jar(String name, Map<String, byte[]> entries) throws IOException {
        File file = new File(temporaryFolder.getRoot(), name);
        try (JarOutputStream output = new JarOutputStream(new FileOutputStream(file))) {
            for (Map.Entry<String, byte[]> entry : new TreeMap<>(entries).entrySet()) {
                output.putNextEntry(new JarEntry(entry.getKey()));
                output.write(entry.getValue());
                output.closeEntry();
            }
        }
        return file;
    }

    private static Properties read(File file) throws IOException {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties;
    }
}
