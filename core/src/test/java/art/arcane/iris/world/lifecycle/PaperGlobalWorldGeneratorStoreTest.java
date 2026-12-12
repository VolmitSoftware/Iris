package art.arcane.iris.world.lifecycle;

import art.arcane.iris.world.WorldSlotKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class PaperGlobalWorldGeneratorStoreTest {
    private static final String HEADER = """
            # This is the global configuration file for Paper.
            # As you can see, there's a lot to configure. Some options may impact gameplay, so use
            # with caution, and make sure you know what each option does before configuring.
            _version: 32
            chunk-system:
              io-threads: -1
            misc:
              world-container: .
            packet-limiter:
              overrides:
                minecraft:place_recipe:
                  action: DROP
                  interval: 4.0
                  max-packet-rate: 5.0
            unsupported-settings:
              net.minecraft.sample: retained
            watchdog:
              early-warning-delay: 10000
            # Plugin-provided generators, keyed by world name. Read while a world is being created, before its
            # own config exists, which is why these live here rather than in the world config.
            """;
    private static final String FOOTER = """
            # Trailing section kept as written.
            zzz-last:
              enabled: true
            """;

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void registrationWritesOnlyTheWorldGeneratorsBlock() throws Exception {
        Path serverRoot = temporaryFolder.newFolder("register").toPath();
        Path paperGlobal = writePaperGlobal(serverRoot, "world-generators: {}\n");
        WorldGeneratorStore store = paperStore(serverRoot);

        assertEquals(BukkitWorldConfiguration.Registration.CREATED,
                BukkitWorldConfiguration.register(store, "world_iris_moon", "moon_pack", 1337L));

        assertEquals(HEADER + """
                world-generators:
                  world_iris_moon:
                    generator: Iris:moon_pack
                """ + FOOTER, Files.readString(paperGlobal));
        assertFalse(Files.exists(serverRoot.resolve("bukkit.yml")));
    }

    @Test
    public void seedIsNotPersistedBecausePaperHasNoSeedSetting() throws Exception {
        Path serverRoot = temporaryFolder.newFolder("seed").toPath();
        writePaperGlobal(serverRoot, "world-generators: {}\n");
        WorldGeneratorStore store = paperStore(serverRoot);

        BukkitWorldConfiguration.register(store, "world_iris_moon", "moon_pack", 1337L);

        assertEquals(BukkitWorldConfiguration.Registration.UNCHANGED,
                BukkitWorldConfiguration.register(store, "world_iris_moon", "moon_pack", 1337L));
        BukkitWorldConfiguration.WorldGeneratorSnapshot snapshot =
                BukkitWorldConfiguration.snapshot(store, "world_iris_moon");
        assertEquals("Iris:moon_pack", snapshot.generator());
        assertFalse(snapshot.seedPresent());
        assertNull(BukkitWorldConfiguration.configuredSeed(store, "world_iris_moon"));
    }

    @Test
    public void removalRestoresTheEmptyPaperDefault() throws Exception {
        Path serverRoot = temporaryFolder.newFolder("remove").toPath();
        Path paperGlobal = writePaperGlobal(serverRoot, "world-generators: {}\n");
        WorldGeneratorStore store = paperStore(serverRoot);
        BukkitWorldConfiguration.register(store, "world_iris_moon", "moon_pack", null);

        assertTrue(BukkitWorldConfiguration.remove(store, "world_iris_moon"));
        assertFalse(BukkitWorldConfiguration.remove(store, "world_iris_moon"));

        assertEquals(HEADER + "world-generators: {}\n" + FOOTER, Files.readString(paperGlobal));
    }

    @Test
    public void otherPluginGeneratorsAreKept() throws Exception {
        Path serverRoot = temporaryFolder.newFolder("others").toPath();
        Path paperGlobal = writePaperGlobal(serverRoot, """
                world-generators:
                  skylands:
                    biome-provider: OtherPlugin:biomes
                    generator: OtherPlugin:sky
                  studio-abc123:
                    generator: Iris:overworld
                """);
        WorldGeneratorStore store = paperStore(serverRoot);

        assertEquals(1, BukkitWorldConfiguration.removeMatching(store, name -> name.startsWith("studio-")));
        BukkitWorldConfiguration.register(store, "world_iris_moon", "moon_pack", null);

        assertEquals(HEADER + """
                world-generators:
                  skylands:
                    biome-provider: OtherPlugin:biomes
                    generator: OtherPlugin:sky
                  world_iris_moon:
                    generator: Iris:moon_pack
                """ + FOOTER, Files.readString(paperGlobal));
        assertEquals("OtherPlugin:sky", BukkitWorldConfiguration.configuredGenerator(store, "skylands"));
    }

    @Test
    public void readsIrisBindingsFromPaperGlobal() throws Exception {
        Path serverRoot = temporaryFolder.newFolder("bindings").toPath();
        Path levelRoot = Files.createDirectories(serverRoot.resolve("world"));
        Files.createDirectories(levelRoot.resolve("dimensions/iris/moon"));
        writePaperGlobal(serverRoot, """
                world-generators:
                  world:
                    generator: Iris:overworld
                  world_iris_moon:
                    generator: Iris:moon_pack
                """);
        WorldGeneratorStore store = paperStore(serverRoot);

        assertEquals(List.of(new BukkitWorldConfiguration.IrisGeneratorBinding(
                "world_iris_moon",
                new WorldSlotKey("iris", "moon"),
                "moon_pack"
        )), BukkitWorldConfiguration.readIrisGeneratorBindings(store, "world", levelRoot));
        assertTrue(BukkitWorldConfiguration.configuresLoadingIrisWorld(store, levelRoot));
    }

    @Test
    public void unboundVanillaSlotNamesPaperGlobal() throws Exception {
        Path serverRoot = temporaryFolder.newFolder("unbound").toPath();
        Path levelRoot = Files.createDirectories(serverRoot.resolve("world"));
        Files.createDirectories(levelRoot.resolve("dimensions/minecraft/overworld/iris/engine-data"));
        writePaperGlobal(serverRoot, "world-generators: {}\n");
        WorldGeneratorStore store = paperStore(serverRoot);

        List<BukkitWorldConfiguration.IrisWorldStorageEntry> entries =
                BukkitWorldConfiguration.auditIrisWorldStorage(store, "world", levelRoot);

        assertEquals(1, entries.size());
        assertEquals(BukkitWorldConfiguration.IrisWorldStorageState.UNBOUND, entries.getFirst().state());
        assertTrue(entries.getFirst().detail(), entries.getFirst().detail().contains("paper-global.yml"));
        assertEquals("world-generators.world.generator", store.generatorKey("world"));
    }

    @Test
    public void unconvertedBukkitYmlIsReadUntilPaperMigratesIt() throws Exception {
        Path serverRoot = temporaryFolder.newFolder("pending").toPath();
        Path levelRoot = Files.createDirectories(serverRoot.resolve("world"));
        Files.createDirectories(levelRoot.resolve("dimensions/minecraft/overworld/iris/engine-data"));
        Path paperGlobal = writePaperGlobal(serverRoot, "world-generators: {}\n");
        Path bukkit = serverRoot.resolve("bukkit.yml");
        Files.writeString(bukkit, """
                settings:
                  allow-end: true
                worlds:
                  world:
                    generator: Iris:overworld
                    seed: 99
                """, StandardCharsets.UTF_8);
        WorldGeneratorStore store = paperStore(serverRoot);

        assertTrue(BukkitWorldConfiguration.configuresLoadingIrisWorld(store, levelRoot));
        assertEquals("Iris:overworld", BukkitWorldConfiguration.configuredGenerator(store, "world"));
        assertEquals(BukkitWorldConfiguration.IrisWorldStorageState.UNUSABLE,
                BukkitWorldConfiguration.auditIrisWorldStorage(store, "world", levelRoot).getFirst().state());

        assertTrue(BukkitWorldConfiguration.remove(store, "world"));

        assertNull(BukkitWorldConfiguration.configuredGenerator(store, "world"));
        YamlConfiguration legacy = YamlConfiguration.loadConfiguration(bukkit.toFile());
        assertNull(legacy.get("worlds.world.generator"));
        assertTrue(legacy.getBoolean("settings.allow-end"));
        assertEquals(HEADER + "world-generators: {}\n" + FOOTER, Files.readString(paperGlobal));
    }

    @Test
    public void missingPaperGlobalIsNotCreated() throws Exception {
        Path serverRoot = temporaryFolder.newFolder("missing").toPath();
        Path levelRoot = Files.createDirectories(serverRoot.resolve("world"));
        WorldGeneratorStore store = paperStore(serverRoot);

        assertEquals(List.of(), BukkitWorldConfiguration.readIrisGeneratorBindings(store, "world", levelRoot));
        IOException failure = assertThrows(IOException.class,
                () -> BukkitWorldConfiguration.register(store, "world_iris_moon", "moon_pack", null));

        assertTrue(failure.getMessage(), failure.getMessage().contains("paper-global.yml"));
        assertFalse(Files.exists(serverRoot.resolve("config/paper-global.yml")));
        assertFalse(Files.exists(serverRoot.resolve("bukkit.yml")));
    }

    @Test
    public void malformedPaperGlobalIsPreservedAndNamed() throws Exception {
        Path serverRoot = temporaryFolder.newFolder("malformed").toPath();
        Path paperGlobal = Files.createDirectories(serverRoot.resolve("config")).resolve("paper-global.yml");
        String malformed = "world-generators: [unterminated";
        Files.writeString(paperGlobal, malformed);
        WorldGeneratorStore store = paperStore(serverRoot);

        IOException failure = assertThrows(IOException.class,
                () -> BukkitWorldConfiguration.register(store, "world_iris_moon", "moon_pack", null));

        assertTrue(failure.getMessage(), failure.getMessage().contains("paper-global.yml is invalid"));
        assertEquals(malformed, Files.readString(paperGlobal));
    }

    @Test
    public void replacementAndRestorationRoundTrip() throws Exception {
        Path serverRoot = temporaryFolder.newFolder("replace").toPath();
        Path paperGlobal = writePaperGlobal(serverRoot, """
                world-generators:
                  world_iris_moon:
                    generator: Iris:moon_pack
                """);
        String original = Files.readString(paperGlobal);
        WorldGeneratorStore store = paperStore(serverRoot);
        BukkitWorldConfiguration.WorldGeneratorSnapshot before =
                BukkitWorldConfiguration.snapshot(store, "world_iris_moon");

        BukkitWorldConfiguration.GeneratorReplacement replacement = BukkitWorldConfiguration.replaceIfMatching(
                store, "world_iris_moon", before, "moon_v2", 5L);

        assertTrue(replacement.applied());
        assertEquals("Iris:moon_v2", BukkitWorldConfiguration.configuredGenerator(store, "world_iris_moon"));
        assertTrue(BukkitWorldConfiguration.snapshot(store, "world_iris_moon")
                .matchesGeneratorAndSeed(replacement.replacement()));
        assertTrue(BukkitWorldConfiguration.restoreIfMatching(
                store, "world_iris_moon", replacement.replacement(), before));
        assertEquals(original, Files.readString(paperGlobal));
    }

    @Test
    public void worldContainerComesFromPaperGlobalOnceMigrated() throws Exception {
        Path serverRoot = temporaryFolder.newFolder("container").toPath().toRealPath();
        Path paperGlobal = Files.createDirectories(serverRoot.resolve("custom-paper")).resolve("paper-global.yml");
        Files.writeString(paperGlobal, "misc:\n  world-container: paper-worlds\nworld-generators: {}\n");

        BukkitStartupPaths paths = BukkitStartupPaths.resolve(
                serverRoot,
                new String[]{"--paper-settings-directory=custom-paper"},
                WorldGeneratorStore.Format.PAPER_GLOBAL);

        assertEquals(paperGlobal, paths.worldGenerators().file());
        assertEquals("paper-global.yml", paths.worldGenerators().fileName());
        assertEquals(serverRoot.resolve("paper-worlds"), paths.worldContainer());
        assertEquals(serverRoot.resolve("paper-worlds/world"), paths.levelRoot());

        Files.writeString(serverRoot.resolve("bukkit.yml"), "settings:\n  world-container: legacy-worlds\n");
        BukkitStartupPaths pending = BukkitStartupPaths.resolve(
                serverRoot,
                new String[]{"--paper-dir", "custom-paper"},
                WorldGeneratorStore.Format.PAPER_GLOBAL);
        assertEquals(serverRoot.resolve("legacy-worlds"), pending.worldContainer());
    }

    @Test
    public void formatFollowsTheServersSpigotConfigAccessor() {
        assertEquals(WorldGeneratorStore.Format.PAPER_GLOBAL,
                WorldGeneratorStore.Format.detect(loaderServing(SpigotWithoutConfig.class)));
        assertEquals(WorldGeneratorStore.Format.BUKKIT_YML,
                WorldGeneratorStore.Format.detect(loaderServing(SpigotWithConfig.class)));
        assertEquals(WorldGeneratorStore.Format.BUKKIT_YML,
                WorldGeneratorStore.Format.detect(new ClassLoader(null) {
                }));
    }

    private static ClassLoader loaderServing(Class<?> spigotApi) {
        return new ClassLoader(null) {
            @Override
            public Class<?> loadClass(String name) throws ClassNotFoundException {
                if (name.equals("org.bukkit.Server$Spigot")) {
                    return spigotApi;
                }
                throw new ClassNotFoundException(name);
            }
        };
    }

    private static WorldGeneratorStore paperStore(Path serverRoot) {
        return WorldGeneratorStore.paperGlobal(
                serverRoot.resolve("config/paper-global.yml"),
                serverRoot.resolve("bukkit.yml"));
    }

    private static Path writePaperGlobal(Path serverRoot, String worldGenerators) throws IOException {
        Path file = Files.createDirectories(serverRoot.resolve("config")).resolve("paper-global.yml");
        Files.writeString(file, HEADER + worldGenerators + FOOTER, StandardCharsets.UTF_8);
        return file;
    }

    public static final class SpigotWithoutConfig {
        public void restart() {
        }
    }

    public static final class SpigotWithConfig {
        public Object getConfig() {
            return null;
        }
    }
}
