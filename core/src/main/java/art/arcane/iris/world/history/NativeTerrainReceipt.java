package art.arcane.iris.world.history;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.zip.Deflater;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

public final class NativeTerrainReceipt {
    private static final int MAGIC = 0x4952544E;
    private static final int VERSION = 2;
    private static final int MAXIMUM_BYTES = 64 * 1024 * 1024;
    private static final int MAXIMUM_COUNT = 4096;
    private static final BoundaryColumnGeometry.Phase[] PHASES = BoundaryColumnGeometry.Phase.values();
    private static final ThreadLocal<Deflater> DEFLATERS =
            ThreadLocal.withInitial(() -> new Deflater(Deflater.BEST_SPEED));

    private NativeTerrainReceipt() {
    }

    public static byte[] encode(SavedTerrainChunk chunk, long activationId, String epochId) throws IOException {
        Writer output = new Writer();
        output.data.writeInt(MAGIC);
        output.data.writeInt(VERSION);
        output.data.writeInt(chunk.chunkX());
        output.data.writeInt(chunk.chunkZ());
        output.data.writeLong(activationId);
        output.data.writeUTF(epochId);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                boolean present = chunk.hasColumn(x, z);
                output.data.writeBoolean(present);
                if (present) {
                    output.column(chunk.column((chunk.chunkX() << 4) + x, (chunk.chunkZ() << 4) + z));
                }
            }
        }
        return output.compressed();
    }

    public static SavedTerrainChunk restore(byte[] bytes, String nativeStatus, int chunkX, int chunkZ,
                                            int minimumY, int height) throws IOException {
        SavedTerrainChunk terrain = decode(bytes, nativeStatus).terrain();
        if (terrain.chunkX() != chunkX || terrain.chunkZ() != chunkZ) {
            throw new IOException("Native terrain receipt coordinates do not match its chunk");
        }
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                if (!terrain.hasColumn(x, z)) {
                    if (x == 0 || x == 15 || z == 0 || z == 15) {
                        throw new IOException("Native terrain receipt is missing an edge column");
                    }
                    continue;
                }
                BoundaryColumnGeometry geometry = terrain.column((chunkX << 4) + x, (chunkZ << 4) + z).geometry();
                if (geometry.minimumY() != minimumY || geometry.height() != height) {
                    throw new IOException("Native terrain receipt height does not match its dimension");
                }
            }
        }
        return terrain;
    }

    public static Decoded decode(byte[] bytes, String nativeStatus) throws IOException {
        if (bytes.length > MAXIMUM_BYTES) {
            throw new IOException("Native terrain receipt exceeds its size limit");
        }
        byte[] decoded = decompressed(bytes);
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(decoded))) {
            if (input.readInt() != MAGIC || input.readInt() != VERSION) {
                throw new IOException("Invalid native terrain receipt format");
            }
            int chunkX = input.readInt();
            int chunkZ = input.readInt();
            long activation = input.readLong();
            String epoch = input.readUTF();
            if (activation < 0 || epoch.isBlank()) {
                throw new IOException("Invalid native terrain receipt identity");
            }
            Reader reader = new Reader(input);
            List<TerrainBoundarySignature> columns = new ArrayList<>(256);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    if (!input.readBoolean()) {
                        columns.add(null);
                        continue;
                    }
                    columns.add(reader.column(Math.addExact(Math.multiplyExact(chunkX, 16), x),
                            Math.addExact(Math.multiplyExact(chunkZ, 16), z)));
                }
            }
            if (input.read() != -1) {
                throw new IOException("Trailing native terrain receipt data");
            }
            return new Decoded(new SavedTerrainChunk(chunkX, chunkZ, nativeStatus, columns), activation, epoch);
        } catch (IllegalArgumentException | ArithmeticException exception) {
            throw new IOException("Invalid native terrain receipt", exception);
        }
    }

    private static byte[] decompressed(byte[] bytes) throws IOException {
        Inflater inflater = new Inflater();
        try (InflaterInputStream compressed = new InflaterInputStream(new ByteArrayInputStream(bytes), inflater, 8192)) {
            byte[] decoded = compressed.readNBytes(MAXIMUM_BYTES + 1);
            if (decoded.length > MAXIMUM_BYTES) {
                throw new IOException("Native terrain receipt expands beyond its size limit");
            }
            if (inflater.getBytesRead() != bytes.length) {
                throw new IOException("Trailing native terrain receipt data");
            }
            return decoded;
        } finally {
            inflater.end();
        }
    }

    public record Decoded(SavedTerrainChunk terrain, long activationId, String epochId) {
    }

    /** Writes a text or voxel in full where it first appears and as its number from then on. */
    private static final class Writer {
        private final Bytes bytes = new Bytes();
        private final DataOutputStream data = new DataOutputStream(bytes);
        private final Map<String, Integer> texts = new HashMap<>();
        private final Map<BoundaryColumnGeometry.Voxel, Integer> voxels = new HashMap<>();

        private void column(TerrainBoundarySignature signature) throws IOException {
            number(signature.surfaceHeight());
            number(signature.oceanFloorHeight());
            number(signature.fluidHeight().orElse(-1));
            number(signature.upperCeilingDepth().orElse(-1));
            biomes(signature.samples());
            geometry(signature.geometry());
        }

        private void biomes(TerrainBoundarySignature.Samples samples) throws IOException {
            TerrainBoundarySignature.VerticalLayout layout = samples.layout();
            number(layout.minimumY());
            count(layout.sampleStep());
            count(layout.sampleCount());
            List<String> palette = samples.biomes().palette();
            count(palette.size());
            for (String biome : palette) {
                text(biome);
            }
            for (int start = 0; start < layout.sampleCount(); ) {
                short value = samples.biomes().paletteIndex(start);
                int end = start + 1;
                while (end < layout.sampleCount() && samples.biomes().paletteIndex(end) == value) {
                    end++;
                }
                count(value);
                count(end - start);
                start = end;
            }
        }

        private void geometry(BoundaryColumnGeometry geometry) throws IOException {
            number(geometry.minimumY());
            count(geometry.palette().size());
            for (BoundaryColumnGeometry.Voxel voxel : geometry.palette()) {
                voxel(voxel);
            }
            count(geometry.runCount());
            int start = 0;
            for (int run = 0; run < geometry.runCount(); run++) {
                int end = geometry.runEnd(run);
                count(geometry.runPaletteIndex(run));
                count(end - start);
                start = end;
            }
        }

        private void voxel(BoundaryColumnGeometry.Voxel voxel) throws IOException {
            Integer known = voxels.putIfAbsent(voxel, voxels.size());
            if (known != null) {
                count(known);
                return;
            }
            count(voxels.size() - 1);
            text(voxel.stateKey());
            bytes.write(voxel.phase().ordinal());
            text(voxel.fluidStateKey());
            data.writeBoolean(voxel.protectedContent());
        }

        private void text(String value) throws IOException {
            Integer known = texts.putIfAbsent(value, texts.size());
            if (known != null) {
                count(known);
                return;
            }
            count(texts.size() - 1);
            data.writeUTF(value);
        }

        private void number(int value) {
            count((value << 1) ^ (value >> 31));
        }

        private void count(int value) {
            int rest = value;
            while ((rest & ~0x7F) != 0) {
                bytes.write(rest & 0x7F | 0x80);
                rest >>>= 7;
            }
            bytes.write(rest);
        }

        private byte[] compressed() {
            Deflater deflater = DEFLATERS.get();
            deflater.reset();
            deflater.setInput(bytes.values, 0, bytes.size);
            deflater.finish();
            byte[] result = new byte[bytes.size / 2 + 64];
            int length = deflater.deflate(result);
            while (!deflater.finished()) {
                result = Arrays.copyOf(result, result.length * 2);
                length += deflater.deflate(result, length, result.length - length);
            }
            return Arrays.copyOf(result, length);
        }
    }

    private static final class Bytes extends OutputStream {
        private byte[] values = new byte[16 * 1024];
        private int size;

        @Override
        public void write(int value) {
            if (size == values.length) {
                values = Arrays.copyOf(values, size * 2);
            }
            values[size++] = (byte) value;
        }

        @Override
        public void write(byte[] source, int offset, int length) {
            if (length > values.length - size) {
                values = Arrays.copyOf(values, Math.max(values.length * 2, Math.addExact(size, length)));
            }
            System.arraycopy(source, offset, values, size, length);
            size += length;
        }
    }

    private static final class Reader {
        private final DataInputStream input;
        private final List<String> texts = new ArrayList<>();
        private final List<BoundaryColumnGeometry.Voxel> voxels = new ArrayList<>();

        private Reader(DataInputStream input) {
            this.input = input;
        }

        private TerrainBoundarySignature column(int x, int z) throws IOException {
            int surface = number();
            int floor = number();
            int fluid = number();
            int ceiling = number();
            return new TerrainBoundarySignature(new TerrainBoundarySignature.Column(x, z, surface, floor,
                    fluid < 0 ? OptionalInt.empty() : OptionalInt.of(fluid),
                    ceiling < 0 ? OptionalInt.empty() : OptionalInt.of(ceiling)), biomes(), geometry());
        }

        private TerrainBoundarySignature.Samples biomes() throws IOException {
            TerrainBoundarySignature.VerticalLayout layout = new TerrainBoundarySignature.VerticalLayout(
                    number(), count(), boundedCount());
            int paletteSize = boundedCount();
            List<String> palette = new ArrayList<>(paletteSize);
            for (int index = 0; index < paletteSize; index++) {
                palette.add(text());
            }
            short[] indices = new short[layout.sampleCount()];
            for (int start = 0; start < indices.length; ) {
                short value = (short) boundedCount();
                int length = runLength(indices.length - start);
                Arrays.fill(indices, start, start + length, value);
                start += length;
            }
            return new TerrainBoundarySignature.Samples(layout, new TerrainBoundarySignature.BiomeEncoding(palette, indices));
        }

        private BoundaryColumnGeometry geometry() throws IOException {
            int minimumY = number();
            int paletteSize = boundedCount();
            List<BoundaryColumnGeometry.Voxel> palette = new ArrayList<>(paletteSize);
            for (int index = 0; index < paletteSize; index++) {
                palette.add(voxel());
            }
            int runs = boundedCount();
            int[] ends = new int[runs];
            short[] indices = new short[runs];
            int end = 0;
            for (int run = 0; run < runs; run++) {
                indices[run] = (short) boundedCount();
                end += runLength(BoundaryColumnGeometry.MAXIMUM_HEIGHT - end);
                ends[run] = end;
            }
            return new BoundaryColumnGeometry(minimumY, palette, ends, indices);
        }

        private BoundaryColumnGeometry.Voxel voxel() throws IOException {
            int known = count();
            if (isKnown(known, voxels.size())) {
                return voxels.get(known);
            }
            String state = text();
            int phase = input.readUnsignedByte();
            if (phase >= PHASES.length) {
                throw new IOException("Invalid terrain receipt voxel phase");
            }
            BoundaryColumnGeometry.Voxel voxel = new BoundaryColumnGeometry.Voxel(state, PHASES[phase], text(), input.readBoolean());
            voxels.add(voxel);
            return voxel;
        }

        private String text() throws IOException {
            int known = count();
            if (isKnown(known, texts.size())) {
                return texts.get(known);
            }
            String text = input.readUTF();
            texts.add(text);
            return text;
        }

        private static boolean isKnown(int number, int size) throws IOException {
            if (number < 0 || number > size) {
                throw new IOException("Invalid native terrain receipt reference");
            }
            return number < size;
        }

        private int runLength(int maximum) throws IOException {
            int length = count();
            if (length <= 0 || length > maximum) {
                throw new IOException("Invalid native terrain receipt run");
            }
            return length;
        }

        private int boundedCount() throws IOException {
            int count = count();
            if (count < 0 || count > MAXIMUM_COUNT) {
                throw new IOException("Invalid native terrain receipt collection size");
            }
            return count;
        }

        private int number() throws IOException {
            int value = count();
            return (value >>> 1) ^ -(value & 1);
        }

        private int count() throws IOException {
            int value = 0;
            for (int shift = 0; shift < 35; shift += 7) {
                int next = input.readUnsignedByte();
                value |= (next & 0x7F) << shift;
                if (next < 0x80) {
                    return value;
                }
            }
            throw new IOException("Invalid native terrain receipt number");
        }
    }
}
