package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.volmlib.util.collection.KList;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ObjectSeparationTest {
    private static final long SEED = 1337L;
    private static final int SEPARATION_BLOCKS = 40;
    private static final int GRID_HALF_WIDTH_CHUNKS = 24;

    @Test
    public void keptObjectsStayApartAcrossBiomeBorders() {
        IrisObjectPlacement westBiome = separated(1, SEPARATION_BLOCKS, "tree");
        IrisObjectPlacement eastBiome = separated(1, SEPARATION_BLOCKS, "tree");
        ObjectSeparation separation = separation(
                (chunkX, chunkZ) -> List.of(chunkX < 0 ? westBiome : eastBiome));

        List<ObjectSeparation.Candidate> kept = keptOnGrid(separation, (chunkX, chunkZ) -> chunkX < 0 ? westBiome : eastBiome);

        assertTrue(kept.size() > 10);
        for (int first = 0; first < kept.size(); first++) {
            for (int second = first + 1; second < kept.size(); second++) {
                assertFalse(kept.get(first).isCloserThan(kept.get(second), SEPARATION_BLOCKS));
            }
        }
    }

    @Test
    public void keptObjectsDoNotDependOnQueryOrder() {
        IrisObjectPlacement placement = separated(1, SEPARATION_BLOCKS, "tree");
        ObjectSeparation separation = separation((chunkX, chunkZ) -> List.of(placement));

        List<ObjectSeparation.Candidate> forward = keptOnGrid(separation, (chunkX, chunkZ) -> placement);
        List<Long> reversedRanks = new ArrayList<>();
        for (int chunkX = GRID_HALF_WIDTH_CHUNKS; chunkX >= -GRID_HALF_WIDTH_CHUNKS; chunkX--) {
            for (int chunkZ = GRID_HALF_WIDTH_CHUNKS; chunkZ >= -GRID_HALF_WIDTH_CHUNKS; chunkZ--) {
                separation.keptCandidate(chunkX, chunkZ, placement).ifPresent(candidate -> reversedRanks.add(candidate.rank()));
            }
        }

        List<Long> forwardRanks = forward.stream().map(ObjectSeparation.Candidate::rank).sorted().toList();
        assertEquals(forwardRanks, reversedRanks.stream().sorted().toList());
    }

    @Test
    public void placementsWithOtherObjectsDoNotKeepEachOtherApart() {
        IrisObjectPlacement trees = separated(1, SEPARATION_BLOCKS, "tree");
        IrisObjectPlacement rocks = separated(1, SEPARATION_BLOCKS, "rock");
        ObjectSeparation treesOnly = separation((chunkX, chunkZ) -> List.of(trees));
        ObjectSeparation both = separation((chunkX, chunkZ) -> List.of(trees, rocks));

        assertEquals(
                keptOnGrid(treesOnly, (chunkX, chunkZ) -> trees).size(),
                keptOnGrid(both, (chunkX, chunkZ) -> trees).size());
    }

    @Test
    public void zeroChanceKeepsNothing() {
        IrisObjectPlacement placement = separated(0, SEPARATION_BLOCKS, "tree");
        ObjectSeparation separation = separation((chunkX, chunkZ) -> List.of(placement));

        assertTrue(keptOnGrid(separation, (chunkX, chunkZ) -> placement).isEmpty());
    }

    @Test
    public void wideSeparationThinsObjectsOut() {
        IrisObjectPlacement narrow = separated(1, 8, "tree");
        IrisObjectPlacement wide = separated(1, 96, "tree");

        int narrowCount = keptOnGrid(separation((chunkX, chunkZ) -> List.of(narrow)), (chunkX, chunkZ) -> narrow).size();
        int wideCount = keptOnGrid(separation((chunkX, chunkZ) -> List.of(wide)), (chunkX, chunkZ) -> wide).size();

        assertTrue(narrowCount > wideCount * 2);
    }

    @Test
    public void placementsStayUnchangedByDefault() {
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setChance(0.35);

        assertFalse(placement.isSeparated());
        assertEquals(0.35, separation((chunkX, chunkZ) -> List.of()).chanceAt(placement, 12, -40), 0D);
    }

    @Test
    public void chanceStyleScalesChanceWithoutRaisingIt() {
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setChance(0.5);
        placement.setChanceStyle(new IrisGeneratorStyle(NoiseStyle.STATIC));
        ObjectSeparation separation = separation((chunkX, chunkZ) -> List.of());

        Optional<Double> lowest = Optional.empty();
        Optional<Double> highest = Optional.empty();
        for (int x = 0; x < 200; x += 7) {
            double chance = separation.chanceAt(placement, x, x * 3);
            assertTrue(chance >= 0D && chance <= 0.5);
            lowest = Optional.of(Math.min(chance, lowest.orElse(chance)));
            highest = Optional.of(Math.max(chance, highest.orElse(chance)));
        }
        assertTrue(highest.get() - lowest.get() > 0.1);
    }

    @Test
    public void mixedRadiiRespectTheLargerDistanceAcrossTheBorder() {
        IrisObjectPlacement west = separated(1, 40, "tree");
        IrisObjectPlacement east = separated(1, 8, "tree");
        PlacementAt rules = (x, z) -> x < 0 ? west : east;
        List<ObjectSeparation.Candidate> kept = keptOnGrid(separation((x, z) -> List.of(rules.at(x, z))), rules);
        assertTrue(kept.stream().anyMatch(c -> c.x() < 0));
        assertTrue(kept.stream().anyMatch(c -> c.x() >= 0));
        for (ObjectSeparation.Candidate a : kept) {
            for (ObjectSeparation.Candidate b : kept) {
                if (a != b) {
                    assertFalse(a.isCloserThan(b, a.x() < 0 || b.x() < 0 ? 40 : 8));
                }
            }
        }
    }

    @Test
    public void duplicateBiomeAndRegionRulesShareOnePassingOrigin() {
        IrisObjectPlacement biome = separated(1, 40, "tree");
        IrisObjectPlacement region = separated(1, 40, "tree");
        ObjectSeparation both = separation((x, z) -> List.of(biome, region));
        int count = keptOnGrid(both, (x, z) -> biome).size();
        assertTrue(count > 0);
        assertTrue(keptOnGrid(both, (x, z) -> region).isEmpty());
        biome.setChance(0);
        assertEquals(count, keptOnGrid(both, (x, z) -> region).size());
        biome.setChance(1);
        biome.setSeparation(8);
        assertTrue(keptOnGrid(both, (x, z) -> biome).isEmpty());
        assertEquals(count, keptOnGrid(both, (x, z) -> region).size());
    }

    @Test
    public void oversizedSeparationNeverScansAnUnboundedArea() {
        IrisObjectPlacement rule = separated(1, Integer.MAX_VALUE, "tree");
        int[] probes = {0};
        ObjectSeparation planner = separation((x, z) -> {
            probes[0]++;
            return x == -6 && z == 3 ? List.of(rule) : List.of();
        });
        assertTrue(planner.roll(-6, 3, rule, 0).isEmpty());
        assertEquals(0, probes[0]);
        rule.setSeparation(IrisObjectPlacement.MAX_SEPARATION);
        rule.setDensity(500);
        assertEquals(1, planner.roll(-6, 3, rule, 0).orElseThrow().count());
        assertTrue(probes[0] <= 17 * 17);
    }

    @Test
    public void styledDensityPredictionsSurviveTerrainRandomDraws() {
        IrisObjectPlacement rule = separated(1, 0, "tree", "rock");
        rule.setChanceStyle(new IrisGeneratorStyle(NoiseStyle.STATIC));
        rule.setDensity(5);
        ObjectSeparation planner = separation((x, z) -> List.of(rule));
        int hits = 0;
        for (int x = -40; x < 40; x++) {
            var generation = planner.roll(x, 4, rule, 0);
            var prediction = planner.roll(x, 4, rule, 0);
            assertEquals(generation.isPresent(), prediction.isPresent());
            if (generation.isEmpty()) {
                continue;
            }
            hits++;
            assertEquals(5, generation.get().count());
            for (int i = 0; i < 5; i++) {
                var placed = generation.get().next();
                var guessed = prediction.get().next();
                assertEquals(placed.x(), guessed.x());
                assertEquals(placed.z(), guessed.z());
                assertEquals(placed.rng().nextLong(), guessed.rng().nextLong());
                placed.rng().nextLong();
            }
        }
        assertTrue(hits > 0 && hits < 80);
    }

    private static List<ObjectSeparation.Candidate> keptOnGrid(ObjectSeparation separation, PlacementAt placementAt) {
        List<ObjectSeparation.Candidate> kept = new ArrayList<>();
        for (int chunkX = -GRID_HALF_WIDTH_CHUNKS; chunkX <= GRID_HALF_WIDTH_CHUNKS; chunkX++) {
            for (int chunkZ = -GRID_HALF_WIDTH_CHUNKS; chunkZ <= GRID_HALF_WIDTH_CHUNKS; chunkZ++) {
                separation.keptCandidate(chunkX, chunkZ, placementAt.at(chunkX, chunkZ)).ifPresent(kept::add);
            }
        }
        return kept;
    }

    private static ObjectSeparation separation(ObjectSeparation.ChunkPlacements chunkPlacements) {
        return new ObjectSeparation(SEED, PackRuntime.standalone(null), chunkPlacements);
    }

    private static IrisObjectPlacement separated(double chance, int separationBlocks, String... objects) {
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setPlace(new KList<>(objects));
        placement.setChance(chance);
        placement.setSeparation(separationBlocks);
        return placement;
    }

    @FunctionalInterface
    private interface PlacementAt {
        IrisObjectPlacement at(int chunkX, int chunkZ);
    }
}
