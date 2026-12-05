package art.arcane.iris.world.history;

import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;
import art.arcane.iris.world.history.GenerationSemanticIndex.SemanticKind;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeSet;
import art.arcane.iris.generation.locator.ChunkGenerationSemantics;

/**
 * Which keys, river feature types and activations occur anywhere in one region. Stored at the front of each
 * shard so a query can skip a region without decoding its records.
 */
final class SemanticRegionSummary {
    private final EnumMap<SemanticKind, TreeSet<String>> keys;
    private final EnumSet<HydrologyFeatureType> riverTypes;
    private final LongOpenHashSet activations;
    private final LongOpenHashSet sealedActivations;

    private SemanticRegionSummary(
            EnumMap<SemanticKind, TreeSet<String>> keys,
            EnumSet<HydrologyFeatureType> riverTypes,
            LongOpenHashSet activations,
            LongOpenHashSet sealedActivations
    ) {
        this.keys = keys;
        this.riverTypes = riverTypes;
        this.activations = activations;
        this.sealedActivations = sealedActivations;
    }

    static SemanticRegionSummary empty() {
        return new SemanticRegionSummary(
                emptyKeySets(),
                EnumSet.noneOf(HydrologyFeatureType.class),
                new LongOpenHashSet(),
                new LongOpenHashSet()
        );
    }

    static SemanticRegionSummary of(Iterable<ChunkGenerationSemantics> records) {
        EnumMap<SemanticKind, TreeSet<String>> keys = emptyKeySets();
        EnumSet<HydrologyFeatureType> riverTypes = EnumSet.noneOf(HydrologyFeatureType.class);
        LongOpenHashSet activations = new LongOpenHashSet();
        LongOpenHashSet sealedActivations = new LongOpenHashSet();
        for (ChunkGenerationSemantics semantics : records) {
            activations.add(semantics.activationId());
            keys.get(SemanticKind.SURFACE_BIOME).addAll(semantics.surfaceBiomeKeys());
            keys.get(SemanticKind.CAVE_BIOME).addAll(semantics.caveBiomeKeys());
            keys.get(SemanticKind.REGION).addAll(semantics.regionKeys());
            keys.get(SemanticKind.RIVER_PROFILE).addAll(semantics.riverProfileKeys());
            keys.get(SemanticKind.OBJECT).addAll(semantics.objectKeys());
            for (ChunkGenerationSemantics.StructureOccurrence occurrence : semantics.structures()) {
                keys.get(SemanticKind.STRUCTURE).add(occurrence.key());
            }
            for (ChunkGenerationSemantics.RiverFeatureOccurrence occurrence : semantics.riverFeatures()) {
                riverTypes.add(occurrence.type());
            }
            if (semantics.sealed()) {
                sealedActivations.add(semantics.activationId());
            }
        }
        return new SemanticRegionSummary(keys, riverTypes, activations, sealedActivations);
    }

    static SemanticRegionSummary decode(Path source, byte[] encoded, boolean legacyHydrology) throws IOException {
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(encoded))) {
            EnumMap<SemanticKind, TreeSet<String>> keys = readKeySets(source, input);
            EnumSet<HydrologyFeatureType> riverTypes = readRiverTypes(source, input, legacyHydrology);
            LongOpenHashSet activations = readActivations(source, input, "summary activation");
            LongOpenHashSet sealedActivations = readActivations(source, input, "sealed summary activation");
            if (input.available() != 0) {
                throw SemanticShardCodec.invalid(source, "unexpected trailing summary data");
            }
            if (!activations.containsAll(sealedActivations)) {
                throw SemanticShardCodec.invalid(source, "sealed summary activations are missing from the activation set");
            }
            return new SemanticRegionSummary(keys, riverTypes, activations, sealedActivations);
        } catch (EOFException error) {
            throw SemanticShardCodec.invalid(source, "truncated summary data", error);
        } catch (IllegalArgumentException | NullPointerException error) {
            throw SemanticShardCodec.invalid(source, "invalid summary data", error);
        }
    }

    byte[] encode() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            for (SemanticKind kind : SemanticKind.values()) {
                Set<String> values = keys(kind);
                if (values.size() > SemanticShardCodec.MAX_PALETTE_KEYS) {
                    throw new IOException("Generation semantic region summary has too many keys");
                }
                output.writeShort(values.size());
                for (String key : new TreeSet<>(values)) {
                    byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
                    output.writeShort(keyBytes.length);
                    output.write(keyBytes);
                }
            }
            output.writeByte(riverTypes.size());
            for (int code : riverTypes.stream().mapToInt(HydrologyFeatureType::code).sorted().toArray()) {
                output.writeByte(code);
            }
            writeActivations(output, activations);
            writeActivations(output, sealedActivations);
        }
        return bytes.toByteArray();
    }

    Set<String> keys(SemanticKind kind) {
        Set<String> values = keys.get(kind);
        return values == null ? Set.of() : values;
    }

    boolean hasAnyRiverType(Set<HydrologyFeatureType> requestedTypes) {
        for (HydrologyFeatureType type : requestedTypes) {
            if (riverTypes.contains(type)) {
                return true;
            }
        }
        return false;
    }

    boolean mayContainActivation(OptionalLong activationFilter) {
        return activationFilter.isEmpty() || activations.contains(activationFilter.getAsLong());
    }

    boolean containsAnyActivation(Set<Long> activationIds) {
        for (long activation : activationIds) {
            if (activations.contains(activation)) {
                return true;
            }
        }
        return false;
    }

    boolean hasSealedActivation(long activationId) {
        return sealedActivations.contains(activationId);
    }

    @Override
    public boolean equals(Object candidate) {
        if (this == candidate) {
            return true;
        }
        if (!(candidate instanceof SemanticRegionSummary summary)) {
            return false;
        }
        return keys.equals(summary.keys)
                && riverTypes.equals(summary.riverTypes)
                && activations.equals(summary.activations)
                && sealedActivations.equals(summary.sealedActivations);
    }

    @Override
    public int hashCode() {
        return Objects.hash(keys, riverTypes, activations, sealedActivations);
    }

    private static EnumMap<SemanticKind, TreeSet<String>> readKeySets(Path source, DataInputStream input) throws IOException {
        EnumMap<SemanticKind, TreeSet<String>> keys = emptyKeySets();
        for (SemanticKind kind : SemanticKind.values()) {
            int count = input.readUnsignedShort();
            if (count > SemanticShardCodec.MAX_PALETTE_KEYS) {
                throw SemanticShardCodec.invalid(source, "invalid summary key count " + count);
            }
            TreeSet<String> values = keys.get(kind);
            String previous = null;
            for (int index = 0; index < count; index++) {
                String key = readKey(source, input);
                if (previous != null && previous.compareTo(key) >= 0) {
                    throw SemanticShardCodec.invalid(source, "summary resource keys are not in canonical order");
                }
                values.add(key);
                previous = key;
            }
        }
        return keys;
    }

    private static String readKey(Path source, DataInputStream input) throws IOException {
        int byteLength = input.readUnsignedShort();
        if (byteLength <= 0 || byteLength > ChunkGenerationSemantics.MAX_KEY_BYTES) {
            throw SemanticShardCodec.invalid(source, "invalid summary resource key length " + byteLength);
        }
        byte[] keyBytes = new byte[byteLength];
        input.readFully(keyBytes);
        return ChunkGenerationSemantics.requireResourceKey(new String(keyBytes, StandardCharsets.UTF_8));
    }

    /** Legacy summaries stored river type ordinals that no longer mean anything, so they are skipped unread. */
    private static EnumSet<HydrologyFeatureType> readRiverTypes(
            Path source,
            DataInputStream input,
            boolean legacyHydrology
    ) throws IOException {
        int riverTypeCount = input.readUnsignedByte();
        EnumSet<HydrologyFeatureType> riverTypes = EnumSet.noneOf(HydrologyFeatureType.class);
        if (legacyHydrology) {
            input.skipNBytes(riverTypeCount);
            return riverTypes;
        }
        if (riverTypeCount > HydrologyFeatureType.values().length) {
            throw SemanticShardCodec.invalid(source, "invalid summary river type count " + riverTypeCount);
        }
        int previousCode = -1;
        for (int index = 0; index < riverTypeCount; index++) {
            int code = input.readUnsignedByte();
            if (code <= previousCode) {
                throw SemanticShardCodec.invalid(source, "summary river type codes are not in canonical order");
            }
            riverTypes.add(SemanticShardCodec.riverFeatureType(source, code));
            previousCode = code;
        }
        return riverTypes;
    }

    private static LongOpenHashSet readActivations(
            Path source,
            DataInputStream input,
            String label
    ) throws IOException {
        int activationCount = input.readUnsignedShort();
        if (activationCount > RegionChunkGrid.CHUNK_COUNT) {
            throw SemanticShardCodec.invalid(source, "invalid " + label + " count " + activationCount);
        }
        LongOpenHashSet activations = new LongOpenHashSet(activationCount);
        long previousActivation = 0L;
        for (int index = 0; index < activationCount; index++) {
            long activationId = input.readLong();
            if (activationId <= 0L || activationId <= previousActivation) {
                throw SemanticShardCodec.invalid(source, label + " IDs are not in canonical order");
            }
            activations.add(activationId);
            previousActivation = activationId;
        }
        return activations;
    }

    private static void writeActivations(
            DataOutputStream output,
            LongOpenHashSet activationSet
    ) throws IOException {
        long[] activations = activationSet.toLongArray();
        Arrays.sort(activations);
        output.writeShort(activations.length);
        for (long activationId : activations) {
            output.writeLong(activationId);
        }
    }

    private static EnumMap<SemanticKind, TreeSet<String>> emptyKeySets() {
        EnumMap<SemanticKind, TreeSet<String>> keys = new EnumMap<>(SemanticKind.class);
        for (SemanticKind kind : SemanticKind.values()) {
            keys.put(kind, new TreeSet<>());
        }
        return keys;
    }
}
