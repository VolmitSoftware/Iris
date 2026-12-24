package art.arcane.iris.pack;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.cave.IrisCaveProfile;
import art.arcane.iris.generation.procedural.part.ProceduralFixture;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.structure.layout.IrisLayoutPiece;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.world.loot.IrisLootTable;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class PackReferencesTest {
    @Rule public TemporaryFolder root = new TemporaryFolder();

    private void file(String name, String value) throws IOException {
        var path = root.getRoot().toPath().resolve(name);
        Files.createDirectories(path.getParent());
        Files.writeString(path, value);
    }

    @Test public void tracksFieldsAndWeightedKeysWithoutMatchingUnrelatedStrings() throws Exception {
        file("regions/wet.json", """
                {"caveBiomes":["moss",{"biome":"missing","weight":2}]}
                """);
        file("biomes/moss.json", """
                {"name":"moss","caves":["room"],"caveProfile":"snippet/base",
                 "objects":[{"place":["moss","procedural/tree"]}]}
                """);
        file("objects/moss.iob", "");
        file("procedural/tree.json", "{}");
        file("snippet/cave-profile/base.json", "{}");
        file("caves/room.json", "{\"biome\":\"moss\"}");
        var index = new PackReferences(root.getRoot().toPath(), Map.of(IrisRegion.class,"regions",
                IrisBiome.class,"biomes", IrisCave.class,"caves", IrisCaveProfile.class,"snippet/cave-profile",
                IrisObject.class,"objects", Object.class,"procedural"));
        assertEquals(4, index.uses("biomes/moss").size());
        assertEquals(2, index.users("biomes/moss").size());
        assertEquals(1, index.users("snippet/cave-profile/base").size());
        assertEquals("objects[0].place[1]", index.users("procedural/tree").getFirst().field());
        assertEquals("Missing biomes/missing", index.problem("regions/wet"));
        assertEquals(List.of("caves/room","biomes/moss","caves/room"), index.cycle("caves/room"));
        assertNull(index.problem("biomes/moss"));
    }

    @Test public void aSnippetThatHoldsAListLinksWhatItsEntriesUse() throws Exception {
        file("snippet/layout-piece/houses.json", "[{\"place\":[\"hut\"]},{\"place\":[\"procedural/house\"]}]");
        file("objects/hut.iob", "");
        file("procedural/house.json", "{}");
        var index = new PackReferences(root.getRoot().toPath(), Map.of(IrisLayoutPiece.class, "snippet/layout-piece",
                IrisObject.class, "objects", Object.class, "procedural"));
        assertNull(index.problem("snippet/layout-piece/houses"));
        assertEquals("[0].place[0]", index.users("objects/hut").getFirst().field());
        assertEquals("[1].place[0]", index.users("procedural/house").getFirst().field());
    }

    @Test public void settingsThatAlsoTakeOtherValuesOnlyLinkFilesThatExist() throws Exception {
        file("biomes/moss.json", """
                {"deposits":[{"includedBiomes":["moss","minecraft:plains"],"palette":[{"block":"stone"},{"block":"ore"}]}]}
                """);
        file("biomes/ridge.json", "{\"deposits\":[{\"includedBiomes\":[\"moss\"]}]}");
        file("blocks/ore.json", "{}");
        var index = new PackReferences(root.getRoot().toPath(), Map.of(IrisBiome.class, "biomes", IrisBlockData.class, "blocks"));
        assertEquals(List.of("deposits[0].includedBiomes[0]", "deposits[0].palette[1].block"),
                index.uses("biomes/moss").stream().map(PackReferences.Link::field).toList());
        assertEquals(2, index.users("biomes/moss").size());
        assertNull(index.problem("biomes/moss"));
    }

    @Test public void lootOfAFixtureLinksTheTablesOfThePack() throws Exception {
        file("snippet/procedural-fixture/chest.json", "{\"loot\":[\"crypt/rare\",\"minecraft:chests/igloo_chest\"]}");
        file("loot/crypt/rare.json", "{}");
        var index = new PackReferences(root.getRoot().toPath(), Map.of(ProceduralFixture.class, "snippet/procedural-fixture", IrisLootTable.class, "loot"));
        assertEquals("loot[0]", index.users("loot/crypt/rare").getFirst().field());
        assertNull(index.problem("snippet/procedural-fixture/chest"));
    }
}
