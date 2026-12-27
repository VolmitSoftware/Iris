package art.arcane.iris.probe;

import art.arcane.iris.generation.hydrology.plan.HydrologyPlanCache;
import art.arcane.iris.generation.runtime.GenerationMeter;
import art.arcane.iris.generation.runtime.GenerationMeter.Chunk;
import art.arcane.iris.generation.runtime.GenerationMeter.Cost;
import art.arcane.iris.generation.runtime.GenerationMeter.Part;
import art.arcane.iris.generation.runtime.GenerationMeter.Plan;
import art.arcane.iris.generation.runtime.GenerationMeter.Stage;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class SpeedRoundTest {
    private static final SpeedSite SITE = new SpeedSite(0, 0, 2);
    private static final double EXACT = 1.0E-9;

    private final Map<Chunk, long[]> chunks = new HashMap<>();
    private final Map<Part, Cost> parts = new HashMap<>();
    private final Map<Plan, Integer> plans = new HashMap<>();

    private void spend(Chunk chunk, Stage stage, long nanos) {
        long[] stages = chunks.computeIfAbsent(chunk, ignored -> {
            long[] none = new long[Stage.values().length];
            Arrays.fill(none, -1L);
            return none;
        });
        stages[stage.ordinal()] = nanos;
    }

    private void spend(int distance, Stage stage, long nanos) {
        for (Chunk chunk : SITE.chunks(distance)) {
            spend(chunk, stage, nanos);
        }
    }

    private SpeedRound round(SpeedSite... sites) {
        return new SpeedRound(new GenerationMeter.Reading(chunks, parts, plans), List.of(sites), null);
    }

    @Test
    public void aLayerCountsAsFarOutAsItRanEverywhere() {
        spend(0, Stage.CAVES, 100L);
        spend(1, Stage.CAVES, 20L);
        spend(new Chunk(3, 3), Stage.CAVES, 9_000L);

        assertEquals((4 * 100.0 + 12 * 20.0) / 16.0, round(SITE).nanos(Stage.CAVES), EXACT);
        assertEquals(16, round(SITE).sampled().size());
    }

    @Test
    public void groundThatNeighboursOnlyLookedAtDoesNotCount() {
        spend(0, Stage.HEIGHT, 100L);
        spend(1, Stage.HEIGHT, 1L);

        assertEquals(100.0, round(SITE).nanos(Stage.HEIGHT), EXACT);
    }

    @Test
    public void lookingAtTheLandAroundASiteDoesNotCount() {
        spend(0, Stage.OTHER, 700L);
        spend(new Chunk(1, 1), Stage.OTHER, 3L);

        assertEquals(3.0, round(SITE).nanos(Stage.OTHER), EXACT);
    }

    @Test
    public void aStructurePlanCountsForAllItMayReach() {
        for (Stage stage : new Stage[]{Stage.STRUCTURE_PLANS, Stage.STRUCTURE_PIECES}) {
            spend(new Chunk(4, 0), stage, 810L);
            plans.put(new Plan(stage, new Chunk(4, 0)), 4);
            spend(new Chunk(90, 0), stage, 5_000L);
            plans.put(new Plan(stage, new Chunk(90, 0)), 4);

            assertEquals(810.0 / 100.0, round(SITE).nanos(stage), EXACT);
            assertEquals(810.0 / 100.0 / 2.0, round(SITE, new SpeedSite(500, 0, 2)).nanos(stage), EXACT);
        }
    }

    @Test
    public void aStructureMayReachFartherWithItsPlanThanWithItsPieces() {
        Chunk start = new Chunk(4, 0);
        spend(start, Stage.STRUCTURE_PLANS, 810L);
        plans.put(new Plan(Stage.STRUCTURE_PLANS, start), 4);
        spend(start, Stage.STRUCTURE_PIECES, 70L);
        plans.put(new Plan(Stage.STRUCTURE_PIECES, start), 1);

        assertEquals(810.0 / 100.0, round(SITE).nanos(Stage.STRUCTURE_PLANS), EXACT);
        assertEquals("too far away for its pieces", 0.0, round(SITE).nanos(Stage.STRUCTURE_PIECES), EXACT);
    }

    @Test
    public void waterPlansAreSharedByAllTheChunksOfTheirArea() {
        parts.put(new Part(Stage.WATER_PLANS, HydrologyPlanCache.REGION), new Cost(3L * 65_536L * 7L, 3L));
        parts.put(new Part(Stage.WATER_PLANS, HydrologyPlanCache.WINDOW), new Cost(2L * 1_024L * 5L, 2L));

        SpeedRound planned = round(SITE);
        SpeedRound next = new SpeedRound(new GenerationMeter.Reading(chunks, Map.of(), plans), List.of(SITE), planned);

        assertEquals(12.0, planned.nanos(Stage.WATER_PLANS), EXACT);
        assertEquals(12.0, next.nanos(Stage.WATER_PLANS), EXACT);
        assertEquals(12.0, next.nanos(), EXACT);
    }

    @Test
    public void loadingThePackIsNotTheCostOfAChunk() {
        spend(0, Stage.LAYERS, 5L);
        parts.put(new Part(Stage.LOADING, ""), new Cost(800L, 4L));

        assertEquals(5.0, round(SITE).nanos(), EXACT);
        assertEquals(800.0, round(SITE).loadingNanos(), EXACT);
    }

    @Test
    public void aBiomeCostsWhatItsChunksCost() {
        for (Chunk chunk : SITE.chunks(0)) {
            spend(chunk, Stage.CAVES, chunk.x() == 0 ? 400L : 40L);
            spend(chunk, Stage.LAYERS, chunk.x() == 0 ? 30L : 10L);
            spend(chunk, Stage.STRUCTURES, 77_777L);
        }
        spend(1, Stage.CAVES, 40L);

        Map<String, SpeedRound.Place> places = round(SITE).places(chunk -> chunk.x() == 0 && chunk.z() >= 0 && chunk.z() < 2
                ? Map.of("ice", 1.0) : Map.of("plains", 1.0));

        assertEquals(430.0, places.get("ice").nanos(), EXACT);
        assertEquals(50.0, places.get("plains").nanos(), EXACT);
        assertEquals(2.0, places.get("ice").chunks(), EXACT);
        assertEquals(14.0, places.get("plains").chunks(), EXACT);
    }

    @Test
    public void aChunkOfTwoBiomesCountsForBothByTheirShare() {
        spend(0, Stage.CAVES, 100L);
        spend(new Chunk(0, 0), Stage.CAVES, 300L);

        Map<String, SpeedRound.Place> places = round(SITE).places(chunk -> chunk.equals(new Chunk(0, 0))
                ? Map.of("ice", 0.5, "plains", 0.5) : Map.of("plains", 1.0));

        assertEquals(300.0, places.get("ice").nanos(), EXACT);
        assertEquals((150.0 + 300.0) / 3.5, places.get("plains").nanos(), EXACT);
    }

    @Test
    public void theReportJoinsTheKindsOfWorkThatPeopleKnowAsOneStage() {
        spend(0, Stage.CAVES, 2_000_000L);
        spend(0, Stage.CAVE_WALLS, 1_000_000L);
        parts.put(new Part(Stage.LOADING, ""), new Cost(5_000_000L, 1L));

        SpeedReport report = SpeedReport.of("overworld", List.of(round(SITE), round(SITE)),
                chunk -> Map.of("plains", 1.0), chunk -> Map.of("temperate", 1.0));

        SpeedReport.Line caves = report.stages().stream().filter(line -> line.name().equals(Stage.CAVES.title())).findFirst().orElseThrow();
        assertEquals(List.of(3.0, 3.0), caves.millis());
        assertEquals(List.of(3.0, 3.0), report.total());
        assertEquals(List.of(5.0, 5.0), report.loading());
        assertTrue(report.stages().stream().noneMatch(line -> line.name().equals(Stage.LOADING.title())));
        assertTrue("Four chunks say too little about a biome", report.biomes().isEmpty());
    }

    @Test
    public void anObjectCostsItsPartOfTheStageInEveryChunk() {
        spend(0, Stage.OBJECTS, 6_000_000L);
        parts.put(new Part(Stage.OBJECTS, "trees/oak"), new Cost(9_000_000L, 3L));
        parts.put(new Part(Stage.OBJECTS, "trees/elm"), new Cost(3_000_000L, 1L));

        SpeedReport report = SpeedReport.of("overworld", List.of(round(SITE), round(SITE)), chunk -> Map.of(), chunk -> Map.of());

        assertEquals(List.of(new SpeedReport.Thing("trees/elm", 1L, List.of(0.75, 0.75), List.of(3.0, 3.0)),
                new SpeedReport.Thing("trees/oak", 3L, List.of(2.25, 2.25), List.of(3.0, 3.0))), report.objects());
    }

    @Test
    public void planningAStructureAndItsPiecesBelongsToItsCost() {
        Chunk start = new Chunk(0, 0);
        spend(0, Stage.STRUCTURES, 100L);
        parts.put(new Part(Stage.STRUCTURES, "tower"), new Cost(400L, 4L));
        spend(start, Stage.STRUCTURE_PLANS, 900L);
        plans.put(new Plan(Stage.STRUCTURE_PLANS, start), 0);
        parts.put(new Part(Stage.STRUCTURE_PLANS, "tower"), new Cost(450L, 1L));
        spend(start, Stage.STRUCTURE_PIECES, 1_800L);
        plans.put(new Plan(Stage.STRUCTURE_PIECES, start), 1);
        parts.put(new Part(Stage.STRUCTURE_PIECES, "tower"), new Cost(1_800L, 1L));

        SpeedReport.Thing tower = SpeedReport.of("overworld", List.of(round(SITE)), chunk -> Map.of(), chunk -> Map.of()).structures().getFirst();

        assertEquals((100.0 + 450.0 / 4.0 + 1_800.0 / 16.0) / 1.0E6, tower.millis().getFirst(), EXACT);
        assertEquals((100.0 + 450.0 + 1_800.0) / 1.0E6, tower.each().getFirst(), EXACT);
        assertEquals(1L, tower.count());
    }
}
