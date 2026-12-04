package art.arcane.iris.generation.runtime;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class EngineMulticoreDecisionTest {
    @Test
    public void liveWorldsGenerateInlineUnlessForced() {
        assertFalse(MulticoreGeneration.decide(false, false));
        assertTrue(MulticoreGeneration.decide(true, false));
    }

    @Test
    public void pregenerationSpreadsStagesAndMantleWorkAcrossCores() {
        assertTrue(MulticoreGeneration.decide(false, true));
        assertTrue(MulticoreGeneration.decide(true, true));
    }
}
