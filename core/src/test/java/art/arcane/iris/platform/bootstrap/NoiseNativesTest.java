package art.arcane.iris.platform.bootstrap;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class NoiseNativesTest {
    private static final String PLATFORM = "linux-x86_64";
    private static final String FILE = "libvolmlib_noise.so";
    private static final byte[] NATIVE = "native-kernels".getBytes(StandardCharsets.UTF_8);
    private static final URI RELEASE = URI.create("https://raw.githubusercontent.com/VolmitSoftware/VolmLib/9.8.7.6"
            + "/shared/native/noise/prebuilt/" + PLATFORM + "/" + FILE);

    @Rule
    public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    private final List<String> errors = new ArrayList<>();
    private final SlimJar.BootstrapLogger logger = new SlimJar.BootstrapLogger() {
        @Override
        public void info(String message) {
        }

        @Override
        public void error(String message) {
            errors.add(message);
        }

        @Override
        public void debug(String message) {
        }
    };

    @Test
    public void platformMatchesVolmLibNaming() {
        assertEquals("macos-aarch64", NoiseNatives.platform("Mac OS X", "aarch64"));
        assertEquals("windows-x86_64", NoiseNatives.platform("Windows 11", "amd64"));
        assertEquals("linux-aarch64", NoiseNatives.platform("Linux", "arm64"));
        assertNull(NoiseNatives.platform("FreeBSD", "amd64"));
        assertNull(NoiseNatives.platform("Linux", "riscv64"));
    }

    @Test
    public void installsAVerifiedDownloadIntoAHashedCacheAndReusesIt() throws Exception {
        List<URI> requested = new ArrayList<>();
        Path cache = temporaryFolder.newFolder("cache").toPath();
        try (URLClassLoader resources = resources(manifest(), Map.of())) {
            Path installed = NoiseNatives.install(cache, PLATFORM, resources, serving(requested, NATIVE), logger);
            assertEquals(cache.resolve(sha256(NATIVE)).resolve(FILE), installed);
            assertArrayEquals(NATIVE, Files.readAllBytes(installed));
            assertEquals(List.of(RELEASE), requested);

            Path reused = NoiseNatives.install(cache, PLATFORM, resources, (uri, limit) -> {
                throw new IOException("must not fetch");
            }, logger);
            assertEquals(installed, reused);
        }
        assertTrue(errors.isEmpty());
    }

    @Test
    public void rejectsBytesThatDoNotMatchThePin() throws Exception {
        Path cache = temporaryFolder.newFolder("cache").toPath();
        List<URI> requested = new ArrayList<>();
        try (URLClassLoader resources = resources(manifest(), Map.of())) {
            assertNull(NoiseNatives.install(cache, PLATFORM, resources,
                    serving(requested, "tampered!!!!!!".getBytes(StandardCharsets.UTF_8)), logger));
        }
        assertEquals(List.of(RELEASE), requested);
        assertJavaKernels(cache);
    }

    @Test
    public void fallsBackToJavaWithOneErrorWhenTheDownloadFails() throws Exception {
        Path cache = temporaryFolder.newFolder("cache").toPath();
        try (URLClassLoader resources = resources(manifest(), Map.of())) {
            assertNull(NoiseNatives.install(cache, PLATFORM, resources, (uri, limit) -> {
                throw new IOException("offline");
            }, logger));
        }
        assertJavaKernels(cache);
    }

    @Test
    public void bundledNativesAndMissingManifestsNeverDownload() throws Exception {
        Path cache = temporaryFolder.newFolder("cache").toPath();
        NoiseNatives.Fetcher refuse = (uri, limit) -> {
            throw new AssertionError("must not fetch " + uri);
        };
        try (URLClassLoader bundled = resources(manifest(), Map.of("art/arcane/volmlib/native/" + PLATFORM + "/" + FILE, NATIVE));
             URLClassLoader unpinned = resources(null, Map.of())) {
            assertNull(NoiseNatives.install(cache, PLATFORM, bundled, refuse, logger));
            assertNull(NoiseNatives.install(cache, PLATFORM, unpinned, refuse, logger));
            assertNull(NoiseNatives.install(cache, "macos-x86_64", bundled, refuse, logger));
        }
        assertTrue(errors.isEmpty());
    }

    private void assertJavaKernels(Path cache) throws IOException {
        assertEquals(1, errors.size());
        assertTrue(errors.getFirst().contains(RELEASE + " (sha256 " + sha256(NATIVE) + ")"));
        try (Stream<Path> files = Files.walk(cache)) {
            assertFalse(files.anyMatch(Files::isRegularFile));
        }
    }

    private NoiseNatives.Fetcher serving(List<URI> requested, byte[] bytes) {
        return (uri, limit) -> {
            requested.add(uri);
            return bytes;
        };
    }

    private String manifest() {
        return "version=9.8.7.6\nplatforms=" + PLATFORM + "\n"
                + PLATFORM + ".file=" + FILE + "\n" + PLATFORM + ".size=" + NATIVE.length + "\n"
                + PLATFORM + ".sha256=" + sha256(NATIVE) + "\n";
    }

    private URLClassLoader resources(String manifest, Map<String, byte[]> extra) throws IOException {
        Path root = temporaryFolder.newFolder().toPath();
        if (manifest != null) {
            Path file = root.resolve(NoiseNatives.MANIFEST);
            Files.createDirectories(file.getParent());
            Files.writeString(file, manifest, StandardCharsets.UTF_8);
        }
        for (Map.Entry<String, byte[]> entry : extra.entrySet()) {
            Path file = root.resolve(entry.getKey());
            Files.createDirectories(file.getParent());
            Files.write(file, entry.getValue());
        }
        return new URLClassLoader(new URL[]{root.toUri().toURL()}, null);
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }
}
