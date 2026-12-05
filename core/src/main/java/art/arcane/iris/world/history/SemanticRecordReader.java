package art.arcane.iris.world.history;

import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;
import art.arcane.iris.world.history.GenerationSemanticIndex.SemanticKind;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Path;
import art.arcane.iris.generation.locator.ChunkGenerationSemantics;

/**
 * Reads the chunk records of one shard body against its key palette, rejecting anything that is not in the
 * canonical order {@link SemanticRecordWriter} produces and tracking which palette keys the records used.
 */
final class SemanticRecordReader {
    private static final int SEALED_FLAG = 1;
    private static final long LEGACY_RIVER_FEATURE_BODY_BYTES = Byte.BYTES + Long.BYTES + 3L * Integer.BYTES;

    private final Path source;
    private final DataInputStream input;
    private final String[] palette;
    private final boolean[] paletteUsed;
    private final boolean legacyHydrology;
    private int previousIndex = -1;

    SemanticRecordReader(Path source, DataInputStream input, String[] palette, boolean legacyHydrology) {
        this.source = source;
        this.input = input;
        this.palette = palette;
        this.paletteUsed = new boolean[palette.length];
        this.legacyHydrology = legacyHydrology;
    }

    void readInto(SemanticRegionShard region) throws IOException {
        int localIndex = readLocalIndex();
        long activationId = input.readLong();
        if (activationId <= 0L) {
            throw SemanticShardCodec.invalid(source, "generation activation IDs must be positive");
        }
        int recordFlags = input.readUnsignedByte();
        if ((recordFlags & ~SEALED_FLAG) != 0) {
            throw SemanticShardCodec.invalid(source, "unsupported semantic record flags " + recordFlags);
        }
        int chunkX = (region.regionX() << 5) + (localIndex & 31);
        int chunkZ = (region.regionZ() << 5) + (localIndex >>> 5);
        ChunkGenerationSemantics.Builder builder = ChunkGenerationSemantics.builder(chunkX, chunkZ, activationId);
        readKeys(builder, SemanticKind.SURFACE_BIOME);
        readKeys(builder, SemanticKind.CAVE_BIOME);
        readKeys(builder, SemanticKind.REGION);
        readKeys(builder, SemanticKind.RIVER_PROFILE);
        readKeys(builder, SemanticKind.OBJECT);
        readRiverFeatures(builder);
        readStructures(builder);
        readPointsOfInterest(builder);
        if ((recordFlags & SEALED_FLAG) != 0) {
            builder.seal();
        }
        region.addLoaded(localIndex, builder.build());
    }

    void requireEveryPaletteKeyUsed() throws IOException {
        for (boolean used : paletteUsed) {
            if (!used) {
                throw SemanticShardCodec.invalid(source, "unused resource key palette entry");
            }
        }
    }

    private int readLocalIndex() throws IOException {
        int localIndex = input.readUnsignedShort();
        if (localIndex >= RegionChunkGrid.CHUNK_COUNT || localIndex <= previousIndex) {
            throw SemanticShardCodec.invalid(source, "chunk records are not in canonical order");
        }
        previousIndex = localIndex;
        return localIndex;
    }

    private void readKeys(ChunkGenerationSemantics.Builder builder, SemanticKind kind) throws IOException {
        int count = input.readUnsignedShort();
        if (count > ChunkGenerationSemantics.MAX_KEYS_PER_KIND) {
            throw SemanticShardCodec.invalid(source, "too many " + kind.name().toLowerCase() + " keys");
        }
        int previousPaletteIndex = -1;
        for (int index = 0; index < count; index++) {
            int paletteIndex = input.readUnsignedShort();
            if (paletteIndex >= palette.length || paletteIndex <= previousPaletteIndex) {
                throw SemanticShardCodec.invalid(source, "semantic keys are not in canonical palette order");
            }
            previousPaletteIndex = paletteIndex;
            paletteUsed[paletteIndex] = true;
            addKey(builder, kind, palette[paletteIndex]);
        }
    }

    private void readStructures(ChunkGenerationSemantics.Builder builder) throws IOException {
        int count = input.readUnsignedShort();
        if (count > ChunkGenerationSemantics.MAX_STRUCTURES) {
            throw SemanticShardCodec.invalid(source, "too many structure occurrences");
        }
        ChunkGenerationSemantics.StructureOccurrence previous = null;
        for (int index = 0; index < count; index++) {
            String key = readPaletteKey("structure key palette index is out of range");
            ChunkGenerationSemantics.StructureOccurrence occurrence =
                    new ChunkGenerationSemantics.StructureOccurrence(key, readPosition());
            if (previous != null
                    && ChunkGenerationSemantics.structureComparator().compare(previous, occurrence) >= 0) {
                throw SemanticShardCodec.invalid(source, "structure occurrences are not in canonical order");
            }
            builder.addStructure(occurrence);
            previous = occurrence;
        }
    }

    private void readPointsOfInterest(ChunkGenerationSemantics.Builder builder) throws IOException {
        int count = input.readUnsignedShort();
        if (count > ChunkGenerationSemantics.MAX_STRUCTURES) {
            throw SemanticShardCodec.invalid(source, "too many points of interest");
        }
        ChunkGenerationSemantics.PointOfInterest previous = null;
        for (int index = 0; index < count; index++) {
            String key = readPaletteKey("point of interest key palette index is out of range");
            ChunkGenerationSemantics.PointOfInterest occurrence =
                    new ChunkGenerationSemantics.PointOfInterest(key, readPosition());
            if (previous != null
                    && ChunkGenerationSemantics.pointComparator().compare(previous, occurrence) >= 0) {
                throw SemanticShardCodec.invalid(source, "points of interest are not in canonical order");
            }
            builder.addPointOfInterest(occurrence);
            previous = occurrence;
        }
    }

    private void readRiverFeatures(ChunkGenerationSemantics.Builder builder) throws IOException {
        int count = input.readUnsignedShort();
        if (count > ChunkGenerationSemantics.MAX_RIVER_FEATURES) {
            throw SemanticShardCodec.invalid(source, "too many river feature occurrences");
        }
        if (legacyHydrology) {
            skipLegacyRiverFeatures(count);
            return;
        }
        ChunkGenerationSemantics.RiverFeatureOccurrence previous = null;
        for (int index = 0; index < count; index++) {
            int paletteIndex = readPaletteIndex("river profile key palette index is out of range");
            HydrologyFeatureType type = SemanticShardCodec.riverFeatureType(source, input.readUnsignedByte());
            paletteUsed[paletteIndex] = true;
            long featureId = input.readLong();
            ChunkGenerationSemantics.RiverFeatureOccurrence occurrence =
                    new ChunkGenerationSemantics.RiverFeatureOccurrence(palette[paletteIndex], type, featureId, readPosition());
            if (previous != null
                    && ChunkGenerationSemantics.riverFeatureComparator().compare(previous, occurrence) >= 0) {
                throw SemanticShardCodec.invalid(source, "river feature occurrences are not in canonical order");
            }
            builder.addRiverFeature(occurrence);
            previous = occurrence;
        }
    }

    /** Legacy river features stored type ordinals that no longer mean anything; only their profile keys count. */
    private void skipLegacyRiverFeatures(int count) throws IOException {
        for (int index = 0; index < count; index++) {
            readPaletteKey("river profile key palette index is out of range");
            input.skipNBytes(LEGACY_RIVER_FEATURE_BODY_BYTES);
        }
    }

    private String readPaletteKey(String outOfRange) throws IOException {
        int paletteIndex = readPaletteIndex(outOfRange);
        paletteUsed[paletteIndex] = true;
        return palette[paletteIndex];
    }

    private int readPaletteIndex(String outOfRange) throws IOException {
        int paletteIndex = input.readUnsignedShort();
        if (paletteIndex >= palette.length) {
            throw SemanticShardCodec.invalid(source, outOfRange);
        }
        return paletteIndex;
    }

    private ChunkGenerationSemantics.BlockPosition readPosition() throws IOException {
        int x = input.readInt();
        int y = input.readInt();
        int z = input.readInt();
        return new ChunkGenerationSemantics.BlockPosition(x, y, z);
    }

    private static void addKey(ChunkGenerationSemantics.Builder builder, SemanticKind kind, String key) {
        switch (kind) {
            case SURFACE_BIOME -> builder.addSurfaceBiome(key);
            case CAVE_BIOME -> builder.addCaveBiome(key);
            case REGION -> builder.addRegion(key);
            case RIVER_PROFILE -> builder.addRiverProfile(key);
            case OBJECT -> builder.addObject(key);
            case STRUCTURE -> throw new IllegalArgumentException("Structure keys require exact positions");
        }
    }
}
