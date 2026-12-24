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
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectAnchor;
import art.arcane.iris.structure.object.ObjectFixture;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Bakes boxes, walls, steps and roofs on their own. */
public class BuiltPartsTest {
    private static ProceduralFixture fixture;

    @BeforeClass
    public static void bindPlatform() throws Exception {
        fixture = ProceduralFixture.bind();
    }

    @AfterClass
    public static void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    private static IrisObject bake(String part) {
        return fixture.written("{\"variants\":1,\"seed\":4," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"role\":\"wall\"," + part + "}]}")
                .bake(ProceduralInputs.NONE, 1).orElseThrow();
    }

    @Test
    public void aBoxHasTheSizeWrittenAndIsHollowWhenItHasWalls() {
        IrisObject solid = bake("\"box\":{\"width\":7,\"height\":3,\"depth\":5}");
        IrisObject hollow = bake("\"box\":{\"width\":7,\"height\":4,\"depth\":5,\"walls\":1}");

        assertEquals(7 * 3 * 5, new BlockWalk(solid).blocks().size());
        assertEquals(7, solid.getW());
        assertEquals(5, solid.getD());
        assertEquals(5 * 3, count(hollow, "floor_block"));
        assertEquals(5 * 3 * 3, hollow.getDetails().cleared().size());
    }

    @Test
    public void aTaperedBoxNarrowsToTheTop() {
        BlockWalk pyramid = new BlockWalk(bake("\"box\":{\"width\":9,\"height\":9,\"depth\":9,\"taper\":1}"));

        assertEquals(81 + 49 + 25 + 9 + 1, pyramid.blocks().size());
        assertEquals(5, pyramid.height());
    }

    @Test
    public void openingsGoAllTheWayThroughAWall() {
        IrisObject gate = bake("\"wall\":{\"length\":11,\"height\":6,\"thickness\":3,\"openings\":[{\"count\":1,\"width\":3,\"height\":4,\"sill\":0}]}");
        IrisObject arched = bake("\"wall\":{\"length\":11,\"height\":6,\"thickness\":1,\"openings\":[{\"count\":2,\"width\":3,\"height\":3,\"shape\":\"ARCHED\"}]}");

        assertEquals(11 * 6 * 3 - 3 * 4 * 3, new BlockWalk(gate).blocks().size());
        assertEquals(4, count(arched, "_stairs"));
    }

    @Test
    public void theEdgeOfAnOpeningFollowsItsShape() {
        assertEquals(List.of("#######", "##< >##", "##   ##", "##   ##"), front("\"width\":3,\"height\":3,\"sill\":0,\"shape\":\"ARCHED\""));
        assertEquals(List.of("#######", "### ###", "##< >##", "##   ##"), front("\"width\":3,\"height\":3,\"sill\":0,\"shape\":\"POINTED\""));
        assertEquals(List.of("#######", "##< >##", "##   ##", "##{ }##"), front("\"width\":3,\"height\":3,\"sill\":0,\"shape\":\"ROUND\""));
        assertEquals(List.of("#######", "##   ##", "##   ##", "##   ##"), front("\"width\":3,\"height\":3,\"sill\":0"));
        assertEquals(front("\"width\":2,\"height\":2,\"sill\":0,\"shape\":\"ARCHED\""), front("\"width\":2,\"height\":2,\"sill\":0,\"shape\":\"ROUND\""));
        assertEquals(front("\"width\":1,\"height\":3"), front("\"width\":1,\"height\":3,\"shape\":\"ARCHED\""));
    }

    /** A wall with one opening from the front, the top row first: blocks as #, stairs that hang as < and >, stairs that stand as { and }. */
    private static List<String> front(String opening) {
        BlockWalk walk = new BlockWalk(bake("\"wall\":{\"length\":7,\"height\":4,\"openings\":[{" + opening + "}]}"));
        char[][] rows = new char[4][7];
        for (char[] row : rows) {
            Arrays.fill(row, ' ');
        }
        int left = walk.blocks().keySet().stream().mapToInt(BlockWalk::x).min().orElseThrow();
        walk.blocks().forEach((at, state) -> {
            boolean west = state.contains("facing=west");
            rows[3 - BlockWalk.y(at) + walk.groundY()][BlockWalk.x(at) - left] = !state.contains("_stairs") ? '#' : state.contains("half=top") ? west ? '<' : '>' : west ? '{' : '}';
        });
        return Arrays.stream(rows).map(String::new).toList();
    }

    @Test
    public void battlementsStandOnTheOutsideOfAThickWall() {
        IrisObject wall = bake("\"wall\":{\"length\":9,\"height\":4,\"thickness\":3,\"battlements\":true}");
        BlockWalk walk = new BlockWalk(wall);
        int merlons = 0;
        for (Map.Entry<Long, String> block : walk.blocks().entrySet()) {
            merlons += BlockWalk.y(block.getKey()) == walk.groundY() + 4 && block.getValue().endsWith("wall_block") ? 1 : 0;
        }

        assertEquals(10, merlons);
        assertEquals(8, count(wall, "_slab"));
    }

    @Test
    public void aBrokenWallLosesBlocksFromTheTopOnly() {
        BlockWalk broken = new BlockWalk(bake("\"wall\":{\"length\":21,\"height\":7,\"broken\":0.7}"));

        assertTrue(broken.blocks().size() < 21 * 7 * 0.8);
        for (long key : broken.blocks().keySet()) {
            int below = BlockWalk.y(key) - 1;
            assertTrue(below < broken.groundY() || broken.blocks().containsKey(BlockWalk.key(BlockWalk.x(key), below, BlockWalk.z(key))));
        }
    }

    @Test
    public void everyKindOfStepsCanBeClimbedToTheTop() {
        for (String steps : new String[]{"\"height\":7", "\"height\":4,\"width\":3,\"railing\":true", "\"height\":6,\"solid\":false",
                "\"shape\":\"SPIRAL\",\"height\":9,\"width\":1", "\"shape\":\"SPIRAL\",\"height\":12,\"width\":3"}) {
            IrisObject object = bake("\"steps\":{" + steps + "}");
            BlockWalk walk = new BlockWalk(object);
            int front = walk.blocks().keySet().stream().mapToInt(BlockWalk::z).max().orElseThrow() + 1;
            int climb = walk.blocks().entrySet().stream().filter(block -> !block.getValue().contains("_fence")).mapToInt(block -> BlockWalk.y(block.getKey())).max().orElseThrow() + 1;
            IrisBlockVector origin = object.getDetails().origin();
            walk.from(new ObjectAnchor("front", new IrisBlockVector(origin.getBlockX(), origin.getBlockY(), front), BlockFace.SOUTH));

            assertTrue(steps, walk.reached().stream().anyMatch(surface -> surface.height() == 2 * climb));
        }
    }

    @Test
    public void aRoofWithoutASizeCoversWhatItStandsOn() {
        for (String shape : new String[]{"GABLE", "HIP", "GAMBREL", "SHED", "FLAT", "CONE", "DOME"}) {
            BlockWalk house = new BlockWalk(bake("\"box\":{\"width\":9,\"height\":4,\"depth\":13,\"walls\":1},\"children\":[{\"roof\":{\"shape\":\"" + shape
                    + "\",\"overhang\":1}}]"));

            for (int x = 1; x < 8; x++) {
                for (int z = 1; z < 12; z++) {
                    assertTrue(shape + " is open over " + x + " " + z, isCovered(house, x, z));
                }
            }
            assertFalse(shape, BuildingWalkTest.isOpenInside(house));
        }
    }

    @Test
    public void aBoxOfFencesIsAPenThatJoinsUp() {
        IrisObject pen = bake("\"box\":{\"width\":7,\"height\":1,\"depth\":5,\"walls\":1,\"form\":\"FENCE\"}");

        assertEquals(20, count(pen, "_fence"));
        assertTrue(new BlockWalk(pen).blocks().values().stream().filter(state -> state.contains("_fence")).allMatch(state -> state.contains("=true")));
    }

    @Test
    public void singleBlocksStandAroundTheSpotAndFaceTheFront() {
        String bench = "\"blocks\":[{\"right\":-1,\"form\":\"STAIRS\"},{\"form\":\"STAIRS\"},{\"right\":2,\"up\":1,\"fixture\":{\"block\":\"minecraft:barrel\",\"marker\":\"trader\"}},{\"right\":4,\"fixture\":{\"block\":\"minecraft:red_bed\"}}]";
        IrisObject front = bake(bench);
        IrisObject east = bake(bench + ",\"turn\":270");

        assertEquals(2, count(front, "wall_stairs"));
        assertEquals(2, count(front, "red_bed"));
        assertEquals(List.of("trader"), front.getDetails().fixtures().values().stream().map(ObjectFixture::marker).filter(Objects::nonNull).toList());
        assertEquals(List.of("north", "north"), facings(front, "wall_stairs"));
        assertEquals(List.of("west", "west"), facings(east, "wall_stairs"));
        assertEquals(6, front.getW());
        assertEquals(2, front.getD());
        assertEquals(6, east.getD());
        assertEquals(2, east.getW());
    }

    @Test
    public void aDirectionWrittenOnABlockTurnsWithItsPart() {
        String cart = "\"blocks\":[{\"fixture\":{\"block\":\"minecraft:oak_trapdoor[facing=west,open=true]\"}},{\"right\":1,\"fixture\":{\"block\":\"minecraft:stripped_oak_log[axis=x]\"}},"
                + "{\"right\":2,\"fixture\":{\"block\":\"minecraft:barrel[facing=up]\"}},{\"right\":4,\"fixture\":{\"block\":\"minecraft:red_bed[facing=east]\"}}]";
        IrisObject front = bake(cart);
        IrisObject turned = bake(cart + ",\"turn\":90");

        assertEquals(List.of("west"), facings(front, "oak_trapdoor"));
        assertEquals(List.of("north"), facings(turned, "oak_trapdoor"));
        assertEquals(List.of("east", "east"), facings(front, "red_bed"));
        assertEquals(List.of("south", "south"), facings(turned, "red_bed"));
        assertEquals(List.of("up"), facings(turned, "barrel"));
        assertTrue(new BlockWalk(front).blocks().containsValue("minecraft:stripped_oak_log[axis=x]"));
        assertTrue(new BlockWalk(turned).blocks().containsValue("minecraft:stripped_oak_log[axis=z]"));
    }

    @Test
    public void aTurnedPartKeepsWhatStandsOnItInPlace() {
        IrisObject turned = bake("\"turn\":90,\"wall\":{\"length\":9,\"height\":3},\"children\":[{\"role\":\"trim\",\"at\":1,\"box\":{\"width\":1,\"depth\":1,\"height\":1}}]");

        assertEquals(1, turned.getW());
        assertEquals(9, turned.getD());
        assertEquals(4, turned.getH());
        assertEquals(1, count(turned, "trim_block"));
    }

    @Test
    public void aTurnedPartStaysCenteredOnItsSpot() {
        List<String> failures = new ArrayList<>();
        for (int width = 5; width <= 8; width++) {
            for (int depth = 5; depth <= 8; depth++) {
                String size = "\"width\":" + width + ",\"depth\":" + depth;
                for (String part : List.of("\"box\":{" + size + "}", "\"roof\":{" + size + ",\"overhang\":0}",
                        "\"wall\":{\"length\":" + width + ",\"thickness\":" + depth + "}",
                        "\"building\":{" + size + ",\"doors\":[{\"porch\":\"NONE\"}],\"roofs\":[{\"overhang\":1}]}",
                        "\"box\":{" + size + ",\"height\":1},\"children\":[{\"roof\":{\"overhang\":0}}]")) {
                    for (int turn = 0; turn < 360; turn += 90) {
                        IrisObject turned = bake("\"turn\":" + turn + "," + part);
                        boolean across = turn % 180 != 0;
                        int leftOf = turned.getDetails().origin().getBlockX() - minimum(turned, false);
                        int behind = turned.getDetails().origin().getBlockZ() - minimum(turned, true);
                        if (turned.getW() != (across ? depth : width) || turned.getD() != (across ? width : depth) || leftOf != turned.getW() / 2 || behind != turned.getD() / 2) {
                            failures.add(part + " turned " + turn + " starts " + leftOf + " west and " + behind + " north");
                        }
                    }
                }
            }
        }
        assertTrue(failures.size() + " parts\n" + String.join("\n", failures), failures.isEmpty());
    }

    @Test
    public void turnedStepsKeepTheirMiddleAndStartAtTheirSpot() {
        for (int width = 1; width <= 4; width++) {
            for (int turn = 0; turn < 360; turn += 90) {
                IrisObject steps = bake("\"turn\":" + turn + ",\"steps\":{\"width\":" + width + ",\"height\":3}");
                boolean across = turn % 180 != 0;
                int side = (across ? steps.getDetails().origin().getBlockZ() : steps.getDetails().origin().getBlockX()) - minimum(steps, across);

                assertEquals(width + " wide turned " + turn, width / 2, side);
            }
        }
    }

    private static int minimum(IrisObject object, boolean alongZ) {
        return new BlockWalk(object).blocks().keySet().stream().mapToInt(alongZ ? BlockWalk::z : BlockWalk::x).min().orElseThrow();
    }

    private static List<String> facings(IrisObject object, String name) {
        return new BlockWalk(object).blocks().values().stream().filter(state -> BlockWalk.nameOf(state).endsWith(name))
                .map(state -> state.replaceAll(".*facing=(\\w+).*", "$1")).toList();
    }

    /** Whether anything of the roof is over a spot counted from the north west corner of the walls. */
    private static boolean isCovered(BlockWalk house, int fromWest, int fromNorth) {
        int west = house.blocks().entrySet().stream().filter(block -> block.getValue().endsWith("wall_block")).mapToInt(block -> BlockWalk.x(block.getKey())).min().orElseThrow();
        int north = house.blocks().entrySet().stream().filter(block -> block.getValue().endsWith("wall_block")).mapToInt(block -> BlockWalk.z(block.getKey())).min().orElseThrow();
        for (int y = house.groundY() + 3; y < house.groundY() + house.height(); y++) {
            if (house.blocks().containsKey(BlockWalk.key(west + fromWest, y, north + fromNorth))) {
                return true;
            }
        }
        return false;
    }

    private static int count(IrisObject object, String name) {
        return (int) new BlockWalk(object).blocks().values().stream().filter(state -> BlockWalk.nameOf(state).endsWith(name)).count();
    }
}
