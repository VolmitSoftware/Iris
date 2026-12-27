package art.arcane.iris.pack;

import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.runners.Enclosed;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.junit.runners.Parameterized.Parameters;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(Enclosed.class)
public class PackValidatorCustomBiomeSpawnTest {
    private static final Function<String, String> MONSTER = key -> "monster";
    private static final Function<String, String> MISC = key -> "misc";
    private static final Function<String, String> CREATURE = key -> "creature";
    private static final Function<String, String> AXOLOTLS = key -> "axolotls";
    private static final Function<String, String> UNKNOWN = key -> null;

    private static File createBiomes(TemporaryFolder temporaryFolder, String json) throws Exception {
        File biomes = temporaryFolder.newFolder("biomes");
        File biome = new File(biomes, "test.json");
        Files.writeString(biome.toPath(), json, StandardCharsets.UTF_8);
        return biomes;
    }

    @RunWith(Parameterized.class)
    public static class Accepted {
        @Parameters(name = "{0}")
        public static Collection<Object[]> biomes() {
            return List.of(
                    new Object[]{"explicitMatchingSpawnGroup",
                            "{\"customDerivitives\":[{\"id\":\"swamp\",\"spawns\":[{\"type\":\"minecraft:slime\",\"group\":\"MONSTER\"}]}]}",
                            MONSTER},
                    new Object[]{"biomeWithoutCustomSpawns",
                            "{\"name\":\"Plains\"}",
                            MONSTER},
                    new Object[]{"implicitMiscSpawnGroup",
                            "{\"customDerivitives\":[{\"id\":\"effects\",\"spawns\":[{\"type\":\"minecraft:armor_stand\"}]}]}",
                            MISC},
                    new Object[]{"axolotlSpawnCategory",
                            "{\"customDerivitives\":[{\"id\":\"cave\",\"spawns\":[{\"type\":\"minecraft:axolotl\",\"group\":\"AXOLOTLS\"}]}]}",
                            AXOLOTLS},
                    new Object[]{"nullCustomDerivativeContainerAsAbsent",
                            "{\"customDerivitives\":null}",
                            null},
                    new Object[]{"nullSpawnContainerAsAbsent",
                            "{\"customDerivitives\":[{\"id\":\"swamp\",\"spawns\":null}]}",
                            null},
                    new Object[]{"spawnOfAnEntityThisServerLacks",
                            "{\"customDerivitives\":[{\"id\":\"beach\",\"spawns\":[{\"type\":\"minecraft:parched\",\"group\":\"MONSTER\"}]}]}",
                            UNKNOWN},
                    new Object[]{"spawnGroupOfAnotherGameVersion",
                            "{\"customDerivitives\":[{\"id\":\"valley\",\"spawns\":[{\"type\":\"minecraft:zombie_horse\",\"group\":\"MONSTER\"}]}]}",
                            CREATURE},
                    new Object[]{"namespacedCustomBiomeTags",
                            "{\"customDerivitives\":[{\"id\":\"swamp\",\"tags\":[\"minecraft:allows_surface_slime_spawns\"]}]}",
                            null}
            );
        }

        @Rule
        public TemporaryFolder temporaryFolder = new TemporaryFolder();

        private final String scenario;
        private final String json;
        private final Function<String, String> categoryResolver;

        public Accepted(
                String scenario,
                String json,
                Function<String, String> categoryResolver
        ) {
            this.scenario = scenario;
            this.json = json;
            this.categoryResolver = categoryResolver;
        }

        @Test
        public void reportsNoSpawnErrors() throws Exception {
            File biomes = createBiomes(temporaryFolder, json);

            List<String> errors = PackSpawnValidator.validateCustomBiomeSpawns(biomes, categoryResolver);

            assertTrue(scenario + " " + errors, errors.isEmpty());
        }
    }

    @RunWith(Parameterized.class)
    public static class Rejected {
        @Parameters(name = "{0}")
        public static Collection<Object[]> biomes() {
            return List.of(
                    new Object[]{"missingSpawnGroup",
                            "{\"customDerivitives\":[{\"id\":\"swamp\",\"spawns\":[{\"type\":\"minecraft:slime\"}]}]}",
                            MONSTER, "must declare group 'MONSTER'"},
                    new Object[]{"caseNormalizedGroupThatRuntimeWouldNotParse",
                            "{\"customDerivitives\":[{\"id\":\"swamp\",\"spawns\":[{\"type\":\"minecraft:slime\",\"group\":\"monster\"}]}]}",
                            MONSTER, "unknown group 'monster'"},
                    new Object[]{"wrongCustomDerivativeContainerType",
                            "{\"customDerivitives\":{}}",
                            null, "customDerivitives must be an array"},
                    new Object[]{"wrongSpawnContainerType",
                            "{\"customDerivitives\":[{\"id\":\"swamp\",\"spawns\":{}}]}",
                            null, "spawns must be an array"},
                    new Object[]{"unsafeCustomBiomeTags",
                            "{\"customDerivitives\":[{\"id\":\"swamp\",\"tags\":[\"minecraft:../outside\"]}]}",
                            null, "invalid tag"}
            );
        }

        @Rule
        public TemporaryFolder temporaryFolder = new TemporaryFolder();

        private final String scenario;
        private final String json;
        private final Function<String, String> categoryResolver;
        private final String expectedError;

        public Rejected(
                String scenario,
                String json,
                Function<String, String> categoryResolver,
                String expectedError
        ) {
            this.scenario = scenario;
            this.json = json;
            this.categoryResolver = categoryResolver;
            this.expectedError = expectedError;
        }

        @Test
        public void reportsExactlyOneSpawnError() throws Exception {
            File biomes = createBiomes(temporaryFolder, json);

            List<String> errors = PackSpawnValidator.validateCustomBiomeSpawns(biomes, categoryResolver);

            assertEquals(scenario + " " + errors, 1, errors.size());
            assertTrue(errors.get(0), errors.get(0).contains(expectedError));
        }
    }

    public static class ResolverFailure {
        @Rule
        public TemporaryFolder temporaryFolder = new TemporaryFolder();

        @Test
        public void convertsSpawnCategoryResolverFailureIntoBlockingError() throws Exception {
            File biomes = createBiomes(temporaryFolder,
                    "{\"customDerivitives\":[{\"id\":\"swamp\",\"spawns\":[{\"type\":\"minecraft:slime\",\"group\":\"MONSTER\"}]}]}");

            List<String> errors = PackSpawnValidator.validateCustomBiomeSpawns(biomes, key -> {
                throw new IllegalStateException("registry unavailable");
            });

            assertEquals(1, errors.size());
            assertTrue(errors.get(0).contains("spawn category lookup failed"));
            assertTrue(errors.get(0).contains("registry unavailable"));
        }
    }
}
