package art.arcane.iris.probe;

import art.arcane.iris.generation.procedural.ProceduralObjectCatalog;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.ObjectResourceLoader;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import org.junit.AfterClass;
import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * Bakes every variant of every building of the pack in {@code IRIS_TEST_PACK} while it is new, with the game's registries
 * that Gradle passes, and looks for holes in walls, floors and roofs. Skipped when no pack is set.
 */
public final class BuildingHolesProbeTest {
    private static final String PACK = "IRIS_TEST_PACK";
    private static final String REGISTRIES = "iris.studio.registries";
    private static final List<String> BUILDINGS = List.of("procedural/buildings/", "procedural/sites/", "procedural/deep/buried-keep/leaning-tower");
    /** How the lines about what is open on purpose start, and why it is. */
    private static final Map<String, String> OPEN_ON_PURPOSE = Map.ofEntries(
            Map.entry("procedural/buildings/bastion/gold-forge#", "a shaft for the chain through the middle"),
            Map.entry("procedural/buildings/bastion/hoglin-stable#", "a hayloft over an open yard"),
            Map.entry("procedural/buildings/black-tower/black-tower#", "its upper storeys float apart"),
            Map.entry("procedural/buildings/carnival/helter-skelter#", "stairs wind up to an open platform"),
            Map.entry("procedural/buildings/carnival/stage#", "the open front of the organ"),
            Map.entry("procedural/buildings/castle/castle-keep#5 is open west", "wool fills the doorway of a tower"),
            Map.entry("procedural/buildings/castle/castle-keep#6 is open", "wool and hay fill the doorway of a tower"),
            Map.entry("procedural/buildings/castle/castle-keep#7 is open south", "stairs of a room fill the doorway of a tower"),
            Map.entry("procedural/buildings/castle/watchtower#5 is open down", "an open lookout"),
            Map.entry("procedural/buildings/croft/wheel-house#", "a basin stands in the wall"),
            Map.entry("procedural/buildings/domed/domed-court#0 is open east", "a chair stands in a doorway"),
            Map.entry("procedural/buildings/domed/domed-inn#2 is open east", "a bookshelf stands in a doorway"),
            Map.entry("procedural/buildings/domed/domed-palace#", "a table stands in a doorway"),
            Map.entry("procedural/buildings/domed/domed-row#1 is open east", "stairs stand in a doorway"),
            Map.entry("procedural/buildings/domed/domed-row#3 is open east", "a bookshelf stands in a doorway"),
            Map.entry("procedural/buildings/domed/twin-domed-house#2 is open east", "a bookshelf stands in a doorway"),
            Map.entry("procedural/buildings/drowned/boat-house#", "a dock for the boat in the floor"),
            Map.entry("procedural/buildings/drowned/drowned-green#", "cobwebs fill broken walls"),
            Map.entry("procedural/buildings/drowned/drowned-mere#", "a boat dock, loft doors and rotten floors"),
            Map.entry("procedural/buildings/drowned/drowned-row#", "a boat dock and rotten floors"),
            Map.entry("procedural/buildings/drowned/leaning-tenement#", "rotten floors over the water"),
            Map.entry("procedural/buildings/drowned/net-loft#", "an open loft with a bench"),
            Map.entry("procedural/buildings/drowned/sunk-cottage#", "cobwebs fill broken walls"),
            Map.entry("procedural/buildings/gourd/harvest-chapel#", "a hatch for the bell rope"),
            Map.entry("procedural/buildings/storybook/storybook-wall-gate#", "open beams carry the roof over the walk"),
            Map.entry("procedural/buildings/storybook/street/garden-shed#0 is open south", "a half door"),
            Map.entry("procedural/buildings/webbed/cellar-house#", "broken windows"),
            Map.entry("procedural/buildings/webbed/chapel#", "broken windows and a torn floor"),
            Map.entry("procedural/buildings/webbed/dead-mill#", "the wheel shaft and cobwebs in broken walls"),
            Map.entry("procedural/buildings/webbed/leaning-pair#", "broken windows"),
            Map.entry("procedural/buildings/webbed/leaning-tower#", "cobwebs fill broken walls"),
            Map.entry("procedural/buildings/webbed/old-cottage#", "broken windows"),
            Map.entry("procedural/buildings/webbed/old-inn#", "broken windows"),
            Map.entry("procedural/buildings/webbed/struck-house#", "broken windows"),
            Map.entry("procedural/buildings/webbed/tall-house#", "broken windows and a torn floor"),
            Map.entry("procedural/buildings/webbed/weavers-house#", "broken windows"),
            Map.entry("procedural/sites/bog-hut/root-tangle#", "pairs of small windows between the roots"),
            Map.entry("procedural/sites/buried-street/square#3 is open up", "lies in the ground"),
            Map.entry("procedural/sites/jungle-pyramid/jungle-pyramid#4 is open down", "leaves of a tree"),
            Map.entry("procedural/sites/pyramid/desert-pyramid#4 is open down", "the front stands free"),
            Map.entry("procedural/sites/pyramid/desert-pyramid#7 is open east", "the front lies broken open"),
            Map.entry("procedural/sites/pyramid/sand-filled-house#", "sand broke in through the roof"),
            Map.entry("procedural/sites/temple/", "a screen that ends below the ceiling"));

    @ClassRule
    public static final PlatformLeakGuard LEAK_GUARD = PlatformLeakGuard.clean();
    @ClassRule
    public static final TemporaryFolder SCRATCH = new TemporaryFolder();

    @BeforeClass
    public static void bindPlatform() throws Exception {
        Assume.assumeTrue("To look for holes in a pack's buildings, run " + PACK + "=<pack folder> ./gradlew :probe:test --rerun --tests '*BuildingHolesProbeTest'", System.getenv(PACK) != null);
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
    public void noNewBuildingHasAHole() {
        ProceduralObjectCatalog recipes = ((ObjectResourceLoader) IrisData.get(Path.of(System.getenv(PACK)).toFile()).getObjectLoader()).procedural();
        List<String> keys = recipes.definitionKeys().stream().filter(key -> BUILDINGS.stream().anyMatch(key::startsWith)).sorted().toList();
        assertFalse("the pack has no buildings", keys.isEmpty());
        List<String> holes = keys.parallelStream().flatMap(key -> BuildingHoles.warnings(recipes.variants(key).orElseThrow()).stream())
                .filter(warning -> OPEN_ON_PURPOSE.keySet().stream().noneMatch(warning::startsWith)).toList();
        assertEquals("", String.join("\n", holes));
    }
}
