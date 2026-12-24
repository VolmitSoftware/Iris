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
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** Colonies grow as one branching piece whichever way they point, fields stay whole, and clusters cover what they are told to. */
public class NaturalShapesTest {
    private static final String ROCK = "minecraft:stone";
    private static final String TIP = "minecraft:glowstone";
    private static final int SEEDS = 40;

    private ProceduralFixture fixture;

    @Before
    public void bindGameLikePlatform() throws URISyntaxException {
        fixture = ProceduralFixture.bind();
    }

    @After
    public void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    private List<Map<String, String>> baked(String parts) {
        String recipe = """
                {"variants":4,"materials":[{"role":"rock","block":"minecraft:stone"},{"role":"tip","block":"minecraft:glowstone"}],"parts":[%s]}""";
        return fixture.written(recipe.formatted(parts)).variants().stream().map(BakedBlocks::of).toList();
    }

    private static Set<String> placed(Map<String, String> blocks, String key) {
        return blocks.entrySet().stream().filter(block -> block.getValue().equals(key)).map(Map.Entry::getKey).collect(Collectors.toSet());
    }

    private static long layer(Map<String, String> blocks, int y) {
        return blocks.keySet().stream().filter(at -> BakedBlocks.position(at)[1] == y).count();
    }

    @Test
    public void aColonyIsOnePieceFromItsBaseToItsCrown() {
        for (Map<String, String> blocks : baked("{\"colony\":{\"radius\":7,\"height\":9,\"trunk\":5,\"gnarl\":0.8}}")) {
            assertTrue(blocks.containsKey("0,0,0"));
            assertTrue("a bare trunk", layer(blocks, 1) <= 3);
            assertTrue("branches spread", blocks.keySet().stream().mapToInt(at -> Math.abs(BakedBlocks.position(at)[0])).max().orElse(0) >= 3);
            assertTrue(blocks.keySet().stream().noneMatch(at -> BakedBlocks.position(at)[1] > 16));
        }
    }

    @Test
    public void everyBranchBlockIsJoinedToTheTrunkByItsSidesForAnySeedAndThickness() {
        List<String> colonies = List.of(
                "{\"trunkRadius\":0.3,\"gnarl\":0.9,\"points\":30}",
                "{\"trunkRadius\":0.5,\"crown\":\"ROUND\",\"radius\":4,\"height\":6,\"trunk\":6,\"points\":22,\"spacing\":2.6}",
                "{\"trunkRadius\":0.7,\"crown\":\"COLUMN\",\"radius\":3,\"height\":11,\"points\":46,\"spacing\":2.4,\"droop\":-0.5}",
                "{\"trunkRadius\":[0.5,0.9],\"crown\":\"UMBRELLA\",\"sweep\":[-5,5],\"taper\":3}",
                "{\"trunkRadius\":[0.6,2],\"taper\":1.5,\"gnarl\":0.6,\"pitch\":[-90,60]}");
        for (String colony : colonies) {
            for (int seed = 0; seed < SEEDS; seed++) {
                String recipe = """
                        {"seed":%d,"variants":4,"materials":[{"role":"rock","block":"minecraft:stone"}],"parts":[{"colony":%s}]}""".formatted(seed, colony);
                for (IrisObject variant : fixture.written(recipe).variants()) {
                    Map<String, String> blocks = BakedBlocks.of(variant);
                    assertTrue(colony + " seed " + seed + " has its base", blocks.containsKey("0,0,0"));
                    assertEquals(colony + " seed " + seed + " " + variant.getLoadKey(), 1, BakedBlocks.masses(blocks.keySet(), 1));
                }
            }
        }
    }

    @Test
    public void aColonyGrowsTheWayItsPitchPoints() {
        for (Map<String, String> blocks : baked("{\"colony\":{\"pitch\":-90,\"trunk\":2,\"height\":10}}")) {
            assertTrue(blocks.keySet().stream().allMatch(at -> BakedBlocks.position(at)[1] <= 0));
            assertTrue(blocks.keySet().stream().anyMatch(at -> BakedBlocks.position(at)[1] < -7));
        }
        for (Map<String, String> blocks : baked("{\"colony\":{\"pitch\":0,\"azimuth\":90,\"trunk\":2,\"height\":10,\"radius\":4}}")) {
            assertTrue(blocks.keySet().stream().allMatch(at -> BakedBlocks.position(at)[0] >= -1));
            assertTrue("grows east", blocks.keySet().stream().anyMatch(at -> BakedBlocks.position(at)[0] > 7));
        }
    }

    @Test
    public void aThickTrunkThinsTowardTheTipsWhereTheTipPartGrows() {
        for (Map<String, String> blocks : baked("{\"colony\":{\"trunkRadius\":2,\"trunk\":5,\"part\":{\"role\":\"tip\",\"blob\":{\"radius\":0}}}}")) {
            Set<String> tips = placed(blocks, TIP);
            assertTrue("a base two blocks out", threeAcross(blocks, 0));
            assertTrue("several branches", tips.size() >= 4);
            int top = blocks.keySet().stream().mapToInt(at -> BakedBlocks.position(at)[1]).max().orElseThrow();
            assertFalse("thin twigs on top", threeAcross(blocks, top) || threeAcross(blocks, top - 1));
            assertTrue("tips grow in the crown", tips.stream().allMatch(at -> BakedBlocks.position(at)[1] >= 4));
        }
    }

    @Test
    public void aFanStaysFlatAndDroopPullsTheEdgeDown() {
        for (Map<String, String> blocks : baked("{\"colony\":{\"flatten\":1,\"facing\":90,\"gnarl\":0,\"radius\":8}}")) {
            assertTrue(blocks.keySet().stream().allMatch(at -> Math.abs(BakedBlocks.position(at)[2]) <= 1));
        }
        assertTrue(meanHeight(baked("{\"colony\":{\"droop\":[[0,0],[1,1.5]],\"radius\":8}}"))
                < meanHeight(baked("{\"colony\":{\"droop\":[[0,0],[1,-1.5]],\"radius\":8}}")));
    }

    private static boolean threeAcross(Map<String, String> blocks, int y) {
        return blocks.keySet().stream().map(BakedBlocks::position).filter(at -> at[1] == y).anyMatch(at ->
                IntStream.range(0, 9).allMatch(cell -> blocks.containsKey((at[0] + cell % 3 - 1) + "," + y + "," + (at[2] + cell / 3 - 1))));
    }

    private static double meanHeight(List<Map<String, String>> variants) {
        return variants.stream().flatMap(blocks -> blocks.keySet().stream()).mapToInt(at -> BakedBlocks.position(at)[1]).average().orElseThrow();
    }

    @Test
    public void bakingAgainGivesTheSameBlocksAndVariantsDiffer() {
        String parts = "{\"colony\":{}},{\"offset\":{\"x\":20},\"field\":{\"erosion\":0.7,\"holes\":0.4}}";
        List<Map<String, String>> first = baked(parts);
        assertEquals(first, baked(parts));
        assertEquals(first.size(), new HashSet<>(first).size());
    }

    @Test
    public void nothingOfAnErodedFieldFloats() {
        for (String settings : List.of("\"erosion\":1,\"scale\":3", "\"erosion\":0.8,\"ledges\":1,\"dip\":30", "\"holes\":1,\"holeSize\":4", "\"shell\":1,\"holes\":0.5", "\"facets\":12,\"terraces\":3",
                "\"facets\":14,\"cracks\":6,\"undercut\":1")) {
            for (Map<String, String> blocks : baked("{\"field\":{\"radius\":8,\"height\":14," + settings + "}}")) {
                Set<String> grounded = blocks.keySet().stream().filter(at -> BakedBlocks.position(at)[1] == 0).collect(Collectors.toSet());
                Map<Boolean, List<String>> kept = blocks.keySet().stream().collect(Collectors.partitioningBy(grounded::contains));
                List<String> all = new ArrayList<>(blocks.keySet());
                assertFalse(settings, grounded.isEmpty());
                // The ground joins whatever stands on it.
                all.addAll(plate(9));
                assertEquals(settings, 1, BakedBlocks.masses(all, 1));
                assertTrue(settings, kept.get(false).size() > 50);
            }
        }
    }

    private static List<String> plate(int reach) {
        List<String> plate = new ArrayList<>();
        for (int x = -2 * reach; x <= 2 * reach; x++) {
            for (int z = -2 * reach; z <= 2 * reach; z++) {
                plate.add(BakedBlocks.at(x, -1, z));
            }
        }
        return plate;
    }

    @Test
    public void aFieldHangsHollowsAndWearsBackInLayers() {
        for (Map<String, String> blocks : baked("{\"field\":{\"height\":-9}}")) {
            assertTrue(blocks.keySet().stream().allMatch(at -> BakedBlocks.position(at)[1] <= 0));
        }
        for (Map<String, String> blocks : baked("{\"field\":{\"erosion\":0,\"shell\":1,\"radius\":6,\"height\":12}}")) {
            assertFalse("hollow inside", blocks.containsKey("0,5,0"));
        }
        for (Map<String, String> blocks : baked("{\"field\":{\"erosion\":0,\"ledges\":1,\"layer\":2,\"radius\":8,\"height\":12,\"profile\":1}}")) {
            Set<Long> sizes = new HashSet<>();
            for (int y = 1; y < 11; y++) {
                sizes.add(layer(blocks, y));
            }
            assertTrue("layers of different width, not " + sizes, sizes.size() >= 3);
        }
    }

    @Test
    public void aFieldsChildrenStandOnItsSummit() {
        for (Map<String, String> blocks : baked("{\"field\":{\"erosion\":0.8},\"children\":[{\"role\":\"tip\",\"offset\":{\"y\":1},\"blob\":{\"radius\":0}}]}")) {
            int[] tip = BakedBlocks.position(placed(blocks, TIP).iterator().next());
            assertEquals(ROCK, blocks.get(BakedBlocks.at(tip[0], tip[1] - 1, tip[2])));
            assertEquals("the highest block", tip[1], blocks.keySet().stream().mapToInt(at -> BakedBlocks.position(at)[1]).max().orElseThrow());
        }
    }

    @Test
    public void aSurfaceClusterGrowsOutOfTheFacesItCovers() {
        String box = "{\"blob\":{\"radius\":4,\"height\":3,\"section\":\"SQUARE\",\"profile\":1}},";
        String cluster = "{\"role\":\"tip\",\"cluster\":{\"layout\":\"SURFACE\",\"on\":\"rock\",\"face\":\"%s\",\"count\":6,\"spacing\":2.5,\"part\":{\"stem\":{\"length\":3}}}}";
        for (Map<String, String> blocks : baked(box + cluster.formatted("UP"))) {
            Set<String> stems = placed(blocks, TIP);
            Set<String> feet = stems.stream().filter(at -> !stems.contains(below(at))).collect(Collectors.toSet());
            assertEquals(6, feet.size());
            assertTrue(feet.stream().allMatch(at -> ROCK.equals(blocks.get(below(at)))));
            assertEquals("straight up from the top", 18, stems.size());
        }
        for (Map<String, String> blocks : baked(box + cluster.formatted("SIDE"))) {
            for (String at : placed(blocks, TIP)) {
                int[] spot = BakedBlocks.position(at);
                assertTrue("out from a side: " + at, Math.abs(spot[0]) > 4 ^ Math.abs(spot[2]) > 4);
            }
        }
        for (Map<String, String> blocks : baked(box + cluster.formatted("UP").replace("\"count\":6", "\"count\":200"))) {
            List<String> feet = placed(blocks, TIP).stream().filter(at -> BakedBlocks.position(at)[1] == 4).toList();
            assertTrue("no more than fit " + feet.size(), feet.size() > 6 && feet.size() < 25);
        }
    }

    private static String below(String at) {
        int[] position = BakedBlocks.position(at);
        return BakedBlocks.at(position[0], position[1] - 1, position[2]);
    }

    @Test
    public void aGridPlacesRowsAndALineKeepsItsHeading() {
        for (Map<String, String> blocks : baked("{\"cluster\":{\"layout\":\"GRID\",\"count\":6,\"rows\":2,\"spacing\":4,\"facing\":0,\"part\":{\"blob\":{\"radius\":0}}}}")) {
            assertEquals(6, blocks.size());
            assertEquals(3, blocks.keySet().stream().map(at -> BakedBlocks.position(at)[0]).distinct().count());
            assertEquals(2, blocks.keySet().stream().map(at -> BakedBlocks.position(at)[2]).distinct().count());
        }
        for (Map<String, String> blocks : baked("{\"cluster\":{\"layout\":\"LINE\",\"count\":4,\"radius\":6,\"facing\":90,\"part\":{\"blob\":{\"radius\":0}}}}")) {
            assertTrue(blocks.keySet().stream().allMatch(at -> BakedBlocks.position(at)[2] == 0));
            assertNotEquals(1, blocks.keySet().stream().map(at -> BakedBlocks.position(at)[0]).distinct().count());
        }
    }

    @Test
    public void theRadiusOfASurfaceClusterIsMeasuredSidewaysSoItReachesTheTop() {
        String cluster = "{\"role\":\"tip\",\"cluster\":{\"layout\":\"SURFACE\",\"on\":\"rock\",\"face\":\"UP\",\"radius\":1,\"count\":3,\"part\":{\"blob\":{\"radius\":0}}}}";
        for (Map<String, String> blocks : baked("{\"role\":\"rock\",\"stem\":{\"length\":12,\"radius\":4}}," + cluster)) {
            Set<String> copies = placed(blocks, TIP);
            assertEquals(3, copies.size());
            assertTrue(copies.stream().map(BakedBlocks::position).allMatch(at -> at[1] >= 10 && Math.abs(at[0]) <= 1 && Math.abs(at[2]) <= 1));
        }
    }

    @Test
    public void anUndercutBoulderOverhangsAFlatFoot() {
        for (Map<String, String> blocks : baked("{\"field\":{\"radius\":8,\"height\":12,\"erosion\":0,\"facets\":12,\"undercut\":1}}")) {
            assertTrue("a narrow foot", layer(blocks, 0) < 0.7 * layer(blocks, 5));
            assertTrue("that still stands", layer(blocks, 0) >= 12);
            assertTrue("nothing under the ground line", blocks.keySet().stream().allMatch(at -> BakedBlocks.position(at)[1] >= 0));
        }
    }

    @Test
    public void cracksOpenASolidBoulder() {
        String boulder = "{\"field\":{\"radius\":8,\"height\":12,\"erosion\":0,\"facets\":12%s}}";
        int whole = baked(boulder.formatted("")).stream().mapToInt(Map::size).sum();
        int split = baked(boulder.formatted(",\"cracks\":4")).stream().mapToInt(Map::size).sum();
        assertTrue(split + " of " + whole, split < 0.97 * whole && split > 0.6 * whole);
    }

    @Test
    public void everyPocketOpensToTheOutsideAndGoesDeeperThanItsFace() {
        String rock = "{\"field\":{\"radius\":8,\"height\":14,\"erosion\":0%s}}";
        List<Map<String, String>> whole = baked(rock.formatted(""));
        List<Map<String, String>> holed = baked(rock.formatted(",\"holes\":1,\"holeSize\":3"));
        for (int variant = 0; variant < whole.size(); variant++) {
            Map<String, String> solid = whole.get(variant);
            Set<String> missing = new HashSet<>(solid.keySet());
            missing.removeAll(holed.get(variant).keySet());
            Set<String> skin = solid.keySet().stream().filter(at -> openSided(solid, at)).collect(Collectors.toSet());
            assertTrue("many pockets", missing.size() > 0.15 * solid.size());
            assertTrue("deeper than the skin", missing.stream().filter(at -> !skin.contains(at)).count() > 0.3 * missing.size());
            Set<String> air = new HashSet<>(missing);
            air.addAll(around(solid.keySet()));
            assertEquals("no pocket is shut in", 1, BakedBlocks.masses(air, 1));
        }
    }

    private static boolean openSided(Map<String, String> blocks, String at) {
        int[] spot = BakedBlocks.position(at);
        return List.of(new int[]{1, 0}, new int[]{-1, 0}, new int[]{0, 1}, new int[]{0, -1}).stream()
                .anyMatch(step -> !blocks.containsKey(BakedBlocks.at(spot[0] + step[0], spot[1], spot[2] + step[1])));
    }

    /** The open air in a box around the blocks. */
    private static Set<String> around(Set<String> blocks) {
        Set<String> air = new HashSet<>();
        for (int x = -20; x <= 20; x++) {
            for (int y = -1; y <= 20; y++) {
                for (int z = -20; z <= 20; z++) {
                    String at = BakedBlocks.at(x, y, z);
                    if (!blocks.contains(at)) {
                        air.add(at);
                    }
                }
            }
        }
        return air;
    }

    @Test
    public void anAlternativeSitsAtItsOwnSpotOnTheParent() {
        String parts = "{\"stem\":{\"length\":11},\"children\":[{\"role\":\"tip\",\"at\":1,\"offset\":{\"x\":3},\"choose\":[{\"part\":{\"at\":0.5,\"blob\":{\"radius\":0}}},{\"part\":{\"at\":0,\"blob\":{\"radius\":0}}}]}]}";
        Set<Integer> heights = baked(parts).stream().map(blocks -> BakedBlocks.position(placed(blocks, TIP).iterator().next())[1]).collect(Collectors.toSet());
        assertEquals(Set.of(0, 5), heights);
    }

    @Test
    public void aCopySlidesAlongWhatItGrowsOnToItsOwnSpot() {
        String ring = "{\"stem\":{\"length\":11},\"children\":[{\"role\":\"tip\",\"cluster\":{\"layout\":\"RING\",\"radius\":4,\"count\":4,\"part\":{\"at\":0.5,\"stem\":{\"length\":1}}}}]}";
        for (Map<String, String> blocks : baked(ring)) {
            Set<String> copies = placed(blocks, TIP);
            assertEquals(4, copies.size());
            assertTrue(copies.toString(), copies.stream().map(BakedBlocks::position).allMatch(at -> at[1] == 5 && Math.hypot(at[0], at[2]) > 3));
        }
        String branches = "{\"stem\":{\"length\":11},\"children\":[{\"branches\":{\"count\":4,\"from\":0.8,\"to\":1,\"part\":{\"role\":\"tip\",\"at\":0.2,\"stem\":{\"length\":3}}}}]}";
        for (Map<String, String> blocks : baked(branches)) {
            assertTrue(placed(blocks, TIP).stream().map(BakedBlocks::position).anyMatch(at -> at[1] <= 5));
        }
    }

    @Test
    public void aTipPartSlidesBackAlongItsBranch() {
        String colony = "{\"colony\":{\"radius\":7,\"height\":9,\"part\":{\"role\":\"tip\",\"at\":%s,\"blob\":{\"radius\":0}}}}";
        assertTrue(meanTipHeight(baked(colony.formatted("0"))) < meanTipHeight(baked(colony.formatted("1"))) - 1);
        assertEquals(baked(colony.formatted("1")), baked(colony.replace("\"at\":%s,", "")));
    }

    private static double meanTipHeight(List<Map<String, String>> variants) {
        return variants.stream().flatMap(blocks -> placed(blocks, TIP).stream()).mapToInt(at -> BakedBlocks.position(at)[1]).average().orElseThrow();
    }
}
