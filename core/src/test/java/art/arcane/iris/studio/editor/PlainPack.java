package art.arcane.iris.studio.editor;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.pack.PackValidationRegistry;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.spi.PlatformStructureHooks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The smallest pack that Iris loads, below {@code packs}, on a server that knows its blocks. */
final class PlainPack implements AutoCloseable {
    private static final String PLAINS = """
            {
              "name": "%s",
              "layers": [{"palette": [{"block": "minecraft:grass_block"}]}],
              "generators": [{"generator": "flat", "min": 96, "max": 96}],
              "derivative": "minecraft:plains",
              "vanillaDerivative": "minecraft:plains"%s
            }
            """;

    final Path root;
    final EditorSnapshot source;
    private final IrisSettings previousSettings = IrisSettings.settings;

    PlainPack(Path packs) throws IOException {
        IrisSettings.settings = new IrisSettings();
        new GameLikeBlocks().bind();
        IrisPlatform platform = IrisPlatforms.get();
        PlatformStructureHooks structures = mock(PlatformStructureHooks.class);
        when(structures.structureKeys()).thenReturn(List.of("minecraft:igloo"));
        when(structures.jigsawStructureKeys()).thenReturn(List.of("minecraft:trail_ruins"));
        when(structures.templatePoolKeys()).thenReturn(List.of("minecraft:empty"));
        when(platform.structureHooks()).thenReturn(structures);
        when(platform.minecraftVersion()).thenReturn("26.4.1");
        when(platform.registries().blockKeys()).thenReturn(List.of("minecraft:grass_block"));
        IrisServices.register(PreservationRegistry.class, mock(PreservationRegistry.class));
        root = packs.resolve("demo");
        write(root);
        source = EditorSnapshot.find(packs, "demo").orElseThrow();
    }

    static String plains(String name) {
        return PLAINS.formatted(name, "");
    }

    static String speaking(String name) {
        return PLAINS.formatted(name, ",\n  \"effects\": [{\"commandRegistry\": {\"rawCommands\": [{\"commands\": [\"say hi\"]}]}}]");
    }

    static void write(Path pack) throws IOException {
        write(pack, "dimensions/demo.json", """
                {
                  "name": "Demo",
                  "version": 1,
                  "regions": ["starter"],
                  "logicalHeight": 384,
                  "dimensionHeight": {"min": -64, "max": 320}
                }
                """);
        write(pack, "regions/starter.json", """
                {
                  "name": "Starter",
                  "landBiomes": ["starter"],
                  "seaBiomes": ["starter"],
                  "shoreBiomes": ["starter"]
                }
                """);
        write(pack, "biomes/starter.json", plains("Starter"));
        write(pack, "biomes/unused.json", plains("Unused"));
        write(pack, "generators/flat.json", """
                {
                  "interpolator": {"function": "NONE", "horizontalScale": 1},
                  "seed": 310,
                  "composite": [{"seed": 310, "style": {"style": "FLAT"}}]
                }
                """);
        write(pack, "notes.txt", "mine");
    }

    static void write(Path pack, String name, String text) throws IOException {
        Path file = pack.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    @Override
    public void close() {
        IrisData.closeLoadedUnder(root.getParent().toFile());
        PackValidationRegistry.remove(root);
        PackValidationRegistry.remove("demo");
        IrisPlatforms.unbind();
        IrisServices.remove(PreservationRegistry.class);
        IrisSettings.settings = previousSettings;
    }
}
