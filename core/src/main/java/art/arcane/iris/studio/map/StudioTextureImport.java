package art.arcane.iris.studio.map;

import art.arcane.iris.spi.IrisPlatform;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Builds a local, version-specific preview cache from a file explicitly chosen on the Studio desktop. */
record StudioTextureImport(String version, Path directory) {
    // SHA-256 of the unmodified Java Edition client for each supported release.
    private static final Map<String, String> CLIENTS = Map.of(
            "1.21.1", "499f6897d1837516680f3114072d8106e11c9adcd933fe5cf051b551089b0c99",
            "26.1.2", "b1b3158572666445eff01e82fad8c7de2e4953db6d354f311730d77a8359d0b0",
            "26.2", "40896ee9f1e2bec3c934daac7e93d41e9e3d9c2f8ae0ca366d52ffbfd1afa290",
            "26.3", "4508d006323f24fa02876310c192d739af56516eb259000ac50f0909a68c9a2d",
            "26.4", "14299f656b8cd21c26192296a43617c345479f7223e7e58b5383c90e3c459bb3"
    );
    private static final Pattern VERSION = Pattern.compile("[0-9]+(?:\\.[0-9]+){1,3}");
    private static final Pattern RESOURCE = Pattern.compile(
            "assets/[a-z0-9_.-]+/(?:(?:blockstates|models/block)/[a-z0-9_./-]+\\.json"
                    + "|textures/(?:block|colormap)/[a-z0-9_./-]+\\.png)");
    private static final long MAX_CONTENT = 512L * 1024 * 1024;

    static StudioTextureImport forPlatform(IrisPlatform platform) {
        String version = platform.minecraftVersion();
        if (version == null || !VERSION.matcher(version).matches()) {
            return null;
        }
        return new StudioTextureImport(version, platform.dataFolderNoCreate("cache", "studio", version).toPath());
    }

    Path pack() {
        return directory.resolve("pack.zip");
    }

    Path vanilla() {
        return directory.resolve("vanilla.zip");
    }

    boolean supportsClient() {
        return CLIENTS.containsKey(version);
    }

    int install(Path source) throws IOException {
        if (!Files.isRegularFile(source)) {
            throw new IOException("Choose a local file.");
        }
        String name = source.getFileName().toString().toLowerCase(Locale.ROOT);
        boolean client = name.endsWith(".jar");
        if (!client && !name.endsWith(".zip")) {
            throw new IOException("Choose a local Minecraft client JAR or resource pack ZIP.");
        }
        if (client) {
            verifyClient(source);
        }
        Path target = client ? vanilla() : pack();
        Files.createDirectories(directory);
        Path staging = Files.createTempFile(directory, "textures-", ".tmp");
        try {
            int count;
            try (ZipFile archive = new ZipFile(source.toFile());
                 ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(staging))) {
                count = copyResources(archive, output, client);
            }
            Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return count;
        } finally {
            Files.deleteIfExists(staging);
        }
    }

    private void verifyClient(Path file) throws IOException {
        if (!supportsClient()) {
            throw new IOException("Client verification is unavailable for " + version + ". Choose a resource pack ZIP.");
        }
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        try (InputStream input = Files.newInputStream(file)) {
            byte[] buffer = new byte[65536];
            for (int read; (read = input.read(buffer)) != -1; ) {
                digest.update(buffer, 0, read);
            }
        }
        String fingerprint = HexFormat.of().formatHex(digest.digest());
        if (!fingerprint.equals(CLIENTS.get(version))) {
            for (var release : CLIENTS.entrySet()) {
                if (fingerprint.equals(release.getValue())) {
                    throw new IOException("This client is for Minecraft " + release.getKey()
                            + ". Choose the " + version + " client JAR for this server.");
                }
            }
            throw new IOException("Choose the original, unmodified Minecraft " + version + " client JAR.");
        }
    }

    private static int copyResources(ZipFile archive, ZipOutputStream output, boolean client) throws IOException {
        long remaining = MAX_CONTENT;
        int count = 0;
        var entries = archive.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String path = entry.getName();
            if (!client && (path.endsWith(".class") || path.equals("version.json"))) {
                throw new IOException("This ZIP looks like a game or mod archive. Select a resource pack or the original client JAR.");
            }
            if (path.length() > 1024 || !RESOURCE.matcher(path).matches() || !StudioResources.validPath(path)) {
                continue;
            }
            long size = entry.getSize();
            if (size <= 0 || size > StudioResources.MAX_ENTRY_BYTES || size > remaining) {
                throw new IOException("The pack contains empty or oversized preview resources.");
            }
            remaining -= size;
            byte[] bytes;
            try (InputStream in = archive.getInputStream(entry)) {
                bytes = in.readNBytes((int) size + 1);
            }
            CRC32 crc = new CRC32();
            crc.update(bytes);
            if (bytes.length != size || crc.getValue() != entry.getCrc()) {
                throw new IOException("The archive contains a damaged resource.");
            }
            if (path.endsWith(".png")) {
                verifyImage(bytes);
                if (path.contains("/textures/block/")) {
                    count++;
                }
            } else {
                try {
                    if (!JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).isJsonObject()) {
                        throw new IOException("Expected a JSON object in a block model or blockstate.");
                    }
                } catch (JsonParseException invalid) {
                    throw new IOException("Invalid block model or blockstate JSON.", invalid);
                }
            }
            output.putNextEntry(new ZipEntry(path));
            output.write(bytes);
            output.closeEntry();
        }
        if (count == 0) {
            throw new IOException("No block PNGs found. Choose a pack with assets/<namespace>/textures/block/ at the ZIP root.");
        }
        return count;
    }

    private static void verifyImage(byte[] bytes) throws IOException {
        var reader = ImageIO.getImageReadersByFormatName("png").next();
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            reader.setInput(input, true, true);
            long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
            if (pixels <= 0 || pixels > 16L * 1024 * 1024) {
                throw new IOException("A texture is too large for Studio.");
            }
            reader.read(0);
        } finally {
            reader.dispose();
        }
    }
}
