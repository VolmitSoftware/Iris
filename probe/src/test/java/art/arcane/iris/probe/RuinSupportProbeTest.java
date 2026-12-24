package art.arcane.iris.probe;

import art.arcane.iris.generation.procedural.ProceduralInputs;
import art.arcane.iris.generation.procedural.ProceduralVariants;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ObjectResourceLoader;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.iris.testsupport.UnsupportedBlocks;
import org.junit.AfterClass;
import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * Bakes every ruin of the pack in {@code IRIS_TEST_PACK} at several decays, with the game's registries that Gradle
 * passes, and looks for blocks left in the air and growth in the ground. Skipped when no pack is set.
 */
public final class RuinSupportProbeTest {
    private static final String PACK = "IRIS_TEST_PACK";
    private static final String REGISTRIES = "iris.studio.registries";
    private static final String RUINS = "procedural/ruins/";
    private static final List<OptionalDouble> DECAYS = List.of(OptionalDouble.empty(), OptionalDouble.of(0.15), OptionalDouble.of(0.3), OptionalDouble.of(0.5), OptionalDouble.of(0.8));
    private static final int SEEDS = 12;

    @ClassRule
    public static final PlatformLeakGuard LEAK_GUARD = PlatformLeakGuard.clean();
    @ClassRule
    public static final TemporaryFolder SCRATCH = new TemporaryFolder();

    @BeforeClass
    public static void bindPlatform() throws Exception {
        Assume.assumeTrue("To check a pack's ruins, run " + PACK + "=<pack folder> ./gradlew :probe:test --rerun --tests '*RuinSupportProbeTest'", System.getenv(PACK) != null);
        StubPlatform.bindGenerationStateHandlers();
        StubPlatform.blocks(BlockTable.read(Path.of(System.getProperty(REGISTRIES))));
        IrisPlatforms.bind(new StubPlatform(SCRATCH.newFolder("platform")));
        IrisServices.register(PreservationRegistry.class, new InertPreservation());
    }

    @AfterClass
    public static void unbindPlatform() {
        StubPlatform.blocks(null);
        IrisServices.remove(PreservationRegistry.class);
        IrisPlatforms.unbind();
    }

    @Test
    public void noRuinHangsInTheAirOrGrowsIntoTheGround() {
        ObjectResourceLoader objects = (ObjectResourceLoader) IrisData.get(Path.of(System.getenv(PACK)).toFile()).getObjectLoader();
        List<String> keys = objects.procedural().definitionKeys().stream().filter(key -> key.startsWith(RUINS)).sorted().toList();
        assertFalse("the pack has no ruins", keys.isEmpty());
        List<String> misplaced = new ArrayList<>();
        for (String key : keys) {
            ProceduralVariants ruins = objects.procedural().variants(key).orElseThrow();
            for (OptionalDouble decay : DECAYS) {
                for (int seed = 0; seed < SEEDS; seed++) {
                    int ruinSeed = seed;
                    IrisObject ruin = ruins.bake(new ProceduralInputs(Map.of(), null, decay), ruins.variantSeed(seed)).orElse(null);
                    if (ruin == null) {
                        continue;
                    }
                    List<String> wrong = new ArrayList<>(UnsupportedBlocks.of(ruin, RuinSupportProbeTest::climbs));
                    wrong.addAll(UnsupportedBlocks.overgrowthInTheGround(ruin));
                    wrong.forEach(block -> misplaced.add(key + " at " + decay + " seed " + ruinSeed + ": " + block));
                }
            }
        }
        assertEquals("", String.join("\n", misplaced));
    }

    private static boolean climbs(String lower, String upper) {
        return isRoof(lower) && isRoof(upper) && !upper.contains("stone_brick");
    }

    private static boolean isRoof(String state) {
        return state.contains("_stairs") || state.contains("_slab") || state.contains("_planks") || state.contains("_tiles");
    }
}
