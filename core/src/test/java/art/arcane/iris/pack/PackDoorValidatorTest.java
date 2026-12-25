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
                "{\"side\":\"UP\",\"position\":{\"x\":2,\"y\":0,\"z\":0}}", "doors[1].side must be one of NORTH, EAST, SOUTH, WEST.",
                "{\"side\":\"NORTH\",\"position\":{\"x\":2,\"y\":0,\"z\":0},\"width\":0}", "doors[1].width must be between 1 and 32.",
                "{\"side\":\"NORTH\",\"position\":{\"x\":2.5,\"y\":0,\"z\":0}}", "doors[1].position must hold the whole numbers x, y and z.",
                "{\"side\":\"NORTH\"}", "doors[1].position is required.").entrySet()) {
            List<String> errors = validate("{\"doors\":[%s,%s]}".formatted(FRONT, mistake.getKey()));
            assertTrue(mistake.getValue() + " in " + errors, errors.size() == 1 && errors.getFirst().contains(mistake.getValue()));
        }
        assertEquals(List.of("Doors 'keep/hall'.doors needs at least 1 entry."), validate("{\"doors\":[]}"));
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
        new IrisObject(8, 5, 7).write(object);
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
