package art.arcane.iris.studio.jigsaw;

import org.junit.Test;

import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class JigsawStudioBayPopulationTest {
    private static final long FIRST_CHUNK = 11L;
    private static final long SECOND_CHUNK = 12L;
    private static final long FOREIGN_CHUNK = 99L;

    @Test
    public void authoredBayReadinessRequiresEveryChunkToPopulateAndHydrate() {
        JigsawStudioBayPopulation population = new JigsawStudioBayPopulation(
                Set.of(FIRST_CHUNK, SECOND_CHUNK), "");

        assertFalse(population.readiness().ready());
        assertTrue(population.markGenerated(FIRST_CHUNK));
        assertTrue(population.needsApplication(FIRST_CHUNK));
        population.markApplied(FIRST_CHUNK);
        assertTrue(population.needsVerification(FIRST_CHUNK));
        population.markHydrated(FIRST_CHUNK);
        assertFalse(population.readiness().ready());

        assertTrue(population.markGenerated(SECOND_CHUNK));
        population.markApplied(SECOND_CHUNK);
        population.markHydrated(SECOND_CHUNK);

        JigsawStudioBayReadiness readiness = population.readiness();
        assertTrue(readiness.ready());
        assertEquals(2, readiness.requiredChunks());
        assertEquals(2, readiness.generatedChunks());
        assertEquals(2, readiness.hydratedChunks());
    }

    @Test
    public void hydrationFailurePermanentlyBlocksSaveReadiness() {
        JigsawStudioBayPopulation population = new JigsawStudioBayPopulation(
                Set.of(27L), "");
        population.markGenerated(27L);
        population.markApplied(27L);
        population.markHydrated(27L);

        assertTrue(population.readiness().ready());
        assertTrue(population.fail("tile NBT was not preserved"));
        assertFalse(population.readiness().ready());
        assertEquals("tile NBT was not preserved", population.readiness().failure());
        assertFalse(population.fail("replacement failure"));
    }

    @Test
    public void chunksOutsideTheBayAreIgnored() {
        JigsawStudioBayPopulation population = new JigsawStudioBayPopulation(Set.of(FIRST_CHUNK), null);

        assertFalse(population.markGenerated(FOREIGN_CHUNK));
        population.markApplied(FOREIGN_CHUNK);
        population.markHydrated(FOREIGN_CHUNK);

        assertFalse(population.needsApplication(FOREIGN_CHUNK));
        assertFalse(population.needsVerification(FOREIGN_CHUNK));
        assertEquals(new JigsawStudioBayReadiness(false, "", 1, 0, 0), population.readiness());
    }

    @Test
    public void aHydratedChunkThatGeneratesAgainNeedsNoNewWork() {
        JigsawStudioBayPopulation population = new JigsawStudioBayPopulation(Set.of(FIRST_CHUNK), "");
        population.markGenerated(FIRST_CHUNK);
        population.markApplied(FIRST_CHUNK);
        population.markHydrated(FIRST_CHUNK);

        assertFalse(population.markGenerated(FIRST_CHUNK));
        assertFalse(population.needsApplication(FIRST_CHUNK));
        assertFalse(population.needsVerification(FIRST_CHUNK));
    }

    @Test
    public void aFailedBayStopsAskingForWork() {
        JigsawStudioBayPopulation population = new JigsawStudioBayPopulation(Set.of(FIRST_CHUNK), "");
        population.markGenerated(FIRST_CHUNK);

        assertTrue(population.fail(" "));

        assertEquals("unknown hydration failure", population.readiness().failure());
        assertFalse(population.markGenerated(FIRST_CHUNK));
        assertFalse(population.needsApplication(FIRST_CHUNK));
        population.markApplied(FIRST_CHUNK);
        assertFalse(population.needsVerification(FIRST_CHUNK));
    }

    @Test
    public void aBayStartedFromAFailureIsNeverReady() {
        JigsawStudioBayPopulation population = new JigsawStudioBayPopulation(Set.of(FIRST_CHUNK), "source missing");
        population.markFullyReady();

        assertFalse(population.readiness().ready());
        assertEquals("source missing", population.readiness().failure());
    }

    @Test
    public void aFullyReadyBayCountsEveryChunk() {
        JigsawStudioBayPopulation population = new JigsawStudioBayPopulation(Set.of(FIRST_CHUNK, SECOND_CHUNK), "");

        population.markFullyReady();

        assertEquals(new JigsawStudioBayReadiness(true, "", 2, 2, 2), population.readiness());
    }

    @Test
    public void aBayWithoutChunksIsNeverReady() {
        assertFalse(new JigsawStudioBayPopulation(Set.of(), "").readiness().ready());
    }
}
