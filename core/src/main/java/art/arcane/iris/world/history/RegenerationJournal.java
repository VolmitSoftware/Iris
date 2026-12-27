package art.arcane.iris.world.history;

import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.IrisEngineMantle;
import art.arcane.iris.structure.nativegen.NativeStructureOwnershipBundle;
import art.arcane.iris.world.storage.matter.IrisMatterContext;
import art.arcane.volmlib.util.io.CountingDataInputStream;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;
import java.util.zip.CRC32;

/** Native chunks and Iris history have independent save cycles. The receipt saved with the
 * terrain decides which side of a prepared replacement survives a process interruption. */
final class RegenerationJournal {
    private static final int FORMAT = 0x49524701;
    private static final int LIMIT = 64 << 20;

    record Records(long owner, ChunkGenerationSemantics semantics, SavedBiomeChunk biomes) {
        static Records read(GenerationHistory history, int x, int z) throws IOException {
            return new Records(history.resolveActivation(x, z).activationId(),
                    history.semantics(x, z).orElse(null), history.savedBiomes().get(x, z).orElse(null));
        }

        void validate(int x, int z) throws IOException {
            if (owner <= 0 || semantics != null && (semantics.chunkX() != x || semantics.chunkZ() != z
                    || semantics.activationId() != owner) || biomes != null && (biomes.chunkX() != x
                    || biomes.chunkZ() != z || biomes.activationId() != owner)) {
                throw new IOException("Invalid regeneration journal records at " + x + "," + z);
            }
        }

        void write(DataOutputStream out) throws IOException {
            out.writeLong(owner);
            bytes(out, semantics == null ? new byte[0] : GenerationSemanticIndex.encodeReplacement(semantics));
            bytes(out, biomes == null ? new byte[0] : SavedBiomeStore.encode(biomes));
        }

        static Records read(Path file, DataInputStream in) throws IOException {
            long owner = in.readLong();
            byte[] semantics = bytes(in);
            byte[] biomes = bytes(in);
            return new Records(owner, semantics.length == 0 ? null : GenerationSemanticIndex.decodeReplacement(file, semantics),
                    biomes.length == 0 ? null : SavedBiomeStore.decode(biomes));
        }
    }

    record Entry(int x, int z, Records before, Records after, byte[] oldMantle, byte[] newMantle, byte[] receipt) {
        boolean saved(GenerationHistory history) throws IOException {
            Path root = history.paths().dimensionRoot();
            return WorldChunkInventory.isDurablyAllocated(root, x, z)
                    && Arrays.equals(receipt, SavedTerrainChunkReader.readReceipt(root, x, z));
        }
    }

    private static Path directory(GenerationHistory history) {
        return history.paths().generationRoot().resolve("regeneration");
    }

    static byte[] snapshot(IrisEngine engine, int x, int z) throws IOException {
        var adapter = IrisEngineMantle.createRuntimeDataAdapter(engine.getData());
        var chunk = engine.getMantle().getMantle().useChunk(x, z);
        try (var scope = IrisMatterContext.open(engine.getData())) {
            // write() seals its receiver. Never seal a chunk that belongs to a running engine.
            var copy = new MantleChunk<>(chunk.sectionCount(), chunk.getX(), chunk.getZ(), adapter,
                    IrisEngineMantle.createRuntimeHooks());
            synchronized (chunk) {
                copy.copyFrom(chunk);
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                copy.write(new DataOutputStream(buffer));
                return buffer.toByteArray();
            }
        } finally {
            chunk.release();
        }
    }

    static MantleChunk<Matter> decode(IrisEngine engine, byte[] bytes) throws IOException {
        try (var scope = IrisMatterContext.open(engine.getData());
             var in = CountingDataInputStream.wrap(new ByteArrayInputStream(bytes))) {
            return MantleChunk.read(1, Byte.toUnsignedInt(bytes[2]), in,
                    IrisEngineMantle.createRuntimeDataAdapter(engine.getData()), IrisEngineMantle.createRuntimeHooks());
        }
    }

    /** The starts saved in a chunk outlive its terrain, and so do the records of who placed them. */
    static void keepStructureOwners(IrisEngine engine, int x, int z, MantleChunk<Matter> previous) {
        NativeStructureOwnershipBundle owners = previous.get(0, 0, 0, NativeStructureOwnershipBundle.class);
        if (owners == null) return;
        MantleChunk<Matter> replacement = engine.getMantle().getMantle().useChunk(x, z);
        try {
            synchronized (replacement) {
                replacement.getOrCreate(0).slice(NativeStructureOwnershipBundle.class).set(0, 0, 0, owners);
            }
        } finally {
            replacement.release();
        }
    }

    static void install(IrisEngine engine, int x, int z, MantleChunk<Matter> replacement) {
        var live = engine.getMantle().getMantle().useChunk(x, z);
        try {
            synchronized (live) {
                if (live.sectionCount() != replacement.sectionCount()) {
                    throw new IllegalStateException("Regeneration mantle height changed.");
                }
                live.copyFrom(replacement);
            }
        } finally {
            live.release();
        }
    }

    static Path prepare(GenerationHistory history, Entry entry) throws IOException {
        Path dir = Files.createDirectories(directory(history));
        Path file = dir.resolve(entry.x + "." + entry.z + ".pending");
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("A previous regeneration still needs recovery at " + entry.x + "," + entry.z);
        }
        entry.before.validate(entry.x, entry.z);
        entry.after.validate(entry.x, entry.z);
        // Distinguish two rewrites with identical terrain using gzip's optional MTIME field.
        ByteBuffer.wrap(entry.receipt).putInt(4, ThreadLocalRandom.current().nextInt());
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(buffer)) {
            out.writeInt(FORMAT);
            out.writeInt(entry.x);
            out.writeInt(entry.z);
            entry.before.write(out);
            entry.after.write(out);
            bytes(out, entry.oldMantle);
            bytes(out, entry.newMantle);
            bytes(out, entry.receipt);
        }
        byte[] data = buffer.toByteArray();
        CRC32 crc = new CRC32();
        crc.update(data);
        Path temp = Files.createTempFile(dir, ".stage-", ".tmp");
        try {
            try (FileOutputStream stream = new FileOutputStream(temp.toFile())) {
                stream.write(data);
                new DataOutputStream(stream).writeInt((int) crc.getValue());
                stream.getChannel().force(true);
            }
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
            if (File.separatorChar != '\\') {
                try (FileChannel channel = FileChannel.open(dir, StandardOpenOption.READ)) {
                    channel.force(true);
                }
            }
            return file;
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static Entry read(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > 7L * LIMIT + 128) {
            throw new IOException("Invalid regeneration journal " + file);
        }
        byte[] data = Files.readAllBytes(file);
        CRC32 crc = new CRC32();
        crc.update(data, 0, Math.max(0, data.length - 4));
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
            if (in.readInt() != FORMAT || (int) crc.getValue() != ByteBuffer.wrap(data).getInt(data.length - 4)) {
                throw new IOException("Damaged regeneration journal " + file);
            }
            Entry entry = new Entry(in.readInt(), in.readInt(), Records.read(file, in), Records.read(file, in),
                    bytes(in), bytes(in), bytes(in));
            entry.before.validate(entry.x, entry.z);
            entry.after.validate(entry.x, entry.z);
            if (in.available() != 4 || entry.newMantle.length < 3 || entry.oldMantle.length < 3) {
                throw new IOException("Incomplete regeneration journal " + file);
            }
            return entry;
        }
    }

    static void checkpoint(GenerationHistory history, IrisEngine engine,
                           java.util.List<GenerationBoundary.ChunkCoordinate> chunks) throws IOException {
        var regions = new java.util.HashSet<Long>();
        for (var chunk : chunks) {
            regions.add(art.arcane.volmlib.util.mantle.Mantle.key(chunk.chunkX() >> 5, chunk.chunkZ() >> 5));
        }
        var deferred = engine.getMantle().getMantle().saveIdleTectonicPlates(regions);
        if (!deferred.isEmpty()) throw new IOException("Regeneration mantle still in use during checkpoint.");
        for (var chunk : chunks) {
            Path file = directory(history).resolve(chunk.chunkX() + "." + chunk.chunkZ() + ".pending");
            if (Files.exists(file)) {
                Entry entry = read(file);
                if (!entry.saved(history)) throw new IOException("Regenerated terrain has not been saved at " + chunk);
                Files.delete(file);
            }
        }
    }

    static void requireCheckpoint(GenerationHistory history) throws IOException {
        Path dir = directory(history);
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.pending")) {
            for (Path file : files) {
                throw new IOException("Cannot promote a Studio pack before recovering " + file);
            }
        }
    }

    static void recover(GenerationHistory history) throws IOException {
        Path dir = directory(history);
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.pending")) {
            for (Path file : files) {
                Entry entry = read(file);
                Records saved = entry.saved(history) ? entry.after : entry.before;
                // Startup can promote a staged pack between history recovery and mantle attachment.
                if (entry.after.owner != history.activeActivation().activationId()) {
                    if (history.resolveActivation(entry.x, entry.z).activationId() != saved.owner) {
                        throw new IOException("Unresolved regeneration from an earlier activation in " + file);
                    }
                    continue;
                }
                history.replaceRecords(entry.x, entry.z, saved);
            }
        }
    }

    static void restoreMantle(GenerationHistory history, IrisEngine engine) throws IOException {
        Path dir = directory(history);
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return;
        var restored = new java.util.ArrayList<Path>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.pending")) {
            for (Path file : files) {
                Entry entry = read(file);
                restored.add(file);
                install(engine, entry.x, entry.z, decode(engine, entry.saved(history) ? entry.newMantle : entry.oldMantle));
            }
        }
        if (restored.isEmpty()) return;
        history.sync();
        engine.getMantle().getMantle().saveAll();
        for (Path file : restored) Files.delete(file);
    }

    private static void bytes(DataOutputStream out, byte[] bytes) throws IOException {
        if (bytes.length > LIMIT) throw new IOException("Oversized regeneration record.");
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static byte[] bytes(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 0 || length > LIMIT || length > in.available()) throw new IOException("Invalid regeneration record.");
        return in.readNBytes(length);
    }
}
