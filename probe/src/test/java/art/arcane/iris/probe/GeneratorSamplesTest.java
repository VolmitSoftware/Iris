package art.arcane.iris.probe;

import art.arcane.iris.testsupport.IrisRuntimeState;
import art.arcane.iris.world.history.GenerationKernelRegistry;
import art.arcane.iris.world.history.GenerationPackFingerprint;
import org.junit.AfterClass;
import org.junit.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Generates a few small worlds and compares them with the recorded ones. An Iris update blends new terrain into the
 * old one only when the generator revision in catalog.tsv went up, so a change of these worlds has to raise it.
 */
public final class GeneratorSamplesTest {
    private static final String RECORD = "generator-samples.tsv";
    private static final long SEED = 1337L;
    private static final List<Sample> SAMPLES = List.of(
            new Sample("country", "training-pack", "training", new Window(-12, -3, -12, -3),
                    Set.of("sugar_cane", "granite", "basalt", "pointed_dripstone", "oak_leaves", "amethyst_block", "water")),
            new Sample("sea", "training-pack", "training", new Window(8, 12, -12, -9),
                    Set.of("kelp", "brain_coral_block", "sand")),
            new Sample("buildings", "training-pack", "buildings", new Window(-12, 4, -12, 4),
                    Set.of("oak_door", "ladder", "barrel", "gravel", "deepslate_tile_stairs")),
            new Sample("sky", "training-pack", "sky", new Window(0, 5, 0, 5),
                    Set.of("smooth_basalt", "oak_leaves", "amethyst_block")),
            new Sample("ledges", "terrain3d-pack", "terrain3d", new Window(-2, 2, -2, 2), Set.of("stone")),
            new Sample("layers", "dimension-stack-superflat", "stack-blended", new Window(-1, 1, -1, 1),
                    Set.of("blue_concrete", "green_concrete", "red_concrete")),
            new Sample("cohesion", "seed-cohesion", "cohesion", new Window(-1, 1, -1, 1), Set.of("stone")));

    @AfterClass
    public static void releaseRuntime() {
        IrisRuntimeState.reset();
    }

    @Test(timeout = 300_000L)
    public void aGeneratorThatMakesOtherWorldsHasAnotherRevision() throws Exception {
        String recorded = Files.readString(resource(RECORD));
        Map<String, String[]> before = new HashMap<>();
        for (String line : recorded.split("\n")) {
            String[] fields = line.split("\t");
            before.put(fields[0], fields);
        }
        GenerationKernelRegistry kernels = GenerationKernelRegistry.standard();
        StringBuilder current = new StringBuilder("revision\t")
                .append(kernels.requireSupported(kernels.current()).generatorRevision()).append('\n');
        List<String> changed = new ArrayList<>();
        for (Sample sample : SAMPLES) {
            String pack = GenerationPackFingerprint.compute(resource(sample.pack()), GenerationPackFingerprint.CURRENT_VERSION);
            String world = generate(sample);
            current.append(sample.name()).append('\t').append(pack).append('\t').append(world).append('\n');
            String[] fields = before.get(sample.name());
            if (fields != null && fields[1].equals(pack) && !fields[2].equals(world)) {
                changed.add(sample.name());
            }
        }
        if (current.toString().equals(recorded)) {
            return;
        }
        String reason = changed.isEmpty()
                ? "The samples were recorded for another revision or for other packs."
                : "The generator now makes other worlds: " + String.join(", ", changed) + ". Raise the last number of the kernel "
                + "line in core/generation-kernels/catalog.tsv, unless it already went up since the last release.";
        fail(reason + " Then replace probe/src/test/resources/" + RECORD + " with:\n\n" + current);
    }

    private static String generate(Sample sample) throws Exception {
        Map<GenerationOrderProbe.ChunkCoordinate, GenerationOrderProbe.ChunkHash> chunks = new HashMap<>();
        Set<String> shown = new TreeSet<>();
        try (RealPackProbeSupport.Workspace workspace = RealPackProbeSupport.openWorkspace(
                resource(sample.pack()).toFile(), sample.dimension(), "[generator-samples]");
             RealPackProbeSupport.EngineSession session = workspace.openEngine(SEED, false, sample.name())) {
            Window window = sample.window();
            for (int z = window.minimumZ(); z <= window.maximumZ(); z++) {
                for (int x = window.minimumX(); x <= window.maximumX(); x++) {
                    RealPackProbeSupport.GeneratedChunk chunk = RealPackProbeSupport.generateChunk(session.engine(), x, z);
                    GenerationOrderProbe.ChunkCoordinate coordinate = new GenerationOrderProbe.ChunkCoordinate(x, z);
                    GenerationOrderProbe.ChunkHash hash = GenerationOrderProbe.hashChunk(
                            coordinate, chunk.blocks(), chunk.biomes(), chunk.height());
                    chunks.put(coordinate, hash);
                    hash.blockCounts().keySet().forEach(block -> shown.add(name(block)));
                }
            }
            assertEquals(List.of(), RealPackProbeSupport.settleAndDrain(session.engine()));
        }
        assertTrue("The sample " + sample.name() + " needs " + sample.shows() + " but only has " + shown,
                shown.containsAll(sample.shows()));
        return GenerationOrderProbe.aggregateSignature(chunks).combined();
    }

    private static String name(String block) {
        int properties = block.indexOf('[');
        return block.substring(block.indexOf(':') + 1, properties < 0 ? block.length() : properties);
    }

    private static Path resource(String name) throws IOException, URISyntaxException {
        URL resource = GeneratorSamplesTest.class.getResource("/" + name);
        if (resource == null) {
            throw new IOException("Missing test resource " + name);
        }
        return Path.of(resource.toURI());
    }

    private record Window(int minimumX, int maximumX, int minimumZ, int maximumZ) {
    }

    /** @param shows blocks that prove the parts of the generator which this sample is there for */
    private record Sample(String name, String pack, String dimension, Window window, Set<String> shows) {
    }
}
