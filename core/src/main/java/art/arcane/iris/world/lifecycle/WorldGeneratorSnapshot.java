package art.arcane.iris.world.lifecycle;

import java.util.Objects;

public record WorldGeneratorSnapshot(
        boolean worldsSectionPresent,
        boolean worldSectionPresent,
        boolean generatorPresent,
        String generator,
        boolean seedPresent,
        Long seed
) {
    public WorldGeneratorSnapshot {
        if (worldSectionPresent && !worldsSectionPresent) {
            throw new IllegalArgumentException("A world section requires a worlds section.");
        }
        if (!worldSectionPresent && (generatorPresent || seedPresent)) {
            throw new IllegalArgumentException("Generator and seed values require a world section.");
        }
        if (generatorPresent != (generator != null)) {
            throw new IllegalArgumentException("Generator presence and value must agree.");
        }
        if (seedPresent != (seed != null)) {
            throw new IllegalArgumentException("Seed presence and value must agree.");
        }
    }

    public boolean matchesGeneratorAndSeed(WorldGeneratorSnapshot other) {
        return generatorPresent == other.generatorPresent
                && Objects.equals(generator, other.generator)
                && seedPresent == other.seedPresent
                && Objects.equals(seed, other.seed);
    }
}
