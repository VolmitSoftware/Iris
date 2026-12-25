package art.arcane.iris.probe;

import art.arcane.iris.generation.runtime.GenerationMeter;

import java.util.ArrayList;
import java.util.List;

/** A square of chunks that a speed test generates. */
record SpeedSite(int chunkX, int chunkZ, int side) {
    private static final double GOLDEN_ANGLE = Math.PI * (3.0 - Math.sqrt(5.0));

    /** The same sites every time, spread evenly around the origin and about {@code apart} chunks from each other. */
    static List<SpeedSite> spread(int count, int side, int apart) {
        List<SpeedSite> sites = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            double radius = apart * 0.6 * Math.sqrt(index + 0.5);
            double angle = index * GOLDEN_ANGLE;
            sites.add(new SpeedSite((int) Math.round(radius * Math.cos(angle)), (int) Math.round(radius * Math.sin(angle)), side));
        }
        return List.copyOf(sites);
    }

    /** The chunks that are {@code distance} chunks away: those of the site itself at 0, a ring around it at 1. */
    List<GenerationMeter.Chunk> chunks(int distance) {
        List<GenerationMeter.Chunk> chunks = new ArrayList<>();
        for (int x = chunkX - distance; x < chunkX + side + distance; x++) {
            for (int z = chunkZ - distance; z < chunkZ + side + distance; z++) {
                if (distance(x, z) == distance) {
                    chunks.add(new GenerationMeter.Chunk(x, z));
                }
            }
        }
        return chunks;
    }

    private int distance(int x, int z) {
        return Math.max(0, Math.max(Math.max(chunkX - x, x - chunkX - side + 1), Math.max(chunkZ - z, z - chunkZ - side + 1)));
    }

    boolean touches(int minX, int minZ, int maxX, int maxZ) {
        return minX < chunkX + side && maxX >= chunkX && minZ < chunkZ + side && maxZ >= chunkZ;
    }
}
