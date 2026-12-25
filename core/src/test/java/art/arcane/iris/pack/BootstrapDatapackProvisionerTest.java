package art.arcane.iris.pack;

import art.arcane.iris.pack.datapack.DataVersion;

import art.arcane.iris.world.lifecycle.BukkitStartupPaths;
import art.arcane.iris.world.history.GenerationRegistryContractFactory;
import art.arcane.iris.generation.biome.IrisBiomeCustom;
import art.arcane.iris.testsupport.DurabilityMode;
import art.arcane.iris.testsupport.WorldHistories;
import org.junit.ClassRule;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class BootstrapDatapackProvisionerTest {
    @ClassRule
    public static final DurabilityMode DURABILITY = DurabilityMode.relaxed();

    @Test
    public void bootstrapUsesTheSelectedRuntimeBiomeSchema() throws Exception {
        Path root = Files.createTempDirectory("iris-bootstrap-runtime");
        try {
            Path dataDirectory = root.resolve("plugins/Iris");
            writePack(dataDirectory.resolve("packs/overworld"), "overworld", "runtime");
            BukkitStartupPaths startupPaths = BukkitStartupPaths.resolve(root, new String[0]);
            for (DataVersion version : new DataVersion[]{DataVersion.V1_21_1, DataVersion.V26_1_2, DataVersion.V26_2, DataVersion.V26_3}) {
                BootstrapDatapackProvisioner.ProvisionResult result = BootstrapDatapackProvisioner.provision(
                        new BootstrapDatapackProvisioner.BootstrapRequest(dataDirectory, ignored -> {}, startupPaths, version));
                Path biomeRoot = result.datapackRoot().resolve("data/iris/worldgen/biome/biomes");
                try (Stream<Path> paths = Files.list(biomeRoot)) {
                    String json = Files.readString(paths.findFirst().orElseThrow());
                    assertEquals(version != DataVersion.V26_3, json.contains("\"spawners\""));
                    assertEquals(version == DataVersion.V26_3, json.contains("minecraft:gameplay/natural_mob_spawns"));
                }
            }
        } finally {
            delete(root);
        }
    }

    @Test
    public void emptyInstallPublishesAValidDatapack() throws Exception {
        Path root = Files.createTempDirectory("iris-bootstrap-empty");
        try {
            BootstrapDatapackProvisioner.ProvisionResult result = provision(root);

            assertEquals(BootstrapDatapackProvisioner.ProvisionStatus.INSTALLED, result.status());
            assertEquals(root.toRealPath().resolve("world/datapacks/iris"), result.datapackRoot().toRealPath());
            assertTrue(Files.isRegularFile(result.datapackRoot().resolve("pack.mcmeta")));
            assertTrue(BootstrapDatapackProvisioner.wasProvisionedThisStartup());
            assertEquals(BootstrapDatapackProvisioner.ProvisionStatus.UNCHANGED, provision(root).status());
        } finally {
            delete(root);
        }
    }

    @Test
    public void changedAndMissingDatapacksAreRebuilt() throws Exception {
        Path root = Files.createTempDirectory("iris-bootstrap-rebuild");
        try {
            writePack(root.resolve("plugins/Iris/packs/overworld"), "overworld", "bootstrap_biome");
            Path datapack = provision(root).datapackRoot();
            Path biome = installedBiomePath(datapack, "overworld", "bootstrap_biome");
            String original = Files.readString(biome);

            Files.writeString(biome, "{}", StandardCharsets.UTF_8);
            assertEquals(BootstrapDatapackProvisioner.ProvisionStatus.UPDATED, provision(root).status());
            assertEquals(original, Files.readString(biome));

            delete(datapack);
            assertEquals(BootstrapDatapackProvisioner.ProvisionStatus.INSTALLED, provision(root).status());
            assertEquals(original, Files.readString(biome));
        } finally {
            delete(root);
        }
    }

    @Test
    public void linkedPackIsCompiledAndItsEditsAreNoticed() throws Exception {
        Path root = Files.createTempDirectory("iris-bootstrap-symlink");
        try {
            Path target = root.resolve("custom-overworld");
            writePack(target, "overworld", "local_biome");
            Path link = root.resolve("plugins/Iris/packs/overworld");
            Files.createDirectories(link.getParent());
            Files.createSymbolicLink(link, target);

            BootstrapDatapackProvisioner.ProvisionResult result = provision(root);

            assertTrue(Files.isSymbolicLink(link));
            assertTrue(Files.isRegularFile(installedBiomePath(result.datapackRoot(), "overworld", "local_biome")));

            Files.writeString(target.resolve("biomes/local.json"), biomeJson("changed_biome"), StandardCharsets.UTF_8);
            BootstrapDatapackProvisioner.ProvisionResult updated = provision(root);

            assertEquals(BootstrapDatapackProvisioner.ProvisionStatus.UPDATED, updated.status());
            assertTrue(Files.isRegularFile(installedBiomePath(updated.datapackRoot(), "overworld", "changed_biome")));
        } finally {
            delete(root);
        }
    }

    @Test
    public void newInstalledPacksAndWorldPacksJoinTheDatapack() throws Exception {
        Path root = Files.createTempDirectory("iris-bootstrap-aggregate");
        try {
            writePack(root.resolve("plugins/Iris/packs/overworld"), "overworld", "first_biome");
            provision(root);
            writePack(root.resolve("plugins/Iris/packs/second"), "second", "second_biome");
            Path worldPack = root.resolve("world-pack");
            writePack(worldPack, "world_local", "world_local_biome");
            WorldHistories.publish(root.resolve("world/dimensions/example/world"), worldPack, "world_local");

            BootstrapDatapackProvisioner.ProvisionResult updated = provision(root);

            assertEquals(BootstrapDatapackProvisioner.ProvisionStatus.UPDATED, updated.status());
            assertTrue(Files.isRegularFile(installedBiomePath(updated.datapackRoot(), "overworld", "first_biome")));
            assertTrue(Files.isRegularFile(installedBiomePath(updated.datapackRoot(), "second", "second_biome")));
            assertTrue(Files.isRegularFile(installedBiomePath(updated.datapackRoot(), "world_local", "world_local_biome")));
        } finally {
            delete(root);
        }
    }

    @Test
    public void failedCompilationKeepsThePreviousDatapack() throws Exception {
        Path root = Files.createTempDirectory("iris-bootstrap-rollback");
        try {
            writePack(root.resolve("plugins/Iris/packs/overworld"), "overworld", "first_biome");
            BootstrapDatapackProvisioner.ProvisionResult first = provision(root);
            Path markerFile = root.resolve("plugins/Iris/bootstrap/provisioned.properties");
            byte[] marker = Files.readAllBytes(markerFile);
            byte[] metadata = Files.readAllBytes(first.datapackRoot().resolve("pack.mcmeta"));
            Path brokenPack = root.resolve("broken-pack");
            Files.createDirectories(brokenPack.resolve("dimensions"));
            Files.writeString(brokenPack.resolve("dimensions/broken.json"), "{", StandardCharsets.UTF_8);
            WorldHistories.publishUnread(root.resolve("world/dimensions/iris/broken_world"), brokenPack, "broken");

            assertThrows(IOException.class, () -> provision(root));

            assertFalse(BootstrapDatapackProvisioner.wasProvisionedThisStartup());
            assertArrayEquals(marker, Files.readAllBytes(markerFile));
            assertArrayEquals(metadata, Files.readAllBytes(first.datapackRoot().resolve("pack.mcmeta")));
            assertTrue(Files.isRegularFile(installedBiomePath(first.datapackRoot(), "overworld", "first_biome")));
            assertNoBootstrapTransactionPaths(root.resolve("world/datapacks"));
        } finally {
            delete(root);
        }
    }

    @Test
    public void effectiveStartupBindingsInstallAndRefreshBootNativeLevelStem() throws Exception {
        Path serverRoot = Files.createTempDirectory("iris-bootstrap-level-stem");
        try {
            Path dataDirectory = serverRoot.resolve("plugins/Iris");
            Path levelRoot = serverRoot.resolve("levels/primary");
            Path packRoot = dataDirectory.resolve("packs/overworld");
            Files.createDirectories(levelRoot.resolve("dimensions/iris/moon"));
            Files.writeString(
                    serverRoot.resolve("server.properties"),
                    "level-name=levels/primary\n",
                    StandardCharsets.UTF_8
            );
            writePack(packRoot, "overworld", "overworld_biome");
            Files.writeString(
                    packRoot.resolve("dimensions/underworld.json"),
                    dimensionJson("underworld"),
                    StandardCharsets.UTF_8
            );
            Files.writeString(
                    serverRoot.resolve("bukkit.yml"),
                    "worlds:\n  primary_iris_moon:\n    generator: Iris:overworld\n",
                    StandardCharsets.UTF_8
            );
            BukkitStartupPaths startupPaths = BukkitStartupPaths.resolve(serverRoot, new String[0]);

            BootstrapDatapackProvisioner.ProvisionResult installed =
                    BootstrapDatapackProvisioner.provision(new BootstrapDatapackProvisioner.BootstrapRequest(dataDirectory, ignored -> {
                    }, startupPaths, DataVersion.getLatest()));

            Path levelStem = installed.datapackRoot().resolve("data/iris/dimension/moon.json");
            assertEquals(BootstrapDatapackProvisioner.ProvisionStatus.INSTALLED, installed.status());
            assertTrue(Files.readString(levelStem).contains("\"type\": \"iris:overworld\""));

            Files.writeString(
                    serverRoot.resolve("bukkit.yml"),
                    "worlds:\n  primary_iris_moon:\n    generator: Iris:underworld\n",
                    StandardCharsets.UTF_8
            );
            BootstrapDatapackProvisioner.ProvisionResult updated =
                    BootstrapDatapackProvisioner.provision(new BootstrapDatapackProvisioner.BootstrapRequest(dataDirectory, ignored -> {
                    }, startupPaths, DataVersion.getLatest()));

            assertEquals(BootstrapDatapackProvisioner.ProvisionStatus.UPDATED, updated.status());
            assertTrue(Files.readString(levelStem).contains("\"type\": \"iris:underworld\""));
        } finally {
            delete(serverRoot);
        }
    }

    private static Path installedBiomePath(Path datapackRoot, String dimension, String id) {
        String resourceKey = GenerationRegistryContractFactory.customBiomeResourceKey(
                dimension, new IrisBiomeCustom().setId(id)
        );
        int separator = resourceKey.indexOf(':');
        return datapackRoot.resolve("data")
                .resolve(resourceKey.substring(0, separator))
                .resolve("worldgen/biome")
                .resolve(resourceKey.substring(separator + 1) + ".json");
    }

    private static BootstrapDatapackProvisioner.ProvisionResult provision(Path serverRoot) throws IOException {
        return BootstrapDatapackProvisioner.provision(new BootstrapDatapackProvisioner.BootstrapRequest(
                serverRoot.resolve("plugins/Iris"), ignored -> {
        }, BukkitStartupPaths.resolve(serverRoot, new String[0]), DataVersion.getLatest()));
    }

    private static void assertNoBootstrapTransactionPaths(Path root) throws IOException {
        if (!Files.isDirectory(root)) {
            return;
        }
        try (Stream<Path> stream = Files.list(root)) {
            assertFalse(stream.anyMatch(path -> path.getFileName().toString().contains("-stage-")
                    || path.getFileName().toString().contains("-backup-")));
        }
    }

    private static void writePack(Path root, String dimensionKey, String biomeId) throws IOException {
        Files.createDirectories(root.resolve("dimensions"));
        Files.createDirectories(root.resolve("regions"));
        Files.createDirectories(root.resolve("biomes"));
        Files.writeString(root.resolve("dimensions/" + dimensionKey + ".json"), dimensionJson(dimensionKey), StandardCharsets.UTF_8);
        Files.writeString(root.resolve("regions/local.json"), "{\"name\":\"Local\",\"landBiomes\":[\"local\"]}", StandardCharsets.UTF_8);
        Files.writeString(root.resolve("biomes/local.json"), biomeJson(biomeId), StandardCharsets.UTF_8);
    }

    private static String dimensionJson(String name) {
        return "{\"name\":\"" + name + "\",\"regions\":[\"local\"],\"logicalHeight\":256,\"dimensionHeight\":{\"min\":-64,\"max\":320}}";
    }

    private static String biomeJson(String biomeId) {
        return "{\"name\":\"Local\",\"derivative\":\"minecraft:plains\",\"customDerivitives\":[{\"id\":\""
                + biomeId + "\",\"category\":\"plains\"}]}";
    }

    private static void delete(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> stream = Files.walk(root)) {
            for (Path path : stream.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }
}
