package art.arcane.iris.platform.land;

import art.arcane.iris.generation.datapack.biome.LandBiome;
import art.arcane.iris.generation.datapack.pack.DatapackException;
import art.arcane.iris.generation.datapack.pack.FixedNames;
import art.arcane.iris.generation.datapack.terrain.LandDimension;
import art.arcane.iris.generation.land.LandMissingException;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.studio.land.FakeLand;
import art.arcane.iris.world.IrisWorld;
import art.arcane.volmlib.nativelib.terrain.land.LandLoss;
import art.arcane.volmlib.nativelib.terrain.land.LandTerrain;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ServerLandsTest {
    private static final String OVERWORLD = "minecraft:overworld";
    private static final String BIOMES = "worldgen/biome";

    @Rule
    public final TemporaryFolder world = new TemporaryFolder();
    private final FakeLand game = new FakeLand();

    /** Every land needs these, whatever its files say. */
    @Before
    public void noises() {
        FixedNames.noises().forEach(noise -> game.put("worldgen/noise", noise, "{\"base_octave\": -6}"));
    }

    private static String land(int seaLevel, String... biomes) {
        return """
                {"type": {"min_y": -64, "height": 384}, "generator": {"type": "minecraft:noise",
                 "biome_source": {"type": "minecraft:checkerboard", "biomes": [%s], "scale": 2},
                 "settings": {"noise": {"min_y": -64, "height": 384}, "sea_level": %d, "legacy_random_source": false,
                  "default_fluid": "minecraft:water", "material_rule": {"type": "minecraft:block", "result_state": "minecraft:stone"},
                  "noise_router": {"temperature": 0, "vegetation": 0, "continents": 0, "erosion": 0, "depth": 0, "ridges": 0,
                   "chunk_surface_level": 0, "final_density": 0}}}}""".formatted(
                Stream.of(biomes).map(biome -> '"' + biome + '"').collect(Collectors.joining(", ")), seaLevel);
    }

    private void biomes(String datapack, String... biomes) {
        for (String biome : biomes) {
            game.put(BIOMES, biome, "{\"temperature\": 0.8, \"carvers\": [], \"features\": []}");
            game.datapackOf.put(BIOMES + '/' + biome, datapack);
        }
    }

    /** What a world finds that starts now. */
    private LandDimension start(String dimension) {
        return start("", dimension);
    }

    private LandDimension start(String folder, String dimension) {
        return LandDimension.load(new ServerLands(game, world.getRoot().toPath().resolve(folder)).files(dimension), dimension, LandDimension.NORMAL, 1L);
    }

    private Set<String> kept() throws IOException {
        Path root = world.getRoot().toPath();
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(file -> !file.equals(root)).map(file -> root.relativize(file).toString().replace('\\', '/'))
                    .collect(Collectors.toCollection(TreeSet::new));
        }
    }

    @Test
    public void files_secondStart_isTheLandOfTheFirst() throws IOException {
        biomes("vanilla", "minecraft:plains", "minecraft:desert");
        game.dimension(OVERWORLD, land(63, "minecraft:plains", "minecraft:desert"), "minecraft:plains", "minecraft:desert");
        assertEquals(63, start(OVERWORLD).seaLevel());
        assertEquals(Set.of("minecraft", "minecraft/overworld.zip"), kept());
        game.dimension(OVERWORLD, land(40, "minecraft:plains"), "minecraft:plains");
        LandDimension second = start("overworld");
        assertEquals(63, second.seaLevel());
        assertEquals(List.of("minecraft:plains", "minecraft:desert"), second.biomes().stream().map(LandBiome::id).toList());
        assertEquals(List.of(OVERWORLD), game.captured);
    }

    @Test
    public void files_nextPackOnTheSameServer_getsTheSameLandWithoutReadingItAgain() throws IOException {
        biomes("vanilla", "minecraft:plains");
        game.dimension(OVERWORLD, land(63, "minecraft:plains"), "minecraft:plains");
        for (String pack : List.of("one", "two", "two", "three")) {
            start(pack, OVERWORLD);
        }
        assertEquals(List.of(OVERWORLD), game.captured);
        Path root = world.getRoot().toPath();
        assertEquals(-1L, Files.mismatch(root.resolve("one/minecraft/overworld.zip"), root.resolve("three/minecraft/overworld.zip")));
        game.worlds.put(OVERWORLD, new Object());
        start("four", OVERWORLD);
        game.datapacks = new Object();
        start("five", OVERWORLD);
        Files.delete(root.resolve("five/minecraft/overworld.zip"));
        start("six", OVERWORLD);
        assertEquals(4, game.captured.size());
    }

    @Test
    public void files_mainWorldFromIris_isTheLandBehindIt() {
        biomes("vanilla", "minecraft:plains");
        game.dimension(OVERWORLD, land(50, "minecraft:plains")).stem(OVERWORLD, "stem", land(63, "minecraft:plains"));
        game.irisWorlds.add(OVERWORLD);
        assertEquals(63, start(OVERWORLD).seaLevel());
    }

    @Test
    public void files_datapackGone_namesItAndItsBiomes() {
        String[] biomes = {"minecraft:plains", "terralith:canyon", "terralith:grove", "wet:bog", "old:marsh"};
        biomes("vanilla", "minecraft:plains");
        biomes("file/Terralith.zip", "terralith:canyon", "terralith:grove");
        biomes("mod/wetlands", "wet:bog");
        biomes("", "old:marsh");
        game.dimension(OVERWORLD, land(63, biomes), biomes);
        start(OVERWORLD);
        game.registries.get(BIOMES).keySet().removeIf(biome -> !biome.startsWith("minecraft:"));
        LandMissingException missing = assertThrows(LandMissingException.class, () -> start(OVERWORLD));
        assertEquals(OVERWORLD, missing.dimension());
        assertEquals(List.of("Terralith.zip (2 biomes, such as terralith:canyon)", "mod/wetlands (biome wet:bog)", "old (biome old:marsh)"),
                missing.missing());
    }

    @Test
    public void files_featureGone_stillIsThere() {
        biomes("file/trees.zip", "minecraft:plains");
        game.put(BIOMES, "minecraft:plains", "{\"temperature\": 0.8, \"carvers\": [], \"features\": [[\"trees:oak\"]]}");
        game.put("worldgen/placed_feature", "trees:oak", null, new LandLoss("worldgen/placed_feature/trees:oak", "trees.Oak", "trees", "code"));
        game.dimension(OVERWORLD, land(63, "minecraft:plains"), "minecraft:plains");
        start(OVERWORLD);
        game.registries.remove("worldgen/placed_feature");
        assertEquals(63, start(OVERWORLD).seaLevel());
    }

    @Test
    public void files_unknownDimension_isMissing() throws IOException {
        game.dimension("iris:survival", land(50));
        game.irisWorlds.add("iris:survival");
        for (String dimension : List.of("sky:islands", "iris:survival", "minecraft:../../overworld", "")) {
            assertEquals(List.of(), assertThrows(LandMissingException.class, () -> start(dimension)).missing());
        }
        assertEquals(Set.of(), kept());
    }

    @Test
    public void files_groundThatIsOnlyCode_namesTheModAndKeepsNothing() throws IOException {
        biomes("vanilla", "minecraft:plains");
        LandLoss loss = new LandLoss("generator", "foo.Hills", "foo", "It has no codec.");
        game.terrains.put(OVERWORLD, new LandTerrain(land(63, "minecraft:plains"), null, null, List.of("minecraft:plains"), List.of(loss)));
        DatapackException refused = assertThrows(DatapackException.class, () -> start(OVERWORLD));
        assertEquals("The land of minecraft:overworld cannot be used. These parts of it exist only as program code: "
                + "generator of foo (foo.Hills): It has no codec.", refused.getMessage());
        assertEquals(Set.of(), kept());
    }

    @Test
    public void files_landThatIrisCannotRead_isReadAgainAtTheNextStart() throws IOException {
        biomes("vanilla", "minecraft:plains");
        game.dimension(OVERWORLD, land(63, "minecraft:plains").replace("minecraft:noise", "minecraft:flat"), "minecraft:plains");
        String message = assertThrows(DatapackException.class, () -> start(OVERWORLD)).getMessage();
        assertTrue(message, message.startsWith("The land of minecraft:overworld cannot be used. overworld.zip/data/minecraft/dimension/overworld.json: "));
        assertTrue(message, message.contains("minecraft:flat"));
        assertEquals(Set.of("minecraft"), kept());
        game.dimension(OVERWORLD, land(63, "minecraft:plains"), "minecraft:plains");
        assertEquals(63, start(OVERWORLD).seaLevel());
    }

    @Test
    public void files_damagedCopy_isNamedAndStays() throws IOException {
        biomes("vanilla", "minecraft:plains");
        game.dimension(OVERWORLD, land(63, "minecraft:plains"), "minecraft:plains");
        start(OVERWORLD);
        Path copy = world.getRoot().toPath().resolve("minecraft/overworld.zip");
        Files.write(copy, new byte[]{1, 2, 3});
        String message = assertThrows(IllegalStateException.class, () -> start(OVERWORLD)).getMessage();
        assertTrue(message, message.contains(copy.toString()));
        assertEquals(3L, Files.size(copy));
    }

    @Test
    public void copies_worldWithAHistory_lieBesideThePackOfTheirTime() {
        Path root = world.getRoot().toPath().toAbsolutePath().normalize();
        assertEquals(root.resolve("iris/generation/epochs/abc/land"), copies(root, root.resolve("iris/generation/epochs/abc/pack")));
        assertEquals(root.resolve("iris/land"), copies(root, root.resolve("packs/overworld")));
    }

    private static Path copies(Path world, Path pack) {
        IrisData data = mock(IrisData.class);
        when(data.getDataFolder()).thenReturn(pack.toFile());
        Engine engine = mock(Engine.class);
        when(engine.getData()).thenReturn(data);
        when(engine.getWorld()).thenReturn(IrisWorld.builder().worldFolder(world.toFile()).build());
        return ServerLands.copies(engine);
    }
}
