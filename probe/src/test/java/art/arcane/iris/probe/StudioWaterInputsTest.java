package art.arcane.iris.probe;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.terrain.IrisRegion;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public final class StudioWaterInputsTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private String before;

    @Before
    public void writePack() throws IOException {
        write("dimensions/overworld.json", "{\"regions\":[\"hills\"]}");
        write("regions/hills.json", "{\"landBiomes\":[\"forest\"],\"color\":\"#00ff00\"}");
        write("biomes/forest.json", "{\"generators\":[{\"generator\":\"flat\"}],\"layers\":[{\"palette\":[{\"block\":\"dirt\"}]}]}");
        write("generators/flat.json", "{\"zoom\":1}");
        write("snippet/layer/moss.json", "{}");
        write("objects/oak.iob", "oak");
        write("procedural/oak.json", "{}");
        before = digest();
    }

    private void write(String name, String text) throws IOException {
        Path file = folder.getRoot().toPath().resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private String digest() throws IOException {
        return HexFormat.of().formatHex(StudioWaterInputs.digest(folder.getRoot().toPath()));
    }

    @Test
    public void ignoresWhatLiesOnFinishedLand() throws IOException {
        write("biomes/forest.json", "{\"generators\":[{\"generator\":\"flat\"}],\"decorators\":[{}],\"layers\":[]}");
        write("regions/hills.json", "{\"landBiomes\":[\"forest\"],\"ores\":[]}");
        write("objects/oak.iob", "birch");
        write("objects/birch.iob", "birch");
        write("procedural/oak.json", "{\"height\":4}");
        write("loot/chest.json", "{}");
        assertEquals(before, digest());
    }

    @Test
    public void noticesEverythingThatShapesTheLand() throws IOException {
        write("generators/flat.json", "{\"zoom\":2}");
        assertChanged("a generator");
        write("biomes/forest.json", "{\"generators\":[{\"generator\":\"flat\",\"max\":9}],\"layers\":[{\"palette\":[{\"block\":\"dirt\"}]}]}");
        assertChanged("a biome");
        write("regions/hills.json", "{\"landBiomes\":[\"forest\"],\"color\":\"#00ff00\",\"landBiomeZoom\":2}");
        assertChanged("a region");
        write("dimensions/overworld.json", "{\"regions\":[\"hills\"],\"fluidHeight\":50}");
        assertChanged("a dimension");
        write("snippet/layer/moss.json", "{\"min\":1}");
        assertChanged("a snippet");
        write("biomes/lake.json", "{}");
        assertChanged("a new biome");
        Files.move(folder.getRoot().toPath().resolve("biomes/lake.json"), folder.getRoot().toPath().resolve("biomes/pond.json"));
        assertChanged("a renamed biome");
        write("biomes/pond.json", "{\"layers\":");
        assertChanged("an unreadable biome");
    }

    @Test
    public void noticesObjectsOnceLandmarksFitThem() throws IOException {
        write("dimensions/overworld.json", "{\"regions\":[\"hills\"],\"landmarks\":[{}]}");
        assertChanged("a landmark");
        write("objects/oak.iob", "birch");
        assertChanged("an object of a landmark");
    }

    @Test
    public void namesSettingsThatIrisHas() {
        Set<String> settings = Stream.of(IrisBiome.class, IrisRegion.class).flatMap(type -> Stream.of(type.getDeclaredFields()))
                .map(Field::getName).collect(Collectors.toSet());
        for (String setting : StudioWaterInputs.LAID_SETTINGS) {
            assertTrue(setting, settings.contains(setting));
        }
    }

    private void assertChanged(String what) throws IOException {
        String now = digest();
        assertNotEquals(what, before, now);
        before = now;
    }
}
