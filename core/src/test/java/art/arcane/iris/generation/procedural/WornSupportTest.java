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
import art.arcane.iris.testsupport.UnsupportedBlocks;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** Whatever is left of a worn object stands on the ground, and what grew over it has a whole block to hold on to. */
public class WornSupportTest {
    private static final double[] DECAYS = {0.1, 0.2, 0.35, 0.5, 0.8};
    private static final int SEEDS = 8;
    private static final List<String> SHAPES = List.of(
            "{\"role\":\"wall\",\"wall\":{\"length\":[7,9],\"height\":[6,8],\"thickness\":[1,2],\"broken\":0.15,\"pillars\":6,\"openings\":[{\"count\":1,\"width\":[3,4],\"height\":[5,6],\"sill\":0,\"shape\":\"ARCHED\"}]}}",
            "{\"role\":\"wall\",\"wall\":{\"length\":[7,11],\"height\":[4,6],\"broken\":0.5,\"pillars\":4,\"openings\":[{\"count\":3,\"width\":1,\"height\":3,\"sill\":1,\"shape\":\"ARCHED\"}]}}",
            "{\"role\":\"wall\",\"stem\":{\"length\":5,\"radius\":0.5,\"section\":\"SQUARE\"},\"children\":[{\"blocks\":[{},{\"right\":1,\"form\":\"STAIRS\",\"upper\":true,\"turn\":270},{\"right\":-1,\"form\":\"STAIRS\",\"upper\":true,\"turn\":90}]}]}",
            "{\"building\":{\"width\":[9,12],\"depth\":[9,12],\"footprints\":[\"RECTANGLE\",\"L\"],\"storeys\":[1,2],\"frames\":[\"TIMBER\",\"BUTTRESSES\"],\"roofs\":[{\"pitch\":[1,2]},{\"shape\":\"HIP\"},{\"shape\":\"GAMBREL\"}]}}");
    private static final String OVERGROWN = "\"wear\":{\"rubble\":0.5,\"overgrowth\":[{\"at\":\"SIDE\",\"chance\":1,\"block\":\"minecraft:vine\"},{\"at\":\"ABOVE\",\"chance\":1,\"block\":\"minecraft:moss_carpet\"},"
            + "{\"at\":\"BELOW\",\"chance\":0.3,\"block\":\"minecraft:hanging_roots\"}]}";

    private static ProceduralFixture fixture;

    @BeforeClass
    public static void bindPlatform() throws Exception {
        fixture = ProceduralFixture.bind();
    }

    @AfterClass
    public static void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    @Test
    public void nothingFloatsOrGrowsIntoTheGroundAfterWear() {
        List<String> failures = new ArrayList<>();
        for (int shape = 0; shape < SHAPES.size(); shape++) {
            ProceduralVariants ruins = fixture.written("{" + BuildingWalkTest.MATERIALS + ",\"parts\":[" + SHAPES.get(shape) + "]," + OVERGROWN + "}");
            for (double decay : DECAYS) {
                for (int seed = 0; seed < SEEDS; seed++) {
                    IrisObject ruin = ruins.bake(new ProceduralInputs(Map.of(), null, OptionalDouble.of(decay)), seed).orElse(null);
                    if (ruin == null) {
                        continue;
                    }
                    List<String> wrong = new ArrayList<>(UnsupportedBlocks.of(ruin, WornSupportTest::climbs));
                    wrong.addAll(UnsupportedBlocks.overgrowthInTheGround(ruin));
                    String name = "shape " + shape + " at " + decay + " seed " + seed + ": ";
                    wrong.forEach(block -> failures.add(name + block));
                }
            }
        }
        assertTrue(failures.size() + " blocks\n" + String.join("\n", failures), failures.isEmpty());
    }

    @Test
    public void glassFallsWithTheTopOfItsWindow() {
        ProceduralVariants ruins = fixture.written("{" + BuildingWalkTest.MATERIALS + ",\"parts\":[" + SHAPES.get(3) + "]," + OVERGROWN + "}");
        int panes = 0;
        for (double decay : DECAYS) {
            for (int seed = 0; seed < SEEDS; seed++) {
                BlockWalk ruin = new BlockWalk(ruins.bake(new ProceduralInputs(Map.of(), null, OptionalDouble.of(decay)), seed).orElseThrow());
                for (Map.Entry<Long, String> block : ruin.blocks().entrySet()) {
                    if (block.getValue().contains("glass")) {
                        panes++;
                        long key = block.getKey();
                        assertTrue("nothing is over the glass at " + decay + " seed " + seed, ruin.blocks().containsKey(BlockWalk.key(BlockWalk.x(key), BlockWalk.y(key) + 1, BlockWalk.z(key))));
                    }
                }
            }
        }
        assertTrue("only " + panes + " panes", panes > 20);
    }

    /** A dead tree in an old graveyard: a trunk with a sideways step, a branch on its edge and a twig of two fences. */
    @Test
    public void anObjectOfKeptRolesOnlyDoesNotWear() {
        assertEquals(tree("\"trunk\",\"twig\"", 0), tree("\"trunk\",\"twig\"", 0.4));
        assertNotEquals("the twig is not kept", tree("\"trunk\"", 0), tree("\"trunk\"", 0.4));
    }

    private static Map<String, String> tree(String kept, double decay) {
        Map<String, String> blocks = new TreeMap<>();
        fixture.written("{\"materials\":[{\"role\":\"trunk\",\"block\":\"minecraft:dark_oak_log\"},{\"role\":\"twig\",\"block\":\"minecraft:dark_oak_fence\"}],"
                + "\"parts\":[{\"role\":\"trunk\",\"blocks\":[{},{\"up\":1},{\"up\":2},{\"right\":1,\"up\":3},{\"right\":1,\"up\":4},{\"right\":2,\"up\":5},"
                + "{\"right\":3,\"up\":5,\"role\":\"twig\"},{\"right\":4,\"up\":5,\"role\":\"twig\"}]}],"
                + "\"wear\":{\"keep\":[" + kept + "],\"rubble\":1,\"overgrowth\":[{\"at\":\"ABOVE\",\"chance\":1,\"block\":\"minecraft:moss_carpet\"}]}}")
                .bake(new ProceduralInputs(Map.of(), null, OptionalDouble.of(decay)), 3).orElseThrow()
                .getBlocks().forEach((position, state) -> blocks.put(position.getBlockX() + " " + position.getBlockY() + " " + position.getBlockZ(), state.key()));
        return blocks;
    }

    private static boolean climbs(String lower, String upper) {
        return upper.contains("roof_") && (lower.contains("roof_") || lower.contains("trim_"));
    }
}
