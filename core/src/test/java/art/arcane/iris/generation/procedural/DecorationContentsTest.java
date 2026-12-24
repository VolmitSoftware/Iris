package art.arcane.iris.generation.procedural;

import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectFixture;
import art.arcane.volmlib.util.collection.KMap;
import com.google.gson.Gson;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Decorations that hold something: a chest hidden in a boulder, a spawner on a stump. */
public class DecorationContentsTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private ProceduralFixture fixture;
    private TileData.TileFactory previousTiles;
    private TileData.TileReader previousReader;

    @Before
    public void bind() throws URISyntaxException {
        fixture = ProceduralFixture.bind();
        previousTiles = TileData.bindPlatformFactory((state, properties) -> new TileData(state.materialKey(), properties));
        previousReader = TileData.bindPlatformReader(input -> {
            String material = input.readUTF();
            return new TileData(material, new Gson().fromJson(input.readUTF(), KMap.class));
        });
    }

    @After
    public void unbind() {
        TileData.restorePlatformFactory(previousTiles);
        TileData.restorePlatformReader(previousReader);
        ProceduralFixture.unbind();
    }

    @Test
    public void aBoulderHidesOneChest() {
        Set<IrisBlockVector> spots = new HashSet<>();
        for (int variant = 0; variant < 8; variant++) {
            IrisObject boulder = boulder("{\"at\":\"GROUND\",\"chance\":1,\"radius\":4,\"max\":1,\"block\":\"minecraft:chest\",\"loot\":[\"crypt/rare\"]}", variant);
            List<IrisBlockVector> chests = positions(boulder, "minecraft:chest");

            assertEquals(1, chests.size());
            assertEquals(Set.copyOf(chests), boulder.getDetails().fixtures().keySet());
            assertEquals(List.of("crypt/rare"), boulder.getDetails().fixtures().get(chests.getFirst()).loot());
            assertNull("a pack's table is rolled when the object is placed", boulder.getStates().get(chests.getFirst()));
            spots.add(chests.getFirst());
        }
        assertTrue("the spot is picked at random: " + spots, spots.size() > 2);
    }

    @Test
    public void everyDecorationHoldsTheSameWithoutALimit() {
        IrisObject boulder = boulder("{\"at\":\"GROUND\",\"chance\":0.5,\"radius\":4,\"block\":\"minecraft:spawner\",\"spawner\":\"minecraft:zombie\",\"marker\":\"guard\"}", 0);
        List<IrisBlockVector> spawners = positions(boulder, "minecraft:spawner");

        assertTrue(spawners.size() > 1);
        for (IrisBlockVector spawner : spawners) {
            ObjectFixture held = boulder.getDetails().fixtures().get(spawner);
            assertEquals("minecraft:zombie", held.spawner());
            assertEquals("guard", held.marker());
        }
    }

    @Test
    public void aPlainDecorationHoldsNothing() {
        assertTrue(boulder("{\"at\":\"GROUND\",\"chance\":0.5,\"block\":\"minecraft:chest\"}", 0).getDetails().fixtures().isEmpty());
    }

    @Test
    public void aSavedObjectKeepsItsSpawnerAndGameLoot() throws Exception {
        for (String decoration : List.of(
                "{\"at\":\"GROUND\",\"chance\":1,\"max\":2,\"block\":\"minecraft:spawner\",\"spawner\":\"minecraft:zombie\"}",
                "{\"at\":\"GROUND\",\"chance\":1,\"max\":2,\"block\":\"minecraft:chest\",\"loot\":[\"minecraft:chests/igloo_chest\"]}")) {
            IrisObject boulder = boulder(decoration, 0);
            File file = folder.newFile();
            boulder.write(file);
            IrisObject read = new IrisObject();
            read.read(file);

            assertEquals(2, read.getStates().size());
            for (IrisBlockVector position : boulder.getDetails().fixtures().keySet()) {
                assertNotNull(read.getStates().get(position));
                assertEquals(new Gson().toJson(boulder.getStates().get(position).getProperties()), new Gson().toJson(read.getStates().get(position).getProperties()));
            }
        }
    }

    private static List<IrisBlockVector> positions(IrisObject object, String material) {
        List<IrisBlockVector> positions = new ArrayList<>();
        object.getBlocks().forEach((position, state) -> {
            if (material.equals(state.materialKey())) {
                positions.add(position);
            }
        });
        return positions;
    }

    private IrisObject boulder(String decoration, int variant) {
        return fixture.written("{\"variants\":8,\"materials\":[{\"role\":\"rock\",\"block\":\"minecraft:stone\"}],"
                + "\"parts\":[{\"blob\":{\"radius\":2}}],\"decorations\":[" + decoration + "]}").previewVariant(variant).orElseThrow();
    }
}
