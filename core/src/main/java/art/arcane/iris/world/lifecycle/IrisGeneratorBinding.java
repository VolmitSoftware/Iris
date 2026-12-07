package art.arcane.iris.world.lifecycle;

import art.arcane.iris.world.WorldSlotKey;

import java.util.Objects;

public record IrisGeneratorBinding(
        String configuredWorldName,
        WorldSlotKey worldKey,
        String dimension
) {
    public IrisGeneratorBinding {
        configuredWorldName = requireName(configuredWorldName, "Configured world name");
        WorldSlotKey requiredWorldKey = Objects.requireNonNull(worldKey, "worldKey");
        if (!"iris".equals(requiredWorldKey.namespace())
                || !requiredWorldKey.key().matches("[a-z0-9_-]+")) {
            throw new IllegalArgumentException("Only safe Iris-managed keys can have LevelStem bindings.");
        }
        dimension = requireName(dimension, "Iris dimension");
    }

    private static String requireName(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + " cannot be empty.");
        }
        return value.trim();
    }
}
