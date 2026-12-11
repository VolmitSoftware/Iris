package art.arcane.iris.world.history;

import art.arcane.volmlib.util.nbt.mca.MCABlockStateCodecSupport;
import art.arcane.volmlib.util.nbt.tag.CompoundTag;
import art.arcane.volmlib.util.nbt.tag.ListTag;
import art.arcane.volmlib.util.nbt.tag.NumberTag;
import art.arcane.volmlib.util.nbt.tag.StringTag;
import art.arcane.volmlib.util.nbt.tag.Tag;

import java.util.ArrayList;
import java.util.List;

public final class SavedChunkNbt {
    public static final int LOWERCASE_BLOCK_STATES_DATA_VERSION = 5023;
    public static final int BLOCK_BIOMES_DATA_VERSION = 5116;
    public static final String STATUS = "status";
    public static final String LEGACY_STATUS = "Status";
    public static final String RETROGEN = "retrogen";
    public static final String TARGET_STATUS = "target_status";
    public static final String STATUSES_TO_RERUN = "statuses_to_rerun";
    public static final String HAS_BELOW_ZERO_RETROGEN = "has_below_zero_retrogen";
    public static final String BIOMES = "biomes";
    public static final String NOISE_BIOMES = "noise_biomes";

    private SavedChunkNbt() {
    }

    public static String status(CompoundTag root) {
        Tag<?> stored = root.containsKey(STATUS) ? root.get(STATUS) : root.get(LEGACY_STATUS);
        if (!(stored instanceof StringTag value) || value.getValue().isBlank()) {
            return null;
        }
        if (!(root.get(RETROGEN) instanceof CompoundTag retrogen)
                || !(retrogen.get(TARGET_STATUS) instanceof StringTag target)
                || !(retrogen.get(STATUSES_TO_RERUN) instanceof ListTag<?> rerunTags)) {
            return value.getValue();
        }
        List<String> rerun = new ArrayList<>(rerunTags.size());
        for (Tag<?> entry : rerunTags) {
            if (!(entry instanceof StringTag text)) {
                return value.getValue();
            }
            rerun.add(text.getValue());
        }
        boolean belowZero = retrogen.get(HAS_BELOW_ZERO_RETROGEN) instanceof NumberTag<?> flag && flag.asInt() != 0;
        return effectiveStatus(value.getValue(), target.getValue(), rerun, belowZero);
    }

    static String effectiveStatus(String status, String targetStatus, List<String> statusesToRerun, boolean belowZero) {
        int biomes = SavedTerrainChunk.statusRank("minecraft:biomes");
        if (belowZero || SavedTerrainChunk.statusRank(targetStatus) <= SavedTerrainChunk.statusRank(status)) {
            return status;
        }
        for (String rerun : statusesToRerun) {
            int rank = SavedTerrainChunk.statusRank(rerun);
            if (rank < 0 || rank > biomes) {
                return status;
            }
        }
        return targetStatus;
    }

    public static MCABlockStateCodecSupport.Format blockStateFormat(CompoundTag root) {
        return dataVersion(root) >= LOWERCASE_BLOCK_STATES_DATA_VERSION
                ? MCABlockStateCodecSupport.Format.LOWERCASE : MCABlockStateCodecSupport.Format.CAPITALIZED;
    }

    public static BiomeContainer biomes(CompoundTag root, CompoundTag section) {
        if (section.get(BIOMES) instanceof CompoundTag biomes) {
            return new BiomeContainer(biomes, dataVersion(root) >= BLOCK_BIOMES_DATA_VERSION ? 16 : 4);
        }
        if (section.get(NOISE_BIOMES) instanceof CompoundTag noiseBiomes) {
            return new BiomeContainer(noiseBiomes, 4);
        }
        return null;
    }

    public static int dataVersion(CompoundTag root) {
        return root.get("DataVersion") instanceof NumberTag<?> version ? version.asInt() : 0;
    }

    public record BiomeContainer(CompoundTag container, int entriesPerAxis) {
        public int entries() {
            return entriesPerAxis * entriesPerAxis * entriesPerAxis;
        }

        public int index(int localX, int localY, int localZ) {
            int scale = 16 / entriesPerAxis;
            return ((localY / scale) * entriesPerAxis + localZ / scale) * entriesPerAxis + localX / scale;
        }
    }
}
