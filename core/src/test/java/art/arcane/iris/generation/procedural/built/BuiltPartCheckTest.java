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

package art.arcane.iris.generation.procedural.built;

import art.arcane.iris.generation.procedural.part.ProceduralObject;
import com.google.gson.Gson;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class BuiltPartCheckTest {
    private static final String MATERIALS = "\"materials\":[{\"role\":\"shelf\",\"block\":\"minecraft:bookshelf\"}]";

    @Test
    public void rolesMayBeTheBuildingsOwnOrAMaterials() {
        BuiltPartCheck.run(recipe("{\"building\":{\"rooms\":[{\"furniture\":[{\"blocks\":[{\"role\":\"shelf\"},{\"role\":\"trim\"}]}]}]}}", ",\"wear\":{\"keep\":[\"wall\",\"shelf\"]}"));
    }

    @Test
    public void anObjectPartBringsItsRole() {
        BuiltPartCheck.run(recipe("{\"box\":{},\"children\":[{\"role\":\"statue\",\"object\":{\"place\":[\"statues/king\"]}},{\"object\":{\"place\":[\"statues/queen\"]}}]}",
                ",\"wear\":{\"keep\":[\"statue\",\"object\"],\"overgrowth\":[{\"on\":[\"statue\"]}]}"));
        assertRefused("wear.keep: unknown role object", "{\"box\":{}}", ",\"wear\":{\"keep\":[\"object\"]}");
        assertRefused("wear.keep: unknown role statue", "{\"box\":{\"width\":3},\"role\":\"statue\"}", ",\"wear\":{\"keep\":[\"statue\"]}");
    }

    @Test
    public void partsAtTheTipsOfAColonyAreCheckedToo() {
        assertRefused("parts[0].colony.part.blocks: unknown role lamp", "{\"colony\":{\"part\":{\"blocks\":[{\"role\":\"lamp\"}]}}}", "");
        assertRefused("parts[0].hand.part.blocks: unknown role lamp", "{\"hand\":{\"part\":{\"blocks\":[{\"role\":\"lamp\"}]}}}", "");
    }

    @Test
    public void whatIsWrongIsNamedWithItsPlace() {
        assertRefused("parts[0].building.roofs has an empty or unknown entry", "{\"building\":{\"roofs\":[null]}}", "");
        assertRefused("parts[0].building.rooms[0] (attic): least is more than most", "{\"building\":{\"rooms\":[{\"name\":\"attic\",\"least\":3,\"most\":1}]}}", "");
        assertRefused("parts[0].building.rooms[0].furniture[0] has no blocks", "{\"building\":{\"rooms\":[{\"furniture\":[{}]}]}}", "");
        assertRefused("parts[0].building.rooms[0].furniture[0]: unknown role lamp", "{\"building\":{\"rooms\":[{\"furniture\":[{\"blocks\":[{\"role\":\"lamp\"}]}]}]}}", "");
        assertRefused("parts[0].children[0].blocks: unknown role lamp", "{\"box\":{},\"children\":[{\"blocks\":[{\"role\":\"lamp\"}]}]}", "");
        assertRefused("parts[0].blocks: unknown role lamp", "{\"blocks\":[{\"role\":\"lamp\"}]}", "");
        assertRefused("wear.keep: unknown role walls", "{\"box\":{}}", ",\"wear\":{\"keep\":[\"walls\"]}");
    }

    private static void assertRefused(String message, String part, String wear) {
        ProceduralObject recipe = recipe(part, wear);
        assertEquals(message, assertThrows(IllegalArgumentException.class, () -> BuiltPartCheck.run(recipe)).getMessage());
    }

    private static ProceduralObject recipe(String part, String wear) {
        return new Gson().fromJson("{" + MATERIALS + ",\"parts\":[" + part + "]" + wear + "}", ProceduralObject.class);
    }
}
