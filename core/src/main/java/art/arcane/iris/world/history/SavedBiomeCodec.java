package art.arcane.iris.world.history;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;
import art.arcane.iris.generation.locator.ChunkGenerationSemantics;

/**
 * The record body of one saved biome chunk: its coordinates and decoded length, then a deflated payload holding the
 * cell palette, the distinct columns and the column index of each of the 256 positions.
 */
final class SavedBiomeCodec {
    static final int MAXIMUM_RECORD_BYTES = 16 * 1024 * 1024;

    private static final int MAXIMUM_PALETTE_CELLS = 65_536;
    private static final int MAXIMUM_DECODED_BYTES = 64 * 1024 * 1024;
    private static final int MINIMUM_DECODED_BYTES = 24;
    private static final int MINIMUM_PALETTE_CELL_BYTES = 9;
    private static final int MINIMUM_SPAN_BYTES = 2;
    private static final int CHUNK_WIDTH = 16;
    private static final int CHUNK_COLUMNS = CHUNK_WIDTH * CHUNK_WIDTH;
    private static final byte RESOLVED = 0;
    private static final byte UNRESOLVED = 1;
    private static final long PALETTE_CELL_FOOTPRINT_BYTES = 64L;
    private static final long COLUMN_FOOTPRINT_BYTES = 128L;
    private static final long SPAN_FOOTPRINT_BYTES = 80L;
    private static final long KEY_FOOTPRINT_BYTES = 64L;
    private static final long KEY_CHARACTER_FOOTPRINT_BYTES = 4L;
    private static final int UTF_BYTES_PER_KEY_CHARACTER = 3;
    private static final int VARINT_PAYLOAD_MASK = 0x7f;
    private static final int VARINT_CONTINUATION = 0x80;
    private static final int VARINT_BITS = 7;
    private static final int VARINT_LAST_SHIFT = 28;
    private static final int VARINT_SHIFT_LIMIT = 35;
    private static final int VARINT_LAST_BYTE_OVERFLOW = 0xf8;
    private static final ThreadLocal<Deflater> DEFLATERS = ThreadLocal.withInitial(() -> new Deflater(Deflater.BEST_SPEED));

    private SavedBiomeCodec() {
    }

    static byte[] encode(SavedBiomeChunk chunk) throws IOException {
        EncodingPalettes palettes = EncodingPalettes.of(chunk);
        if (palettes.cells.size() > MAXIMUM_PALETTE_CELLS) {
            throw new IOException("Saved biome palette exceeds its cell limit");
        }
        ByteArrayOutputStream raw = palettes.writePayload(chunk);
        if (raw.size() > MAXIMUM_DECODED_BYTES) {
            throw new IOException("Saved biome chunk exceeds its decoded size limit");
        }
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(encoded);
        output.writeInt(chunk.chunkX());
        output.writeInt(chunk.chunkZ());
        output.writeInt(raw.size());
        Deflater deflater = DEFLATERS.get();
        deflater.reset();
        try (DeflaterOutputStream compressed = new DeflaterOutputStream(output, deflater)) {
            raw.writeTo(compressed);
        }
        if (encoded.size() > MAXIMUM_RECORD_BYTES) {
            throw new IOException("Saved biome chunk exceeds its encoded size limit");
        }
        return encoded.toByteArray();
    }

    static SavedBiomeChunk decode(byte[] encoded) throws IOException {
        try (DataInputStream header = new DataInputStream(new ByteArrayInputStream(encoded))) {
            int chunkX = header.readInt();
            int chunkZ = header.readInt();
            int decodedLength = header.readInt();
            if (decodedLength < MINIMUM_DECODED_BYTES || decodedLength > MAXIMUM_DECODED_BYTES) {
                throw new IOException("Invalid saved biome decoded size");
            }
            byte[] raw = inflate(header, decodedLength);
            try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(raw))) {
                return decodePayload(input, chunkX, chunkZ);
            }
        } catch (IllegalArgumentException | ArithmeticException failure) {
            throw new IOException("Invalid saved biome chunk payload", failure);
        }
    }

    private static byte[] inflate(DataInputStream header, int decodedLength) throws IOException {
        try (InflaterInputStream compressed = new InflaterInputStream(header)) {
            byte[] raw = compressed.readNBytes(decodedLength);
            if (raw.length != decodedLength || compressed.read() != -1) {
                throw new IOException("Saved biome compressed length mismatch");
            }
            return raw;
        }
    }

    private static SavedBiomeChunk decodePayload(DataInputStream input, int chunkX, int chunkZ) throws IOException {
        SavedBiomeChunk.Header metadata = new SavedBiomeChunk.Header(
                chunkX, chunkZ, input.readLong(), input.readInt(), input.readInt());
        DecodeBudget budget = new DecodeBudget();
        List<SavedBiomeChunk.Cell> palette = readPalette(input, budget);
        List<SavedBiomeChunk.Column> columns = readColumns(input, budget, palette, metadata);
        SavedBiomeChunk.Builder builder = SavedBiomeChunk.builder(metadata);
        for (int z = 0; z < CHUNK_WIDTH; z++) {
            for (int x = 0; x < CHUNK_WIDTH; x++) {
                int column = input.readUnsignedByte();
                if (column >= columns.size()) {
                    throw new IOException("Invalid saved biome column index");
                }
                builder.column(x, z, columns.get(column));
            }
        }
        if (input.read() != -1) {
            throw new IOException("Unexpected saved biome payload bytes");
        }
        return builder.build();
    }

    private static List<SavedBiomeChunk.Cell> readPalette(DataInputStream input, DecodeBudget budget)
            throws IOException {
        int paletteSize = input.readInt();
        if (paletteSize <= 0 || paletteSize > MAXIMUM_PALETTE_CELLS
                || paletteSize > input.available() / MINIMUM_PALETTE_CELL_BYTES) {
            throw new IOException("Invalid saved biome palette size");
        }
        budget.reserve(paletteSize * PALETTE_CELL_FOOTPRINT_BYTES);
        ArrayList<SavedBiomeChunk.Cell> palette = new ArrayList<>(paletteSize);
        for (int index = 0; index < paletteSize; index++) {
            long activationId = input.readLong();
            int resolution = input.readUnsignedByte();
            SavedBiomeChunk.Cell cell = switch (resolution) {
                case RESOLVED -> new SavedBiomeChunk.Cell(activationId, readKey(input, budget), readKey(input, budget));
                case UNRESOLVED -> SavedBiomeChunk.Cell.unresolved(activationId);
                default -> throw new IOException("Invalid saved biome resolution state");
            };
            palette.add(cell);
        }
        return palette;
    }

    private static List<SavedBiomeChunk.Column> readColumns(
            DataInputStream input,
            DecodeBudget budget,
            List<SavedBiomeChunk.Cell> palette,
            SavedBiomeChunk.Header metadata
    ) throws IOException {
        int columnCount = input.readInt();
        if (columnCount <= 0 || columnCount > CHUNK_COLUMNS) {
            throw new IOException("Invalid saved biome column palette size");
        }
        budget.reserve(columnCount * COLUMN_FOOTPRINT_BYTES);
        ArrayList<SavedBiomeChunk.Column> columns = new ArrayList<>(columnCount);
        for (int index = 0; index < columnCount; index++) {
            columns.add(readColumn(input, budget, palette, metadata));
        }
        return columns;
    }

    private static SavedBiomeChunk.Column readColumn(
            DataInputStream input,
            DecodeBudget budget,
            List<SavedBiomeChunk.Cell> palette,
            SavedBiomeChunk.Header metadata
    ) throws IOException {
        SavedBiomeChunk.Cell surface = paletteCell(palette, readUnsigned(input));
        SavedBiomeChunk.Cell caveBase = paletteCell(palette, readUnsigned(input));
        int count = readUnsigned(input);
        if (count <= 0 || count > metadata.height() || count > input.available() / MINIMUM_SPAN_BYTES) {
            throw new IOException("Invalid saved biome span count");
        }
        budget.reserve(count * SPAN_FOOTPRINT_BYTES);
        ArrayList<SavedBiomeChunk.Span> spans = new ArrayList<>(count);
        int start = metadata.minimumY();
        for (int spanIndex = 0; spanIndex < count; spanIndex++) {
            int end = Math.addExact(metadata.minimumY(), readUnsigned(input));
            spans.add(new SavedBiomeChunk.Span(start, end, paletteCell(palette, readUnsigned(input))));
            start = end;
        }
        return new SavedBiomeChunk.Column(surface, caveBase, spans);
    }

    private static String readKey(DataInputStream input, DecodeBudget budget) throws IOException {
        int length = input.readUnsignedShort();
        if (length > ChunkGenerationSemantics.MAX_KEY_BYTES * UTF_BYTES_PER_KEY_CHARACTER
                || length > input.available()) {
            throw new IOException("Invalid saved biome resource key size");
        }
        budget.reserve(KEY_FOOTPRINT_BYTES + length * KEY_CHARACTER_FOOTPRINT_BYTES);
        byte[] encoded = new byte[length + Short.BYTES];
        ByteBuffer.wrap(encoded).putShort((short) length);
        input.readFully(encoded, Short.BYTES, length);
        try (DataInputStream key = new DataInputStream(new ByteArrayInputStream(encoded))) {
            return key.readUTF();
        }
    }

    private static SavedBiomeChunk.Cell paletteCell(List<SavedBiomeChunk.Cell> palette, int index) throws IOException {
        if (index < 0 || index >= palette.size()) {
            throw new IOException("Invalid saved biome palette index");
        }
        return palette.get(index);
    }

    private static void writeUnsigned(DataOutputStream output, int value) throws IOException {
        int remaining = value;
        while ((remaining & ~VARINT_PAYLOAD_MASK) != 0) {
            output.writeByte((remaining & VARINT_PAYLOAD_MASK) | VARINT_CONTINUATION);
            remaining >>>= VARINT_BITS;
        }
        output.writeByte(remaining);
    }

    private static int readUnsigned(DataInputStream input) throws IOException {
        int result = 0;
        for (int shift = 0; shift < VARINT_SHIFT_LIMIT; shift += VARINT_BITS) {
            int value = input.readUnsignedByte();
            if (shift == VARINT_LAST_SHIFT && (value & VARINT_LAST_BYTE_OVERFLOW) != 0) {
                throw new IOException("Invalid saved biome variable integer");
            }
            result |= (value & VARINT_PAYLOAD_MASK) << shift;
            if ((value & VARINT_CONTINUATION) == 0) {
                return result;
            }
        }
        throw new IOException("Invalid saved biome variable integer");
    }

    /** Cells and columns numbered in first-seen order over the chunk's columns, x fastest. */
    private static final class EncodingPalettes {
        private final LinkedHashMap<SavedBiomeChunk.Cell, Integer> cells = new LinkedHashMap<>();
        private final LinkedHashMap<SavedBiomeChunk.Column, Integer> columns = new LinkedHashMap<>();
        private final byte[] columnIndices = new byte[CHUNK_COLUMNS];

        private static EncodingPalettes of(SavedBiomeChunk chunk) {
            EncodingPalettes palettes = new EncodingPalettes();
            for (int z = 0; z < CHUNK_WIDTH; z++) {
                for (int x = 0; x < CHUNK_WIDTH; x++) {
                    palettes.add(x, z, chunk.column(x, z));
                }
            }
            return palettes;
        }

        private void add(int x, int z, SavedBiomeChunk.Column column) {
            int known = columns.size();
            int index = columns.computeIfAbsent(column, ignored -> columns.size());
            columnIndices[z * CHUNK_WIDTH + x] = (byte) index;
            if (index < known) {
                return;
            }
            cells.computeIfAbsent(column.surface(), ignored -> cells.size());
            cells.computeIfAbsent(column.caveBase(), ignored -> cells.size());
            for (SavedBiomeChunk.Span span : column.vertical()) {
                cells.computeIfAbsent(span.cell(), ignored -> cells.size());
            }
        }

        private ByteArrayOutputStream writePayload(SavedBiomeChunk chunk) throws IOException {
            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            try (DataOutputStream output = new DataOutputStream(raw)) {
                output.writeLong(chunk.activationId());
                output.writeInt(chunk.header().minimumY());
                output.writeInt(chunk.header().height());
                writeCells(output);
                writeColumns(output, chunk.header().minimumY());
                output.write(columnIndices);
            }
            return raw;
        }

        private void writeCells(DataOutputStream output) throws IOException {
            output.writeInt(cells.size());
            for (SavedBiomeChunk.Cell cell : cells.keySet()) {
                output.writeLong(cell.activationId());
                output.writeByte(cell.isResolved() ? RESOLVED : UNRESOLVED);
                if (cell.isResolved()) {
                    output.writeUTF(cell.biomeKey());
                    output.writeUTF(cell.regionKey());
                }
            }
        }

        private void writeColumns(DataOutputStream output, int minimumY) throws IOException {
            output.writeInt(columns.size());
            for (SavedBiomeChunk.Column column : columns.keySet()) {
                writeUnsigned(output, cells.get(column.surface()));
                writeUnsigned(output, cells.get(column.caveBase()));
                writeUnsigned(output, column.vertical().size());
                for (SavedBiomeChunk.Span span : column.vertical()) {
                    writeUnsigned(output, span.maximumYExclusive() - minimumY);
                    writeUnsigned(output, cells.get(span.cell()));
                }
            }
        }
    }

    private static final class DecodeBudget {
        private static final long RESERVED_BYTES = 8192L;

        private long remaining = SavedBiomeChunk.MAXIMUM_ESTIMATED_BYTES - RESERVED_BYTES;

        private void reserve(long bytes) throws IOException {
            if (bytes < 0L || bytes > remaining) {
                throw new IOException("Saved biome chunk exceeds its decoded footprint limit");
            }
            remaining -= bytes;
        }
    }
}
