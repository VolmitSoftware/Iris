package art.arcane.iris.probe;

import com.google.gson.Gson;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.DataOutputStream;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Runs the speed test as Iris Studio does, in a process of its own. */
public final class SpeedTestTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    private Path folder() throws IOException, URISyntaxException {
        Path folder = temporary.newFolder().toPath();
        Path source = Path.of(SpeedTestTest.class.getResource("/engine-release").toURI());
        try (Stream<Path> files = Files.walk(source)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                Path target = folder.resolve("input").resolve(source.relativize(file).toString());
                Files.createDirectories(target.getParent());
                Files.copy(file, target);
            }
        }
        return folder;
    }

    private static Process start(Path folder, String dimension) throws IOException {
        return new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Diris.generation.meter=true", "-Diris.studio.registries=" + System.getProperty("iris.studio.registries"),
                "-cp", System.getProperty("java.class.path"), SpeedTest.class.getName(), dimension)
                .directory(folder.toFile()).redirectErrorStream(true).redirectOutput(folder.resolve("log").toFile()).start();
    }

    @Test
    public void aPackIsMeasuredInThreeRounds() throws Exception {
        Path folder = folder();
        Process process = start(folder, "release");
        assertTrue(process.waitFor(5, TimeUnit.MINUTES));

        List<String> log = Files.readAllLines(folder.resolve("log"));
        assertEquals(String.join("\n", log), 0, process.exitValue());
        List<String> progress = log.stream().filter(line -> line.startsWith("STUDIO_PROGRESS ")).toList();
        assertEquals("STUDIO_PROGRESS 0.0 Warm-up", progress.getFirst());
        assertEquals("STUDIO_PROGRESS 1.0 Round 3 of 3", progress.getLast());

        SpeedReport report = new Gson().fromJson(Files.readString(folder.resolve("preview.bin")), SpeedReport.class);
        assertEquals("release", report.dimension());
        assertEquals(3, report.total().size());
        for (int round = 0; round < 3; round++) {
            int at = round;
            double stages = report.stages().stream().mapToDouble(stage -> stage.millis().get(at)).sum();
            assertTrue(report.total().get(at) > 0.0);
            assertEquals(report.total().get(at), stages, 1.0E-6);
        }
        assertFalse(report.biomes().isEmpty());
        assertFalse(report.regions().isEmpty());
    }

    /** Objects are planned for the chunks around them too, which can be of another biome. */
    @Test
    public void aBiomeWithManyObjectsIsTheDearest() throws Exception {
        Path folder = folder();
        Path input = folder.resolve("input");
        writeColumn(input.resolve("objects/column.iob"));
        String terrain = Files.readString(input.resolve("biomes/terrain.json"));
        Files.writeString(input.resolve("biomes/dear.json"), terrain.replaceFirst("\\{",
                "{ \"objects\": [{ \"place\": [\"column\"], \"density\": 400 }],"));
        Files.writeString(input.resolve("regions/terrain.json"),
                "{ \"name\": \"Terrain\", \"landBiomes\": [\"terrain\", \"dear\"], \"seaBiomes\": [\"terrain\"], \"shoreBiomes\": [\"terrain\"] }");
        Process process = start(folder, "release");
        assertTrue(process.waitFor(5, TimeUnit.MINUTES));
        assertEquals(Files.readString(folder.resolve("log")), 0, process.exitValue());

        SpeedReport report = new Gson().fromJson(Files.readString(folder.resolve("preview.bin")), SpeedReport.class);
        Map<String, Double> costs = report.biomes().stream().collect(Collectors.toMap(SpeedReport.Line::name, line -> mean(line.millis())));
        // Six times as much when the chunk that needs an object first pays for it.
        assertTrue(costs.toString(), costs.get("dear") > 7.5 * costs.get("terrain"));
        assertEquals(List.of("column"), report.objects().stream().map(SpeedReport.Thing::name).toList());
    }

    private static double mean(List<Double> values) {
        return values.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
    }

    private static void writeColumn(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(file))) {
            out.writeInt(5);
            out.writeInt(12);
            out.writeInt(5);
            out.writeUTF("Iris V2 IOB;");
            out.writeShort(1);
            out.writeUTF("minecraft:stone");
            out.writeInt(5 * 12 * 5);
            for (int block = 0; block < 5 * 12 * 5; block++) {
                out.writeShort(block / 60 - 2);
                out.writeShort(block % 12 - 6);
                out.writeShort(block / 12 % 5 - 2);
                out.writeShort(0);
            }
            out.writeInt(0);
        }
    }

    @Test
    public void aPackThatIrisRefusesNamesTheReason() throws Exception {
        Path folder = folder();
        Files.writeString(folder.resolve("input/dimensions/release.json"), "{ \"regions\": [\"nowhere\"] }", StandardCharsets.UTF_8);
        Process process = start(folder, "release");
        assertTrue(process.waitFor(2, TimeUnit.MINUTES));

        assertEquals(1, process.exitValue());
        assertTrue(Files.readString(folder.resolve("log")).contains(" pack error: "));
        assertFalse(Files.exists(folder.resolve("preview.bin")));
    }

    @Test
    public void itEndsWhenStudioIsGone() throws Exception {
        Path folder = folder();
        Process process = start(folder, "release");
        process.getOutputStream().close();

        assertTrue(process.waitFor(1, TimeUnit.MINUTES));
        assertEquals(1, process.exitValue());
        assertFalse(Files.exists(folder.resolve("preview.bin")));
    }
}
