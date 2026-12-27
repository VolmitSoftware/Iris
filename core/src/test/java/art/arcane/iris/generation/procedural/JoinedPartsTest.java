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

import art.arcane.iris.generation.procedural.part.LooseBlocks;
import art.arcane.iris.structure.object.IrisObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.URISyntaxException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** Joined parts hold together by whole sides: none of their blocks meets another only at an edge or a corner. */
public class JoinedPartsTest {
    private static final String JOINED = ",\"joined\":true";
    private static final String CLIMBING = "\"stem\":{\"length\":20,\"pitch\":35,\"azimuth\":90}";
    /** Parts of every kind whose blocks meet at edges, each with room for one more setting of the outermost part. */
    private static final Map<String, String> THIN = new TreeMap<>(Map.of(
            "leaning stem", "{\"stem\":{\"length\":[14,18],\"lean\":[30,60]}%s}",
            "winding stem", "{\"stem\":{\"length\":16,\"helixRadius\":2.5,\"helixTurns\":2}%s}",
            "stem over corners", "{\"stem\":{\"length\":14,\"pitch\":35,\"azimuth\":45}%s}",
            "rough stem", "{\"stem\":{\"length\":14,\"radius\":1,\"roughness\":0.9,\"lean\":40}%s}",
            "branches", "{\"stem\":{\"length\":10}%s,\"children\":[{\"branches\":{\"count\":8,\"pitch\":35,\"part\":{\"stem\":{\"length\":7}}}}]}",
            "colony", "{\"colony\":{\"part\":{\"stem\":{\"length\":5}}}%s}",
            "field", "{\"field\":{\"height\":16,\"radius\":5,\"erosion\":0.8,\"scale\":2,\"holes\":0.6}%s}",
            "cluster", "{\"cluster\":{\"layout\":\"RING\",\"count\":9,\"radius\":2,\"part\":{\"stem\":{\"length\":3}}}%s}",
            "child beside its parent", "{\"stem\":{\"length\":6}%s,\"children\":[{\"at\":0.4,\"offset\":{\"x\":1,\"z\":1},\"stem\":{\"length\":3}}]}"));

    private ProceduralFixture fixture;

    @Before
    public void bindGameLikePlatform() throws URISyntaxException {
        fixture = ProceduralFixture.bind();
    }

    @After
    public void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    private List<Map<String, String>> baked(String part) {
        return baked(part, "");
    }

    private List<Map<String, String>> baked(String part, String settings) {
        String recipe = """
                {"variants":12,"materials":[{"role":"rock","block":"minecraft:stone"},{"role":"cap","block":"minecraft:glowstone"},
                 {"role":"leaf","block":"minecraft:oak_leaves"},{"role":"chain","block":"minecraft:iron_chain"},
                 {"role":"vine","block":"minecraft:vine"},{"role":"drip","block":"minecraft:pointed_dripstone"}],"parts":[%s]%s}""";
        return fixture.written(recipe.formatted(part, settings)).variants().stream().map(BakedBlocks::of).toList();
    }

    @Test
    public void everyKindOfPartIsJoinedBySides() {
        for (Map.Entry<String, String> part : THIN.entrySet()) {
            List<Map<String, String>> plain = baked(part.getValue().formatted(""));
            List<Map<String, String>> joined = baked(part.getValue().formatted(JOINED));
            assertTrue(part.getKey() + " meets at edges on its own", plain.stream().anyMatch(blocks -> !edges(blocks).isEmpty()));
            for (int index = 0; index < plain.size(); index++) {
                String name = part.getKey() + " #" + index;
                assertEquals(name, List.of(), edges(joined.get(index)));
                assertTrue(name + " keeps its blocks", joined.get(index).entrySet().containsAll(plain.get(index).entrySet()));
                assertEquals(name + " in one piece where it was", BakedBlocks.masses(plain.get(index).keySet(), 3),
                        BakedBlocks.masses(joined.get(index).keySet(), 1));
            }
        }
    }

    @Test
    public void addedBlocksCountForTheRulesOfThoseBeside() {
        String recipe = """
                {"variants":6,"joined":true,"materials":[{"role":"rock","block":"minecraft:stone","rules":[
                 {"block":"minecraft:moss_block","face":"UP"},{"block":"minecraft:dirt","face":"DOWN"},{"block":"minecraft:tuff","face":"SIDE"}]}],"parts":[%s]}""";
        for (Map.Entry<String, String> part : THIN.entrySet()) {
            for (IrisObject variant : fixture.written(recipe.formatted(part.getValue().formatted(""))).variants()) {
                Map<String, String> blocks = BakedBlocks.of(variant);
                for (Map.Entry<String, String> block : blocks.entrySet()) {
                    int[] at = BakedBlocks.position(block.getKey());
                    String expected = !blocks.containsKey(at[0] + "," + (at[1] + 1) + "," + at[2]) ? "moss_block"
                            : !blocks.containsKey(at[0] + "," + (at[1] - 1) + "," + at[2]) ? "dirt"
                            : blocks.containsKey(at[0] + 1 + "," + at[1] + "," + at[2]) && blocks.containsKey(at[0] - 1 + "," + at[1] + "," + at[2])
                            && blocks.containsKey(at[0] + "," + at[1] + "," + (at[2] + 1)) && blocks.containsKey(at[0] + "," + at[1] + "," + (at[2] - 1)) ? "stone" : "tuff";
                    assertEquals(part.getKey() + " at " + block.getKey(), "minecraft:" + expected, block.getValue());
                }
            }
        }
    }

    @Test
    public void theSettingComesFromTheParentOrTheRecipe() {
        String leaning = "{\"stem\":{\"length\":8,\"lean\":40,\"facing\":90}%s,\"children\":[{\"role\":\"cap\",\"stem\":{\"length\":9,\"lean\":40,\"facing\":90}%s}]}";
        List<Map<String, String>> all = baked(leaning.formatted(JOINED, ""));
        assertEquals(List.of(), edges(all.getFirst()));
        assertEquals("the recipe decides for every part", all, baked(leaning.formatted("", ""), JOINED));
        assertEquals("a part has the last word", baked(leaning.formatted("", "")), baked(leaning.formatted(",\"joined\":false", ""), JOINED));
        Map<String, String> onlyChild = baked(leaning.formatted("", JOINED)).getFirst();
        List<String> left = edges(onlyChild);
        assertTrue("the parent stays as it was " + left, !left.isEmpty() && left.stream().allMatch(edge -> !edge.contains("glowstone")));
        assertEquals("not joined is the same as not set", baked(leaning.formatted("", "")), baked(leaning.formatted(",\"joined\":false", "")));
    }

    @Test
    public void theBlockNearerTheMiddleOfThePartJoins() {
        Map<String, String> plain = baked("{" + CLIMBING + "}").getFirst();
        Map<String, String> joined = baked("{" + CLIMBING + JOINED + "}").getFirst();
        Set<String> added = new HashSet<>(joined.keySet());
        added.removeAll(plain.keySet());
        assertTrue(added.size() + " added", added.size() > 1);
        for (String block : added) {
            int[] at = BakedBlocks.position(block);
            List<int[]> beside = plain.keySet().stream().map(BakedBlocks::position)
                    .filter(other -> Math.abs(at[0] - other[0]) + Math.abs(at[1] - other[1]) + Math.abs(at[2] - other[2]) == 1).toList();
            assertEquals(block, 2, beside.size());
            int[] other = {beside.get(0)[0] + beside.get(1)[0] - at[0], beside.get(0)[1] + beside.get(1)[1] - at[1],
                    beside.get(0)[2] + beside.get(1)[2] - at[2]};
            assertTrue(block + " or " + other[0] + "," + other[1] + "," + other[2], fromLine(at) <= fromLine(other) + 1.0E-6);
        }
    }

    /** How far a block is from a line that rises 35 degrees from the origin along one axis. */
    private static double fromLine(int[] at) {
        double angle = Math.toRadians(35);
        return Math.abs(at[1] * Math.cos(angle) - (Math.abs(at[0]) + Math.abs(at[2])) * Math.sin(angle));
    }

    @Test
    public void whatHangsOrGrowsMayMeetAtEdges() {
        for (String role : List.of("leaf", "chain", "vine", "drip")) {
            String part = "{\"role\":\"" + role + "\"," + CLIMBING + "%s}";
            assertEquals(role, baked(part.formatted("")), baked(part.formatted(JOINED)));
        }
        String crowned = "{" + CLIMBING + JOINED + ",\"children\":[{\"role\":\"leaf\",\"mode\":\"FILL\",\"blob\":{\"radius\":4},\"at\":0.5}]}";
        assertEquals("leaves in the way make room", List.of(),
                edges(baked(crowned).getFirst().entrySet().stream().filter(block -> block.getValue().contains("stone"))
                        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue))));
    }

    @Test
    public void bumpsThatHoldOnToTheSameSideStayApart() {
        String bumps = "{\"box\":{\"width\":5,\"height\":1,\"depth\":5}},{\"offset\":{\"y\":1},\"stem\":{\"length\":1}},"
                + "{\"offset\":{\"x\":1,\"y\":1,\"z\":1},\"stem\":{\"length\":1}}";
        assertEquals(baked(bumps), baked(bumps, JOINED));
        String apart = bumps.replace("\"y\":1", "\"y\":4");
        assertNotEquals("nothing holds them there", baked(apart), baked(apart, JOINED));
    }

    /** Wear takes joining blocks away like any others, and then everything that only they held. */
    @Test
    public void wearLeavesJoinedPartsWhole() {
        Map<String, String> worn = new TreeMap<>(Map.of(
                "leaning rock", "{\"stem\":{\"length\":15,\"radius\":2,\"roughness\":0.9,\"lean\":30}}",
                "rock with holes", THIN.get("field").formatted(""),
                "broken wall", "{\"wall\":{\"length\":11,\"height\":7,\"broken\":0.5}},{\"offset\":{\"x\":3,\"y\":2,\"z\":1},\"stem\":{\"length\":9,\"pitch\":35,\"azimuth\":40}}"));
        for (Map.Entry<String, String> part : worn.entrySet()) {
            for (int seed = 0; seed < 12; seed++) {
                Map<String, String> whole = BakedBlocks.of(worn(part.getValue(), 0, seed));
                for (double decay : new double[]{0.3, 0.6}) {
                    String name = part.getKey() + " #" + seed + " at " + decay;
                    IrisObject object = worn(part.getValue(), decay, seed);
                    Set<String> left = BakedBlocks.of(object).keySet();
                    assertTrue(name + " " + LooseBlocks.in(object), LooseBlocks.in(object).isEmpty());
                    assertTrue(name + " only loses blocks", whole.keySet().containsAll(left));
                    assertTrue(name + " has " + left.size() + " of " + whole.size(), left.size() < whole.size() && (decay > 0.3 || left.size() * 2 > whole.size()));
                }
            }
        }
    }

    private IrisObject worn(String part, double decay, int seed) {
        return fixture.written("{\"materials\":[{\"role\":\"rock\",\"block\":\"minecraft:stone\"}],\"parts\":[" + part + "],\"wear\":{\"rubble\":0}" + JOINED + "}")
                .bake(new ProceduralInputs(Map.of(), null, OptionalDouble.of(decay)), seed).orElseThrow();
    }

    /** The pairs of blocks that meet at an edge or corner with no way around through the blocks right beside them. */
    private static List<String> edges(Map<String, String> blocks) {
        List<String> found = new ArrayList<>();
        for (String at : blocks.keySet()) {
            int[] from = BakedBlocks.position(at);
            for (int x = -1; x <= 1; x++) {
                for (int y = -1; y <= 1; y++) {
                    for (int z = -1; z <= 1; z++) {
                        String to = BakedBlocks.at(from[0] + x, from[1] + y, from[2] + z);
                        if (Math.abs(x) + Math.abs(y) + Math.abs(z) > 1 && at.compareTo(to) < 0 && blocks.containsKey(to)
                                && !isWayAround(blocks.keySet(), from, new int[]{x, y, z})) {
                            found.add(blocks.get(at) + " " + at + " / " + blocks.get(to) + " " + to);
                        }
                    }
                }
            }
        }
        return found;
    }

    private static boolean isWayAround(Set<String> blocks, int[] from, int[] step) {
        Deque<int[]> open = new ArrayDeque<>(List.of(new int[]{0, 0, 0}));
        Set<String> seen = new HashSet<>();
        while (!open.isEmpty()) {
            int[] here = open.poll();
            if (here[0] == step[0] && here[1] == step[1] && here[2] == step[2]) {
                return true;
            }
            for (int axis = 0; axis < 3; axis++) {
                for (int side = -1; side <= 1; side += 2) {
                    int[] next = here.clone();
                    next[axis] += side;
                    int room = step[axis] == 0 || step[0] * step[1] * step[2] != 0 ? 1 : 0;
                    boolean near = next[axis] >= Math.min(0, step[axis]) - room && next[axis] <= Math.max(0, step[axis]) + room;
                    String at = BakedBlocks.at(from[0] + next[0], from[1] + next[1], from[2] + next[2]);
                    if (near && blocks.contains(at) && seen.add(at)) {
                        open.add(next);
                    }
                }
            }
        }
        return false;
    }
}
