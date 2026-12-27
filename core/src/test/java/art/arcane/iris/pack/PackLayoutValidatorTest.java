/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.pack;

import art.arcane.iris.structure.object.IrisObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PackLayoutValidatorTest {
    private static final String STONES = "\"objects\":[{\"place\":[\"stone\",\"procedural/altar\"]}]";

    @Rule
    public TemporaryFolder pack = new TemporaryFolder();

    @Test
    public void aCompleteLayoutPasses() throws IOException {
        write("snippet/layout-fence/low.json", "{\"blocks\":{\"palette\":[{\"block\":\"minecraft:oak_fence\"}]},\"height\":1}");

        assertEquals(List.of(), validate("""
                {"layout":{"decay":[0,0.4],"site":{"pattern":"RING","count":[8,12],"spacing":2,"gaps":0.1,"fence":"snippet/layout-fence/low",%s}}}""".formatted(STONES)));
    }

    @Test
    public void aStructureHasExactlyOneLayout() throws IOException {
        assertError("has no layout", "{\"maxSizeChunks\":3}");
        assertError("must set exactly one of town, compound, site, dungeon, assembly.", "{\"layout\":{}}");
        assertError("but sets compound and site", "{\"layout\":{\"compound\":{},\"site\":{%s}}}".formatted(STONES));
    }

    @Test
    public void anAssemblyIsCheckedAgainstTheDoorsOfItsObjects() throws IOException {
        new IrisObject(9, 6, 9).write(Files.createDirectories(pack.getRoot().toPath().resolve("objects")).resolve("stone.iob").toFile());
        String assembly = "{\"maxSizeChunks\":%d,\"layout\":{\"assembly\":{\"count\":[2,4],\"start\":[{\"place\":[\"stone\"]}],\"pieces\":[%s]}}}";

        assertError("layout.assembly.start is required.", "{\"layout\":{\"assembly\":{}}}");
        assertError("layout.assembly.cover must be between 1 and 32.", "{\"layout\":{\"assembly\":{\"start\":[{\"place\":[\"stone\"]}],\"cover\":0}}}");
        assertError("layout.assembly.start[0].place[0] 'stone' has no doors. List them in doors/stone.json.", assembly.formatted(4, "{\"place\":[\"stone\"]}"));

        assertEquals("a start alone needs none", List.of(), validate("{\"layout\":{\"assembly\":{\"count\":1,\"buried\":true,\"start\":[{\"place\":[\"stone\"]}]}}}"));

        write("doors/stone.json", "{\"doors\":[{\"side\":\"SOUTH\",\"position\":{\"x\":4,\"y\":1,\"z\":8}},{\"side\":\"NORTH\",\"position\":{\"x\":4,\"y\":1,\"z\":0}}]}");
        write("snippet/layout-piece/hall.json", "{\"place\":[\"stone\"],\"min\":5}");
        write("snippet/layout-piece/halls.json", "[{\"place\":[\"stone\"],\"min\":1},{\"place\":[\"stone\"],\"min\":1}]");
        assertEquals(List.of(), validate(assembly.formatted(4, "\"snippet/layout-piece/halls\"")));
        assertEquals(List.of(), validate("{\"layout\":{\"assembly\":{\"start\":[{\"place\":[\"stone\"]}],\"pieces\":[{\"place\":[\"stone\"]}]}}}"));
        assertError("layout.assembly.count allows at most 4 pieces, but the start and every min make 6.", assembly.formatted(4, "\"snippet/layout-piece/hall\""));
    }

    @Test
    public void whatLeadsFromRoomToRoomNeedsTwoDoors() throws IOException {
        new IrisObject(5, 5, 5).write(Files.createDirectories(pack.getRoot().toPath().resolve("objects")).resolve("stone.iob").toFile());
        String dungeon = "{\"maxSizeChunks\":4,\"layout\":{\"dungeon\":{\"passages\":[{\"place\":[\"stone\"]}],\"caps\":[{\"place\":[\"stone\"]}]}}}";
        assertError("layout.dungeon.passages[0].place[0] 'stone' has no doors. List them in doors/stone.json.", dungeon);
        assertError("layout.dungeon.caps[0].place[0] 'stone' has no doors. List them in doors/stone.json.", dungeon);

        write("doors/stone.json", "{\"doors\":[{\"side\":\"SOUTH\",\"position\":{\"x\":2,\"y\":1,\"z\":4}}]}");
        assertError("layout.dungeon.passages[0].place[0] 'stone' has one door, and a way through it takes two. List them in doors/stone.json.", dungeon);

        write("doors/stone.json", "{\"doors\":[{\"side\":\"SOUTH\",\"position\":{\"x\":2,\"y\":1,\"z\":4}},{\"side\":\"NORTH\",\"position\":{\"x\":2,\"y\":1,\"z\":0}}]}");
        assertEquals(List.of(), validate(dungeon));
    }

    @Test
    public void everyMistakeNamesItsField() throws IOException {
        for (Map.Entry<String, String> mistake : Map.of(
                "\"pattern\":\"SPIRAL\"", "layout.site.pattern must be one of RING, GRID, AXIS, SCATTER.",
                "\"count\":[4,4000]", "layout.site.count must be between 1 and 256.",
                "\"count\":\"many\"", "layout.site.count must be a number or a [lowest, highest] range.",
                "\"rings\":0", "layout.site.rings must be between 1 and 8.",
                "\"rings\":\"two\"", "layout.site.rings must be a number.",
                "\"center\":[{\"place\":[]}]", "layout.site.center[0].place needs at least 1 entry.",
                "\"center\":[{\"weight\":2}]", "layout.site.center[0].place is required.",
                "\"center\":[{\"place\":[\"gone\"]}]", "layout.site.center[0].place[0] references missing object 'gone'.",
                "\"fence\":\"snippet/layout-fence/gone\"", "layout.site.fence references missing or invalid snippet 'snippet/layout-fence/gone'.")
                .entrySet()) {
            assertError(mistake.getValue(), "{\"layout\":{\"site\":{%s,%s}}}".formatted(STONES, mistake.getKey()));
        }
        assertError("layout.site needs objects or a center.", "{\"layout\":{\"site\":{}}}");
        assertEquals(List.of(), validate("{\"layout\":{\"site\":{\"center\":[{\"place\":[\"stone\"]}]}}}"));
        assertError("layout.decay must be between 0 and 1.", "{\"layout\":{\"decay\":3,\"site\":{%s}}}".formatted(STONES));
        assertError("layout.themes[0].weight must be between 1 and 1000.", "{\"layout\":{\"themes\":[{\"weight\":0,\"materials\":[{}]}],\"site\":{%s}}}".formatted(STONES));
        assertError("layout.site.center[0].weight must be between 1 and 1000.", "{\"layout\":{\"site\":{\"center\":[{\"place\":[\"stone\"],\"weight\":5000}],%s}}}".formatted(STONES));
        assertError("layout.site.center[0].max must be between 0 and 256.", "{\"layout\":{\"site\":{\"center\":[{\"place\":[\"stone\"],\"max\":300}],%s}}}".formatted(STONES));
    }

    @Test
    public void aDungeonIsCheckedDownToItsFurniture() throws IOException {
        write("snippet/procedural-furniture/shelf.json", "{\"at\":\"WALL\",\"blocks\":[{\"fixture\":{\"block\":\"minecraft:bookshelf\"}}]}");
        String dungeon = "{\"layout\":{\"dungeon\":{\"count\":[4,9],\"entrance\":{\"way\":\"SHAFT\",\"top\":[{\"place\":[\"stone\"]}]},%s}}}";

        assertEquals(List.of(), validate("{\"layout\":{\"dungeon\":{}}}"));
        assertEquals(List.of(), validate(dungeon.formatted("""
                "chambers":[{"shape":"ROUND","width":[7,11],"zone":[0.2,1],"furniture":["snippet/procedural-furniture/shelf",{"at":"CORNER","count":[[0,1],[1,3]],"blocks":[{"form":"SLAB"}]}]}],
                "contents":[{"area":"END","at":"FAR_WALL","objects":[{"place":["stone"]}]}]""")));
        assertError("layout.dungeon.chambers[0].min must be between 0 and 64.", dungeon.formatted("\"chambers\":[{\"min\":65}]"));
        assertError("layout.dungeon.chambers[0].furniture[0].row must be between 1 and 64.", dungeon.formatted("\"chambers\":[{\"furniture\":[{\"row\":0,\"blocks\":[{}]}]}]"));
        assertError("layout.dungeon.chambers[0].furniture[0].blocks[0].out must be between -64 and 64.",
                dungeon.formatted("\"chambers\":[{\"furniture\":[{\"blocks\":[{\"out\":90}]}]}]"));
        for (Map.Entry<String, String> mistake : Map.of(
                "\"levels\":40", "layout.dungeon.levels must be between 1 and 6.",
                "\"corridors\":[{\"style\":\"PIPE\"}]", "layout.dungeon.corridors[0].style must be one of VAULT, TUNNEL, BURROW, CANAL, CHASM.",
                "\"chambers\":[{\"width\":[2,300]}]", "layout.dungeon.chambers[0].width must be between 5 and 48.",
                "\"chambers\":[{\"furniture\":[{\"at\":\"ATTIC\",\"blocks\":[{}]}]}]", "layout.dungeon.chambers[0].furniture[0].at must be one of ",
                "\"rooms\":[{\"place\":[\"gone\"]}]", "layout.dungeon.rooms[0].place[0] references missing object 'gone'.",
                "\"contents\":[{\"furniture\":[{\"when\":{\"param\":\"age\"},\"blocks\":[{}]}]}]", "layout.dungeon.contents[0].furniture[0].when.param names a param, and a layout has none.",
                "\"contents\":[{\"objects\":[{\"place\":[\"gone\"]}]}]", "layout.dungeon.contents[0].objects[0].place[0] references missing object 'gone'.")
                .entrySet()) {
            assertError(mistake.getValue(), dungeon.formatted(mistake.getKey()));
        }
    }

    @Test
    public void aSnippetThatHoldsAListStandsForItsEntriesInsideAList() throws IOException {
        write("snippet/layout-piece/houses.json", "[{\"place\":[\"stone\"]},{\"place\":[\"procedural/altar\"]}]");
        write("snippet/layout-piece/broken.json", "[{\"place\":[\"stone\"]},{\"place\":[\"gone\"]}]");
        write("snippet/layout-piece/none.json", "[]");
        write("snippet/layout-fence/several.json", "[{\"height\":1},{\"height\":2}]");

        assertEquals(List.of(), validate("{\"layout\":{\"site\":{\"objects\":[\"snippet/layout-piece/houses\"]}}}"));
        assertError("layout.site.objects[0][1].place[0] references missing object 'gone'.", "{\"layout\":{\"site\":{\"objects\":[\"snippet/layout-piece/broken\"]}}}");
        assertError("layout.site needs objects or a center.", "{\"layout\":{\"site\":{\"objects\":[\"snippet/layout-piece/none\"]}}}");
        assertError("layout.site.fence references snippet 'snippet/layout-fence/several', which holds several entries, and only a list can take those.",
                "{\"layout\":{\"site\":{\"fence\":\"snippet/layout-fence/several\",%s}}}".formatted(STONES));
    }

    @Test
    public void nothingInALayoutMayAskForAParam() throws IOException {
        write("snippet/procedural-furniture/shelf.json", "[{\"when\":{\"param\":\"age\",\"min\":1},\"blocks\":[{\"fixture\":\"snippet/procedural-fixture/loot\"}]}]");
        write("snippet/procedural-fixture/loot.json", "{\"when\":{\"param\":\"rich\"}}");
        String dungeon = "{\"layout\":{\"dungeon\":{%s}}}";

        assertError("layout.dungeon.contents[0].furniture[0][0].when.param names a param, and a layout has none.",
                dungeon.formatted("\"contents\":[{\"furniture\":[\"snippet/procedural-furniture/shelf\"]}]"));
        assertError("layout.dungeon.contents[0].furniture[0][0].blocks[0].fixture.when.param names a param, and a layout has none.",
                dungeon.formatted("\"contents\":[{\"furniture\":[\"snippet/procedural-furniture/shelf\"]}]"));
        assertError("layout.dungeon.contents[0].furniture[0].count takes a number from the param size, and a layout has none.",
                dungeon.formatted("\"contents\":[{\"furniture\":[{\"count\":{\"param\":\"size\"},\"blocks\":[{}]}]}]"));
        assertError("layout.dungeon.contents[0].furniture[0].row takes a number from the param size, and a layout has none.",
                dungeon.formatted("\"contents\":[{\"furniture\":[{\"row\":[1,{\"param\":\"size\"}],\"blocks\":[{}]}]}]"));
        assertError("layout.dungeon.overgrowth[0].length takes a number from the param size, and a layout has none.",
                dungeon.formatted("\"overgrowth\":[{\"length\":{\"param\":\"size\"}}]"));
        assertError("layout.dungeon.overgrowth[0].when.param names a param, and a layout has none.",
                dungeon.formatted("\"overgrowth\":[{\"when\":{\"param\":\"size\"}}]"));
        assertEquals("the params of a theme go to the objects", List.of(),
                validate("{\"layout\":{\"themes\":[{\"materials\":[{}],\"params\":[{\"name\":\"width\",\"value\":{\"param\":\"depth\"}}]}],\"dungeon\":{}}}"));
        assertEquals(List.of(), validate(dungeon.formatted("\"overgrowth\":[{\"when\":{\"theme\":\"old\",\"decay\":{\"from\":0.2}},\"length\":[1,3]}]")));
    }

    @Test
    public void aTownIsCheckedDownToItsFields() throws IOException {
        String town = "{\"layout\":{\"town\":{\"buildings\":[{\"place\":[\"stone\"],\"min\":1,\"max\":1}],%s}}}";
        assertEquals(List.of(), validate(town.formatted("\"count\":[4,6],\"fields\":[{\"width\":[12,20],\"zone\":[0.5,1],\"objects\":[{\"place\":[\"stone\"]}]}],\"road\":{\"width\":5}")));
        assertError("layout.town.buildings is required.", "{\"layout\":{\"town\":{}}}");
        assertError("layout.town.count must be between 1 and 200.", town.formatted("\"count\":0"));
        assertError("layout.town.road.width must be between 1 and 11.", town.formatted("\"road\":{\"width\":40}"));
        assertError("layout.town.fields[0].max must be between 0 and 64.", town.formatted("\"fields\":[{\"max\":65}]"));
        assertError("layout.town.fields[0].width must be between 3 and 48.", town.formatted("\"fields\":[{\"width\":[12,90]}]"));
        assertError("layout.town.gardens[0].objects[0].place[0] references missing object 'gone'.", town.formatted("\"gardens\":[{\"objects\":[{\"place\":[\"gone\"]}]}]"));
    }

    @Test
    public void onlyAssembliesAndTheBuildingsOfATownFollowTheGround() throws IOException {
        assertError("layout.site.objects[0].followGround only works in an assembly and for the buildings of a town. Everything else gets level ground.",
                "{\"layout\":{\"site\":{\"objects\":[{\"place\":[\"stone\"],\"followGround\":true}]}}}");
        assertEquals(List.of(), validate("{\"layout\":{\"site\":{\"objects\":[{\"place\":[\"stone\"],\"followGround\":false}]}}}"));
        assertEquals(List.of(), validate("{\"layout\":{\"assembly\":{\"count\":1,\"start\":[{\"place\":[\"stone\"],\"sink\":1,\"followGround\":true}]}}}"));
        assertEquals(List.of(), validate("{\"layout\":{\"town\":{\"buildings\":[{\"place\":[\"stone\"],\"followGround\":true}]}}}"));
    }

    @Test
    public void nothingIsLaidOrOpenedOnKeptLand() throws IOException {
        String kept = "{\"layout\":{\"site\":{\"ground\":\"KEEP\",\"center\":[{\"place\":[\"stone\"],\"sink\":4}]%s}}}";
        assertEquals(List.of(), validate(kept.formatted("")));
        for (String laid : List.of("path", "steps", "floor", "retaining")) {
            assertError("layout.site." + laid + " has no place on ground KEEP, which leaves the land as it is.",
                    kept.formatted(",\"" + laid + "\":{\"palette\":[{\"block\":\"gravel\"}]}"));
        }
        assertError("layout.site.fence has no place on ground KEEP, which leaves the land as it is.", kept.formatted(",\"fence\":{\"blocks\":{\"palette\":[{\"block\":\"oak_fence\"}]}}"));
        assertError("layout.compound.ground can not be KEEP. Only a site leaves the land as it is.", "{\"layout\":{\"compound\":{\"ground\":\"KEEP\",\"main\":[{\"place\":[\"stone\"]}]}}}");
        write("doors/stone.json", "{\"doors\":[{\"side\":\"SOUTH\",\"position\":{\"x\":1,\"y\":0,\"z\":2}}]}");
        new IrisObject(3, 3, 3).write(Files.createDirectories(pack.getRoot().toPath().resolve("objects")).resolve("stone.iob").toFile());
        assertError("layout.site.center places 'stone', which has doors, and nothing leads to them on ground KEEP.", kept.formatted(""));
    }

    private void assertError(String expected, String structure) throws IOException {
        List<String> errors = validate(structure);
        assertTrue(expected + " in " + errors, errors.stream().anyMatch(error -> error.contains(expected)));
    }

    private List<String> validate(String structure) throws IOException {
        write("structures/circle.json", structure);
        List<String> errors = new ArrayList<>();
        PackStructurePlacementValidator.validateLayouts(pack.getRoot(), pack.getRoot().toPath().resolve("structures").toFile(), Set.of("stone"), errors);
        return errors;
    }

    private void write(String path, String content) throws IOException {
        Path file = pack.getRoot().toPath().resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
