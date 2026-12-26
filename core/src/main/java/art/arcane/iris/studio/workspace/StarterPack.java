package art.arcane.iris.studio.workspace;

import art.arcane.iris.pack.AtomicDirectoryPublisher;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Pattern;

/** The small flat pack that {@code /iris studio create} writes. */
public final class StarterPack {
    private static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,64}");

    private StarterPack() {
    }

    public static String name(String value) throws IOException {
        if (value == null) {
            throw new IOException("Project name cannot be empty.");
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (!NAME.matcher(normalized).matches()) {
            throw new IOException("Invalid project name '" + value + "' (allowed: lowercase a-z, 0-9, _ and -).");
        }
        return normalized;
    }

    public static File packsFolder(File folder) throws IOException {
        if (folder == null) {
            throw new IOException("Pack workspace is unavailable.");
        }
        Path packs = folder.toPath().toAbsolutePath().normalize();
        Files.createDirectories(packs);
        if (Files.isSymbolicLink(packs) || !Files.isDirectory(packs, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Pack workspace is missing or unsafe: " + packs);
        }
        return packs.toFile();
    }

    public static String freeName(File packs, String baseName) throws IOException {
        String base = name(baseName);
        Path root = packsFolder(packs).toPath();
        String candidate = base;
        int suffix = 2;
        while (Files.exists(root.resolve(candidate), LinkOption.NOFOLLOW_LINKS)) {
            candidate = base + suffix++;
        }
        return candidate;
    }

    /** Returns the new pack folder. An existing folder of that name is never touched. */
    public static File write(File packs, String projectName) throws IOException {
        Path root = packsFolder(packs).toPath();
        String name = name(projectName);
        Path target = root.resolve(name);
        Path stage = Files.createTempDirectory(root, ".iris-starter-" + name + "-");
        try {
            Files.createDirectories(stage.resolve("dimensions"));
            Files.createDirectories(stage.resolve("regions"));
            Files.createDirectories(stage.resolve("biomes"));
            Files.createDirectories(stage.resolve("generators"));
            Files.writeString(stage.resolve("dimensions/" + name + ".json"), """
                    {
                      "name": "%s",
                      "version": 1,
                      "regions": ["starter"],
                      "logicalHeight": 384,
                      "dimensionHeight": {"min": -64, "max": 320}
                    }
                    """.formatted(name), StandardCharsets.UTF_8);
            Files.writeString(stage.resolve("regions/starter.json"), """
                    {
                      "name": "Starter",
                      "landBiomes": ["starter"],
                      "seaBiomes": ["starter"],
                      "shoreBiomes": ["starter"]
                    }
                    """, StandardCharsets.UTF_8);
            Files.writeString(stage.resolve("biomes/starter.json"), """
                    {
                      "name": "Starter Plains",
                      "layers": [{"palette": [{"block": "minecraft:grass_block"}]}],
                      "generators": [{"generator": "flat", "min": 96, "max": 96}],
                      "derivative": "minecraft:plains",
                      "vanillaDerivative": "minecraft:plains"
                    }
                    """, StandardCharsets.UTF_8);
            Files.writeString(stage.resolve("generators/flat.json"), """
                    {
                      "interpolator": {"function": "NONE", "horizontalScale": 1},
                      "seed": 310,
                      "composite": [{"seed": 310, "style": {"style": "FLAT"}}]
                    }
                    """, StandardCharsets.UTF_8);
            try (AtomicDirectoryPublisher.Publication publication = AtomicDirectoryPublisher.publishAbsent(stage, target)) {
                publication.commit();
            }
            return target.toFile();
        } finally {
            AtomicDirectoryPublisher.deleteTree(stage);
        }
    }
}
