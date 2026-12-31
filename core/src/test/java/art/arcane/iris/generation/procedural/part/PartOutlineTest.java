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

package art.arcane.iris.generation.procedural.part;

import com.google.gson.Gson;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** The ids decide which alternatives a recipe draws, so a different numbering changes every object with choices. */
public class PartOutlineTest {
    @Test
    public void alternativesAndColonyTipsAreNumberedInOrder() {
        ProceduralObject object = object("""
                {"parts":[{"choose":[{"part":{"stem":{"length":4}}},{"part":{"colony":{"part":{"blob":{"radius":1}}}}}]},
                          {"blob":{"radius":1}}]}""");
        PartOutline outline = PartOutline.of(object);
        ProceduralPart choosing = object.parts().getFirst();
        ProceduralPart colony = choosing.choose().getLast().part();
        assertEquals(0, outline.idOf(choosing));
        assertEquals(1, outline.idOf(choosing.choose().getFirst().part()));
        assertEquals(2, outline.idOf(colony));
        assertEquals(3, outline.idOf(colony.colony().part()));
        assertEquals(4, outline.idOf(object.parts().getLast()));
    }

    @Test
    public void thePartAtTheFingertipsIsNumberedAfterItsHand() {
        ProceduralObject object = object("""
                {"parts":[{"hand":{"part":{"blob":{"radius":1}}},"children":[{"blob":{"radius":2}}]}]}""");
        PartOutline outline = PartOutline.of(object);
        ProceduralPart hand = object.parts().getFirst();
        assertEquals(1, outline.idOf(hand.hand().part()));
        assertEquals(2, outline.idOf(hand.children().getFirst()));
    }

    @Test
    public void copiesShareTheIdOfThePartTheyRepeatAndTheirChildrenComeFirst() {
        ProceduralObject object = object("""
                {"parts":[{"branches":{"count":3,"part":{"stem":{"length":4},"children":[{"blob":{"radius":1}}]}},
                           "children":[{"blob":{"radius":2}}]}]}""");
        PartOutline outline = PartOutline.of(object);
        ProceduralPart branching = object.parts().getFirst();
        ProceduralPart branch = branching.branches().part();
        assertEquals(0, outline.idOf(branching));
        assertEquals(0, outline.idOf(branch));
        assertEquals(1, outline.idOf(branch.children().getFirst()));
        assertEquals(2, outline.idOf(branching.children().getFirst()));
    }

    @Test
    public void traversalSkipsNullsKeepsBreadthFirstOrderAndStopsAtFirstMatch() {
        ProceduralPart root = object("""
                {"parts":[{"role":"root","children":[null,{"role":"child","children":[{"role":"leaf"}]}],
                   "branches":{"part":{"role":"copy"}},"choose":[null,{},{"part":{"role":"choice"}}]}]}""")
                .parts().getFirst();
        assertEquals(java.util.List.of("root", "child", "copy", "choice", "leaf"),
                ProceduralPart.withAllInside(root).stream().map(ProceduralPart::role).toList());
        var visits = new java.util.ArrayList<String>();
        org.junit.Assert.assertTrue(root.containsPart(part -> {
            visits.add(part.role());
            return "child".equals(part.role());
        }));
        assertEquals(java.util.List.of("root", "child"), visits);
        assertEquals(2, root.choose().size());
        org.junit.Assert.assertThrows(UnsupportedOperationException.class, () -> root.choose().clear());
    }

    private static ProceduralObject object(String recipe) {
        return new Gson().fromJson(recipe, ProceduralObject.class);
    }
}
