package art.arcane.iris.world.history;

import art.arcane.iris.generation.terrain.InferredType;

import org.junit.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class GenerationStudioRecoveryTest extends GenerationHistorySupport {
    @Test
    public void interruptedRewriteUsesTheReceiptActuallySavedWithTerrain() throws Exception {
        for (boolean terrainSaved : List.of(false, true)) {
            Path world = temporaryFolder.newFolder("journal-" + terrainSaved).toPath();
            GenerationHistory history = createHistory(world, createPack("original-" + terrainSaved, "alpha"));
            int[][] chunks = {{3, 4}};
            Path region = Files.createDirectories(world.resolve("region")).resolve("r.0.0.mca");
            writeRegion(region, chunks);
            claimSemantics(history, 3, 4, 1);
            history.savedBiomes().claimAndPersist(savedBiomes(3, 4, 1));
            stage(history, createPack("replacement-" + terrainSaved, "beta"));
            promoteLive(history);
            var before = RegenerationJournal.Records.read(history, 3, 4);
            var after = new RegenerationJournal.Records(2,
                    ChunkGenerationSemantics.builder(3, 4, 2).addObject("replacement").seal().build(),
                    savedBiomes(3, 4, 2));
            byte[] receipt = new byte[16];
            RegenerationJournal.prepare(history, new RegenerationJournal.Entry(3, 4, before, after,
                    new byte[4], new byte[4], receipt));
            if (terrainSaved) {
                SavedTerrainTestRegion.write(region, chunks, "minecraft:full", receipt);
            } else {
                history.replaceRecords(3, 4, after);
            }
            // Simulate the old process exiting, leaving its unfinished journal in place.
            history.sync();
            for (int replay = 0; replay < 2; replay++) {
                GenerationHistory recovered = GenerationHistory.open(world);
                long expected = terrainSaved ? 2 : 1;
                assertEquals(expected, recovered.resolveActivation(3, 4).activationId());
                assertEquals(expected, recovered.semantics(3, 4).orElseThrow().activationId());
                assertEquals(expected, recovered.savedBiomes().get(3, 4).orElseThrow().activationId());
                assertEquals(!terrainSaved, recovered.transitionPlan(2).isHistoricalChunk(3, 4));
                recovered.sync();
            }
        }
    }

    @Test
    public void livePromotionWaitsForARegenerationCheckpoint() throws Exception {
        Path world = temporaryFolder.newFolder("journal-promotion").toPath();
        GenerationHistory history = createHistory(world, createPack("journal-original", "alpha"));
        var records = RegenerationJournal.Records.read(history, 3, 4);
        Path pending = RegenerationJournal.prepare(history, new RegenerationJournal.Entry(3, 4, records, records,
                new byte[4], new byte[4], new byte[16]));
        stage(history, createPack("journal-next", "beta"));
        var failure = assertThrows(IOException.class, () -> promoteLive(history));
        assertTrue(failure.getMessage().contains(pending.getFileName().toString()));
        assertEquals(1L, history.activeActivation().activationId());
        Files.delete(pending);
        promoteLive(history);
        assertEquals(2L, history.activeActivation().activationId());
    }

    @Test
    public void regenForgetsEarlierRecordsSoTheNextPromotionStaysConsistent() throws Exception {
        Path world = temporaryFolder.newFolder("regen-release-world").toPath();
        GenerationHistory history = createHistory(world, createPack("regen-release-a", "alpha"));
        int[][] chunks = {{3, 4}, {5, 4}};
        writeRegion(Files.createDirectories(world.resolve("region")).resolve("r.0.0.mca"), chunks);
        claimSemantics(history, 3, 4, 1L);
        claimSemantics(history, 5, 4, 1L);
        assertTrue(history.savedBiomes().claimAndPersist(savedBiomes(3, 4, 1L)));
        stage(history, createPack("regen-release-b", "beta"));
        promoteLive(history);

        history.replaceRecords(3, 4, new RegenerationJournal.Records(2L, null, savedBiomes(3, 4, 2L)));
        assertEquals(2L, history.resolveActivation(3, 4).activationId());
        assertTrue(history.semantics(3, 4).isEmpty());
        assertEquals(2L, history.savedBiomes().get(3, 4).orElseThrow().activationId());
        assertEquals(1L, history.semantics(5, 4).orElseThrow().activationId());
        claimSemantics(history, 3, 4, 2L);
        stage(history, createPack("regen-release-c", "gamma"));
        promoteLive(history);

        assertEquals(3L, history.activeActivation().activationId());
        GenerationHistory reopened = GenerationHistory.open(world);
        assertEquals(2L, reopened.semantics(3, 4).orElseThrow().activationId());
        assertEquals(2L, reopened.resolveActivation(3, 4).activationId());
    }

    @Test
    public void sameActivationReplacementCanBeReplayed() throws Exception {
        Path world = temporaryFolder.newFolder("regen-heal-world").toPath();
        GenerationHistory history = createHistory(world, createPack("regen-heal-a", "alpha"));
        int[][] chunks = {{3, 4}};
        writeRegion(Files.createDirectories(world.resolve("region")).resolve("r.0.0.mca"), chunks);
        claimSemantics(history, 3, 4, 1L);
        stage(history, createPack("regen-heal-b", "beta"));
        promoteLive(history);
        history.replaceRecords(3, 4, new RegenerationJournal.Records(2L, null, null));
        claimSemantics(history, 3, 4, 2L);
        var update = RegenerationJournal.Records.read(history, 3, 4);
        history.replaceRecords(3, 4, update);
        history.replaceRecords(3, 4, update);
        assertEquals(2L, history.semantics(3, 4).orElseThrow().activationId());
    }

    @Test
    public void newerStudioUpdateReplacesAPendingActivationThatNeverPromoted() throws Exception {
        Path world = temporaryFolder.newFolder("stale-pending-world").toPath();
        GenerationHistory history = createHistory(world, createPack("stale-pending-a", "alpha"));
        Path failedPack = createPack("stale-pending-b", "beta");
        Path nextPack = createPack("stale-pending-c", "gamma");
        String failedEpoch = stage(history, failedPack).epochId();

        assertThrows(IllegalStateException.class, () -> stage(history, nextPack));
        GenerationActivation replaced = stageReplacing(history, nextPack);

        assertEquals(2L, replaced.activationId());
        assertFalse(replaced.epochId().equals(failedEpoch));
        assertTrue(history.manifest().epochs().stream().noneMatch(epoch -> epoch.epochId().equals(failedEpoch)));
        history.promotePending(List.of());
        assertEquals(replaced.epochId(), GenerationHistory.open(world).activeActivation().epochId());
    }

    @Test
    public void replacedPendingActivationPublishesItsOwnBoundary() throws Exception {
        Path world = temporaryFolder.newFolder("stale-boundary-world").toPath();
        GenerationHistory history = createHistory(world, createPack("stale-boundary-a", "alpha"));
        Path region = Files.createDirectories(world.resolve("region")).resolve("r.0.0.mca");
        writeRegion(region, new int[][]{{3, 4}});
        stage(history, createPack("stale-boundary-b", "beta"));
        assertThrows(IOException.class, () -> history.promotePending(boundary -> {
            throw new IOException("signature capture failed");
        }));
        assertTrue(history.pendingActivation().isPresent());
        int[][] grown = {{3, 4}, {5, 4}};
        writeRegion(region, grown);

        stageReplacing(history, createPack("stale-boundary-c", "gamma"));
        history.promotePending(signaturesForChunks(grown));

        assertEquals(2L, history.activeActivation().activationId());
        assertTrue(history.transitionPlan(2L).isHistoricalChunk(5, 4));
    }

    @Test
    public void revertingToTheActivePackDropsTheStalePendingActivation() throws Exception {
        Path world = temporaryFolder.newFolder("stale-revert-world").toPath();
        Path activePack = createPack("stale-revert-a", "alpha");
        GenerationHistory history = createHistory(world, activePack);
        stage(history, createPack("stale-revert-b", "beta"));

        GenerationActivation staged = stageReplacing(history, activePack);

        assertEquals(history.activeActivation(), staged);
        assertTrue(history.pendingActivation().isEmpty());
        assertEquals(1, history.manifest().activations().size());
    }

    @Test
    public void studioConsumesTheCheckedDirectoryAndPreservesOlderFiles() throws Exception {
        Path world = temporaryFolder.newFolder("studio-move").toPath();
        Path pack = createPack("studio-rename", "plains");
        GenerationHistory history = createHistory(world, pack);
        Path previous = history.activePackRoot().resolve("dimensions/main.json");
        Path authoring = pack.resolve("dimensions/main.json");
        var time = Files.getLastModifiedTime(authoring);
        Files.writeString(authoring, "desert");
        Files.setLastModifiedTime(authoring, time);
        Path snapshot = Files.createTempDirectory(history.paths().generationRoot(), ".studio-").resolve("pack");
        GenerationPackRepository.copyPackTree(pack, snapshot);
        String checked = fingerprint(snapshot);
        Object identity = Files.readAttributes(snapshot, java.nio.file.attribute.BasicFileAttributes.class).fileKey();
        history.stageStudioSnapshot(snapshot, checked, contract(), GenerationRegistryContract.empty(), 32);
        assertFalse(Files.exists(snapshot));
        assertEquals("plains", Files.readString(previous));
        assertEquals(1, GenerationHistory.open(world).activeActivation().activationId());
        promoteLive(history);
        Path published = GenerationHistory.open(world).activePackRoot();
        assertEquals(identity, Files.readAttributes(published, java.nio.file.attribute.BasicFileAttributes.class).fileKey());
        Files.writeString(authoring, "forest");
        assertEquals("desert", Files.readString(published.resolve("dimensions/main.json")));
        assertEquals("plains", Files.readString(previous));
    }

    @Test
    public void studioRejectsAnAlteredSnapshotAndNeverMovesAnAuthoringFolder() throws Exception {
        Path world = temporaryFolder.newFolder("reject-snapshot").toPath();
        Path pack = createPack("authoring-pack", "plains");
        GenerationHistory history = createHistory(world, pack);
        Path staged = Files.createTempDirectory(history.paths().generationRoot(), ".studio-").resolve("pack");
        GenerationPackRepository.copyPackTree(pack, staged);
        Files.writeString(staged.resolve("dimensions/main.json"), "desert");
        String checked = fingerprint(staged);
        Files.writeString(staged.resolve("dimensions/main.json"), "forest");
        assertThrows(IOException.class, () -> history.stageStudioSnapshot(staged, checked, contract(),
                GenerationRegistryContract.empty(), 32));
        Files.writeString(pack.resolve("dimensions/main.json"), "desert");
        assertThrows(IOException.class, () -> history.stageStudioSnapshot(pack, checked, contract(),
                GenerationRegistryContract.empty(), 32));
        assertTrue(Files.isDirectory(pack));
        assertTrue(history.pendingActivation().isEmpty());
        assertEquals(1, GenerationHistory.open(world).activeActivation().activationId());
    }

    private static void promoteLive(GenerationHistory history) throws IOException {
        try (GenerationHistory.LiveCutover cutover = history.beginLiveCutover()) {
            cutover.promote(boundary -> (blockX, blockZ) -> signature(blockX, blockZ));
        }
    }

    private static GenerationActivation stageReplacing(GenerationHistory history, Path pack) throws IOException {
        return history.stageUpdateReplacingStalePending(
                pack,
                fingerprint(pack),
                contract(),
                GenerationRegistryContract.empty(),
                256
        );
    }

    private static void claimSemantics(GenerationHistory history, int chunkX, int chunkZ, long activationId)
            throws IOException {
        try (GenerationHistory.GenerationStage stage = history.openStage(chunkX, chunkZ)) {
            assertTrue(history.claimGeneratedSemantics(stage,
                    ChunkGenerationSemantics.builder(chunkX, chunkZ, activationId).addObject("object").seal().build()));
        }
    }

    private static SavedBiomeChunk savedBiomes(int chunkX, int chunkZ, long activationId) {
        SavedBiomeChunk.Cell cell = new SavedBiomeChunk.Cell(activationId, "biome/main", "region/main", InferredType.LAND);
        SavedBiomeChunk.Column column = new SavedBiomeChunk.Column(cell, cell,
                List.of(new SavedBiomeChunk.Span(-64, 320, cell)));
        SavedBiomeChunk.Builder builder = SavedBiomeChunk.builder(
                new SavedBiomeChunk.Header(chunkX, chunkZ, activationId, -64, 384));
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                builder.column(x, z, column);
            }
        }
        return builder.build();
    }
}
