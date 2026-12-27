package art.arcane.iris.probe;

import art.arcane.iris.generation.procedural.ProceduralVariants;
import art.arcane.iris.generation.procedural.VariantSize;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ObjectResourceLoader;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import org.junit.AfterClass;
import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.DoubleSummaryStatistics;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Bakes every variant of the recipes of the pack in {@code IRIS_TEST_PACK} with the game's registries from
 * {@code IRIS_REGISTRIES}. Skipped when either is not set.
 */
public final class PackRecipesProbeTest {
    private static final String PACK = "IRIS_TEST_PACK";
    private static final String REGISTRIES = "IRIS_REGISTRIES";
    private static final Pattern CAVES = Pattern.compile(".*/(caves|carving)/.*");
    /** How much wider than the object the room it is said to take may be on average, or chunks bake too many to find the farthest. */
    private static final double MOST_SPARE = 1.2;

    @ClassRule
    public static final PlatformLeakGuard LEAK_GUARD = PlatformLeakGuard.clean();
    @ClassRule
    public static final TemporaryFolder SCRATCH = new TemporaryFolder();

    @BeforeClass
    public static void bindPlatform() throws Exception {
        Assume.assumeTrue(PACK + " or " + REGISTRIES + " is not set", System.getenv(PACK) != null && System.getenv(REGISTRIES) != null);
        StubPlatform.bindGenerationStateHandlers();
        StubPlatform.blocks(BlockTable.read(Path.of(System.getenv(REGISTRIES))));
        IrisPlatforms.bind(new StubPlatform(SCRATCH.newFolder("platform")));
        IrisServices.register(PreservationRegistry.class, new InertPreservation());
    }

    @AfterClass
    public static void unbindPlatform() {
        StubPlatform.blocks(null);
        IrisServices.remove(PreservationRegistry.class);
        IrisPlatforms.unbind();
    }

    private static IrisData pack() {
        return IrisData.get(Path.of(System.getenv(PACK)).toFile());
    }

    @Test
    public void noVariantIsLargerThanTheRoomItIsSaidToTake() {
        IrisData pack = pack();
        List<String> keys = ((ObjectResourceLoader) pack.getObjectLoader()).procedural().definitionKeys();
        List<String> tooLarge = Collections.synchronizedList(new ArrayList<>());
        DoubleSummaryStatistics spare = keys.parallelStream().flatMap(key -> pack.pooledVariants(key).stream().map(variant -> {
            VariantSize real = variant.size().orElseThrow();
            VariantSize most = variant.largest().orElseThrow();
            if (real.width() > most.width() || real.height() > most.height() || real.depth() > most.depth()
                    || real.lowest() < most.lowest() || real.highest() > most.highest()) {
                tooLarge.add(key + " is " + real + ", said to be at most " + most);
            }
            return Math.max(most.width(), most.depth()) / (double) Math.max(real.width(), real.depth());
        })).mapToDouble(Double::doubleValue).summaryStatistics();
        System.out.println("RECIPE_ROOMS times as wide as the object: " + spare);
        assertEquals("", String.join("\n", tooLarge));
        assertTrue(spare.toString(), spare.getAverage() < MOST_SPARE);
    }

    @Test
    public void everyRecipeBakesEveryVariant() {
        ObjectResourceLoader objects = (ObjectResourceLoader) pack().getObjectLoader();
        List<String> keys = objects.procedural().definitionKeys().stream().filter(key -> !CAVES.matcher(key).matches()).sorted().toList();
        assertFalse("the pack has no recipes", keys.isEmpty());
        List<String> problems = keys.stream().map(key -> problemWith(objects, key)).filter(problem -> !problem.isEmpty()).toList();
        assertEquals("", String.join("\n", problems));
    }

    /** What went wrong with the recipe; empty when nothing did. */
    private static String problemWith(ObjectResourceLoader objects, String key) {
        try {
            ProceduralVariants recipe = objects.procedural().variants(key).orElseThrow();
            List<IrisObject> variants = recipe.variants();
            return variants.size() == recipe.variantCount() ? "" : key + ": " + variants.size() + " of " + recipe.variantCount() + " variants have blocks";
        } catch (RuntimeException failure) {
            return key + ": " + failure;
        }
    }
}
