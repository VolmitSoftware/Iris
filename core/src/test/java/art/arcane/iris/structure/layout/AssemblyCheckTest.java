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

package art.arcane.iris.structure.layout;

import art.arcane.volmlib.util.collection.KList;
import com.google.gson.Gson;
import org.junit.Test;

import java.util.List;

import static art.arcane.iris.structure.layout.PieceDoorTest.door;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class AssemblyCheckTest {
    private static final int RADIUS = 48;
    private static final SamplePieces PIECES = new SamplePieces()
            .with("cross", 9, 9, 6).doors("cross", door(DoorSide.SOUTH, 3, 1, 8, 3, 3), door(DoorSide.NORTH, 3, 1, 0, 3, 3), door(DoorSide.EAST, 8, 1, 3, 3, 3))
            .with("hall", 7, 9, 6).doors("hall", door(DoorSide.SOUTH, 2, 1, 8, 3, 3), door(DoorSide.NORTH, 2, 1, 0, 3, 3))
            .with("low", 5, 9, 5).doors("low", door(DoorSide.SOUTH, 1, 1, 8, 3, 3), door(DoorSide.NORTH, 1, 1, 0, 3, 3))
            .with("vault", 11, 10, 6).doors("vault", door(DoorSide.SOUTH, 4, 1, 9, 3, 3))
            .with("sluice", 7, 7, 6).doors("sluice", door(DoorSide.SOUTH, 2, 1, 6, 3, 3).setKind("sewer"))
            .with("house", 11, 11, 16).doors("house", door(DoorSide.SOUTH, 5, 8, 10, 1, 2).setKind("front"), door(DoorSide.NORTH, 4, 1, 0, 3, 3))
            .with("palace", 90, 20, 12).doors("palace", door(DoorSide.SOUTH, 4, 1, 19, 3, 3))
            .with("shed", 5, 5, 4)
            .with("base", 7, 7, 5).doors("base", flat(DoorSide.UP, 4, "door"))
            .with("floor", 7, 7, 5).doors("floor", flat(DoorSide.UP, 4, "door"), flat(DoorSide.DOWN, 0, "door"))
            .with("roof", 7, 7, 4).doors("roof", flat(DoorSide.DOWN, 0, "roof"))
            .with("ledge", 7, 7, 5).doors("ledge", flat(DoorSide.UP, 4, "door").setLeadsTo(new KList<>("roof", "spire")), door(DoorSide.SOUTH, 2, 1, 6, 1, 1).setKind("yard"))
            .with("street", 5, 9, 2).doors("street", door(DoorSide.SOUTH, 2, 1, 8, 1, 1).setLeadsTo(new KList<>("yard")), door(DoorSide.NORTH, 2, 1, 0, 1, 1).setLeadsTo(new KList<>("yard")))
            .with("lane", 5, 9, 2).doors("lane", door(DoorSide.SOUTH, 2, 1, 8, 1, 1).setKind("yard"), door(DoorSide.NORTH, 2, 1, 0, 1, 1).setKind("yard"))
            .with("stable", 7, 7, 5).doors("stable", door(DoorSide.SOUTH, 2, 1, 6, 1, 1).setKind("yard").setLeadsTo(new KList<>(IrisObjectDoor.NOWHERE)), door(DoorSide.NORTH, 2, 1, 0, 1, 1).setKind("yard").setLeadsTo(new KList<>(IrisObjectDoor.NOWHERE)));

    @Test
    public void whatCanBePlannedPasses() {
        assertEquals(List.of(), problems("""
                {"count":[8,12],"buried":true,"start":[{"place":["cross"]}],"pieces":[{"place":["hall"]},{"place":["vault"],"min":1,"max":1,"zone":[0.7,1]}],"caps":[{"place":["vault"]}]}"""));
        assertEquals("a low passage fits between the cellar and the grass", List.of(), problems("""
                {"buried":true,"start":[{"place":["house"],"sink":8}],"pieces":[{"place":["low"]},{"place":["cross"]}]}"""));
        assertEquals(List.of(), problems("{\"count\":1,\"start\":[{\"place\":[\"cross\"],\"sink\":1}]}"));
        assertEquals("missing objects are reported with every other reference", List.of(), problems("{\"start\":[{\"place\":[\"gone\"]}],\"pieces\":[{\"place\":[\"hall\"]}]}"));
    }

    @Test
    public void onlySavedObjectsWithDoorsJoin() {
        assertProblem("start[0].place[1] 'shed' has no doors. List them in doors/shed.json.",
                "{\"count\":[1,3],\"start\":[{\"place\":[\"cross\",\"shed\"]}],\"pieces\":[{\"place\":[\"hall\"]}]}");
        assertProblem("caps[0].place[0] 'procedural/tomb' is a procedural object. Only saved objects can stand here.",
                "{\"count\":1,\"start\":[{\"place\":[\"cross\"]}],\"caps\":[{\"place\":[\"procedural/tomb\"]}]}");
    }

    @Test
    public void aStartAloneNeedsNoDoors() {
        assertEquals(List.of(), problems("{\"count\":1,\"buried\":true,\"start\":[{\"place\":[\"shed\",\"cross\"]}]}"));
        assertEquals("a missing object is reported elsewhere", List.of(), problems("{\"count\":1,\"start\":[{\"place\":[\"gone\"]}]}"));
        assertProblem("start[0].place[0] 'procedural/tomb' is a procedural object. Only saved objects can stand here.", "{\"count\":1,\"start\":[{\"place\":[\"procedural/tomb\"]}]}");
        assertProblem("count asks for at least 2 pieces, but nothing goes on from the doors of the start.", "{\"count\":2,\"start\":[{\"place\":[\"shed\"]}]}");
    }

    @Test
    public void aLayoutThatCanNeverFitIsToldApart() {
        assertProblem("start[0].place[0] 'palace' is too wide for maxSizeChunks.", "{\"count\":1,\"start\":[{\"place\":[\"palace\"]}]}");
        assertProblem("pieces[1] is too wide for maxSizeChunks.", """
                {"count":4,"start":[{"place":["cross"]}],"pieces":[{"place":["hall"]},{"place":["palace"],"min":1}]}""");
        assertProblem("count allows at most 4 pieces, but the start and every min make 6.", """
                {"count":[2,4],"start":[{"place":["cross"]}],"pieces":[{"place":["hall"],"min":4},{"place":["vault"],"min":1}]}""");
        assertProblem("count asks for at least 9 pieces, but the start and every max make 4.", """
                {"count":[9,12],"start":[{"place":["cross"]}],"pieces":[{"place":["hall"],"max":2},{"place":["vault"],"max":1}]}""");
        assertProblem("pieces[1] has a min, but none of its doors fits one that leads there.", """
                {"count":4,"start":[{"place":["cross"]}],"pieces":[{"place":["hall"]},{"place":["sluice"],"min":1}]}""");
        assertProblem("pieces[1] has a min, but no piece lies in its zone.", """
                {"count":3,"start":[{"place":["cross"]}],"pieces":[{"place":["hall"]},{"place":["vault"],"min":1,"zone":[0.6,0.9]}]}""");
        assertProblem("count asks for at least 3 pieces, but nothing goes on from the doors of the start.", """
                {"count":3,"start":[{"place":["cross"]}],"pieces":[{"place":["sluice"]}]}""");
        assertProblem("count asks for at least 6 pieces, but every way ends after 4.", """
                {"count":6,"buried":true,"start":[{"place":["cross"]}],"pieces":[{"place":["vault"]}]}""");
        assertProblem("cover is more than the sink of the start leaves over the pieces that go on from it.", """
                {"buried":true,"start":[{"place":["house"],"sink":8}],"pieces":[{"place":["cross"]},{"place":["hall"]}]}""");
    }

    @Test
    public void theFrontDoorOfAStartOnTheSurfaceLeadsNowhereElse() {
        assertProblem("count asks for at least 2 pieces, but nothing goes on from the doors of the start.",
                "{\"count\":2,\"start\":[{\"place\":[\"vault\"],\"sink\":1}],\"pieces\":[{\"place\":[\"hall\"],\"sink\":1}]}");
        assertEquals(List.of(), problems("{\"count\":2,\"buried\":true,\"start\":[{\"place\":[\"vault\"]}],\"pieces\":[{\"place\":[\"hall\"]}]}"));
    }

    @Test
    public void whatStandsOnTopJoinsByTheRoof() {
        assertEquals(List.of(), problems("{\"count\":4,\"start\":[{\"place\":[\"base\"],\"sink\":1}],\"pieces\":[{\"place\":[\"floor\"]}]}"));
        assertEquals("a cellar under a house that stands on the ground needs no sink", List.of(),
                problems("{\"count\":2,\"buried\":true,\"cover\":9,\"start\":[{\"place\":[\"floor\"],\"sink\":1}],\"pieces\":[{\"place\":[\"base\"]}]}"));
        assertProblem("count asks for at least 2 pieces, but nothing goes on from the doors of the start.",
                "{\"count\":2,\"start\":[{\"place\":[\"base\"],\"sink\":1}],\"pieces\":[{\"place\":[\"base\"]}]}");
    }

    @Test
    public void onlyTheDoorThatStandsDecidesWhatFollows() {
        assertEquals("a street leads to a lane", List.of(),
                problems("{\"count\":2,\"buried\":true,\"start\":[{\"place\":[\"street\"]}],\"pieces\":[{\"place\":[\"lane\"]}]}"));
        assertProblem("count asks for at least 2 pieces, but nothing goes on from the doors of the start.",
                "{\"count\":2,\"buried\":true,\"start\":[{\"place\":[\"lane\"]}],\"pieces\":[{\"place\":[\"street\"]}]}");
        assertProblem("count asks for at least 2 pieces, but nothing goes on from the doors of the start.",
                "{\"count\":2,\"buried\":true,\"start\":[{\"place\":[\"stable\"]}],\"pieces\":[{\"place\":[\"lane\"]}]}");
        assertProblem("count asks for at least 9 pieces, but every way ends after 3.",
                "{\"count\":9,\"buried\":true,\"start\":[{\"place\":[\"street\"]}],\"pieces\":[{\"place\":[\"stable\"]}]}");
    }

    @Test
    public void aDoorThatLeadsToNothingIsReported() {
        assertEquals("one of its kinds is enough", List.of(), problems("""
                {"count":2,"buried":true,"start":[{"place":["ledge"]}],"pieces":[{"place":["roof"]},{"place":["lane"]}]}"""));
        assertEquals("a cap closes it", List.of(), problems("""
                {"count":2,"buried":true,"start":[{"place":["ledge"]}],"pieces":[{"place":["lane"]}],"caps":[{"place":["roof"]}]}"""));
        assertProblem("start[0].place[0] 'ledge' leads to roof or spire by doors[0], but no piece or cap has a door of that kind and size to go on by.", """
                {"count":2,"buried":true,"start":[{"place":["ledge"]}],"pieces":[{"place":["lane"]}]}""");
        assertProblem("pieces[1].place[0] 'ledge' leads to roof or spire by doors[0], but no piece or cap has a door of that kind and size to go on by.", """
                {"count":2,"buried":true,"start":[{"place":["lane"]}],"pieces":[{"place":["lane"]},{"place":["ledge"]}]}""");
    }

    @Test
    public void whatFollowsTheGroundReachesIt() {
        assertEquals(List.of(), problems("""
                {"count":2,"start":[{"place":["lane"],"sink":1,"followGround":true}],"pieces":[{"place":["lane"],"sink":1,"followGround":true}]}"""));
        assertProblem("pieces[0].followGround takes a sink of at least 1 in a buried assembly, because the piece lies under the ground without one.", """
                {"count":2,"buried":true,"start":[{"place":["lane"]}],"pieces":[{"place":["lane"],"followGround":true}]}""");
        assertProblem("pieces[0].place[0] 'floor' has a door in its top or bottom, so its columns cannot follow the ground. Turn followGround off or take the door out.", """
                {"count":2,"start":[{"place":["base"],"sink":1}],"pieces":[{"place":["floor"],"followGround":true}]}""");
    }

    @Test
    public void onlyAStartUnderTheGroundHasCornersInACave() {
        assertEquals(List.of(), problems("{\"count\":1,\"buried\":true,\"openCorners\":[2,4],\"start\":[{\"place\":[\"shed\"]}]}"));
        assertEquals("one of them is enough", List.of(),
                problems("{\"count\":1,\"buried\":true,\"openCorners\":2,\"start\":[{\"place\":[\"shed\"],\"sink\":1},{\"place\":[\"shed\"]}]}"));
        assertEquals("nothing is asked", List.of(), problems("{\"count\":1,\"openCorners\":0,\"start\":[{\"place\":[\"shed\"]}]}"));
        String none = "openCorners asks for corners in a cave, but no start lies under the ground. Turn buried on and leave the sink of a start at 0.";
        assertProblem(none, "{\"count\":1,\"openCorners\":2,\"start\":[{\"place\":[\"shed\"]}]}");
        assertProblem(none, "{\"count\":1,\"buried\":true,\"openCorners\":[0,1],\"start\":[{\"place\":[\"shed\"],\"sink\":1}]}");
    }

    @Test
    public void aDungeonPassesThroughWalls() {
        assertEquals(List.of("passages[0].place[0] 'base' has no doors in its walls. List them in doors/base.json."),
                AssemblyCheck.problems(new Gson().fromJson("{\"passages\":[{\"place\":[\"base\"]},{\"place\":[\"hall\"]}]}", IrisDungeonLayout.class), PIECES));
    }

    private static IrisObjectDoor flat(DoorSide side, int y, String kind) {
        return door(side, 2, y, 2, 3, 3).setKind(kind);
    }

    private static void assertProblem(String expected, String json) {
        List<String> problems = problems(json);
        assertTrue(expected + " in " + problems, problems.contains(expected));
    }

    private static List<String> problems(String json) {
        return AssemblyCheck.problems(new Gson().fromJson(json, IrisAssemblyLayout.class), PIECES, RADIUS);
    }
}
