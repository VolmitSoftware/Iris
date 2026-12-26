package art.arcane.iris.world.history;

import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.IrisEngine;
import art.arcane.iris.generation.runtime.SeedManager;
import org.junit.Test;

import java.io.IOException;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertSame;
import static org.mockito.Mockito.mock;

public class GenerationKernelRegistryTest {
    @Test
    public void aSelectedKernelKeepsItsRevisionAndBuildFingerprint() throws Exception {
        GenerationKernelRegistry.Version version = new GenerationKernelRegistry.Version(7, 3, 2);
        String fingerprint = "a".repeat(64);
        GenerationKernelRegistry registry = registry(version, 4, fingerprint);

        GenerationKernelRegistry.RuntimeKernel runtime = registry.select(version);

        assertEquals(4, runtime.generatorRevision());
        assertEquals(fingerprint, runtime.buildFingerprint());
        assertEquals(fingerprint, registry.requireSupported(version, 4).buildFingerprint());
    }

    @Test
    public void algorithmTupleSelectsItsOwnSeedFactory() throws Exception {
        SeedManager first = mock(SeedManager.class);
        SeedManager second = mock(SeedManager.class);
        GenerationKernelRegistry.Version original = new GenerationKernelRegistry.Version(1, 1, 1);
        GenerationKernelRegistry.Version changed = new GenerationKernelRegistry.Version(1, 2, 3);
        GenerationKernelRegistry registry = new GenerationKernelRegistry(changed, Set.of(
                new GenerationKernelRegistry.Kernel(1, 1, "a".repeat(64), Map.of(
                        new GenerationKernelRegistry.AlgorithmVersion(1, 1), seedFactory(first),
                        new GenerationKernelRegistry.AlgorithmVersion(2, 3), seedFactory(second)))));

        assertSame(first, registry.select(original).createSeedManager(991L));
        assertSame(second, registry.select(changed).createSeedManager(991L));
    }

    @Test
    public void missingSeedFactoryFailsClosed() throws Exception {
        GenerationKernelRegistry.Version version = new GenerationKernelRegistry.Version(7, 3, 2);
        assertThrows(UnsupportedOperationException.class,
                () -> registry(version, 1, "a".repeat(64)).select(version).createSeedManager(991L));
    }

    @Test
    public void rejectsAnEpochOfAnotherGeneratorRevision() {
        GenerationKernelRegistry.Version version = new GenerationKernelRegistry.Version(7, 3, 2);
        GenerationKernelRegistry registry = registry(version, 1, "a".repeat(64));

        assertThrows(IOException.class, () -> registry.requireSupported(version, 2));
    }

    @Test
    public void rejectsMalformedBuildFingerprintsAndRevisions() {
        GenerationKernelRegistry.Version version = new GenerationKernelRegistry.Version(7, 3, 2);

        assertThrows(IllegalArgumentException.class, () -> registry(version, 1, "not-a-sha256"));
        assertThrows(IllegalArgumentException.class, () -> registry(version, 0, "a".repeat(64)));
    }

    private static GenerationKernelRegistry registry(
            GenerationKernelRegistry.Version version,
            int revision,
            String fingerprint
    ) {
        return new GenerationKernelRegistry(
                version,
                Set.of(new GenerationKernelRegistry.Kernel(
                        version.generatorAbi(),
                        revision,
                        fingerprint,
                        Map.of(
                                new GenerationKernelRegistry.AlgorithmVersion(
                                        version.rngVersion(),
                                        version.seedDerivationVersion()
                                ),
                                (engine, transitionPlan) -> mock(IrisComplex.class)
                        )
                ))
        );
    }

    private static GenerationKernelRegistry.RuntimeFactory seedFactory(SeedManager seedManager) {
        return new GenerationKernelRegistry.RuntimeFactory() {
            @Override
            public IrisComplex create(IrisEngine engine, TransitionGenerationPlan transitionPlan) {
                return mock(IrisComplex.class);
            }

            @Override
            public SeedManager createSeedManager(long worldSeed) {
                assertEquals(991L, worldSeed);
                return seedManager;
            }
        };
    }
}
