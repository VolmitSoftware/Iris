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

import art.arcane.iris.generation.procedural.part.HandPose;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.URISyntaxException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** Hands hold together, keep to their pose and can be told from each other. */
public class HandPartTest {
    private static final String NAIL = "minecraft:glowstone";
    private static final String WATER = "minecraft:water";
    private static final String STILL = ",\"gnarl\":0,\"roughness\":0,\"facing\":0,\"arm\":{\"sway\":0}";
    private static final String RIGHT = ",\"side\":\"RIGHT\"" + STILL;

    private ProceduralFixture fixture;

    @Before
    public void bindGameLikePlatform() throws URISyntaxException {
        fixture = ProceduralFixture.bind();
    }

    @After
    public void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    private List<Map<String, String>> baked(String part, int variants) {
        String recipe = """
                {"variants":%d,"materials":[{"role":"skin","block":"minecraft:stone"},{"role":"nail","block":"minecraft:glowstone"},
                 {"role":"arm","block":"minecraft:dirt"},{"role":"palm","block":"minecraft:gravel"},{"role":"finger","block":"minecraft:andesite"},
                 {"role":"joint","block":"minecraft:diorite"},{"role":"sinew","block":"minecraft:oak_wood"},{"role":"water","block":"minecraft:water"}],"parts":[%s]}""";
        return fixture.written(recipe.formatted(variants, part)).variants().stream().map(BakedBlocks::of).toList();
    }

    private Map<String, String> hand(String settings) {
        return baked("{\"hand\":{" + settings + "}}", 1).getFirst();
    }

    private static Set<String> placed(Map<String, String> blocks, String key) {
        return blocks.entrySet().stream().filter(block -> block.getValue().equals(key)).map(Map.Entry::getKey).collect(Collectors.toSet());
    }

    private static int[] ends(Map<String, String> blocks, int side) {
        int[] sorted = blocks.keySet().stream().mapToInt(at -> BakedBlocks.position(at)[side]).sorted().toArray();
        return new int[]{sorted[0], sorted[sorted.length - 1]};
    }

    @Test
    public void everyPoseIsOnePieceAtEverySize() {
        for (HandPose pose : HandPose.values()) {
            for (String size : List.of("[3,6]", "[8,14]", "34")) {
                String settings = "\"pair\":\"NONE\",\"pose\":\"" + pose + "\",\"size\":" + size + ",\"flesh\":[0,1],\"gnarl\":[0,1],\"broken\":0.2,\"missing\":0.1";
                for (Map<String, String> blocks : baked("{\"hand\":{" + settings + "}}", 6)) {
                    assertEquals(pose + " " + size, 1, BakedBlocks.masses(blocks.keySet(), 1));
                }
            }
        }
    }

    @Test
    public void anOpenHandShowsItsFingersApart() {
        for (int size : new int[]{12, 24, 48}) {
            Map<String, String> blocks = hand("\"size\":" + size + ",\"claws\":0.4,\"nailRole\":\"nail\"" + RIGHT);
            assertEquals("nails at " + size, 5, BakedBlocks.masses(placed(blocks, NAIL), 3));
            assertEquals("as tall as arm and hand", 2.5 * size, ends(blocks, 1)[1], size * 0.2);
        }
        assertEquals(7, BakedBlocks.masses(placed(hand("\"size\":30,\"fingers\":6,\"claws\":0.4,\"nailRole\":\"nail\"" + RIGHT), NAIL), 3));
    }

    @Test
    public void aLeftHandMirrorsARightOne() {
        for (HandPose pose : HandPose.values()) {
            String settings = "\"pair\":\"NONE\",\"size\":19,\"pose\":\"" + pose + "\"";
            Set<String> right = hand(settings + RIGHT).keySet();
            Set<String> left = hand(settings + ",\"side\":\"LEFT\"" + STILL).keySet();
            Set<String> mirrored = left.stream().map(BakedBlocks::position).map(at -> BakedBlocks.at(-at[0], at[1], at[2])).collect(Collectors.toCollection(TreeSet::new));
            mirrored.removeAll(right);
            assertTrue(pose + ": " + mirrored.size() + " of " + right.size() + " differ", mirrored.size() < right.size() * 0.03);
            assertNotEquals(pose.name(), right, left);
        }
    }

    @Test
    public void plantedHandsTouchTheGroundWithTheirFingertips() {
        for (String pose : List.of("CRAWLING", "DIGGING")) {
            for (Map<String, String> blocks : baked("{\"hand\":{\"size\":[16,40],\"nailRole\":\"nail\",\"claws\":0.6,\"pose\":\"" + pose + "\"}}", 8)) {
                Set<String> nails = placed(blocks, NAIL);
                int lowest = nails.stream().mapToInt(at -> BakedBlocks.position(at)[1]).min().orElseThrow();
                assertTrue(pose + " at " + lowest, lowest >= -1 && lowest <= 1);
                Set<String> resting = nails.stream().filter(at -> BakedBlocks.position(at)[1] <= lowest + 1).collect(Collectors.toSet());
                assertTrue(pose + " rests on " + BakedBlocks.masses(resting, 3), BakedBlocks.masses(resting, 3) >= 4);
            }
        }
    }

    @Test
    public void aBuriedHandLeavesOnlyAStumpBelowTheGround() {
        int above = ends(hand("\"size\":20,\"pose\":\"OPEN\",\"buried\":1" + RIGHT), 1)[1];
        int below = ends(hand("\"size\":20,\"pose\":\"OPEN\",\"buried\":1" + RIGHT), 1)[0];
        assertEquals("only the hand", 20, above, 3);
        assertTrue("down to " + below, below < 0 && below >= -9);
        assertTrue("only the fingers", ends(hand("\"size\":20,\"pose\":\"BURIED\"" + RIGHT), 1)[1] < 16);
    }

    @Test
    public void aBlendRunsFromOnePoseToTheOther() {
        String open = "\"size\":20,\"into\":\"FIST\",\"blend\":%s" + RIGHT;
        assertEquals(hand("\"size\":20" + RIGHT), hand(open.formatted("0")));
        assertEquals(hand("\"size\":20,\"pose\":\"FIST\"" + RIGHT), hand(open.formatted("1")));
        int between = ends(hand(open.formatted("0.5")), 1)[1];
        assertTrue(between < ends(hand(open.formatted("0")), 1)[1] && between > ends(hand(open.formatted("1")), 1)[1]);
        assertEquals("no two alike", 6, new HashSet<>(baked("{\"hand\":{\"size\":12,\"into\":\"FIST\",\"blend\":[0,1]}}", 6)).size());
    }

    @Test
    public void everySettingOfAPoseCanBeSet() {
        String before = "\"size\":20" + RIGHT;
        for (String setting : List.of("\"bend\":40", "\"curl\":0.7", "\"spread\":2", "\"wrist\":60", "\"tilt\":30", "\"twist\":90", "\"lean\":40", "\"elbow\":80",
                "\"cup\":1", "\"claws\":2", "\"buried\":0.5", "\"length\":0.6", "\"thickness\":1.6", "\"joints\":2", "\"sinews\":0", "\"flesh\":0", "\"pitch\":0,\"azimuth\":0",
                "\"palm\":{\"width\":1.5}", "\"palm\":{\"length\":1.5}", "\"palm\":{\"thickness\":1.8}", "\"palm\":{\"web\":0.8}",
                "\"thumb\":{\"spread\":0}", "\"thumb\":{\"bend\":60}", "\"thumb\":{\"curl\":0.8}", "\"thumb\":{\"length\":0.5}", "\"thumb\":{\"missing\":1}",
                "\"each\":[{\"finger\":2,\"curl\":0.9}]", "\"each\":[{\"finger\":1,\"bend\":60}]", "\"each\":[{\"finger\":4,\"spread\":-30}]", "\"each\":[{\"finger\":3,\"length\":0.5}]")) {
            assertNotEquals(setting, hand(before), hand(before + "," + setting));
        }
        assertNotEquals(hand("\"size\":20" + RIGHT), hand("\"size\":20" + RIGHT.replace("\"sway\":0", "\"sway\":0,\"elbows\":3")));
    }

    @Test
    public void missingAndBrokenFingersAreShorterThanWholeOnes() {
        String claws = "\"size\":24,\"claws\":0.4,\"nailRole\":\"nail\"" + RIGHT;
        assertEquals("only the thumb", 1, BakedBlocks.masses(placed(hand(claws + ",\"missing\":1"), NAIL), 3));
        assertEquals(4, BakedBlocks.masses(placed(hand(claws + ",\"each\":[{\"finger\":2,\"missing\":1}]"), NAIL), 3));
        Map<String, String> broken = hand(claws + ",\"broken\":1");
        assertEquals(1, BakedBlocks.masses(placed(broken, NAIL), 3));
        assertTrue(ends(broken, 1)[1] < ends(hand(claws), 1)[1]);
        assertTrue(ends(broken, 1)[1] > ends(hand(claws + ",\"missing\":1"), 1)[1]);
    }

    @Test
    public void twoHandsAlmostTouch() {
        for (int gap : new int[]{2, 5}) {
            for (Map<String, String> blocks : baked("{\"hand\":{\"pose\":\"CREATING\",\"size\":[14,30],\"facing\":0,\"gap\":" + gap + "}}", 4)) {
                assertEquals("two arms", 2, BakedBlocks.masses(blocks.keySet(), 1));
                assertEquals("empty blocks between the fingertips", gap, emptyBetween(blocks.keySet()), 1.6);
            }
        }
    }

    @Test
    public void armsASetDistanceApartStandThereAndStillMeet() {
        for (Map<String, String> blocks : baked("{\"hand\":{\"pose\":\"CREATING\",\"size\":30,\"facing\":0,\"gap\":2,\"apart\":3.5}}", 8)) {
            List<int[]> foot = blocks.keySet().stream().map(BakedBlocks::position).filter(at -> at[1] == 1).toList();
            assertEquals("the arm in the west", -52, foot.stream().filter(at -> at[0] < 0).mapToInt(at -> at[0]).average().orElseThrow(), 4);
            assertEquals("the arm in the east", 52, foot.stream().filter(at -> at[0] > 0).mapToInt(at -> at[0]).average().orElseThrow(), 4);
            assertEquals("two arms", 2, BakedBlocks.masses(blocks.keySet(), 1));
            assertEquals("empty blocks between the fingertips", 2, emptyBetween(blocks.keySet()), 1.6);
        }
    }

    /** How many empty blocks lie between the westernmost mass and the rest where they come closest. */
    private static double emptyBetween(Collection<String> blocks) {
        Set<String> rest = new HashSet<>(blocks);
        List<int[]> west = new ArrayList<>();
        Deque<int[]> open = new ArrayDeque<>();
        int[] first = blocks.stream().map(BakedBlocks::position).min(Comparator.comparingInt((int[] at) -> at[0])).orElseThrow();
        rest.remove(BakedBlocks.at(first[0], first[1], first[2]));
        open.add(first);
        while (!open.isEmpty()) {
            int[] from = open.poll();
            west.add(from);
            for (int[] side : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}}) {
                int[] next = {from[0] + side[0], from[1] + side[1], from[2] + side[2]};
                if (rest.remove(BakedBlocks.at(next[0], next[1], next[2]))) {
                    open.add(next);
                }
            }
        }
        int edge = west.stream().mapToInt(at -> at[0]).max().orElseThrow();
        List<int[]> east = rest.stream().map(BakedBlocks::position).filter(at -> at[0] < edge + 14).toList();
        return west.stream().filter(at -> at[0] > edge - 14)
                .mapToDouble(a -> east.stream().mapToDouble(b -> Math.sqrt(square(a[0] - b[0]) + square(a[1] - b[1]) + square(a[2] - b[2]))).min().orElse(99)).min().orElse(99) - 1;
    }

    private static double square(double value) {
        return value * value;
    }

    @Test
    public void prayingHandsStandOnTwoArmsAndMeetAbove() {
        for (Map<String, String> blocks : baked("{\"hand\":{\"pose\":\"PRAYING\",\"size\":[10,30]}}", 6)) {
            assertEquals(1, BakedBlocks.masses(blocks.keySet(), 1));
            Set<String> foot = blocks.keySet().stream().filter(at -> BakedBlocks.position(at)[1] == 1).collect(Collectors.toSet());
            assertEquals(2, BakedBlocks.masses(foot, 3));
        }
        String apart = "\"pose\":\"PRAYING\",\"size\":20,\"apart\":%s" + STILL;
        int[] wide = ends(hand(apart.formatted("2")), 0);
        int[] close = ends(hand(apart.formatted("0.6")), 0);
        assertTrue(wide[1] - wide[0] > close[1] - close[0] + 10);
    }

    @Test
    public void anotherPartGrowsInThePalmAndOnEveryFingertip() {
        String tip = "\"part\":{\"role\":\"nail\",\"blob\":{\"radius\":1}}";
        assertEquals(5, BakedBlocks.masses(placed(hand("\"size\":20," + tip + RIGHT), NAIL), 3));
        assertEquals("only the first finger", 1, BakedBlocks.masses(placed(hand("\"size\":20," + tip.replace("\"role\"", "\"chance\":[[0,0],[0.2,0],[0.2,1],[0.3,1],[0.3,0]],\"role\"") + RIGHT), NAIL), 3));
        Map<String, String> holding = baked("{\"hand\":{\"pose\":\"HOLDING\",\"size\":24" + RIGHT + "},\"children\":[{\"role\":\"nail\",\"blob\":{\"radius\":1}}]}", 1).getFirst();
        int[] held = placed(holding, NAIL).stream().map(BakedBlocks::position).max(Comparator.comparingInt(at -> at[1])).orElseThrow();
        assertTrue("above the arm", held[1] > 24 * 1.3);
        assertFalse("nothing over the palm", holding.containsKey(BakedBlocks.at(held[0], held[1] + 1, held[2])));
        assertTrue("fingers around it", ends(holding, 1)[1] > held[1] + 5);
    }

    @Test
    public void everyRegionTakesItsOwnRole() {
        Map<String, String> blocks = hand("\"size\":40,\"claws\":0.4,\"armRole\":\"arm\",\"palmRole\":\"palm\",\"fingerRole\":\"finger\",\"jointRole\":\"joint\",\"sinewRole\":\"sinew\",\"nailRole\":\"nail\"" + RIGHT);
        assertEquals(Set.of("minecraft:stone", "minecraft:dirt", "minecraft:gravel", "minecraft:andesite", "minecraft:diorite", "minecraft:oak_wood[axis=y]", NAIL), new HashSet<>(blocks.values()));
        assertEquals("without them all is the part's own", Set.of("minecraft:stone"), new HashSet<>(hand("\"size\":40" + RIGHT).values()));
        Set<String> palm = placed(blocks, "minecraft:gravel");
        double front = palm.stream().mapToInt(at -> BakedBlocks.position(at)[2]).average().orElseThrow();
        double back = placed(blocks, "minecraft:stone").stream().mapToInt(at -> BakedBlocks.position(at)[2]).average().orElseThrow();
        assertTrue("the palm looks south", front > back);
    }

    @Test
    public void aBowlHoldsWaterWithoutLosingAny() {
        for (Map<String, String> blocks : baked("{\"hand\":{\"pose\":\"CUPPED\",\"size\":[24,44],\"spread\":[1,18],\"poolRole\":\"water\"}}", 6)) {
            Set<String> water = placed(blocks, WATER);
            assertTrue(water.size() + " blocks of water", water.size() > 8);
            for (String at : water) {
                int[] from = BakedBlocks.position(at);
                for (int[] side : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}}) {
                    assertTrue("water at " + at + " runs out", blocks.containsKey(BakedBlocks.at(from[0] + side[0], from[1] + side[1], from[2] + side[2])));
                }
            }
        }
    }

    @Test
    public void aFilledHandRunsOverItsEdgeToTheGround() {
        for (Map<String, String> blocks : baked("{\"hand\":{\"pose\":\"CUPPED\",\"size\":[30,44],\"claws\":0,\"poolRole\":\"water\",\"fallRole\":\"nail\"}}", 6)) {
            Set<String> fall = placed(blocks, NAIL);
            int[] top = fall.stream().map(BakedBlocks::position).max(Comparator.comparingInt(at -> at[1])).orElseThrow();
            assertTrue("the fall reaches the ground", fall.contains(BakedBlocks.at(top[0], 0, top[2])));
            assertEquals("the fall starts level with the pool", placed(blocks, WATER).stream().mapToInt(at -> BakedBlocks.position(at)[1]).max().orElseThrow(), top[1]);
            for (int y = 0; y <= top[1]; y++) {
                assertTrue("the fall breaks off at " + y, fall.contains(BakedBlocks.at(top[0], y, top[2])));
            }
        }
    }

    @Test
    public void bakingAgainGivesTheSameHandsAndTurnsThemWithTheirFacing() {
        String any = "{\"hand\":{\"size\":[8,30],\"pose\":\"GRASPING\",\"broken\":0.3}}";
        assertEquals(baked(any, 5), baked(any, 5));
        Set<String> south = hand("\"size\":16,\"pose\":\"REACHING\"" + RIGHT).keySet();
        Set<String> east = hand("\"size\":16,\"pose\":\"REACHING\"" + RIGHT.replace("\"facing\":0", "\"facing\":90")).keySet();
        assertTrue("leans south", south.stream().mapToInt(at -> BakedBlocks.position(at)[2]).average().orElseThrow() > 2);
        assertTrue("leans east", east.stream().mapToInt(at -> BakedBlocks.position(at)[0]).average().orElseThrow() > 2);
    }
}
