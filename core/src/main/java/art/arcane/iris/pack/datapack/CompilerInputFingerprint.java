package art.arcane.iris.pack.datapack;

import art.arcane.iris.world.history.GenerationRegistryContract;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration.IrisGeneratorBinding;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Hashes everything a compile reads: the compiler identity, the world bindings, every pack's dimension, biome
 * and snippet JSON in path order, and the registry contracts retained by world histories. An unchanged
 * fingerprint means the compiled datapack is still current.
 */
final class CompilerInputFingerprint {
    static final int INPUT_FINGERPRINT_SCHEMA = 4;
    private static final int INPUT_BUFFER_BYTES = 64 * 1024;
    private static final List<String> INPUT_DIRECTORIES = List.of("dimensions", "biomes", "snippet");

    private CompilerInputFingerprint() {
    }

    static String compute(
            List<File> packRoots,
            List<IrisGeneratorBinding> bindings,
            boolean adjustVanillaHeight,
            String compilerIdentity
    ) throws IOException {
        Objects.requireNonNull(packRoots, "packRoots");
        Objects.requireNonNull(compilerIdentity, "compilerIdentity");
        List<IrisGeneratorBinding> normalizedBindings = LevelStemBindings.normalize(bindings);
        MessageDigest digest = CompilerDigest.sha256();
        CompilerDigest.updateString(digest, "iris-datapack-compiler-input");
        CompilerDigest.updateInt(digest, INPUT_FINGERPRINT_SCHEMA);
        CompilerDigest.updateString(digest, compilerIdentity);
        digest.update((byte) (adjustVanillaHeight ? 1 : 0));
        CompilerDigest.updateInt(digest, normalizedBindings.size());
        for (IrisGeneratorBinding binding : normalizedBindings) {
            CompilerDigest.updateString(digest, binding.worldKey().toString());
            CompilerDigest.updateString(digest, binding.dimension());
        }
        CompilerDigest.updateInt(digest, packRoots.size());
        for (int index = 0; index < packRoots.size(); index++) {
            updatePackRoot(digest, index, Objects.requireNonNull(packRoots.get(index), "pack root"));
        }
        for (GenerationRegistryContract contract : new CompilerPackHistories().retainedContracts(packRoots)) {
            CompilerDigest.updateString(digest, contract.fingerprint());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void updatePackRoot(MessageDigest digest, int index, File packRoot) throws IOException {
        Path normalizedRoot = packRoot.toPath().toAbsolutePath().normalize();
        if (!Files.isDirectory(normalizedRoot)) {
            throw new IOException("Iris datapack compiler input root is missing or unsafe: " + normalizedRoot);
        }
        Path realRoot = normalizedRoot.toRealPath();
        CompilerDigest.updateInt(digest, index);
        CompilerDigest.updateString(digest, normalizedRoot.toString());
        CompilerDigest.updateString(digest, realRoot.toString());
        boolean active = CompilerPackRoots.hasDimensions(normalizedRoot);
        digest.update((byte) (active ? 1 : 0));
        if (!active) {
            return;
        }
        List<CompilerInputEntry> entries = collectCompilerInputEntries(normalizedRoot);
        CompilerDigest.updateInt(digest, entries.size());
        byte[] buffer = new byte[INPUT_BUFFER_BYTES];
        for (CompilerInputEntry entry : entries) {
            CompilerDigest.updateString(digest, entry.relativePath());
            CompilerDigest.updateLong(digest, entry.size());
            updateEntryContent(digest, entry, buffer);
        }
    }

    private static void updateEntryContent(MessageDigest digest, CompilerInputEntry entry, byte[] buffer)
            throws IOException {
        long readBytes = 0L;
        try (InputStream input = Files.newInputStream(
                entry.source(),
                StandardOpenOption.READ,
                LinkOption.NOFOLLOW_LINKS)) {
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (read > 0) {
                    digest.update(buffer, 0, read);
                    readBytes += read;
                }
            }
        }
        if (readBytes != entry.size()) {
            throw new IOException("Iris datapack compiler input changed while hashing: " + entry.source());
        }
    }

    private static List<CompilerInputEntry> collectCompilerInputEntries(Path packRoot) throws IOException {
        List<CompilerInputEntry> entries = new ArrayList<>();
        for (String directoryName : INPUT_DIRECTORIES) {
            Path directory = packRoot.resolve(directoryName);
            if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            if (Files.isSymbolicLink(directory)
                    || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Iris datapack compiler input is missing or unsafe: " + directory);
            }
            Files.walkFileTree(directory, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path child, BasicFileAttributes attributes) throws IOException {
                    if (attributes.isSymbolicLink() || Files.isSymbolicLink(child)) {
                        throw new IOException("Iris datapack compiler input contains a symbolic link: " + child);
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                    if (attributes.isSymbolicLink() || Files.isSymbolicLink(file)) {
                        throw new IOException("Iris datapack compiler input contains a symbolic link: " + file);
                    }
                    if (!attributes.isRegularFile()) {
                        throw new IOException("Iris datapack compiler input contains an unsupported entry: " + file);
                    }
                    if (file.getFileName().toString().endsWith(".json")) {
                        String relativePath = packRoot.relativize(file).toString().replace(File.separatorChar, '/');
                        entries.add(new CompilerInputEntry(file, relativePath, attributes.size()));
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException failure) throws IOException {
                    throw new IOException("Unable to inspect Iris datapack compiler input: " + file, failure);
                }
            });
        }
        entries.sort(Comparator.comparing(CompilerInputEntry::relativePath));
        return entries;
    }

    private record CompilerInputEntry(Path source, String relativePath, long size) {
    }
}
