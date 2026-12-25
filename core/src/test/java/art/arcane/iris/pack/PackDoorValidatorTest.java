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

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.object.IrisObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PackDoorValidatorTest {
    private static final String FRONT = "{\"side\":\"SOUTH\",\"position\":{\"x\":3,\"y\":1,\"z\":6},\"width\":2,\"height\":3}";

    @Rule
    public TemporaryFolder pack = new TemporaryFolder();

    @Before
    public void bind() {
        new GameLikeBlocks().bind();
    }

    @After
    public void unbind() {
        IrisPlatforms.unbind();
    }

    @Test
    public void doorsInsideTheirObjectPass() throws IOException {
        assertEquals(List.of(), validate("{\"doors\":[%s]}".formatted(FRONT)));
        assertEquals("side by side, over each other and in the other walls", List.of(), validate("""
                {"doors":[%s,{"side":"SOUTH","position":{"x":5,"y":1,"z":6},"width":2,"height":3},{"side":"SOUTH","position":{"x":3,"y":4,"z":6},"width":2,"height":1},
                {"side":"EAST","position":{"x":7,"y":0,"z":0},"width":7,"height":1},{"side":"WEST","position":{"x":0,"y":3,"z":2},"kind":"sewer"}]}""".formatted(FRONT)));
    }

    @Test
    public void everyMistakeNamesItsDoor() throws IOException {
        for (Map.Entry<String, String> mistake : Map.of(
                "{\"side\":\"SOUTH\",\"position\":{\"x\":7,\"y\":0,\"z\":6},\"width\":2}", "Doors 'keep/hall'.doors[1] lies outside the object, which is 8 wide, 5 high and 7 deep.",
                "{\"side\":\"EAST\",\"position\":{\"x\":7,\"y\":0,\"z\":6},\"width\":2}", "doors[1] lies outside the object",
                "{\"side\":\"NORTH\",\"position\":{\"x\":2,\"y\":4,\"z\":0}}", "doors[1] lies outside the object",
                "{\"side\":\"NORTH\",\"position\":{\"x\":2,\"y\":-1,\"z\":0}}", "doors[1] lies outside the object",
                "{\"side\":\"SOUTH\",\"position\":{\"x\":4,\"y\":3,\"z\":6}}", "doors[1] overlaps doors[0].",
                "{\"side\":\"SOUTH\",\"position\":{\"x\":4,\"y\":1,\"z\":4}}", "doors[1] overlaps doors[0].",
                "{\"side\":\"TOP\",\"position\":{\"x\":2,\"y\":0,\"z\":0}}", "doors[1].side must be one of NORTH, EAST, SOUTH, WEST, UP, DOWN.",
                "{\"side\":\"NORTH\",\"position\":{\"x\":2,\"y\":0,\"z\":0},\"width\":0}", "doors[1].width must be between 1 and 32.",
                "{\"side\":\"NORTH\",\"position\":{\"x\":2.5,\"y\":0,\"z\":0}}", "doors[1].position must hold the whole numbers x, y and z.",
                "{\"side\":\"NORTH\"}", "doors[1].position is required.").entrySet()) {
            List<String> errors = validate("{\"doors\":[%s,%s]}".formatted(FRONT, mistake.getKey()));
            assertTrue(mistake.getValue() + " in " + errors, errors.size() == 1 && errors.getFirst().contains(mistake.getValue()));
        }
    }

    @Test
    public void openingsInTheRoofAndTheFloorPass() throws IOException {
        assertEquals(List.of(), validate("""
                {"doors":[%s,{"side":"UP","position":{"x":2,"y":4,"z":1},"width":3,"height":4,"turns":false},{"side":"DOWN","position":{"x":2,"y":0,"z":1},"kind":"hatch","leadsTo":["hatch","cave"],"cuts":false}]}""".formatted(FRONT)));
        String outside = "Doors 'keep/hall'.doors[0] lies outside the object, which is 8 wide, 5 high and 7 deep.";
        assertEquals("over the roof", List.of(outside), validate("{\"doors\":[{\"side\":\"UP\",\"position\":{\"x\":2,\"y\":5,\"z\":0}}]}"));
        assertEquals("over the edge", List.of(outside), validate("{\"doors\":[{\"side\":\"DOWN\",\"position\":{\"x\":2,\"y\":0,\"z\":6}}]}"));
    }

    @Test
    public void leadingNowhereStandsAlone() throws IOException {
        String door = "{\"doors\":[{\"side\":\"SOUTH\",\"position\":{\"x\":3,\"y\":1,\"z\":6},%s}]}";
        assertEquals(List.of(), validate(door.formatted("\"leadsTo\":[\"none\"]")));
        assertEquals(List.of("Doors 'keep/hall'.doors[0].kind cannot be 'none', because a door that leads to 'none' leads nowhere."), validate(door.formatted("\"kind\":\"none\"")));
        assertEquals(List.of("Doors 'keep/hall'.doors[0].leadsTo lists 'none', which leads nowhere, beside other kinds. Take it out, or keep only it."),
                validate(door.formatted("\"leadsTo\":[\"street\",\"none\"]")));
    }

    @Test
    public void markersStandOnBlocksOfTheObject() throws IOException {
        write("markers/camp/guard.json", "{}");
        String marked = "{\"markers\":[%s]}";
        String guard = "{\"position\":{\"x\":7,\"y\":0,\"z\":6},\"marker\":\"camp/guard\"}";
        assertEquals("a file may hold markers alone", List.of(), validate(marked.formatted(guard)));
        assertEquals(List.of(), validate("{\"doors\":[],\"markers\":[]}"));
        for (Map.Entry<String, String> mistake : Map.of(
                "{\"position\":{\"x\":8,\"y\":0,\"z\":0},\"marker\":\"camp/guard\"}", " lies outside the object, which is 8 wide, 5 high and 7 deep.",
                "{\"position\":{\"x\":0,\"y\":-1,\"z\":0},\"marker\":\"camp/guard\"}", " lies outside the object, which is 8 wide, 5 high and 7 deep.",
                "{\"position\":{\"x\":0,\"y\":1,\"z\":0},\"marker\":\"camp/guard\"}", " is on no block of the object.",
                "{\"position\":{\"x\":1,\"y\":1,\"z\":0},\"marker\":\"camp/guard\"}", " is on no block of the object.",
                "{\"position\":{\"x\":0,\"y\":0,\"z\":0},\"marker\":\"camp/smith\"}", " sets missing marker 'camp/smith'.",
                "{\"position\":{\"x\":0,\"y\":0.5,\"z\":0},\"marker\":\"camp/guard\"}", ".position must hold the whole numbers x, y and z.",
                "{\"position\":{\"x\":0,\"y\":0,\"z\":0}}", ".marker is required.",
                "{\"marker\":\"camp/guard\"}", ".position is required.",
                guard, " is on the same block as markers[0]. A block holds one marker, and a marker can list several spawners.").entrySet()) {
            assertEquals(List.of("Doors 'keep/hall'.markers[1]" + mistake.getValue()), validate(marked.formatted(guard + "," + mistake.getKey())));
        }
    }

    @Test
    public void doorsNeedTheirObject() throws IOException {
        write("doors/keep/gone.json", "{\"doors\":[%s]}".formatted(FRONT));

        assertEquals(List.of("Doors 'keep/gone' belong to missing object 'keep/gone'."), validate("{\"doors\":[%s]}".formatted(FRONT)));
    }

    private List<String> validate(String doors) throws IOException {
        write("doors/keep/hall.json", doors);
        File object = pack.getRoot().toPath().resolve("objects/keep/hall.iob").toFile();
        Files.createDirectories(object.getParentFile().toPath());
        IrisObject hall = new IrisObject(8, 5, 7);
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 7; z++) {
                hall.getBlocks().put(hall.getSigned(x, 0, z), B.getState("minecraft:stone"));
            }
        }
        hall.getBlocks().put(hall.getSigned(1, 1, 0), B.getState("minecraft:cave_air"));
        hall.write(object);
        List<String> errors = new ArrayList<>();
        PackDoorValidator.validate(pack.getRoot(), Set.of("keep/hall"), errors);
        return errors;
    }

    private void write(String path, String content) throws IOException {
        Path file = pack.getRoot().toPath().resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
