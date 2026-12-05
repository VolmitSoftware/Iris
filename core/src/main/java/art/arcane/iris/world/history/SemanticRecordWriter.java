package art.arcane.iris.world.history;

import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import art.arcane.iris.generation.locator.ChunkGenerationSemantics;

/** Writes chunk records as palette indexes, in the canonical order {@link SemanticRecordReader} expects. */
final class SemanticRecordWriter {
    private final DataOutputStream output;
    private final Map<String, Integer> paletteIndexes;

    SemanticRecordWriter(DataOutputStream output, List<String> palette) {
        this.output = output;
        this.paletteIndexes = new HashMap<>(palette.size());
        for (int index = 0; index < palette.size(); index++) {
            paletteIndexes.put(palette.get(index), index);
        }
    }

    /** Every key the region's records use, sorted, so equal regions encode to equal bytes. */
    static List<String> palette(SemanticRegionShard region) throws IOException {
        TreeSet<String> paletteKeys = new TreeSet<>();
        for (ChunkGenerationSemantics semantics : region.records()) {
            addPaletteKeys(paletteKeys, semantics.surfaceBiomeKeys());
            addPaletteKeys(paletteKeys, semantics.caveBiomeKeys());
            addPaletteKeys(paletteKeys, semantics.regionKeys());
            addPaletteKeys(paletteKeys, semantics.riverProfileKeys());
            addPaletteKeys(paletteKeys, semantics.objectKeys());
            for (ChunkGenerationSemantics.RiverFeatureOccurrence occurrence : semantics.riverFeatures()) {
                addPaletteKey(paletteKeys, occurrence.profileKey());
            }
            for (ChunkGenerationSemantics.StructureOccurrence occurrence : semantics.structures()) {
                addPaletteKey(paletteKeys, occurrence.key());
            }
            for (ChunkGenerationSemantics.PointOfInterest point : semantics.pointsOfInterest()) {
                addPaletteKey(paletteKeys, point.key());
            }
        }
        return new ArrayList<>(paletteKeys);
    }

    void write(int chunkIndex, ChunkGenerationSemantics semantics) throws IOException {
        output.writeShort(chunkIndex);
        output.writeLong(semantics.activationId());
        output.writeByte(semantics.sealed() ? 1 : 0);
        writeKeys(semantics.surfaceBiomeKeys());
        writeKeys(semantics.caveBiomeKeys());
        writeKeys(semantics.regionKeys());
        writeKeys(semantics.riverProfileKeys());
        writeKeys(semantics.objectKeys());
        writeRiverFeatures(semantics);
        writeStructures(semantics);
        writePointsOfInterest(semantics);
    }

    private void writeKeys(Set<String> keys) throws IOException {
        output.writeShort(keys.size());
        for (String key : keys) {
            output.writeShort(paletteIndexes.get(key));
        }
    }

    private void writeRiverFeatures(ChunkGenerationSemantics semantics) throws IOException {
        output.writeShort(semantics.riverFeatures().size());
        for (ChunkGenerationSemantics.RiverFeatureOccurrence occurrence : semantics.riverFeatures()) {
            output.writeShort(paletteIndexes.get(occurrence.profileKey()));
            output.writeByte(occurrence.type().code());
            output.writeLong(occurrence.featureId());
            writePosition(occurrence.position());
        }
    }

    private void writeStructures(ChunkGenerationSemantics semantics) throws IOException {
        output.writeShort(semantics.structures().size());
        for (ChunkGenerationSemantics.StructureOccurrence occurrence : semantics.structures()) {
            output.writeShort(paletteIndexes.get(occurrence.key()));
            writePosition(occurrence.position());
        }
    }

    private void writePointsOfInterest(ChunkGenerationSemantics semantics) throws IOException {
        output.writeShort(semantics.pointsOfInterest().size());
        for (ChunkGenerationSemantics.PointOfInterest point : semantics.pointsOfInterest()) {
            output.writeShort(paletteIndexes.get(point.key()));
            writePosition(point.position());
        }
    }

    private void writePosition(ChunkGenerationSemantics.BlockPosition position) throws IOException {
        output.writeInt(position.x());
        output.writeInt(position.y());
        output.writeInt(position.z());
    }

    private static void addPaletteKeys(TreeSet<String> palette, Set<String> keys) throws IOException {
        for (String key : keys) {
            addPaletteKey(palette, key);
        }
    }

    private static void addPaletteKey(TreeSet<String> palette, String key) throws IOException {
        palette.add(key);
        if (palette.size() > SemanticShardCodec.MAX_PALETTE_KEYS) {
            throw new IOException("Generation semantic shard has too many unique resource keys");
        }
    }
}
