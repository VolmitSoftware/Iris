package art.arcane.iris.pack.datapack.export.compile.biome;

import art.arcane.iris.pack.datapack.export.ir.Field;
import art.arcane.iris.pack.datapack.export.ir.FieldValidator;

import java.util.List;
import java.util.Objects;

/**
 * The heights where dimension carving entries apply. {@code index} is the position in {@code biomes} of the one biome that carves a
 * column, and noise moves the top of the band by up to {@code roll} blocks.
 */
public record CarvingBand(int minY, int maxY, int roll, Field index, List<String> biomes) {
    public CarvingBand {
        Objects.requireNonNull(index);
        biomes = List.copyOf(biomes);
        FieldValidator.requireTwoDimensional(index, "carving band index");
        if (maxY < minY) {
            throw new IllegalArgumentException("Carving band needs maxY at or above minY, got " + minY + ".." + maxY);
        }
        if (biomes.isEmpty()) {
            throw new IllegalArgumentException("Carving band Y " + minY + ".." + maxY + " has no biome");
        }
    }
}
