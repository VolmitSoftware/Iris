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
            .with("shed", 5, 5, 4);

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
        assertProblem("start[0].place[1] 'shed' has no doors. List them in doors/shed.json.", "{\"count\":1,\"start\":[{\"place\":[\"cross\",\"shed\"]}]}");
        assertProblem("caps[0].place[0] 'procedural/tomb' has no doors. Only saved objects can have some.",
                "{\"count\":1,\"start\":[{\"place\":[\"cross\"]}],\"caps\":[{\"place\":[\"procedural/tomb\"]}]}");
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

    private static void assertProblem(String expected, String json) {
        List<String> problems = problems(json);
        assertTrue(expected + " in " + problems, problems.contains(expected));
    }

    private static List<String> problems(String json) {
        return AssemblyCheck.problems(new Gson().fromJson(json, IrisAssemblyLayout.class), PIECES, RADIUS);
    }
}
