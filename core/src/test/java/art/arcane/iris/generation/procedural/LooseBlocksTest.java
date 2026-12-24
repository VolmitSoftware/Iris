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
import art.arcane.iris.generation.procedural.part.LooseBlocks;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.URISyntaxException;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** An object's loose blocks are those no side connects to the ground or to the rest of it, unless they hang or grow. */
public class LooseBlocksTest {
    private static final LooseBlocks NONE = new LooseBlocks(0, 0, null);

    private ProceduralFixture fixture;

    @Before
    public void bindGameLikePlatform() throws URISyntaxException {
        fixture = ProceduralFixture.bind();
    }

    @After
    public void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    /** Blocks written as {@code "right,up,out name"}. */
    private LooseBlocks in(String... blocks) {
        StringBuilder written = new StringBuilder();
        for (String block : blocks) {
            String[] parts = block.split("[, ]");
            written.append(written.isEmpty() ? "" : ",").append("{\"right\":%s,\"up\":%s,\"out\":%s,\"fixture\":{\"block\":\"minecraft:%s\"}}".formatted((Object[]) parts));
        }
        return in("\"parts\":[{\"blocks\":[" + written + "]}]");
    }

    private LooseBlocks in(String settings) {
        return LooseBlocks.in(recipe(settings).previewVariant(0).orElseThrow());
    }

    private ProceduralVariants recipe(String settings) {
        return fixture.written("{\"variants\":5,\"materials\":[{\"role\":\"rock\",\"block\":\"minecraft:stone\"}]," + settings + "}");
    }

    @Test
    public void countsWhatHoldsOnByAnEdgeAndWhatTouchesNothing() {
        assertEquals(NONE, in("0,0,0 stone", "0,1,0 stone", "1,1,0 stone"));
        assertEquals("an edge", new LooseBlocks(1, 0, new IrisBlockVector(1, 1, 0)), in("0,0,0 stone", "1,1,0 stone"));
        assertEquals("a corner", new LooseBlocks(2, 0, new IrisBlockVector(1, 1, 1)), in("0,0,0 stone", "1,1,1 stone", "1,2,1 stone"));
        assertEquals("nothing", new LooseBlocks(0, 2, new IrisBlockVector(0, 3, 0)), in("0,0,0 stone", "0,3,0 stone", "0,4,0 stone"));
        assertEquals("both", new LooseBlocks(1, 1, new IrisBlockVector(1, 1, 0)), in("0,0,0 stone", "1,1,0 stone", "5,5,5 stone"));
    }

    @Test
    public void theGroundHoldsWhatStandsOnIt() {
        assertEquals("two piles", NONE, in("0,0,0 stone", "1,0,1 stone", "6,0,0 stone", "6,1,0 stone"));
        assertEquals("under the ground too", NONE, in("0,0,0 stone", "3,-2,0 stone"));
        assertEquals("in the air the largest piece is the object", new LooseBlocks(1, 0, new IrisBlockVector(1, 5, 0)),
                in("0,4,0 stone", "0,3,0 stone", "1,5,0 stone"));
    }

    @Test
    public void whatHangsOrGrowsIsNeverLoose() {
        for (String hanging : List.of("iron_chain", "vine", "weeping_vines_plant", "oak_leaves", "short_grass", "pointed_dripstone", "glow_lichen", "pale_hanging_moss")) {
            assertEquals(hanging, NONE, in("0,0,0 stone", "1,1,0 " + hanging, "0,7,0 " + hanging));
        }
        assertEquals("a lantern on its chain", NONE, in("0,0,0 stone", "0,1,0 iron_chain", "0,2,0 stone"));
        assertEquals("grass blocks are no grass", 1, in("0,0,0 stone", "1,1,0 grass_block").atEdges());
        assertEquals("decorations hold on to their block", NONE, in("\"parts\":[{\"box\":{\"width\":3,\"height\":3,\"depth\":3}}],"
                + "\"decorations\":[{\"at\":\"SIDE\",\"block\":\"minecraft:lantern\",\"chance\":1}]"));
    }

    @Test
    public void rowsOfStairsOrSlabsHoldARoofTogether() {
        assertEquals(NONE, in("0,0,0 stone", "1,1,0 oak_stairs", "2,2,0 oak_stairs", "3,3,0 oak_planks"));
        assertEquals(NONE, in("0,0,0 oak_slab", "1,1,0 oak_slab", "2,2,0 oak_slab"));
        assertEquals("a slab on the edge of a rock", 1, in("0,0,0 stone", "1,1,0 stone_slab").atEdges());
        assertEquals("not beside each other", 1, in("0,0,0 stone", "0,1,0 stone", "1,1,1 oak_stairs").atEdges());
    }

    @Test
    public void warnsWithTheRecipeAndItsVariants() {
        String shaky = "\"params\":[{\"name\":\"far\",\"value\":[0,1]}],\"parts\":[{\"stem\":{\"length\":3}},"
                + "{\"when\":{\"param\":\"far\",\"min\":0.5},\"offset\":{\"x\":%s,\"y\":3},\"stem\":{\"length\":2}}]";
        for (String kind : List.of("1", "4")) {
            ProceduralVariants recipe = recipe(shaky.formatted(kind));
            List<String> loose = recipe.variants().stream().filter(variant -> !LooseBlocks.in(variant).isEmpty())
                    .map(variant -> variant.getLoadKey().substring(variant.getLoadKey().indexOf('#'))).toList();
            assertTrue(loose.toString(), !loose.isEmpty() && loose.size() < 5);
            assertEquals(List.of("procedural/test/object.json — blocks of " + String.join(", ", loose)
                    + (kind.equals("1") ? " hold on only by an edge or corner; joined connects them" : " touch nothing")), LooseBlocks.warnings(recipe));
        }
        assertEquals(List.of(), LooseBlocks.warnings(recipe(shaky.formatted("1") + ",\"joined\":true")));
        assertEquals("a recipe that can not be baked is reported elsewhere", List.of(),
                LooseBlocks.warnings(recipe("\"parts\":[{\"stem\":{\"radius\":300}}]")));
    }
}
