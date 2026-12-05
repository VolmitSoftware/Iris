package art.arcane.iris.world.history;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.TreeSet;
import art.arcane.iris.generation.transition.BoundaryColumnGeometry;

/**
 * How one terrain boundary signature is laid out inside a shard. A signature is written in its canonical form, with
 * a sorted biome palette holding only the biomes its samples use, so equal signatures always encode to equal bytes.
 */
final class TerrainSignatureCodec {
    private static final int MAX_SAMPLE_COUNT = 65_536;
    private static final int MAX_PALETTE_COUNT = Short.MAX_VALUE + 1;
    private static final int MAX_KEY_BYTES = 65_536;
    private static final BoundaryColumnGeometry.Phase[] PHASES = BoundaryColumnGeometry.Phase.values();

    private TerrainSignatureCodec() {
    }

    static TerrainBoundarySignature canonical(TerrainBoundarySignature signature) throws IOException {
        TerrainBoundarySignature.BiomeEncoding biomes = signature.samples().biomes();
        List<String> sourcePalette = biomes.palette();
        short[] sourceIndices = biomes.paletteIndices();
        TreeSet<String> usedBiomes = new TreeSet<>();
        for (short sourceIndex : sourceIndices) {
            usedBiomes.add(sourcePalette.get(sourceIndex));
        }
        List<String> palette = List.copyOf(usedBiomes);
        HashMap<String, Integer> paletteIndexes = new HashMap<>(palette.size());
        for (int index = 0; index < palette.size(); index++) {
            paletteIndexes.put(palette.get(index), index);
        }
        short[] paletteIndices = new short[sourceIndices.length];
        for (int index = 0; index < sourceIndices.length; index++) {
            paletteIndices[index] = paletteIndexes.get(sourcePalette.get(sourceIndices[index])).shortValue();
        }
        TerrainBoundarySignature canonical = new TerrainBoundarySignature(
                signature.column(),
                new TerrainBoundarySignature.Samples(
                        signature.samples().layout(),
                        new TerrainBoundarySignature.BiomeEncoding(palette, paletteIndices)
                ),
                BoundaryColumnGeometry.fromVoxels(signature.geometry().minimumY(), signature.geometry().voxels())
        );
        requireEncodable(canonical);
        return canonical;
    }

    static void write(DataOutputStream output, TerrainBoundarySignature signature) throws IOException {
        output.writeInt(signature.surfaceHeight());
        output.writeInt(signature.oceanFloorHeight());
        writeOptional(output, signature.fluidHeight());
        writeOptional(output, signature.upperCeilingDepth());
        TerrainBoundarySignature.VerticalLayout layout = signature.samples().layout();
        output.writeInt(layout.minimumY());
        output.writeInt(layout.sampleStep());
        output.writeInt(layout.sampleCount());
        TerrainBoundarySignature.BiomeEncoding biomes = signature.samples().biomes();
        output.writeInt(biomes.palette().size());
        for (String biome : biomes.palette()) {
            writeKey(output, biome);
        }
        for (short paletteIndex : biomes.paletteIndices()) {
            output.writeShort(paletteIndex);
        }
        writeGeometry(output, signature.geometry());
    }

    static TerrainBoundarySignature read(Path source, DataInputStream input, int blockX, int blockZ)
            throws IOException {
        int surfaceHeight = input.readInt();
        int oceanFloorHeight = input.readInt();
        OptionalInt fluidHeight = readOptional(source, input, "fluid-height");
        OptionalInt upperCeilingDepth = readOptional(source, input, "upper-ceiling");
        int minimumY = input.readInt();
        int sampleStep = input.readInt();
        int sampleCount = input.readInt();
        if (sampleCount < 0 || sampleCount > MAX_SAMPLE_COUNT) {
            throw invalid(source, "invalid sample count " + sampleCount);
        }
        List<String> palette = readBiomePalette(source, input);
        short[] paletteIndices = readPaletteIndices(source, input, sampleCount);
        return new TerrainBoundarySignature(
                new TerrainBoundarySignature.Column(
                        blockX,
                        blockZ,
                        surfaceHeight,
                        oceanFloorHeight,
                        fluidHeight,
                        upperCeilingDepth
                ),
                new TerrainBoundarySignature.Samples(
                        new TerrainBoundarySignature.VerticalLayout(minimumY, sampleStep, sampleCount),
                        new TerrainBoundarySignature.BiomeEncoding(palette, paletteIndices)
                ),
                readGeometry(source, input)
        );
    }

    static IOException invalid(Path source, String reason) {
        return new IOException("Invalid terrain boundary snapshot " + source + ": " + reason);
    }

    static IOException invalid(Path source, String reason, Throwable cause) {
        return new IOException("Invalid terrain boundary snapshot " + source + ": " + reason, cause);
    }

    private static void requireEncodable(TerrainBoundarySignature signature) throws IOException {
        if (signature.sampleCount() < 0 || signature.sampleCount() > MAX_SAMPLE_COUNT) {
            throw new IllegalArgumentException("Invalid terrain boundary sample count: " + signature.sampleCount());
        }
        if (signature.samples().biomes().palette().size() > MAX_PALETTE_COUNT) {
            throw new IllegalArgumentException("Terrain boundary biome palette exceeds compact index capacity");
        }
        for (BoundaryColumnGeometry.Voxel voxel : signature.geometry().palette()) {
            encodeKey(voxel.stateKey());
            encodeKey(voxel.fluidStateKey());
        }
        for (String biome : signature.samples().biomes().palette()) {
            encodeKey(Objects.requireNonNull(biome, "Terrain boundary biome"));
        }
    }

    private static void writeOptional(DataOutputStream output, OptionalInt value) throws IOException {
        output.writeByte(value.isPresent() ? 1 : 0);
        if (value.isPresent()) {
            output.writeInt(value.getAsInt());
        }
    }

    private static OptionalInt readOptional(Path source, DataInputStream input, String name) throws IOException {
        int flag = input.readUnsignedByte();
        return switch (flag) {
            case 0 -> OptionalInt.empty();
            case 1 -> OptionalInt.of(input.readInt());
            default -> throw invalid(source, "invalid " + name + " flag " + flag);
        };
    }

    private static List<String> readBiomePalette(Path source, DataInputStream input) throws IOException {
        int paletteCount = input.readInt();
        if (paletteCount < 0 || paletteCount > MAX_PALETTE_COUNT) {
            throw invalid(source, "invalid biome palette count " + paletteCount);
        }
        ArrayList<String> palette = new ArrayList<>(paletteCount);
        for (int index = 0; index < paletteCount; index++) {
            int encodedLength = input.readInt();
            if (encodedLength < 0 || encodedLength > MAX_KEY_BYTES || encodedLength > input.available()) {
                throw invalid(source, "invalid biome key length " + encodedLength);
            }
            byte[] encoded = input.readNBytes(encodedLength);
            if (encoded.length != encodedLength) {
                throw invalid(source, "truncated biome key");
            }
            palette.add(decodeKey(source, encoded));
        }
        return palette;
    }

    private static short[] readPaletteIndices(Path source, DataInputStream input, int sampleCount)
            throws IOException {
        if ((long) sampleCount * Short.BYTES > input.available()) {
            throw invalid(source, "truncated compact sample data");
        }
        short[] paletteIndices = new short[sampleCount];
        for (int index = 0; index < sampleCount; index++) {
            paletteIndices[index] = input.readShort();
        }
        return paletteIndices;
    }

    private static void writeGeometry(DataOutputStream output, BoundaryColumnGeometry geometry) throws IOException {
        output.writeInt(geometry.minimumY());
        output.writeInt(geometry.palette().size());
        for (BoundaryColumnGeometry.Voxel voxel : geometry.palette()) {
            writeKey(output, voxel.stateKey());
            output.writeByte(voxel.phase().ordinal());
            writeKey(output, voxel.fluidStateKey());
            output.writeBoolean(voxel.protectedContent());
        }
        int[] runEnds = geometry.runEnds();
        short[] indices = geometry.paletteIndices();
        output.writeInt(runEnds.length);
        for (int run = 0; run < runEnds.length; run++) {
            output.writeInt(runEnds[run]);
            output.writeShort(indices[run]);
        }
    }

    private static BoundaryColumnGeometry readGeometry(Path source, DataInputStream input) throws IOException {
        int minimumY = input.readInt();
        int paletteCount = input.readInt();
        if (paletteCount < 0 || paletteCount > MAX_PALETTE_COUNT) {
            throw invalid(source, "invalid geometry palette count " + paletteCount);
        }
        ArrayList<BoundaryColumnGeometry.Voxel> palette = new ArrayList<>(paletteCount);
        for (int index = 0; index < paletteCount; index++) {
            palette.add(readVoxel(source, input));
        }
        int runCount = input.readInt();
        if (runCount < 0 || runCount > BoundaryColumnGeometry.MAXIMUM_HEIGHT
                || (long) runCount * (Integer.BYTES + Short.BYTES) > input.available()) {
            throw invalid(source, "invalid geometry run count " + runCount);
        }
        int[] runEnds = new int[runCount];
        short[] indices = new short[runCount];
        for (int run = 0; run < runCount; run++) {
            runEnds[run] = input.readInt();
            indices[run] = input.readShort();
        }
        return new BoundaryColumnGeometry(minimumY, palette, runEnds, indices);
    }

    private static BoundaryColumnGeometry.Voxel readVoxel(Path source, DataInputStream input) throws IOException {
        String stateKey = readKey(source, input);
        int phase = input.readUnsignedByte();
        if (phase >= PHASES.length) {
            throw invalid(source, "invalid geometry phase " + phase);
        }
        String fluidKey = readKey(source, input);
        int protectedFlag = input.readUnsignedByte();
        if (protectedFlag > 1) {
            throw invalid(source, "invalid geometry protection flag " + protectedFlag);
        }
        return new BoundaryColumnGeometry.Voxel(stateKey, PHASES[phase], fluidKey, protectedFlag == 1);
    }

    private static void writeKey(DataOutputStream output, String key) throws IOException {
        byte[] encoded = encodeKey(key);
        output.writeInt(encoded.length);
        output.write(encoded);
    }

    private static String readKey(Path source, DataInputStream input) throws IOException {
        int encodedLength = input.readInt();
        if (encodedLength < 0 || encodedLength > MAX_KEY_BYTES || encodedLength > input.available()) {
            throw invalid(source, "invalid geometry state key length " + encodedLength);
        }
        return decodeKey(source, input.readNBytes(encodedLength));
    }

    private static byte[] encodeKey(String key) throws IOException {
        try {
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(CharBuffer.wrap(key));
            if (encoded.remaining() > MAX_KEY_BYTES) {
                throw new IllegalArgumentException("Terrain boundary biome key exceeds maximum encoded length");
            }
            byte[] bytes = new byte[encoded.remaining()];
            encoded.get(bytes);
            return bytes;
        } catch (CharacterCodingException error) {
            throw new IOException("Terrain boundary biome key is not valid UTF-8", error);
        }
    }

    private static String decodeKey(Path source, byte[] encoded) throws IOException {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(encoded))
                    .toString();
        } catch (CharacterCodingException error) {
            throw invalid(source, "biome key is not valid UTF-8", error);
        }
    }
}
