package art.arcane.iris.world.history;

import art.arcane.iris.world.history.GenerationRegistryContract.PhysicalResourceKey;
import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GenerationLandContinuationTest extends GenerationHistorySupport {
    private static final GenerationHistory.BoundarySignatureCapture NO_CAPTURE = boundary -> {
        throw new AssertionError("An update with the same land must not sample the saved terrain");
    };

    @Test
    public void updateOfLootEntitiesSpawnersAndMarkersContinuesTheOldLand() throws Exception {
        for (String folder : List.of("loot", "entities", "spawners", "markers")) {
            Fixture fixture = new Fixture("same-land-" + folder);
            fixture.generate(new int[][]{{0, 0}, {1, 0}});
            fixture.write(folder + "/town/new.json", "{\"added\":true}");
            fixture.update(NO_CAPTURE);
            fixture.write(folder + "/town/new.json", "{\"added\":false}");
            fixture.update(NO_CAPTURE);
            Files.delete(fixture.pack.resolve(folder + "/town/new.json"));
            fixture.update(NO_CAPTURE);

            for (GenerationHistory history : List.of(fixture.history, GenerationHistory.open(fixture.world))) {
                TransitionGenerationPlan plan = history.transitionPlan(4L);
                assertEquals(folder, 0, plan.boundary().historicalChunkCount());
                assertFalse(folder, plan.hasTransitionAtChunk(2, 0));
                assertEquals(folder, 1D, plan.newEpochWeightAt(32, 8), 0D);
                assertTrue(folder, plan.allowsNewFootprint(0, 0, 63, 15));
                assertEquals(folder, 1L, history.resolveActivation(0, 0).activationId());
                assertEquals(folder, 1L, history.resolveActivation(1, 0).activationId());
                assertEquals(folder, 4L, history.resolveActivation(2, 0).activationId());
            }
        }
    }

    @Test
    public void everyOtherChangeOpensABorder() throws Exception {
        for (String file : List.of("biomes/plains.json", "snippet/loot/chest.json", "structures/loot/x.json",
                "a-new-type/x.json", "loot.json")) {
            Fixture fixture = new Fixture("other-land-" + file.replace('/', '-'));
            fixture.generate(new int[][]{{0, 0}});
            fixture.write(file, "{\"height\":4}");
            fixture.update(signatures(new int[][]{{0, 0}}));

            TransitionGenerationPlan plan = GenerationHistory.open(fixture.world).transitionPlan(2L);
            assertTrue(file, plan.isHistoricalChunk(0, 0));
            assertTrue(file, plan.newEpochWeightAt(16, 8) < 1D);
        }
    }

    @Test
    public void changedLandAfterALootUpdateBlendsAgainstEveryOlderChunk() throws Exception {
        Fixture fixture = new Fixture("land-after-loot");
        fixture.generate(new int[][]{{0, 0}});
        fixture.write("loot/new.json", "{}");
        fixture.update(NO_CAPTURE);
        fixture.generate(new int[][]{{0, 0}, {1, 0}});
        fixture.write("biomes/plains.json", "{\"height\":4}");
        fixture.update(signatures(new int[][]{{0, 0}, {1, 0}}));

        TransitionGenerationPlan plan = GenerationHistory.open(fixture.world).transitionPlan(3L);
        assertTrue(plan.isHistoricalChunk(0, 0));
        assertTrue(plan.isHistoricalChunk(1, 0));
        assertTrue(plan.newEpochWeightAt(32, 8) < 1D);
    }

    @Test
    public void lootUpdateAfterChangedLandKeepsTheBorderAsItWas() throws Exception {
        Fixture fixture = new Fixture("loot-after-land");
        fixture.generate(new int[][]{{0, 0}, {0, 1}});
        fixture.write("biomes/plains.json", "{\"height\":4}");
        fixture.update(signatures(new int[][]{{0, 0}, {0, 1}}));
        fixture.generate(new int[][]{{0, 0}, {0, 1}, {1, 0}});
        fixture.history.replaceRecords(0, 1, new RegenerationJournal.Records(2, null, null));
        fixture.write("loot/new.json", "{}");
        fixture.width = 32;
        fixture.update(NO_CAPTURE);

        for (GenerationHistory history : List.of(fixture.history, GenerationHistory.open(fixture.world))) {
            TransitionGenerationPlan before = history.transitionPlan(2L);
            TransitionGenerationPlan after = history.transitionPlan(3L);
            assertTrue(after.isHistoricalChunk(0, 0));
            assertFalse(after.isHistoricalChunk(0, 1));
            assertFalse(after.isHistoricalChunk(1, 0));
            assertEquals(before.widthBlocks(), after.widthBlocks());
            assertEquals(before.terrainSignatures().size(), after.terrainSignatures().size());
            for (int blockX = 16; blockX < 320; blockX++) {
                assertEquals(before.newEpochWeightAt(blockX, 8), after.newEpochWeightAt(blockX, 8), 0D);
            }
            assertEquals(2L, history.resolveActivation(1, 0).activationId());
        }
    }

    @Test
    public void regeneratedChunkOfTheContinuedLandSurvivesAReload() throws Exception {
        Fixture fixture = new Fixture("regenerated-continued");
        fixture.generate(new int[][]{{0, 0}, {1, 0}});
        fixture.write("loot/new.json", "{}");
        fixture.update(NO_CAPTURE);
        fixture.history.replaceRecords(0, 0, new RegenerationJournal.Records(2, null, null));

        GenerationHistory reopened = GenerationHistory.open(fixture.world);
        assertEquals(2L, reopened.resolveActivation(0, 0).activationId());
        assertEquals(1L, reopened.resolveActivation(1, 0).activationId());
    }

    @Test
    public void restartWithAnotherGeneratorIsAChangeOfTheLand() throws Exception {
        Path world = temporaryFolder.newFolder("other-generator-world").toPath();
        Path pack = createPack("other-generator-pack", "alpha");
        initializeRawHistory(world, pack, 1, 1);
        Files.createDirectories(pack.resolve("loot"));
        Files.writeString(pack.resolve("loot/new.json"), "{}");
        writeRegion(Files.createDirectories(world.resolve("region")).resolve("r.0.0.mca"), new int[][]{{0, 0}});
        GenerationHistory history = GenerationHistory.open(world);
        assertFalse(history.usesCurrentGenerator());
        stage(history, pack);
        history.promotePending(signaturesForChunks(new int[][]{{0, 0}}));

        assertTrue(history.boundary(2L).isHistoricalChunk(0, 0));
    }

    @Test
    public void registryKeysOnlyLootOrMobsNameDoNotChangeTheLand() throws Exception {
        Map<PhysicalResourceKey, String> added = Map.of(
                new PhysicalResourceKey(GenerationRegistryContractFactory.BLOCK_REGISTRY, "minecraft:bedrock"), "a".repeat(64),
                new PhysicalResourceKey(GenerationRegistryContractFactory.ENTITY_TYPE_REGISTRY, "minecraft:cow"), "b".repeat(64));
        GenerationRegistryContract contract = GenerationRegistryContract.fromDefinitions(added).withAbsentKeys(Set.of("othermod:gem"));

        Fixture loot = new Fixture("registry-loot");
        loot.generate(new int[][]{{0, 0}});
        loot.write("loot/new.json", "[\"bedrock\",\"othermod:gem\"]");
        loot.write("entities/new.json", "[\"minecraft:cow\"]");
        loot.registry = contract;
        loot.update(NO_CAPTURE);
        assertEquals(0, loot.history.boundary(2L).historicalChunkCount());

        Fixture land = new Fixture("registry-land");
        land.write("biomes/plains.json", "[\"othermod:gem\"]");
        land.create();
        land.generate(new int[][]{{0, 0}});
        land.write("loot/new.json", "[\"othermod:gem\"]");
        land.registry = GenerationRegistryContract.empty().withAbsentKeys(Set.of("othermod:gem"));
        land.update(signatures(new int[][]{{0, 0}}));
        assertTrue(land.history.boundary(2L).isHistoricalChunk(0, 0));
    }

    @Test
    public void upperTerrainOfTheSamePackDoesNotCountLoot() throws Exception {
        Fixture fixture = new Fixture("upper-terrain");
        fixture.upper = true;
        fixture.create();
        fixture.generate(new int[][]{{0, 0}});
        fixture.write("loot/new.json", "{}");
        fixture.update(NO_CAPTURE);

        assertEquals(0, fixture.history.boundary(2L).historicalChunkCount());
    }

    private static GenerationHistory.BoundarySignatureCapture signatures(int[][] chunks) {
        return boundary -> {
            for (int[] chunk : chunks) {
                assertTrue(boundary.isHistoricalChunk(chunk[0], chunk[1]));
            }
            return GenerationHistorySupport::signature;
        };
    }

    private final class Fixture {
        private final String name;
        private final Path pack;
        private Path world;
        private GenerationHistory history;
        private GenerationRegistryContract registry = GenerationRegistryContract.empty();
        private boolean upper;
        private int width = 256;
        private int worlds;

        private Fixture(String name) throws IOException {
            this.name = name;
            pack = createPack(name + "-pack", "{}");
            create();
        }

        private void create() throws IOException {
            world = temporaryFolder.newFolder(name + "-world-" + worlds++).toPath();
            history = GenerationHistory.create(world, pack, fingerprint(pack), 42L, dimension(), registry);
        }

        private GenerationEpoch.DimensionContract dimension() throws IOException {
            return upper ? upperContract(fingerprint(pack)) : contract();
        }

        private void generate(int[][] chunks) throws IOException {
            writeRegion(Files.createDirectories(world.resolve("region")).resolve("r.0.0.mca"), chunks);
        }

        private void write(String file, String content) throws IOException {
            Path target = pack.resolve(file);
            Files.createDirectories(target.getParent());
            Files.writeString(target, content);
        }

        private void update(GenerationHistory.BoundarySignatureCapture capture) throws IOException {
            history.stageUpdate(pack, fingerprint(pack), dimension(), registry, width);
            history.promotePending(capture);
        }
    }
}
