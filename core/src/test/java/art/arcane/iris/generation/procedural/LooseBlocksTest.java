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
import art.arcane.iris.generation.procedural.part.ResolvedProceduralObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** An object's loose blocks are those no side connects to the ground or to the rest of it, unless they hang or grow or their part lets them float. */
public class LooseBlocksTest {
    private static final LooseBlocks NONE = new LooseBlocks(List.of(), List.of(), List.of());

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
        return in("\"parts\":[" + part(blocks) + "]");
    }

    private static String part(String... blocks) {
        StringBuilder written = new StringBuilder();
        for (String block : blocks) {
            String[] parts = block.split("[, ]");
            written.append(written.isEmpty() ? "" : ",").append("{\"right\":%s,\"up\":%s,\"out\":%s,\"fixture\":{\"block\":\"minecraft:%s\"}}".formatted((Object[]) parts));
        }
        return "{\"blocks\":[" + written + "]}";
    }

    /** The loose blocks of a recipe's first variant, the same whether looked for in the recipe or in the finished object. */
    private LooseBlocks in(String settings) {
        ResolvedProceduralObject recipe = recipe(settings);
        LooseBlocks loose = recipe.looseBlocks(0);
        assertEquals(settings, loose, LooseBlocks.in(recipe.previewVariant(0).orElseThrow()));
        return loose;
    }

    private ResolvedProceduralObject recipe(String settings) {
        return fixture.written("{\"variants\":5,\"materials\":[{\"role\":\"rock\",\"block\":\"minecraft:stone\"}]," + settings + "}");
    }

    private static LooseBlocks atEdges(int[]... positions) {
        return new LooseBlocks(positions(positions), List.of(), List.of());
    }

    private static LooseBlocks dangling(int[]... positions) {
        return new LooseBlocks(List.of(), positions(positions), List.of());
    }

    private static LooseBlocks apart(int[]... positions) {
        return new LooseBlocks(List.of(), List.of(), positions(positions));
    }

    private static List<IrisBlockVector> positions(int[]... positions) {
        return Stream.of(positions).map(position -> new IrisBlockVector(position[0], position[1], position[2])).toList();
    }

    private static int[] at(int right, int up, int out) {
        return new int[]{right, up, out};
    }

    @Test
    public void tellsWhatHoldsOnByAnEdgeFromWhatTouchesNothing() {
        assertEquals(NONE, in("0,0,0 stone", "0,1,0 stone", "1,1,0 stone"));
        assertEquals("an edge", atEdges(at(1, 1, 0)), in("0,0,0 stone", "1,1,0 stone"));
        assertEquals("a corner", atEdges(at(1, 1, 1), at(1, 2, 1)), in("0,0,0 stone", "1,2,1 stone", "1,1,1 stone"));
        assertEquals("nothing", apart(at(0, 3, 0), at(0, 4, 0)), in("0,0,0 stone", "0,3,0 stone", "0,4,0 stone"));
        assertEquals("both", new LooseBlocks(positions(at(1, 1, 0)), List.of(), positions(at(5, 5, 5))), in("0,0,0 stone", "1,1,0 stone", "5,5,5 stone"));
    }

    @Test
    public void aPieceDanglesWhenAQuarterOfItsBlocksOrFewerMeetTheRest() {
        assertEquals("a row of three", atEdges(at(1, 2, 0), at(2, 2, 0), at(3, 2, 0)), in("0,0,0 stone", "0,1,0 stone", "1,2,0 stone", "2,2,0 stone", "3,2,0 stone"));
        assertEquals("a row of four", dangling(at(1, 2, 0), at(2, 2, 0), at(3, 2, 0), at(4, 2, 0)),
                in("0,0,0 stone", "0,1,0 stone", "1,2,0 stone", "2,2,0 stone", "3,2,0 stone", "4,2,0 stone"));
        assertEquals("held at both ends", atEdges(at(1, 2, 0), at(2, 2, 0), at(3, 2, 0), at(4, 2, 0)),
                in("0,0,0 stone", "0,1,0 stone", "1,2,0 stone", "2,2,0 stone", "3,2,0 stone", "4,2,0 stone", "5,1,0 stone", "5,0,0 stone"));
        assertEquals("the chain below it does not count", atEdges(at(1, 5, 0), at(2, 5, 0)), in("0,0,0 stone", "0,1,0 stone", "0,2,0 stone", "0,3,0 stone", "0,4,0 stone",
                "1,5,0 stone", "2,5,0 stone", "2,4,0 iron_chain", "2,3,0 iron_chain", "2,2,0 iron_chain", "2,1,0 iron_chain"));
    }

    @Test
    public void aSmallBlockReachesNoEdge() {
        for (String small : List.of("lantern", "oak_fence", "skeleton_skull", "end_rod")) {
            assertEquals(small, apart(at(1, 1, 0)), in("0,0,0 stone", "1,1,0 " + small));
        }
    }

    @Test
    public void theGroundHoldsWhatStandsOnIt() {
        assertEquals("two piles", NONE, in("0,0,0 stone", "1,0,1 stone", "6,0,0 stone", "6,1,0 stone"));
        assertEquals("under the ground too", NONE, in("0,0,0 stone", "3,-2,0 stone"));
        assertEquals("in the air the largest piece is the object", atEdges(at(1, 5, 0)), in("0,4,0 stone", "0,3,0 stone", "1,5,0 stone"));
    }

    @Test
    public void nothingStandsWhereTheObjectDigsTheGroundAway() {
        assertEquals("over the pit", apart(at(0, 0, 0)), inPit("0,0,0 stone"));
        assertEquals("inside the pit", apart(at(0, -3, 0)), inPit("0,-3,0 stone"));
        assertEquals("on its floor", NONE, inPit("0,-5,0 stone"));
        assertEquals("beside it", NONE, inPit("6,0,0 stone"));
    }

    /** The block over or in a pit seven blocks wide and five deep, with walls and a floor of stone. */
    private LooseBlocks inPit(String block) {
        return in("\"parts\":[{\"box\":{\"width\":9,\"height\":6,\"depth\":9},\"offset\":{\"y\":-6}},"
                + "{\"mode\":\"CARVE\",\"box\":{\"width\":7,\"height\":5,\"depth\":7},\"offset\":{\"y\":-5}}," + part(block) + "]");
    }

    @Test
    public void anObjectHungByChainsStandsOnNoGround() {
        assertEquals("a corner nothing connects", apart(at(2, 0, 2)), in("0,2,0 iron_chain", "0,1,0 iron_chain", "0,0,0 stone", "1,0,0 stone", "2,0,2 stone"));
        assertEquals("a chain that carries nothing above the ground", NONE, in("0,1,0 iron_chain", "0,2,0 stone", "0,0,0 stone", "2,0,2 stone"));
    }

    @Test
    public void whatHangsOrGrowsIsNeverLoose() {
        for (String hanging : List.of("iron_chain", "vine", "weeping_vines_plant", "oak_leaves", "short_grass", "pointed_dripstone", "glow_lichen", "pale_hanging_moss")) {
            assertEquals(hanging, NONE, in("0,0,0 stone", "1,1,0 " + hanging, "0,7,0 " + hanging));
        }
        assertEquals("a lantern on its chain", NONE, in("0,0,0 stone", "0,1,0 iron_chain", "0,2,0 stone"));
        assertEquals("grass blocks are no grass", atEdges(at(1, 1, 0)), in("0,0,0 stone", "1,1,0 grass_block"));
        assertEquals("what floats on water", NONE, in("0,0,0 stone", "0,1,0 water", "0,2,0 lily_pad"));
        assertEquals("decorations hold on to their block", NONE, in("\"parts\":[{\"box\":{\"width\":3,\"height\":3,\"depth\":3}}],"
                + "\"decorations\":[{\"at\":\"SIDE\",\"block\":\"minecraft:lantern\",\"chance\":1}]"));
    }

    @Test
    public void rowsOfStairsOrSlabsHoldARoofTogether() {
        assertEquals(NONE, in("0,0,0 stone", "1,1,0 oak_stairs", "2,2,0 oak_stairs", "3,3,0 oak_planks"));
        assertEquals(NONE, in("0,0,0 oak_slab", "1,1,0 oak_slab", "2,2,0 oak_slab"));
        assertEquals("a slab on the edge of a rock", atEdges(at(1, 1, 0)), in("0,0,0 stone", "1,1,0 stone_slab"));
        assertEquals("not beside each other", atEdges(at(1, 1, 1)), in("0,0,0 stone", "0,1,0 stone", "1,1,1 oak_stairs"));
    }

    @Test
    public void aPartThatSaysItIsNotJoinedMayFloat() {
        String floating = "\"joined\":%s,\"offset\":{\"x\":4,\"y\":4},\"stem\":{\"length\":2}";
        String rock = "\"parts\":[{\"stem\":{\"length\":3}},{%s}]";
        assertEquals(List.of("procedural/test/object.json \u2014 blocks of #0, #1, #2, #3, #4 touch nothing; #0 has 2, the first at right 4, up 4, out 0"),
                LooseBlocks.warnings(recipe(rock.formatted(floating.formatted("null")))));
        assertEquals("nor does joining help", 1, LooseBlocks.warnings(recipe(rock.formatted(floating.formatted("true")))).size());
        assertEquals(List.of(), LooseBlocks.warnings(recipe(rock.formatted(floating.formatted("false")))));
        assertEquals("nor its children", List.of(), LooseBlocks.warnings(recipe(rock.formatted("\"joined\":false,\"stem\":{\"length\":1},\"children\":[{"
                + floating.formatted("null") + "}]"))));
        assertEquals("what meets it at an edge", List.of(), LooseBlocks.warnings(recipe("\"parts\":[" + part("0,0,0 stone", "0,1,0 stone") + ",{\"joined\":false,"
                + part("4,4,0 stone").substring(1) + "," + part("5,5,0 stone") + "]")));
        assertEquals("another part in its place", 1, LooseBlocks.warnings(recipe(rock.formatted(floating.formatted("false")).replaceFirst("}]$", "},{"
                + floating.formatted("null") + "}]"))).size());
    }

    @Test
    public void warnsAboutStepsOnlyWhereJoinedConnectsThem() {
        String shaky = "\"parts\":[{\"stem\":{\"length\":3}},{\"offset\":{\"x\":1,\"y\":3},%s}]";
        assertEquals(List.of("procedural/test/object.json \u2014 blocks of #0, #1, #2, #3, #4 hold on only by an edge or corner; #0 has 2, the first at right 1, up 3, out 0; joined connects them"),
                LooseBlocks.warnings(recipe(shaky.formatted("\"stem\":{\"length\":2}"))));
        assertEquals("on purpose", List.of(), LooseBlocks.warnings(recipe(shaky.formatted("\"joined\":false,\"stem\":{\"length\":2}"))));
        assertEquals("joined", List.of(), LooseBlocks.warnings(recipe(shaky.formatted("\"joined\":true,\"stem\":{\"length\":2}"))));
        assertEquals("the recipe joined", List.of(), LooseBlocks.warnings(recipe("\"joined\":true," + shaky.formatted("\"stem\":{\"length\":2}"))));
    }

    @Test
    public void warnsAboutAPlateHeldByOneEdge() {
        String room = "%s\"parts\":[{\"box\":{\"width\":13,\"height\":9,\"depth\":13}},{\"mode\":\"CARVE\",\"box\":{\"width\":11,\"height\":7,\"depth\":11},\"offset\":{\"y\":1}},"
                + "{\"box\":{\"width\":1,\"height\":7,\"depth\":1},\"offset\":{\"y\":1}},{%s\"box\":{\"width\":3,\"height\":1,\"depth\":3},\"offset\":{\"x\":2,\"y\":4,\"z\":2}}]";
        List<String> warning = List.of("procedural/test/object.json \u2014 blocks of #0, #1, #2, #3, #4 hold on only by an edge or corner; #0 has 9, the first at right 1, up 4, out 1");
        assertEquals(warning, LooseBlocks.warnings(recipe(room.formatted("", ""))));
        assertEquals("joining does not help", warning, LooseBlocks.warnings(recipe(room.formatted("\"joined\":true,", ""))));
        assertEquals("on purpose", List.of(), LooseBlocks.warnings(recipe(room.formatted("", "\"joined\":false,"))));
    }

    @Test
    public void aWheelSetBlockByBlockStepsOnAtItsEdges() {
        List<String> wheel = new ArrayList<>();
        for (int up = 0; up <= 24; up++) {
            for (int right = -12; right <= 12; right++) {
                if (Math.abs(Math.hypot(right, up - 12) - 12) < 0.5) {
                    wheel.add(right + "," + up + ",0 stone");
                }
            }
        }
        String parts = "\"parts\":[" + part(wheel.toArray(String[]::new)) + "]";
        assertTrue(in(parts).atEdges().size() > 20);
        assertEquals(List.of(), LooseBlocks.warnings(recipe(parts)));
    }

    @Test
    public void warnsWithTheRecipeAndItsVariants() {
        String shaky = "\"params\":[{\"name\":\"far\",\"value\":[0,1]}],\"parts\":[{\"stem\":{\"length\":3}},"
                + "{\"when\":{\"param\":\"far\",\"min\":0.5},\"offset\":{\"x\":4,\"y\":3},\"stem\":{\"length\":2}}]";
        ResolvedProceduralObject recipe = recipe(shaky);
        List<String> loose = recipe.variants().stream().filter(variant -> !LooseBlocks.in(variant).isEmpty())
                .map(variant -> variant.getLoadKey().substring(variant.getLoadKey().indexOf('#'))).toList();
        assertTrue(loose.toString(), !loose.isEmpty() && loose.size() < 5);
        assertEquals(List.of("procedural/test/object.json \u2014 blocks of " + String.join(", ", loose) + " touch nothing; " + loose.getFirst()
                + " has 2, the first at right 4, up 3, out 0"), LooseBlocks.warnings(recipe));
        assertEquals("a recipe that can not be baked is reported elsewhere", List.of(),
                LooseBlocks.warnings(recipe("\"parts\":[{\"stem\":{\"radius\":300}}]")));
    }
}
