package art.arcane.iris.probe;

import art.arcane.iris.generation.procedural.ProceduralVariants;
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
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * Bakes every variant of every recipe outside the caves of the pack in {@code IRIS_TEST_PACK} with the game's registries
 * from {@code IRIS_REGISTRIES}. Skipped when either is not set.
 */
public final class PackRecipesProbeTest {
    private static final String PACK = "IRIS_TEST_PACK";
    private static final String REGISTRIES = "IRIS_REGISTRIES";
    private static final Pattern CAVES = Pattern.compile(".*/(caves|carving)/.*");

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

    @Test
    public void everyRecipeBakesEveryVariant() {
        ObjectResourceLoader objects = (ObjectResourceLoader) IrisData.get(Path.of(System.getenv(PACK)).toFile()).getObjectLoader();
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
