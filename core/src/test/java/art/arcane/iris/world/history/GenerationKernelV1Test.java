package art.arcane.iris.world.history;

import art.arcane.iris.generation.kernel.GenerationBuildRevision;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class GenerationKernelV1Test {
    @Test
    public void standardKernelUsesThePackagedBuildRevision() {
        assertEquals(GenerationBuildRevision.requireFingerprint(1, GenerationKernelV1.class),
                GenerationKernelV1.IMPLEMENTATION_FINGERPRINT);
    }
}
