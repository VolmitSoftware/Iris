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

package art.arcane.iris.generation.procedural;

import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.pack.ProceduralObjectValidator;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectFixture;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** Bakes parts drawn layer by layer and compares them with the same blocks written one by one. */
public class PartDrawingTest {
    private static final String HUT_LEGEND = """
            "legend":[{"symbol":"#","role":"wall"},{"symbol":"_","role":"floor"},{"symbol":".","clear":true},
             {"symbol":"^>v<","role":"roof","form":"STAIRS"},{"symbol":"n","role":"roof","form":"STAIRS","turn":180,"upper":true},
             {"symbol":"-","role":"trim","form":"SLAB"},{"symbol":"b","fixture":{"block":"minecraft:red_bed","marker":"sleeper"}}]""";
    private static ProceduralFixture fixture;

    @BeforeClass
    public static void bindPlatform() throws Exception {
        fixture = ProceduralFixture.bind();
    }

    @AfterClass
    public static void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    private static String recipe(String parts, String settings) {
        return "{\"variants\":1,\"seed\":4," + BuildingWalkTest.MATERIALS + ",\"parts\":[" + parts + "]" + settings + "}";
    }

    private static IrisObject bake(String... parts) {
        return fixture.written(recipe(String.join(",", parts), "")).bake(ProceduralInputs.NONE, 1).orElseThrow();
    }

    /** The blocks by where they are from the spot the object stands on. */
    private static Map<List<Integer>, String> blocks(IrisObject object) {
        Map<List<Integer>, String> blocks = new HashMap<>();
        object.getBlocks().forEach((position, state) -> blocks.put(List.of(position.getBlockX() - object.getDetails().origin().getBlockX(),
                position.getBlockY() - object.getDetails().origin().getBlockY(), position.getBlockZ() - object.getDetails().origin().getBlockZ()), state.key()));
        return blocks;
    }

    private static void assertSame(IrisObject expected, IrisObject actual) {
        assertEquals(new TreeMap<>(blocks(expected).entrySet().stream().collect(Collectors.toMap(block -> block.getKey().toString(), Map.Entry::getValue))),
                new TreeMap<>(blocks(actual).entrySet().stream().collect(Collectors.toMap(block -> block.getKey().toString(), Map.Entry::getValue))));
        assertEquals(expected.getDetails().cleared().size(), actual.getDetails().cleared().size());
    }

    private static String drawing(String layers) {
        return "{\"drawing\":{" + HUT_LEGEND + ",\"layers\":[" + layers + "]}}";
    }

    @Test
    public void rowsRunFromTheBackToTheFrontAndLayersFromTheGroundUp() {
        IrisObject drawn = bake(drawing("{\"rows\":[\"#_ \",\"  -\"]},{\"rows\":[\" # \"]}"));

        assertSame(bake("{\"role\":\"wall\",\"blocks\":[{\"right\":-1,\"out\":-1},{\"right\":0,\"out\":-1,\"role\":\"floor\"},{\"right\":1,\"out\":0,\"role\":\"trim\",\"form\":\"SLAB\"},"
                + "{\"right\":0,\"up\":1,\"out\":-1}]}"), drawn);
    }

    @Test
    public void fourCharactersStandForTheFourTurns() {
        IrisObject drawn = bake(drawing("{\"rows\":[\"^>v<n\"]}"));

        assertSame(bake("{\"role\":\"roof\",\"blocks\":[{\"right\":-2,\"form\":\"STAIRS\"},{\"right\":-1,\"form\":\"STAIRS\",\"turn\":90},{\"right\":0,\"form\":\"STAIRS\",\"turn\":180},"
                + "{\"right\":1,\"form\":\"STAIRS\",\"turn\":270},{\"right\":2,\"form\":\"STAIRS\",\"turn\":180,\"upper\":true}]}"), drawn);
    }

    @Test
    public void aLayerRepeatsForItsHeightAndItsOffsetStandsForEmptyBorders() {
        IrisObject written = bake(drawing("{\"rows\":[\"####\",\"#__#\",\"####\"]},{\"rows\":[]},{\"rows\":[\"    \",\"  ##\"]},{\"rows\":[\"    \",\"  ##\"]},{\"rows\":[\"    \",\"  ##\"]}"));

        assertSame(written, bake(drawing("{\"rows\":[\"####\",\"#__#\",\"####\"]},{},{\"height\":3,\"right\":2,\"out\":1,\"rows\":[\"##\"]}")));
        assertEquals(10 + 2 + 6, blocks(written).size());
        assertEquals(5, written.getH());
    }

    @Test
    public void aSpaceLeavesWhatStandsThereAndAClearCellTakesItAway() {
        String house = "{\"role\":\"wall\",\"box\":{\"width\":5,\"height\":3,\"depth\":5}}";
        IrisObject drawn = bake(house, drawing("{},{\"height\":2,\"rows\":[\"     \",\" ... \",\" ... \",\"     \",\"  ^  \"]}"));

        assertSame(bake(house, "{\"mode\":\"CARVE\",\"offset\":{\"y\":1},\"box\":{\"width\":3,\"height\":2,\"depth\":2}}",
                "{\"role\":\"roof\",\"blocks\":[{\"up\":1,\"out\":2,\"form\":\"STAIRS\"},{\"up\":2,\"out\":2,\"form\":\"STAIRS\"}]}"), drawn);
        assertEquals(75 - 12, blocks(drawn).size());
        assertEquals(0, drawn.getDetails().cleared().size());
    }

    @Test
    public void aClearCellBelowTheGroundIsDugOut() {
        String cellar = "{\"rows\":[\"###\",\"###\",\"###\"]},{\"height\":3,\"rows\":[\"###\",\"#.#\",\"###\"]}";
        IrisObject drawn = bake("{\"offset\":{\"y\":-3}," + drawing(cellar).substring(1));

        IrisBlockVector ground = drawn.getDetails().origin();
        assertEquals(Set.of(List.of(0, -2, 0), List.of(0, -1, 0)), drawn.getDetails().cleared().stream()
                .map(cell -> List.of(cell.getBlockX() - ground.getBlockX(), cell.getBlockY() - ground.getBlockY(), cell.getBlockZ() - ground.getBlockZ()))
                .collect(Collectors.toSet()));
        assertEquals(9 + 3 * 8, blocks(drawn).size());
    }

    @Test
    public void aMaterialIsCutToTheBlocksItNames() {
        String cloth = "{\"role\":\"cloth\",\"block\":\"minecraft:white_wool\",\"forms\":{\"slab\":\"minecraft:white_carpet\"}}";
        String stripe = "{\"role\":\"stripe\",\"block\":\"minecraft:%s_wool\",\"forms\":{\"slab\":\"minecraft:%s_carpet\"}}";
        IrisObject drawn = fixture.written("{\"variants\":1,\"themes\":[{\"name\":\"green\",\"materials\":[" + stripe.formatted("green", "green") + "]}],"
                + "\"materials\":[" + cloth + "," + stripe.formatted("red", "red") + "],\"parts\":[{\"drawing\":{\"legend\":[{\"symbol\":\"w\",\"role\":\"cloth\"},"
                + "{\"symbol\":\"-\",\"role\":\"cloth\",\"form\":\"SLAB\"},{\"symbol\":\"~\",\"role\":\"stripe\",\"form\":\"SLAB\"}],"
                + "\"layers\":[{\"rows\":[\"www\"]},{\"rows\":[\"-w~\"]}]}}]}").bake(ProceduralInputs.NONE, 1).orElseThrow();

        assertEquals("minecraft:white_carpet", blocks(drawn).get(List.of(-1, 1, 0)));
        assertEquals("minecraft:white_wool", blocks(drawn).get(List.of(0, 1, 0)));
        assertEquals("minecraft:green_carpet", blocks(drawn).get(List.of(1, 1, 0)));
    }

    @Test
    public void aBedBringsItsOtherHalfOntoAClearCell() {
        IrisObject drawn = bake("{\"role\":\"wall\",\"box\":{\"width\":3,\"height\":1,\"depth\":3}}", drawing("{\"rows\":[\"...\",\".b.\",\"...\"]}"));

        assertSame(bake("{\"blocks\":[{\"fixture\":{\"block\":\"minecraft:red_bed\"}}]}"), drawn);
        assertEquals(List.of("sleeper"), drawn.getDetails().fixtures().values().stream().map(ObjectFixture::marker).filter(Objects::nonNull).toList());
    }

    @Test
    public void aBlockCutFromAMaterialKeepsItsMarker() {
        IrisObject placed = bake("{\"role\":\"wall\",\"blocks\":[{},{\"right\":1,\"form\":\"STAIRS\",\"marker\":\"cushion\"}]}");
        IrisObject drawn = fixture.written("{\"variants\":1,\"materials\":[{\"role\":\"wall\",\"block\":\"minecraft:stone_bricks\"}],\"parts\":[{\"role\":\"wall\",\"drawing\":{"
                + "\"legend\":[{\"symbol\":\"#\"},{\"symbol\":\"c\",\"form\":\"STAIRS\",\"marker\":\"cushion\"}],\"layers\":[{\"rows\":[\"#c\"]}]}}]}").bake(ProceduralInputs.NONE, 1).orElseThrow();

        for (IrisObject object : List.of(placed, drawn)) {
            assertEquals(1, object.getDetails().fixtures().size());
            object.getDetails().fixtures().forEach((position, held) -> {
                assertEquals("cushion", held.marker());
                assertTrue(object.getBlocks().get(position).key().contains("_stairs"));
            });
        }
    }

    @Test
    public void aTurnedDrawingTurnsAroundItsSpotLikeABox() {
        for (int width = 3; width <= 6; width++) {
            for (int depth = 3; depth <= 6; depth++) {
                String rows = "\"" + "#".repeat(width) + "\",\"" + "#".repeat(width - 1) + ">\"" + ",\"".repeat(depth - 2).replace(",\"", ",\"" + "#".repeat(width) + "\"");
                for (int turn = 0; turn < 360; turn += 90) {
                    IrisObject drawn = bake("{\"turn\":" + turn + ",\"drawing\":{" + HUT_LEGEND + ",\"layers\":[{\"rows\":[" + rows + "]}]}}");
                    IrisObject box = bake("{\"turn\":" + turn + ",\"role\":\"wall\",\"box\":{\"width\":" + width + ",\"height\":1,\"depth\":" + depth + "}}");
                    String name = width + "x" + depth + " turned " + turn;
                    assertEquals(name, blocks(box).keySet(), blocks(drawn).keySet());
                    assertEquals(name, List.of(List.of("east", "south", "west", "north").get(turn / 90)), blocks(drawn).values().stream().filter(state -> state.contains("_stairs"))
                            .map(state -> state.replaceAll(".*facing=(\\w+).*", "$1")).toList());
                }
            }
        }
    }

    @Test
    public void aMirroredPartSwapsLeftAndRight() {
        String drawing = drawing("{\"rows\":[\"^>v<#\",\"_\"]}");
        String mirrored = drawing("{\"rows\":[\"#>v<^\",\"    _\"]}");
        for (int turn = 0; turn < 360; turn += 90) {
            String turned = "{\"turn\":" + turn + ",";
            assertSame(bake(turned + mirrored.substring(1)), bake(turned + "\"mirror\":true," + drawing.substring(1)));
        }
        assertSame(bake("{\"role\":\"wall\",\"turn\":90,\"blocks\":[{\"right\":-2,\"out\":1,\"form\":\"STAIRS\",\"turn\":270},{\"right\":-3}]}"),
                bake("{\"role\":\"wall\",\"turn\":90,\"mirror\":true,\"blocks\":[{\"right\":2,\"out\":1,\"form\":\"STAIRS\",\"turn\":90},{\"right\":3}]}"));
        assertSame(bake("{\"role\":\"wall\",\"box\":{\"width\":4,\"depth\":3}}"), bake("{\"role\":\"wall\",\"mirror\":true,\"box\":{\"width\":4,\"depth\":3}}"));
    }

    @Test
    public void aMirroredBuildingIsTheSameHouseTheOtherWayRound() {
        String house = "\"building\":{\"footprint\":\"L\",\"width\":13,\"depth\":11,\"storeys\":2}}";
        IrisObject plain = bake("{" + house);
        IrisObject mirrored = bake("{\"mirror\":true," + house);

        Map<List<Integer>, String> expected = new HashMap<>();
        blocks(plain).forEach((at, state) -> expected.put(List.of(-at.get(0), at.get(1), at.get(2)), kind(state)));
        Map<List<Integer>, String> actual = new HashMap<>();
        blocks(mirrored).forEach((at, state) -> actual.put(at, kind(state)));
        assertEquals(Set.of(), difference(expected, actual));
    }

    /** The block and whether it is a door's or stair's, without the side it faces. */
    private static String kind(String state) {
        return state.replaceAll("\\[.*", "");
    }

    private static Set<String> difference(Map<List<Integer>, String> expected, Map<List<Integer>, String> actual) {
        Set<String> all = new TreeSet<>();
        Stream.concat(expected.keySet().stream(), actual.keySet().stream()).filter(at -> !Objects.equals(expected.get(at), actual.get(at)))
                .forEach(at -> all.add(at + ": " + expected.get(at) + " -> " + actual.get(at)));
        return all;
    }

    @Test
    public void aWholeBlockStaysUprightUntilItIsTurned() {
        String logs = "{\"drawing\":{\"legend\":[{\"symbol\":\"|\",\"role\":\"beam\"},{\"symbol\":\"=\",\"role\":\"beam\",\"turn\":90}],\"layers\":[{\"rows\":[\"|=\"]}]}}";
        IrisObject drawn = fixture.written("{\"variants\":1,\"materials\":[{\"role\":\"beam\",\"block\":\"minecraft:oak_log\"}],\"parts\":[" + logs + "]}").bake(ProceduralInputs.NONE, 1).orElseThrow();

        assertEquals(Map.of(List.of(-1, 0, 0), "minecraft:oak_log[axis=y]", List.of(0, 0, 0), "minecraft:oak_log[axis=x]"), blocks(drawn));
    }

    @Test
    public void whatHasNoRoleTakesThatOfThePartAndChildrenStandOnTop() {
        IrisObject drawn = bake("{\"role\":\"trim\",\"drawing\":{\"legend\":[{\"symbol\":\"x\"}],\"layers\":[{\"height\":100,\"rows\":[\"x\"]}]},\"children\":[{\"role\":\"roof\",\"box\":{\"width\":1,\"height\":1,\"depth\":1}}]}");

        assertEquals(101, drawn.getH());
        assertEquals("minecraft:trim_block", blocks(drawn).get(List.of(0, 99, 0)));
        assertEquals("minecraft:roof_block", blocks(drawn).get(List.of(0, 100, 0)));
    }

    @Test
    public void itsRolesCountAsUsed() {
        String drawing = "{\"drawing\":{\"legend\":[{\"symbol\":\"x\",\"role\":\"shingle\"}],\"layers\":[{\"rows\":[\"x\"]}]}}";
        String recipe = "{\"variants\":1,\"materials\":[{\"role\":\"shingle\"}],\"themes\":[{\"materials\":[{\"role\":\"shingle\",\"block\":\"minecraft:stone\"}]}],\"rootRole\":\"shingle\",\"wear\":{\"keep\":[\"shingle\"]},\"parts\":[" + drawing + "]}";

        ProceduralObjectValidator.validateRecipe(fixture.written(recipe).definition());
    }

    @Test
    public void aMistakeIsNamedByItsLayerAndRow() {
        String wall = "\"legend\":[{\"symbol\":\"#\"}]";
        assertRefused(".layers[1].rows[2]: the legend has no x (character 3)", wall + ",\"layers\":[{},{\"rows\":[\"#\",\"\",\"##x\"]}]");
        assertRefused(".layers[0].rows[1] reaches 129 blocks to the right, 128 is the most", wall + ",\"layers\":[{\"right\":9,\"rows\":[\"#\",\"" + "#".repeat(120) + "\"]}]");
        assertRefused(".layers[2] has 130 rows with those left out before them, 128 is the most", wall + ",\"layers\":[{},{},{\"out\":128,\"rows\":[\"#\",\"#\"]}]");
        assertRefused(".layers are 129 blocks high, 128 is the most", wall + ",\"layers\":[{\"height\":128,\"rows\":[\"#\"]},{}]");
        assertRefused(".layers is empty", wall);
        assertRefused(".layers[0] is empty", wall + ",\"layers\":[null]");
        assertRefused(".layers place nothing", wall + ",\"layers\":[{\"rows\":[\"  \"]}]");
        assertRefused(".legend is empty", "\"layers\":[{\"rows\":[\"#\"]}]");
        assertRefused(".legend[1] is empty", "\"legend\":[{\"symbol\":\"#\"},null],\"layers\":[{\"rows\":[\"#\"]}]");
        assertRefused(".legend[0]: symbol must be 1 character, or 4 for the four turns, and no space", "\"legend\":[{}],\"layers\":[{\"rows\":[\"#\"]}]");
        assertRefused(".legend[0]: symbol must be 1 character, or 4 for the four turns, and no space", "\"legend\":[{\"symbol\":\"^v\"}],\"layers\":[{\"rows\":[\"#\"]}]");
        assertRefused(".legend[0]: symbol must be 1 character, or 4 for the four turns, and no space", "\"legend\":[{\"symbol\":\" \"}],\"layers\":[{\"rows\":[\"#\"]}]");
        assertRefused(".legend[1]: # stands for two things", "\"legend\":[{\"symbol\":\"#\"},{\"symbol\":\"a#bc\"}],\"layers\":[{\"rows\":[\"#\"]}]");
        assertRefused(".legend[0]: unknown role shingle", "\"legend\":[{\"symbol\":\"#\",\"role\":\"shingle\"}],\"layers\":[{\"rows\":[\"#\"]}]");
        assertRefused(".layers[0].height must be between 1 and 128", wall + ",\"layers\":[{\"height\":0}]");
    }

    private static void assertRefused(String message, String drawing) {
        String recipe = recipe("{\"box\":{},\"children\":[{\"drawing\":{" + drawing + "}}]}", "");
        assertEquals("parts[0].children[0].drawing" + message, assertThrows(message, IllegalArgumentException.class,
                () -> ProceduralObjectValidator.validateRecipe(fixture.written(recipe).definition())).getMessage());
    }
}
