package art.arcane.iris.probe;

import art.arcane.iris.spi.IrisServices;
import art.arcane.iris.generation.runtime.PreservationRegistry;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.placement.AssemblyReplay;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;

public class StudioLayoutTest {
    @ClassRule
    public static final PlatformLeakGuard LEAK_GUARD = PlatformLeakGuard.clean();
    @ClassRule
    public static final TemporaryFolder SCRATCH = new TemporaryFolder();

    @BeforeClass
    public static void bindPlatform() throws Exception {
        StubPlatform.bindGenerationStateHandlers();
        StubPlatform.blocks(BlockTable.read(Path.of(System.getProperty("iris.studio.registries"))));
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
    public void neighbouringNumbersDrawEveryObjectOfTheCenter() throws IOException {
        Path pack = SCRATCH.newFolder("pack").toPath();
        for (String object : List.of("tower", "post", "cairn", "beacon")) {
            write(pack, "procedural/" + object + ".json", """
                    {"variants":1,"materials":[{"role":"wall","block":"minecraft:stone_bricks"}],"parts":[{"box":{"width":3,"height":3,"depth":3}}]}""");
        }
        write(pack, "structures/watch.json", """
                {"layout":{"site":{"center":[{"place":["procedural/tower"]},{"place":["procedural/post"]},{"place":["procedural/cairn"]},{"place":["procedural/beacon"]}]}}}""");
        IrisData data = IrisData.get(pack.toFile());
        IrisStructure structure = data.load(IrisStructure.class, "watch", true);

        Set<String> drawn = new TreeSet<>();
        for (long number = 0; number < 100; number++) {
            Map<String, Object> site = StudioLayout.sample(data, structure, number, OptionalDouble.empty());
            for (AssemblyReplay.Step step : ((AssemblyReplay) site.get("replay")).steps()) {
                drawn.add(step.key().replaceAll("#.*", ""));
            }
        }

        assertEquals(Set.of("procedural/tower", "procedural/post", "procedural/cairn", "procedural/beacon"), drawn);
    }

    private static void write(Path pack, String path, String content) throws IOException {
        Path file = pack.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
