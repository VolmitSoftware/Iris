package art.arcane.iris.generation.datapack.carve;

import art.arcane.iris.generation.datapack.height.Heights;
import art.arcane.iris.generation.datapack.pack.DataFiles;
import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.random.LegacyRandom;

/** Digs caves or canyons that begin in one chunk and reach into others. */
sealed interface Carver permits CaveCarver, CanyonCarver {
    /** How far a tunnel can lead, in blocks. */
    int REACH = 112;
    float FULL_TURN = (float) (Math.PI * 2D);
    float PI = (float) Math.PI;

    float probability();

    /** Digs what begins in a chunk, as far as it lies in the chunk of the mask. */
    void carve(LegacyRandom random, int chunkX, int chunkZ, CarvingMask mask);

    static Carver read(Json json, Heights heights) {
        String type = DataFiles.fullId(json.need("type").asString());
        try {
            float probability = json.need("probability").asFloat();
            if (!(probability >= 0F && probability <= 1F)) {
                throw new IllegalArgumentException("probability " + probability + " is outside [0, 1]");
            }
            return switch (type) {
                case "minecraft:cave" -> CaveCarver.read(json, probability, heights);
                case "minecraft:canyon" -> CanyonCarver.read(json, probability, heights);
                default -> throw new IllegalArgumentException("unknown carver");
            };
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException(type + ": " + error.getMessage(), error);
        }
    }
}
