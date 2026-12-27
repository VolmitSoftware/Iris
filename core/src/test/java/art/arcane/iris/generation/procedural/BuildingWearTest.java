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
import art.arcane.iris.generation.procedural.built.BuildingFootprint;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.volmlib.util.math.RNG;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IntSummaryStatistics;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Bakes buildings at every stage of ruin. */
public class BuildingWearTest {
    private static final double[] DECAYS = {0.05, 0.2, 0.35, 0.5, 0.65, 0.8, 1};

    private static final int BUILDINGS = 12;
    /** The fewest blocks a stretch of roof that still stands has. */
    private static final int LEAST_ROOF = 5;
    /** The most blocks a course of roof may run on beside what is left under it. */
    private static final int MOST_BESIDE = 4;
    /** The fewest touching columns that count as a wall, and the most a single one stands above it. */
    private static final int WIDE = 5;
    private static final int MOST_BARE = 2;
    private static final Pattern THIN = Pattern.compile("pane|door|fence|bars|_bed|lantern|torch|button|plate|carpet|ladder|lectern|pot|rod");

    /** One building at one stage of ruin, and as it was. */
    private record Ruin(String name, int stage, IrisObject whole, IrisObject worn) {
    }

    private static final List<Ruin> RUINS = new ArrayList<>();
    private static ProceduralFixture fixture;

    @BeforeClass
    public static void bakeRuins() throws Exception {
        fixture = ProceduralFixture.bind();
        for (int index = 0; index < BUILDINGS; index++) {
            IrisObject whole = bake(recipe(index), 0);
            for (int stage = 0; stage < DECAYS.length; stage++) {
                RUINS.add(new Ruin("building " + index + " at " + DECAYS[stage], stage, whole, bake(recipe(index), DECAYS[stage])));
            }
        }
    }

    @AfterClass
    public static void unbindPlatform() {
        RUINS.clear();
        ProceduralFixture.unbind();
    }

    private static IrisObject bake(String recipe, double decay) {
        return bake(recipe, decay, 1);
    }

    private static IrisObject bake(String recipe, double decay, long seed) {
        return fixture.written(recipe).bake(new ProceduralInputs(Map.of(), null, OptionalDouble.of(decay)), seed).orElseThrow();
    }

    private static String recipe(int index) {
        BuildingFootprint footprint = BuildingFootprint.values()[index % BuildingFootprint.values().length];
        RNG rng = new RNG(index * 77L + 5);
        return BuildingWalkTest.recipe(footprint, 9 + rng.i(15), 9 + rng.i(13), 500 + index);
    }

    @Test
    public void nothingHangsInTheAirAtAnyDecay() {
        for (Ruin ruin : RUINS) {
            BlockWalk worn = new BlockWalk(ruin.worn());
            Set<Long> loose = new HashSet<>(worn.blocks().keySet());
            loose.removeAll(held(worn));
            assertTrue(ruin.name() + " has " + loose.size() + " blocks in the air", loose.isEmpty());
        }
    }

    /** Everything that touches the ground, or something that does, by a face or an edge. */
    private static Set<Long> held(BlockWalk ruin) {
        Set<Long> held = new HashSet<>();
        ArrayDeque<Long> open = new ArrayDeque<>();
        for (long key : ruin.blocks().keySet()) {
            if (BlockWalk.y(key) <= ruin.groundY() && held.add(key)) {
                open.add(key);
            }
        }
        while (!open.isEmpty()) {
            long key = open.poll();
            for (int step = 0; step < 27; step++) {
                int stepX = step % 3 - 1;
                int stepY = step / 3 % 3 - 1;
                int stepZ = step / 9 - 1;
                long beside = BlockWalk.key(BlockWalk.x(key) + stepX, BlockWalk.y(key) + stepY, BlockWalk.z(key) + stepZ);
                if (Math.abs(stepX) + Math.abs(stepY) + Math.abs(stepZ) < 3 && ruin.blocks().containsKey(beside) && held.add(beside)) {
                    open.add(beside);
                }
            }
        }
        return held;
    }

    @Test
    public void noScrapsOfRoofAreLeftStanding() {
        for (int seed = 0; seed < BUILDINGS; seed++) {
            String recipe = "{\"variants\":1," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"building\":{\"width\":13,\"depth\":11,\"storeys\":2,\"dormers\":0.5,"
                    + "\"roofs\":[{\"shape\":\"GABLE\"},{\"shape\":\"HIP\"},{\"shape\":\"GAMBREL\"}]}}],\"wear\":{\"rubble\":0}}";
            for (double decay : new double[]{0.3, 0.4, 0.45, 0.5, 0.6}) {
                IrisObject ruin = fixture.written(recipe).bake(new ProceduralInputs(Map.of(), null, OptionalDouble.of(decay)), seed).orElseThrow();
                Map<Long, String> blocks = new BlockWalk(ruin).blocks();
                Set<Long> roof = new TreeSet<>(blocks.keySet());
                roof.removeIf(key -> !blocks.get(key).contains("roof_") && !blocks.get(key).contains("trim_"));
                for (Set<Long> piece : pieces(roof)) {
                    assertTrue("house " + seed + " at " + decay + " keeps " + piece.size() + " blocks of roof",
                            piece.size() >= LEAST_ROOF || piece.stream().noneMatch(key -> blocks.get(key).contains("roof_")));
                }
            }
        }
    }

    @Test
    public void noStretchOfRoofRunsFarBesideWhatCarriesIt() {
        String recipe = "{\"variants\":1," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"building\":{\"width\":[13,19],\"depth\":[9,13],\"storeys\":2,"
                + "\"roofs\":[{\"shape\":\"GABLE\",\"pitch\":[1,2]},{\"shape\":\"HIP\"},{\"shape\":\"GAMBREL\"}]}}],\"wear\":{\"rubble\":0}}";
        List<String> hanging = new ArrayList<>();
        for (int seed = 0; seed < 2 * BUILDINGS; seed++) {
            for (double decay : new double[]{0, 0.1, 0.2, 0.3}) {
                BlockWalk house = new BlockWalk(bake(recipe, decay, seed));
                int furthest = furthestRoof(house);
                if (furthest > MOST_BESIDE) {
                    hanging.add("house " + seed + " at " + decay + ": " + furthest);
                }
            }
        }
        assertTrue(String.join("\n", hanging), hanging.isEmpty());
    }

    /** The most blocks any roof lies beside what carries it, with nothing below on the way. */
    private static int furthestRoof(BlockWalk house) {
        Map<Long, Integer> besides = new HashMap<>();
        ArrayDeque<Long> open = new ArrayDeque<>();
        for (long key : house.blocks().keySet()) {
            if (BlockWalk.y(key) <= house.groundY()) {
                besides.put(key, 0);
                open.add(key);
            }
        }
        while (!open.isEmpty()) {
            long key = open.pollFirst();
            for (int step = 0; step < 27; step++) {
                int stepX = step % 3 - 1;
                int stepY = step / 3 % 3 - 1;
                int stepZ = step / 9 - 1;
                int apart = Math.abs(stepX) + Math.abs(stepY) + Math.abs(stepZ);
                long beside = BlockWalk.key(BlockWalk.x(key) + stepX, BlockWalk.y(key) + stepY, BlockWalk.z(key) + stepZ);
                String state = house.blocks().get(beside);
                boolean rests = stepY == 1 && (apart == 1 || apart == 2 && state != null && state.contains("roof_"));
                int next = besides.get(key) + (rests ? 0 : 1);
                if (state == null || apart != 1 && !rests || besides.getOrDefault(beside, Integer.MAX_VALUE) <= next) {
                    continue;
                }
                besides.put(beside, next);
                if (rests) {
                    open.addFirst(beside);
                } else {
                    open.addLast(beside);
                }
            }
        }
        return besides.entrySet().stream().filter(block -> house.blocks().get(block.getKey()).contains("roof_")).mapToInt(Map.Entry::getValue).max().orElse(0);
    }

    private static List<Set<Long>> pieces(Set<Long> blocks) {
        List<Set<Long>> pieces = new ArrayList<>();
        Set<Long> left = new TreeSet<>(blocks);
        while (!left.isEmpty()) {
            Set<Long> piece = new HashSet<>();
            ArrayDeque<Long> open = new ArrayDeque<>(List.of(left.iterator().next()));
            while (!open.isEmpty()) {
                long key = open.poll();
                if (!left.remove(key)) {
                    continue;
                }
                piece.add(key);
                for (int step = 0; step < 27; step++) {
                    open.add(BlockWalk.key(BlockWalk.x(key) + step % 3 - 1, BlockWalk.y(key) + step / 3 % 3 - 1, BlockWalk.z(key) + step / 9 - 1));
                }
            }
            pieces.add(piece);
        }
        return pieces;
    }

    @Test
    public void chimneysAndPostsFallWithWhatStoodAroundThem() {
        String house = "{" + BuildingWalkTest.MATERIALS.replaceFirst("\\[", "[{\"role\":\"frame\",\"block\":\"minecraft:frame_log\"},")
                + ",\"parts\":[{\"building\":{\"width\":[9,17],\"depth\":[9,15],\"storeys\":[1,2],\"frames\":[\"TIMBER\"],\"bay\":3,\"rooms\":[{\"hearth\":true}],\"roofs\":[{\"pitch\":[1,2]}]}}]}";
        for (double decay : new double[]{0.3, 0.45, 0.6}) {
            for (int seed = 0; seed < 12; seed++) {
                BlockWalk worn = new BlockWalk(fixture.written(house).bake(new ProceduralInputs(Map.of(), null, OptionalDouble.of(decay)), seed).orElseThrow());
                Map<Long, Integer> walls = new HashMap<>();
                worn.blocks().forEach((key, state) -> {
                    if (!isPost(state)) {
                        walls.merge(BlockWalk.key(BlockWalk.x(key), 0, BlockWalk.z(key)), BlockWalk.y(key), Math::max);
                    }
                });
                for (Map.Entry<Long, String> block : worn.blocks().entrySet()) {
                    long key = block.getKey();
                    int highest = worn.groundY();
                    for (int step = 0; isPost(block.getValue()) && step < 49; step++) {
                        highest = Math.max(highest, walls.getOrDefault(BlockWalk.key(BlockWalk.x(key) + step % 7 - 3, 0, BlockWalk.z(key) + step / 7 - 3), highest));
                    }
                    assertTrue(block.getValue() + " stands " + (BlockWalk.y(key) - highest) + " above the walls beside it at " + decay + " seed " + seed,
                            !isPost(block.getValue()) || BlockWalk.y(key) <= highest + 3);
                }
            }
        }
    }

    private static boolean isPost(String state) {
        return state.contains("chimney_") || state.contains("frame_");
    }

    @Test
    public void doorsAndBedsGoAsAWholeAndFixturesWithTheirBlock() {
        for (Ruin ruin : RUINS) {
            BuildingWalkTest.assertWhole(ruin.name(), new BlockWalk(ruin.worn()));
            for (IrisBlockVector fixtureAt : ruin.worn().getDetails().fixtures().keySet()) {
                assertNotNull(ruin.name(), ruin.worn().getBlocks().get(fixtureAt));
            }
        }
    }

    @Test
    public void aHousePeopleLiveInKeepsItsRoofHoweverTallTheGable() {
        for (String shape : List.of("GABLE", "HIP", "GAMBREL", "SHED")) {
            String recipe = "{\"variants\":1," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"building\":{\"width\":[11,17],\"depth\":[11,15],\"storeys\":1,"
                    + "\"roofs\":[{\"shape\":\"" + shape + "\",\"pitch\":[1,2]}]}}]}";
            for (int seed = 0; seed < BUILDINGS; seed++) {
                BlockWalk whole = new BlockWalk(bake(recipe, 0, seed));
                BlockWalk worn = new BlockWalk(bake(recipe, 0.12, seed));
                assertShare(shape + " " + seed, count(worn, "roof_", 0) / (double) count(whole, "roof_", 0), 0.95, 1);
            }
        }
    }

    @Test
    public void brokenBeamsAndDoorsWithoutAWallComeDown() {
        List<String> left = new ArrayList<>();
        for (int index = 0; index < 2 * BUILDINGS; index++) {
            String recipe = "{\"variants\":1," + BuildingWalkTest.MATERIALS.replace("[{\"role\":\"wall\"", "[{\"role\":\"frame\",\"block\":\"minecraft:oak_log\"},{\"role\":\"wall\"")
                    + ",\"parts\":[{\"building\":{\"width\":[9,15],\"depth\":[9,13],\"frames\":[\"TIMBER\",\"BUTTRESSES\"],\"openRoof\":true,\"roomSize\":20,"
                    + "\"roofs\":[{\"pitch\":[1,2]}]}}],\"wear\":{\"rubble\":0}}";
            for (double decay : new double[]{0.1, 0.2, 0.3, 0.4}) {
                BlockWalk ruin = new BlockWalk(bake(recipe, decay, index));
                for (Map.Entry<Long, String> block : ruin.blocks().entrySet()) {
                    String name = "house " + index + " at " + decay + ": " + block.getValue() + " at " + BlockWalk.x(block.getKey()) + " " + BlockWalk.y(block.getKey()) + " " + BlockWalk.z(block.getKey());
                    if (block.getValue().contains("_door") && !isWalledIn(ruin, block)) {
                        left.add(name);
                    }
                    for (BlockFace end : BlockFace.values()) {
                        if (block.getValue().contains("oak_log[axis=" + (end.stepX() != 0 ? "x" : "z")) && end.stepY() == 0 && bareLength(ruin, block, end) > 1) {
                            left.add(name);
                        }
                    }
                }
            }
        }
        assertTrue(left.size() + " left\n" + String.join("\n", left), left.isEmpty());
    }

    private static boolean isWalledIn(BlockWalk ruin, Map.Entry<Long, String> door) {
        boolean eastWest = Set.of("north", "south").contains(BlockWalk.facing(door.getValue()));
        return ruin.blocks().containsKey(beside(door.getKey(), eastWest ? BlockFace.EAST : BlockFace.SOUTH)) && ruin.blocks().containsKey(beside(door.getKey(), eastWest ? BlockFace.WEST : BlockFace.NORTH));
    }

    /** How many blocks of a beam that ends in the air have nothing around them. */
    private static int bareLength(BlockWalk ruin, Map.Entry<Long, String> beam, BlockFace end) {
        if (ruin.blocks().containsKey(beside(beam.getKey(), end))) {
            return 0;
        }
        int bare = 0;
        for (long key = beam.getKey(); beam.getValue().equals(ruin.blocks().get(key)); key = beside(key, end.opposite())) {
            long at = key;
            if (Arrays.stream(BlockFace.values()).anyMatch(side -> side != end && side != end.opposite() && ruin.blocks().containsKey(beside(at, side)))) {
                break;
            }
            bare++;
        }
        return bare;
    }

    private static long beside(long key, BlockFace side) {
        return BlockWalk.key(BlockWalk.x(key) + side.stepX(), BlockWalk.y(key) + side.stepY(), BlockWalk.z(key) + side.stepZ());
    }

    @Test
    public void whatHangsAndStandsKeepsAWholeBlockToHoldOnTo() {
        assertNone(BlockWalk::unheld);
    }

    @Test
    public void aWindowFallsOutAsAWhole() {
        assertNone(BlockWalk::unframedPanes);
    }

    @Test
    public void noRubbleLiesAgainstTheGlass() {
        assertNone(BlockWalk::blockedPanes);
    }

    @Test
    public void aDoorHasFloorOnOneSideAtLeast() {
        assertNone(BlockWalk::doorsWithoutFloor);
    }

    @Test
    public void rubbleLeavesTheWayThroughDoorsOpen() {
        assertNone(BlockWalk::blockedDoors);
    }

    private static void assertNone(Function<BlockWalk, List<String>> flaws) {
        List<String> found = new ArrayList<>();
        for (Ruin ruin : RUINS) {
            flaws.apply(new BlockWalk(ruin.worn())).forEach(flaw -> found.add(ruin.name() + ": " + flaw));
        }
        assertTrue(found.size() + " flaws\n" + String.join("\n", found), found.isEmpty());
    }

    /** The lintel over a hearth spans from one side of it to the other; a chimney that lost one of them does not reach out over nothing. */
    @Test
    public void noChimneyHangsOverWhereItsHearthStood() {
        List<String> hanging = new ArrayList<>();
        int chimneys = 0;
        for (Ruin ruin : RUINS) {
            BlockWalk worn = new BlockWalk(ruin.worn());
            for (Map.Entry<Long, String> block : worn.blocks().entrySet()) {
                long key = block.getKey();
                if (!block.getValue().contains("chimney_") || BlockWalk.y(key) <= worn.groundY()) {
                    continue;
                }
                chimneys++;
                if (!worn.blocks().containsKey(beside(key, BlockFace.DOWN)) && !(isCarried(worn, key, BlockFace.EAST) && isCarried(worn, key, BlockFace.WEST))
                        && !(isCarried(worn, key, BlockFace.NORTH) && isCarried(worn, key, BlockFace.SOUTH))) {
                    hanging.add(ruin.name() + ": " + block.getValue() + " at " + BlockWalk.x(key) + " " + (BlockWalk.y(key) - worn.groundY()) + " " + BlockWalk.z(key));
                }
            }
        }
        assertTrue("only " + chimneys + " blocks", chimneys > 50);
        assertTrue(hanging.size() + " hang\n" + String.join("\n", hanging), hanging.isEmpty());
    }

    /** Whether the row of blocks to this side comes to one that stands on another. */
    private static boolean isCarried(BlockWalk ruin, long key, BlockFace side) {
        long next = beside(key, side);
        while (ruin.blocks().containsKey(next) && !THIN.matcher(ruin.blocks().get(next)).find()) {
            if (ruin.blocks().containsKey(beside(next, BlockFace.DOWN))) {
                return true;
            }
            next = beside(next, side);
        }
        return false;
    }

    @Test
    public void theLightBesideADoorGoesWithTheDoor() {
        List<String> left = new ArrayList<>();
        int lit = 0;
        for (Ruin ruin : RUINS) {
            BlockWalk worn = new BlockWalk(ruin.worn());
            Map<Long, String> whole = movedOnto(worn, new BlockWalk(ruin.whole()));
            for (Map.Entry<Long, String> block : worn.blocks().entrySet()) {
                if (!block.getValue().contains("lantern") || !block.getValue().contains("hanging=true")) {
                    continue;
                }
                List<Long> doors = new ArrayList<>();
                for (BlockFace side : List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST)) {
                    long corner = beside(beside(block.getKey(), side), side.turned(1));
                    if (whole.getOrDefault(corner, "").contains("half=upper")) {
                        doors.add(corner);
                    }
                }
                lit += doors.isEmpty() ? 0 : 1;
                if (!doors.isEmpty() && doors.stream().noneMatch(worn.blocks()::containsKey)) {
                    left.add(ruin.name() + ": lantern at " + BlockWalk.x(block.getKey()) + " " + (BlockWalk.y(block.getKey()) - worn.groundY()) + " " + BlockWalk.z(block.getKey()));
                }
            }
        }
        assertTrue("only " + lit + " lights", lit > 3);
        assertTrue(left.size() + " left\n" + String.join("\n", left), left.isEmpty());
    }

    @Test
    public void anArmGoesWithTheLanternThatHungOnIt() {
        List<String> bare = new ArrayList<>();
        int arms = 0;
        String recipe = "{\"variants\":1," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"building\":{\"width\":11,\"depth\":11,\"storeys\":1,\"windows\":[{\"chance\":0}],\"doors\":[{\"porch\":\"NONE\"}]}}],\"wear\":{\"rubble\":0}}";
        for (int seed = 0; seed < 3 * BUILDINGS; seed++) {
            for (double decay : new double[]{0, 0.1, 0.2, 0.3, 0.5}) {
                BlockWalk house = new BlockWalk(bake(recipe, decay, seed));
                for (Map.Entry<Long, String> block : house.blocks().entrySet()) {
                    if (block.getValue().contains("_fence")) {
                        arms++;
                        if (!house.blocks().getOrDefault(beside(block.getKey(), BlockFace.DOWN), "").contains("hanging=true")) {
                            bare.add("house " + seed + " at " + decay);
                        }
                    }
                }
            }
        }
        assertTrue("only " + arms + " arms", arms > 60);
        assertEquals(List.of(), bare);
    }

    /** Wool has no slab of its own, so only the material can say what its cut blocks are. */
    @Test
    public void brokenEdgesAndRubbleUseTheFormsTheMaterialNames() {
        String recipe = "{\"variants\":1,\"materials\":[{\"role\":\"wall\",\"block\":\"minecraft:white_wool\",\"forms\":{\"slab\":\"minecraft:white_carpet\"}},{\"role\":\"foundation\",\"block\":\"minecraft:foundation_block\"}],"
                + "\"parts\":[{\"building\":{\"width\":11,\"depth\":11,\"storeys\":2,\"windows\":[{\"chance\":0}]}}],\"wear\":{\"rubble\":1}}";
        int edges = 0;
        int heaps = 0;
        for (int seed = 0; seed < BUILDINGS; seed++) {
            BlockWalk worn = new BlockWalk(bake(recipe, 0.5, seed));
            Map<Long, String> whole = movedOnto(worn, new BlockWalk(bake(recipe, 0, seed)));
            for (Map.Entry<Long, String> block : worn.blocks().entrySet()) {
                if (block.getValue().endsWith("white_carpet")) {
                    String before = whole.getOrDefault(block.getKey(), "");
                    edges += before.equals("minecraft:white_wool") ? 1 : 0;
                    heaps += before.isEmpty() ? 1 : 0;
                }
            }
        }
        assertTrue("only " + edges + " broken edges", edges > BUILDINGS);
        assertTrue("only " + heaps + " blocks in heaps", heaps > BUILDINGS);
    }

    /** A mill whose axle comes through the wall over its door. */
    @Test
    public void theWallUnderWhatIsKeptStandsWithIt() {
        String recipe = "{\"variants\":1," + BuildingWalkTest.MATERIALS.replace("[{", "[{\"role\":\"axle\",\"block\":\"minecraft:stripped_oak_log[axis=z]\"},{")
                + ",\"parts\":[{\"building\":{\"width\":13,\"depth\":13,\"footprints\":[\"OCTAGON\"],\"storeys\":3,\"taper\":0.5,\"roofs\":[{\"shape\":\"CONE\"}]},"
                + "\"children\":[{\"role\":\"axle\",\"at\":0.58,\"offset\":{\"z\":4},\"box\":{\"width\":1,\"depth\":5,\"height\":1}},"
                + "{\"role\":\"axle\",\"at\":0.58,\"offset\":{\"z\":6},\"box\":{\"width\":9,\"depth\":1,\"height\":1}}]}],\"wear\":{\"rubble\":0,\"keep\":[\"axle\"]}}";
        List<String> bare = new ArrayList<>();
        for (int seed = 0; seed < 2 * BUILDINGS; seed++) {
            int whole = count(new BlockWalk(bake(recipe, 0, seed)), "stripped_oak_log", 3);
            for (double decay : new double[]{0.35, 0.5, 0.6}) {
                int left = count(new BlockWalk(bake(recipe, decay, seed)), "stripped_oak_log", 3);
                if (whole < 9 || left < whole) {
                    bare.add("mill " + seed + " at " + decay + " keeps " + left + " of " + whole);
                }
            }
        }
        assertTrue(bare.size() + " mills\n" + String.join("\n", bare), bare.isEmpty());
    }

    @Test
    public void ruinsStayInTheBoxTheyHadWhenWhole() {
        for (Ruin ruin : RUINS) {
            assertTrue(ruin.name(), ruin.worn().getW() <= ruin.whole().getW() && ruin.worn().getD() <= ruin.whole().getD()
                    && ruin.worn().getH() <= ruin.whole().getH());
        }
    }

    @Test
    public void decayTakesTheRoofThenTheWallsThenAllButTheFoundations() {
        double[] roof = new double[DECAYS.length];
        double[] walls = new double[DECAYS.length];
        double wholeRoof = 0;
        double wholeWalls = 0;
        for (Ruin ruin : RUINS) {
            BlockWalk whole = new BlockWalk(ruin.whole());
            BlockWalk worn = new BlockWalk(ruin.worn());
            wholeRoof += count(whole, "roof_block", 4) / (double) DECAYS.length;
            wholeWalls += count(whole, "wall_block", 1) / (double) DECAYS.length;
            roof[ruin.stage()] += count(worn, "roof_block", 4);
            walls[ruin.stage()] += count(worn, "wall_block", 1);
            if (DECAYS[ruin.stage()] >= 0.8) {
                assertTrue(ruin.name() + " still stands " + worn.height() + " high", worn.height() <= (DECAYS[ruin.stage()] < 1 ? 8 : 6));
            }
        }
        assertShare("roof when neglected", roof[1] / wholeRoof, 0.55, 1);
        assertShare("walls when neglected", walls[1] / wholeWalls, 0.75, 1);
        assertShare("roof when roofless", roof[3] / wholeRoof, 0, 0.2);
        assertShare("walls when broken", walls[3] / wholeWalls, 0.3, 0.8);
        assertShare("walls when low", walls[5] / wholeWalls, 0, 0.45);
        assertShare("walls when only foundations are left", walls[6] / wholeWalls, 0, 0.2);
    }

    private static void assertShare(String what, double share, double least, double most) {
        assertTrue(what + ": " + share, share >= least && share <= most);
    }

    private static int count(BlockWalk building, String name, int fromHeight) {
        int count = 0;
        for (Map.Entry<Long, String> block : building.blocks().entrySet()) {
            count += block.getValue().contains(name) && BlockWalk.y(block.getKey()) - building.groundY() >= fromHeight ? 1 : 0;
        }
        return count;
    }

    @Test
    public void noPilasterCornerOrChimneyStandsAloneFarAboveItsWall() {
        List<String> tall = new ArrayList<>();
        for (int index = 0; index < BUILDINGS; index++) {
            String recipe = recipe(index).replace("\"variants\":1", "\"variants\":1,\"wear\":{\"rubble\":0,\"keep\":[\"foundation\"]}");
            BlockWalk whole = new BlockWalk(bake(recipe, 0));
            String name = "building " + index;
            for (double decay : new double[]{0.35, 0.5, 0.65, 0.8}) {
                BlockWalk worn = new BlockWalk(bake(recipe, decay));
                Map<Long, String> before = movedOnto(worn, whole);
                Map<Long, Integer> tops = tops(worn.blocks());
                Map<Long, Integer> wholeTops = tops(before);
                tops.forEach((column, top) -> {
                    int above = top - wallBeside(tops, column, worn.groundY());
                    if (top > worn.groundY() && above > Math.max(MOST_BARE, wholeTops.get(column) - wallBeside(wholeTops, column, worn.groundY()))) {
                        tall.add(name + " at " + decay + ": " + above + " above its wall at " + BlockWalk.x(column) + ", " + BlockWalk.z(column));
                    }
                });
            }
        }
        assertTrue(tall.size() + " columns\n" + String.join("\n", tall.subList(0, Math.min(20, tall.size()))), tall.isEmpty());
    }

    private static Map<Long, Integer> tops(Map<Long, String> blocks) {
        Map<Long, Integer> tops = new HashMap<>();
        blocks.forEach((key, block) -> {
            if (!THIN.matcher(block).find()) {
                tops.merge(BlockWalk.key(BlockWalk.x(key), 0, BlockWalk.z(key)), BlockWalk.y(key), Math::max);
            }
        });
        return tops;
    }

    /** The height at which enough columns still touch this one, or each other, to make a wall. */
    private static int wallBeside(Map<Long, Integer> tops, long column, int groundY) {
        for (int height = tops.get(column); height > groundY; height--) {
            int level = height;
            Set<Long> wall = new HashSet<>(Set.of(column));
            ArrayDeque<Long> open = new ArrayDeque<>(wall);
            while (!open.isEmpty() && wall.size() < WIDE) {
                long at = open.poll();
                for (int step = 0; step < 9; step++) {
                    long next = BlockWalk.key(BlockWalk.x(at) + step % 3 - 1, 0, BlockWalk.z(at) + step / 3 - 1);
                    if (tops.getOrDefault(next, groundY) >= level && wall.add(next)) {
                        open.add(next);
                    }
                }
            }
            if (wall.size() >= WIDE) {
                return level;
            }
        }
        return groundY;
    }

    /** The blocks of the whole building with its foundation where the ruin has it: each object is centred on what it consists of. */
    private static Map<Long, String> movedOnto(BlockWalk ruin, BlockWalk whole) {
        int x = foundation(ruin, BlockWalk::x) - foundation(whole, BlockWalk::x);
        int y = ruin.groundY() - whole.groundY();
        int z = foundation(ruin, BlockWalk::z) - foundation(whole, BlockWalk::z);
        Map<Long, String> moved = new HashMap<>();
        whole.blocks().forEach((key, block) -> moved.put(BlockWalk.key(BlockWalk.x(key) + x, BlockWalk.y(key) + y, BlockWalk.z(key) + z), block));
        return moved;
    }

    private static int foundation(BlockWalk building, ToIntFunction<Long> side) {
        return building.blocks().entrySet().stream().filter(block -> block.getValue().contains("foundation")).map(Map.Entry::getKey).mapToInt(side).min().orElseThrow();
    }

    @Test
    public void noRoofBalancesOnASinglePost() {
        StringBuilder corners = new StringBuilder();
        for (int corner = 0; corner < 4; corner++) {
            corners.append("{\"role\":\"chimney\",\"box\":{\"width\":1,\"depth\":1,\"height\":5},\"offset\":{\"x\":").append(corner % 2 == 0 ? -5 : 5).append(",\"z\":").append(corner < 2 ? -4 : 4).append("}},");
        }
        for (String shape : List.of("GABLE\",\"ridge\":\"SIDEWAYS", "GABLE\",\"ridge\":\"FRONT_TO_BACK", "GAMBREL")) {
            ProceduralVariants shelters = fixture.written("{\"variants\":1," + BuildingWalkTest.MATERIALS + ",\"parts\":[" + corners + "{\"role\":\"roof\",\"offset\":{\"y\":5},\"roof\":{\"width\":11,\"depth\":9,\"shape\":\"" + shape + "\"}}],\"wear\":{\"rubble\":0}}");
            for (int seed = 0; seed < 24; seed++) {
                for (double decay : new double[]{0.15, 0.2, 0.25, 0.3, 0.35}) {
                    BlockWalk shelter = new BlockWalk(shelters.bake(new ProceduralInputs(Map.of(), null, OptionalDouble.of(decay)), seed).orElseThrow());
                    Set<Long> roof = new TreeSet<>(shelter.blocks().keySet());
                    roof.removeIf(key -> shelter.blocks().get(key).contains("chimney"));
                    for (Set<Long> piece : pieces(roof)) {
                        Set<Long> posts = new TreeSet<>();
                        for (long key : piece) {
                            for (int step = 0; step < 27; step++) {
                                long beside = BlockWalk.key(BlockWalk.x(key) + step % 3 - 1, BlockWalk.y(key) + step / 3 % 3 - 1, BlockWalk.z(key) + step / 9 - 1);
                                if (shelter.blocks().getOrDefault(beside, "").contains("chimney")) {
                                    posts.add(BlockWalk.key(BlockWalk.x(beside), 0, BlockWalk.z(beside)));
                                }
                            }
                        }
                        assertTrue(shape + " " + seed + " at " + decay + ": " + piece.size() + " blocks of roof on " + posts.size() + " posts", posts.size() > 1 || span(piece) < 4);
                    }
                }
            }
        }
    }

    /** The posts of a well: they carry its roof as a wall would. */
    @Test
    public void aSmallRoofStaysOnItsFencePosts() {
        StringBuilder posts = new StringBuilder();
        for (int corner = 0; corner < 4; corner++) {
            posts.append("{\"role\":\"post\",\"box\":{\"width\":1,\"depth\":1,\"height\":3},\"offset\":{\"y\":1,\"x\":").append(corner % 2 == 0 ? -2 : 2).append(",\"z\":").append(corner < 2 ? -2 : 2).append("}},");
        }
        String recipe = "{\"variants\":1," + BuildingWalkTest.MATERIALS.replace("[{", "[{\"role\":\"post\",\"block\":\"minecraft:oak_fence\"},{")
                + ",\"parts\":[{\"role\":\"foundation\",\"box\":{\"width\":5,\"depth\":5,\"height\":1}}," + posts
                + "{\"role\":\"roof\",\"offset\":{\"y\":4},\"roof\":{\"width\":5,\"depth\":5,\"shape\":\"GABLE\"}}],\"wear\":{\"rubble\":0}}";
        for (double decay : new double[]{0.05, 0.1}) {
            int roofed = 0;
            for (int seed = 0; seed < 12; seed++) {
                BlockWalk well = new BlockWalk(bake(recipe, decay, seed));
                roofed += count(well, "roof_", 3) > 0 ? 1 : 0;
                for (Map.Entry<Long, String> block : well.blocks().entrySet()) {
                    assertTrue("well " + seed + " at " + decay + " has a post in the air", !block.getValue().contains("_fence") || well.blocks().containsKey(beside(block.getKey(), BlockFace.DOWN)));
                }
            }
            assertTrue(roofed + " of 12 wells have a roof at " + decay, roofed > 8);
        }
    }

    @Test
    public void aBellStaysAsLongAsItsBeam() {
        for (String hanging : List.of("minecraft:bell[attachment=ceiling]", "minecraft:hanging_roots", "minecraft:pointed_dripstone[vertical_direction=down]")) {
            String recipe = "{\"variants\":1," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"role\":\"wall\",\"box\":{\"width\":1,\"depth\":1,\"height\":4},\"offset\":{\"x\":-2}},"
                    + "{\"role\":\"wall\",\"box\":{\"width\":1,\"depth\":1,\"height\":4},\"offset\":{\"x\":2}},{\"role\":\"trim\",\"box\":{\"width\":5,\"depth\":1,\"height\":1},\"offset\":{\"y\":4}},"
                    + "{\"role\":\"fence\",\"offset\":{\"y\":3},\"blocks\":[{\"fixture\":{\"block\":\"" + hanging + "\"}}]}],\"wear\":{\"rubble\":0}}";
            String name = hanging.replaceAll("minecraft:|\\[.*", "");
            int hung = 0;
            for (int seed = 0; seed < 24; seed++) {
                for (double decay : new double[]{0.05, 0.1, 0.3, 0.6}) {
                    BlockWalk stand = new BlockWalk(bake(recipe, decay, seed));
                    for (Map.Entry<Long, String> block : stand.blocks().entrySet()) {
                        if (block.getValue().contains(name)) {
                            hung++;
                            assertTrue(name + " " + seed + " at " + decay + " without its beam", stand.blocks().containsKey(beside(block.getKey(), BlockFace.UP)));
                        }
                    }
                }
            }
            assertTrue(hung + " times " + name, hung > 24);
        }
    }

    /** The longer side of the ground the blocks cover. */
    private static int span(Set<Long> blocks) {
        IntSummaryStatistics x = blocks.stream().mapToInt(BlockWalk::x).summaryStatistics();
        IntSummaryStatistics z = blocks.stream().mapToInt(BlockWalk::z).summaryStatistics();
        return Math.max(x.getMax() - x.getMin(), z.getMax() - z.getMin()) + 1;
    }

    /** The sail of a mill: an axle through the wall, a bare spar at its end and cloth along the spar. */
    @Test
    public void whatIsKeptCarriesItselfAndWhatHangsOnIt() {
        StringBuilder sail = new StringBuilder();
        for (int right = 0; right <= 6; right++) {
            sail.append(right == 0 ? "" : ",").append("{\"right\":").append(right).append(",\"form\":\"FENCE\"}");
            sail.append(right < 2 ? "" : ",{\"up\":1,\"right\":" + right + ",\"fixture\":{\"block\":\"minecraft:white_wool\"}}");
        }
        String recipe = "{\"variants\":1," + BuildingWalkTest.MATERIALS.replace("[{", "[{\"role\":\"axle\",\"block\":\"minecraft:axle_block\"},{")
                + ",\"parts\":[{\"role\":\"wall\",\"box\":{\"width\":9,\"depth\":9,\"height\":14,\"walls\":1}},"
                + "{\"role\":\"axle\",\"offset\":{\"y\":8,\"z\":5},\"box\":{\"width\":1,\"depth\":5,\"height\":1}},"
                + "{\"role\":\"fence\",\"offset\":{\"y\":8,\"z\":8},\"blocks\":[" + sail + "]}],\"wear\":{\"rubble\":0,\"keep\":[\"axle\",\"fence\"]}}";
        for (int seed = 0; seed < 6; seed++) {
            for (double decay : new double[]{0, 0.1, 0.2, 0.35, 0.5}) {
                BlockWalk mill = new BlockWalk(bake(recipe, decay, seed));
                assertEquals("axle at " + decay, 5, count(mill, "axle_block", 5));
                assertEquals("spar at " + decay, 7, count(mill, "fence", 5));
                int cloth = count(mill, "white_wool", 5);
                assertTrue(cloth + " blocks of cloth at " + decay, cloth <= 5 && (cloth > 0 || decay > 0.1));
            }
        }
    }

    @Test
    public void keptRolesOutlastTheRestAndUnwornBuildingsAreUntouched() {
        String recipe = recipe(1);
        String kept = recipe.replace("\"variants\":1", "\"variants\":1,\"wear\":{\"decay\":1,\"keep\":[\"wall\",\"upper\"],\"rubble\":0}");
        BlockWalk whole = new BlockWalk(bake(recipe, 0));
        BlockWalk ruin = new BlockWalk(bake(kept, 1));

        assertTrue(count(ruin, "wall_block", 0) > 0.6 * count(whole, "wall_block", 0));
        assertEquals(whole.blocks(), new BlockWalk(bake(kept, 0)).blocks());
    }
}
