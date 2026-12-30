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

import art.arcane.iris.structure.object.IrisObject;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Which use the rooms of a building get. */
public class RoomKindsTest {
    private static final int VARIANTS = 8;

    private static ProceduralFixture fixture;

    @BeforeClass
    public static void bind() throws Exception {
        fixture = ProceduralFixture.bind();
    }

    @AfterClass
    public static void unbind() {
        ProceduralFixture.unbind();
    }

    private static String kind(String settings, String block) {
        return "{" + settings + ",\"furniture\":[{\"at\":\"MIDDLE\",\"blocks\":[{\"fixture\":{\"block\":\"minecraft:" + block + "\"}}]}]}";
    }

    private static ProceduralVariants houses(String settings, String... kinds) {
        return fixture.written("{\"variants\":" + VARIANTS + ",\"seed\":9," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"building\":{\"width\":21,\"depth\":21,\"roomSize\":24,"
                + settings + ",\"rooms\":[" + String.join(",", kinds) + "]}}]}");
    }

    private static long count(IrisObject house, String block) {
        return new BlockWalk(house).blocks().values().stream().filter(state -> state.startsWith("minecraft:" + block)).count();
    }

    @Test
    public void roomsLeftOverTakeTheKindWithTheHighestMost() {
        ProceduralVariants houses = houses("\"storeys\":2", kind("\"most\":1,\"weight\":9", "bookshelf"), kind("\"most\":2", "red_wool"));
        for (int variant = 0; variant < VARIANTS; variant++) {
            IrisObject house = houses.bake(ProceduralInputs.NONE, variant).orElseThrow();

            assertEquals("variant " + variant, 1, count(house, "bookshelf"));
            assertTrue("variant " + variant + " leaves rooms bare", count(house, "red_wool") > 4);
        }
    }

    @Test
    public void roomsLeftOverStillOnlyTakeWhatFitsTheirFloor() {
        ProceduralVariants houses = houses("\"storeys\":1,\"basement\":1", kind("\"most\":1,\"levels\":[\"BASEMENT\"]", "red_wool"), kind("\"most\":3,\"levels\":[\"UPPER\"]", "bookshelf"));
        for (int variant = 0; variant < VARIANTS; variant++) {
            IrisObject house = houses.bake(ProceduralInputs.NONE, variant).orElseThrow();

            assertEquals("variant " + variant, 0, count(house, "bookshelf"));
            assertTrue("variant " + variant + " leaves cellars bare", count(house, "red_wool") > 1);
        }
    }
}
