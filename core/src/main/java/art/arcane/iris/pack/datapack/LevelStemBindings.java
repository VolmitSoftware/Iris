package art.arcane.iris.pack.datapack;

import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.world.WorldSlotKey;
import art.arcane.iris.world.lifecycle.BukkitWorldConfiguration.IrisGeneratorBinding;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The LevelStem each Iris world binds to: one per world, written as a void flat generator over the dimension
 * type of the dimension the world selects.
 */
final class LevelStemBindings {
    private static final String FLAT_VOID_LEVEL_STEM = """
            {
              "type": "%s",
              "generator": {
                "type": "minecraft:flat",
                "settings": {
                  "biome": "minecraft:the_void",
                  "features": false,
                  "lakes": false,
                  "layers": [
                    {
                      "block": "minecraft:air",
                      "height": 1
                    }
                  ],
                  "structure_overrides": []
                }
              }
            }
            """;

    private LevelStemBindings() {
    }

    /** The bindings in world-key order, refusing two bindings for one world. */
    static List<IrisGeneratorBinding> normalize(List<IrisGeneratorBinding> bindings)
            throws IOException {
        List<IrisGeneratorBinding> requiredBindings = List.copyOf(
                Objects.requireNonNull(bindings, "bindings")
        );
        Map<WorldSlotKey, IrisGeneratorBinding> byWorld = new LinkedHashMap<>();
        for (IrisGeneratorBinding binding : requiredBindings) {
            IrisGeneratorBinding requiredBinding = Objects.requireNonNull(binding, "binding");
            IrisGeneratorBinding previous = byWorld.putIfAbsent(
                    requiredBinding.worldKey(),
                    requiredBinding
            );
            if (previous != null) {
                throw new IOException("Multiple Iris LevelStem bindings target "
                        + requiredBinding.worldKey() + ".");
            }
        }
        ArrayList<IrisGeneratorBinding> normalized = new ArrayList<>(byWorld.values());
        normalized.sort(Comparator.comparing(binding -> binding.worldKey().toString()));
        return List.copyOf(normalized);
    }

    static void install(
            List<IrisGeneratorBinding> bindings,
            Map<String, List<DimensionCandidate>> dimensions,
            Collection<File> datapackRoots
    ) throws IOException {
        for (IrisGeneratorBinding binding : bindings) {
            DimensionCandidate selected = resolveDimension(binding, dimensions.get(binding.dimension()));
            String typeKey = "iris:" + selected.dimension().getDimensionTypeKey();
            String levelStem = FLAT_VOID_LEVEL_STEM.formatted(typeKey);
            for (File datapackRoot : datapackRoots) {
                Path output = datapackRoot.toPath()
                        .toAbsolutePath()
                        .normalize()
                        .resolve("data/iris/dimension")
                        .resolve(binding.worldKey().key() + ".json");
                Files.createDirectories(output.getParent());
                Files.writeString(
                        output,
                        levelStem,
                        StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE_NEW,
                        StandardOpenOption.WRITE
                );
            }
        }
    }

    private static DimensionCandidate resolveDimension(
            IrisGeneratorBinding binding,
            List<DimensionCandidate> candidates
    ) throws IOException {
        if (candidates == null || candidates.isEmpty()) {
            throw new IOException("Iris world " + binding.worldKey() + " selects missing dimension \""
                    + binding.dimension() + "\".");
        }
        DimensionCandidate selected = candidates.getFirst();
        for (int index = 1; index < candidates.size(); index++) {
            DimensionCandidate candidate = candidates.get(index);
            if (!selected.dimensionTypeJson().equals(candidate.dimensionTypeJson())) {
                throw new IOException("Iris world " + binding.worldKey() + " selects ambiguous dimension \""
                        + binding.dimension() + "\" from " + selected.packRoot() + " and "
                        + candidate.packRoot() + ".");
            }
        }
        return selected;
    }

    /** A dimension one pack offers under a dimension key, with the dimension type it compiles to. */
    record DimensionCandidate(
            IrisDimension dimension,
            Path packRoot,
            String dimensionTypeJson
    ) {
    }
}
