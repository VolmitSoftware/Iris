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
import art.arcane.iris.generation.procedural.built.BuildingFrame;
import art.arcane.iris.generation.procedural.part.LooseBlocks;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectAnchor;
import art.arcane.volmlib.util.math.RNG;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Buildings whose floors lean, sway and swell, or carry a roof between them. */
public class CrookedBuildingsTest {
    private static final String ROOMS = "\"rooms\":[{\"name\":\"living\",\"least\":1,\"hearth\":true,\"furniture\":[{\"at\":\"MIDDLE\",\"blocks\":[{\"form\":\"FENCE\"}]},"
            + "{\"at\":\"WALL\",\"count\":3,\"blocks\":[{\"fixture\":{\"block\":\"minecraft:bookshelf\"}}]}]},"
            + "{\"name\":\"bedroom\",\"weight\":3,\"furniture\":[{\"at\":\"WALL\",\"count\":2,\"blocks\":[{\"fixture\":{\"block\":\"minecraft:red_bed\"}}]}]}]";
    private static final List<String> ROOFS = List.of("GABLE", "HIP", "GAMBREL", "FLAT", "CONE", "DOME");
    private static final Pattern WHOLE = Pattern.compile(".*:(wall|floor)_block.*");
    private static final int SIZES = Integer.getInteger("bodies.sizes", 40);
    private static final int NOOK = 2;
    private static final List<String> SHAPES = List.of("SQUARE", "ARCHED", "POINTED", "ROUND");
    private static final String MORE_WINDOWS = ",{\"width\":3,\"height\":3,\"shape\":\"ROUND\"},{\"width\":2,\"height\":4,\"shape\":\"POINTED\"}";
    private static final int STOREY = 5;

    private record Baked(String name, IrisObject building, int width, int depth) {
    }

    private static final List<Baked> BUILDINGS = new ArrayList<>();
    private static ProceduralFixture fixture;

    @BeforeClass
    public static void bakeBuildings() throws Exception {
        fixture = ProceduralFixture.bind();
        for (BuildingFootprint footprint : BuildingFootprint.values()) {
            for (int size = 0; size < SIZES; size++) {
                long seed = footprint.ordinal() * 1000L + size;
                RNG rng = new RNG(seed * 31 + 7);
                int width = 9 + rng.i(21);
                int depth = 9 + rng.i(17);
                int turn = 90 * (size % 4);
                String recipe = recipe(footprint, width, depth, turn, seed);
                boolean aside = size % 2 == 1;
                BUILDINGS.add(new Baked(footprint + " " + width + "x" + depth + " seed " + seed, bake(recipe), aside ? depth : width, aside ? width : depth));
            }
        }
    }

    @AfterClass
    public static void unbindPlatform() {
        BUILDINGS.clear();
        ProceduralFixture.unbind();
    }

    private static String recipe(BuildingFootprint footprint, int width, int depth, int turn, long seed) {
        RNG rng = new RNG(seed);
        return "{\"variants\":1,\"seed\":" + seed + "," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"turn\":" + turn + ",\"building\":{\"width\":" + width + ",\"depth\":" + depth
                + ",\"footprints\":[\"" + footprint + "\"],\"storeys\":" + (2 + rng.i(5)) + ",\"storeyHeight\":" + (4 + rng.i(3)) + ",\"basement\":" + rng.i(2) + ",\"raised\":" + rng.i(3)
                + ",\"lean\":" + Math.max(0, rng.i(8) - 1) / 2D + ",\"sway\":" + Math.max(0, rng.i(6) - 1) / 2D + ",\"swell\":" + Math.max(0, rng.i(6) - 1) / 2D + ",\"foot\":" + Math.max(0, rng.i(6) - 1) + ",\"skirt\":" + (rng.i(2) * (1 + rng.i(3))) + ",\"oriels\":" + rng.i(2) + ",\"galleries\":" + (seed % 3 == 0 ? 1 : 0) + ",\"taper\":" + rng.i(3) / 2D
                + ",\"crown\":" + rng.i(2) + ",\"turret\":" + rng.i(2) + ",\"leanTo\":" + rng.i(2) + ",\"balcony\":" + rng.i(2) + ",\"dormers\":" + rng.i(2) + ",\"openRoof\":" + rng.nextBoolean()
                + (seed % 7 < 3 ? ",\"attic\":1" : "") + (seed % 2 == 1 ? ",\"chimneys\":[{\"width\":" + (1 + seed / 2 % 3) + ",\"rise\":" + seed % 7 + ",\"crooked\":" + (seed % 4 == 1) + ",\"pots\":" + (seed % 3 == 0) + "}]" : "")
                + ",\"beamEnds\":" + rng.nextBoolean() + ",\"bay\":" + (2 + rng.i(3)) + ",\"frames\":[\"" + BuildingFrame.values()[rng.i(BuildingFrame.values().length)]
                + "\"],\"slantedWindows\":" + seed % 2 + ",\"mixedWindows\":" + (seed % 5 == 0) + ",\"windows\":[{\"width\":" + (seed % 4 == 1 && seed % 5 != 0 ? 1 : 1 + rng.i(3)) + ",\"height\":" + (1 + rng.i(4)) + ",\"shutters\":" + rng.i(2) + ",\"shape\":\"" + SHAPES.get((int) (seed % 4)) + "\",\"boxes\":0.5}" + (seed % 5 == 0 ? MORE_WINDOWS : "") + "],\"doors\":[{\"width\":" + (1 + rng.i(2)) + ",\"shape\":\"" + SHAPES.get((int) (seed / 2 % 4)) + "\",\"surround\":" + (seed % 3 == 1) + ",\"porch\":\""
                + List.of("NONE", "CANOPY", "PORCH").get(rng.i(3)) + "\"}],\"roofs\":[{\"shape\":\"" + ROOFS.get(rng.i(ROOFS.size())) + "\",\"overhang\":" + rng.i(4) + "}]," + ROOMS + "}}]}";
    }

    private static IrisObject bake(String recipe) {
        try {
            return fixture.written(recipe).bake(ProceduralInputs.NONE, 1).orElseThrow();
        } catch (RuntimeException e) {
            throw new IllegalStateException(recipe, e);
        }
    }

    /** A plain house of four floors on a large plot, with the settings. */
    private static BlockWalk house(String settings, long seed) {
        return house(41, 41, settings, seed);
    }

    private static BlockWalk house(int width, int depth, String settings, long seed) {
        return new BlockWalk(fixture.written("{\"variants\":1,\"seed\":9," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"building\":{\"width\":" + width + ",\"depth\":" + depth
                + ",\"storeys\":4,\"storeyHeight\":" + STOREY + ",\"windows\":[{\"chance\":0}],\"frames\":[\"NONE\"],\"roofs\":[{\"shape\":\"FLAT\",\"parapet\":0}]," + settings + "}}]}").bake(ProceduralInputs.NONE, seed).orElseThrow());
    }

    /** The lowest and highest x and z of the walls in every layer from the first over the ground up to the top ceiling. */
    private static List<int[]> walls(BlockWalk house, int storeys) {
        List<int[]> layers = new ArrayList<>();
        for (int layer = 1; layer < storeys * STOREY; layer++) {
            int y = house.groundY() - 1 + layer;
            int at = layer;
            List<Long> walls = house.blocks().entrySet().stream().filter(block -> WHOLE.matcher(block.getValue()).matches() && BlockWalk.y(block.getKey()) == y).map(Map.Entry::getKey).toList();
            assertTrue("no walls in layer " + at + " of " + house.height(), !walls.isEmpty());
            layers.add(new int[]{walls.stream().mapToInt(BlockWalk::x).min().orElseThrow(), walls.stream().mapToInt(BlockWalk::x).max().orElseThrow(),
                    walls.stream().mapToInt(BlockWalk::z).min().orElseThrow(), walls.stream().mapToInt(BlockWalk::z).max().orElseThrow()});
        }
        return layers;
    }

    /** How far each of the four walls of the last layer stands from the first, east and south being positive. */
    private static List<Integer> moved(List<int[]> walls) {
        return IntStream.range(0, 4).mapToObj(side -> walls.getLast()[side] - walls.getFirst()[side]).toList();
    }

    private static void assertSmooth(String name, List<int[]> walls) {
        for (int layer = 1; layer < walls.size(); layer++) {
            for (int side = 0; side < 4; side++) {
                assertTrue(name + " jumps in layer " + layer, Math.abs(walls.get(layer)[side] - walls.get(layer - 1)[side]) <= 1);
            }
        }
    }

    @Test
    public void aLeaningHouseSlopesToOneSideByAsMuchOnEveryFloor() {
        for (int lean = 1; lean <= 3; lean++) {
            for (int seed = 0; seed < 6; seed++) {
                List<int[]> walls = walls(house("\"lean\":" + lean, seed), 4);
                List<Integer> moved = moved(walls);
                assertSmooth("lean " + lean, walls);
                assertEquals(moved.get(0), moved.get(1));
                assertEquals(List.of(0, 0), moved.subList(2, 4));
                assertTrue(lean + " leans " + moved, Math.abs(moved.get(0)) >= lean * 4 - 1 && Math.abs(moved.get(0)) <= lean * 4);
                for (int level = 1; level < 4; level++) {
                    int floor = Math.abs(walls.get(level * STOREY - 1)[0] - walls.get(level * STOREY - STOREY)[0]);
                    assertTrue(lean + " leans " + floor + " on floor " + level, Math.abs(floor - lean) <= 1);
                }
            }
        }
    }

    @Test
    public void aHouseLeansToTheSideItIsTold() {
        Map<String, List<Integer>> sides = Map.of("EAST", List.of(4, 4, 0, 0), "WEST", List.of(-4, -4, 0, 0), "NORTH", List.of(0, 0, -4, -4), "SOUTH", List.of(0, 0, 4, 4));
        sides.forEach((side, moved) -> {
            for (int seed = 0; seed < 4; seed++) {
                assertEquals(side, moved, moved(walls(house("\"lean\":1,\"leanSide\":\"" + side + "\"", seed), 4)));
            }
        });
    }

    @Test
    public void aSkirtReachesOutAtEveryUpperFloor() {
        for (String footprint : List.of("RECTANGLE", "ROUND", "OCTAGON", "L")) {
            for (int skirt = 1; skirt <= 3; skirt++) {
                BlockWalk house = house(41, 41, "\"footprints\":[\"" + footprint + "\"],\"wingStoreys\":4,\"skirt\":" + skirt, 4);
                for (int level = 1; level < 4; level++) {
                    int floorY = house.groundY() - 1 + level * STOREY;
                    int walls = house.blocks().keySet().stream().filter(key -> BlockWalk.y(key) == floorY - 3).mapToInt(BlockWalk::x).max().orElseThrow();
                    int eaves = house.blocks().keySet().stream().filter(key -> Math.abs(BlockWalk.y(key) - floorY) <= 1).mapToInt(BlockWalk::x).max().orElseThrow();
                    assertEquals(footprint + " floor " + level, walls + skirt, eaves);
                }
            }
        }
    }

    @Test
    public void aSkirtCutsNoWindow() {
        for (String footprint : List.of("RECTANGLE", "ROUND", "OCTAGON", "L")) {
            for (int taper = 0; taper <= 2; taper++) {
                for (int height = 1; height <= 4; height++) {
                    BlockWalk house = new BlockWalk(bake("{\"variants\":1,\"seed\":9," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"building\":{\"width\":25,\"depth\":25,\"storeys\":4,\"storeyHeight\":" + STOREY
                            + ",\"windows\":[{\"width\":2,\"height\":" + height + "}],\"skirt\":[1,3],\"taper\":" + taper / 2D + ",\"footprints\":[\"" + footprint + "\"],\"roofs\":[{\"shape\":\"HIP\",\"overhang\":2,\"sweep\":2}]}}]}"));
                    assertEquals(footprint, List.of(), house.blockedPanes());
                }
            }
        }
    }

    @Test
    public void theRoofOfABayWindowLeavesNoPostUnderTheRoofOfTheHouse() {
        List<String> found = new ArrayList<>();
        for (String shape : List.of("GABLE", "GAMBREL", "HIP")) {
            for (int width = 17; width <= 29; width += 2) {
                for (int seed = 0; seed < 6; seed++) {
                    String recipe = "{\"variants\":1,\"seed\":" + seed + "," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"building\":{\"width\":" + width + ",\"depth\":" + (width - 4)
                            + ",\"storeys\":2,\"oriels\":1,\"roofs\":[{\"shape\":\"" + shape + "\",\"pitch\":1.5,\"overhang\":3}]}}]}";
                    List<IrisBlockVector> posts = LooseBlocks.in(bake(recipe)).apart();
                    if (!posts.isEmpty()) {
                        found.add(shape + " " + width + " seed " + seed + ": " + posts);
                    }
                }
            }
        }
        assertEquals(List.of(), found);
    }

    @Test
    public void bayWindowsStandOutOfEveryKindOfWall() {
        for (BuildingFootprint footprint : BuildingFootprint.values()) {
            for (String settings : List.of("\"raised\":2", "\"lean\":1", "\"sway\":1,\"foot\":2", "\"swell\":1", "\"taper\":0.5")) {
                for (int seed = 0; seed < 4; seed++) {
                    String name = footprint + " " + settings + " " + seed;
                    BlockWalk plain = house(35, 35, settings + ",\"footprints\":[\"" + footprint + "\"]", seed);
                    BlockWalk house = house(35, 35, settings + ",\"oriels\":1,\"footprints\":[\"" + footprint + "\"]", seed);
                    assertEquals(name, 0, panes(plain));
                    assertTrue(name, panes(house) >= STOREY - 2);
                    assertEquals(name, List.of(), house.blockedPanes());
                    assertEquals(name, List.of(), house.unframedPanes());
                }
            }
        }
    }

    @Test
    public void aBalconyRunsAroundATowerWithARailingOnItsEdge() {
        for (String footprint : List.of("ROUND", "OCTAGON")) {
            for (String settings : List.of("\"raised\":1", "\"lean\":1", "\"swell\":1", "\"sway\":1,\"foot\":2", "\"taper\":1")) {
                for (int size = 13; size <= 25; size += 4) {
                    String name = footprint + " " + settings + " " + size;
                    String recipe = "{\"variants\":1,\"seed\":" + size + "," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"building\":{\"width\":" + size + ",\"depth\":" + size + ",\"footprints\":[\"" + footprint
                            + "\"],\"storeys\":3,\"storeyHeight\":" + STOREY + ",\"galleries\":1," + settings + ",\"roofs\":[{\"shape\":\"CONE\",\"overhang\":1}]}}]}";
                    IrisObject baked = bake(recipe);
                    BlockWalk tower = new BlockWalk(baked);
                    Map<Integer, Long> rails = tower.blocks().entrySet().stream().filter(block -> block.getValue().contains("fence")).collect(Collectors.groupingBy(block -> BlockWalk.y(block.getKey()), Collectors.counting()));
                    assertTrue(name + " has rails " + rails, rails.values().stream().anyMatch(count -> count >= 24));
                    BlockWalk walk = tower.from(baked.getDetails().anchor(ObjectAnchor.ENTRANCE));
                    rails.forEach((y, count) -> assertTrue(name + " nobody gets out to " + y, count < 24 || walk.reached().stream().filter(surface -> surface.height() == 2 * y && IntStream.of(-1, 1).anyMatch(step -> tower.name(surface.x() + step, y, surface.z()).contains("fence")
                            || tower.name(surface.x(), y, surface.z() + step).contains("fence"))).count() >= 12));
                }
            }
        }
    }

    @Test
    public void everyBayDrawsItsOwnWindow() {
        for (String footprint : List.of("RECTANGLE", "ROUND", "L")) {
            for (String settings : List.of("\"raised\":0", "\"lean\":1", "\"swell\":1")) {
                Set<Integer> rows = new HashSet<>();
                Set<Integer> widths = new HashSet<>();
                for (int seed = 0; seed < 6; seed++) {
                    BlockWalk house = new BlockWalk(bake("{\"variants\":1,\"seed\":" + seed + "," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"building\":{\"width\":31,\"depth\":31,\"storeys\":4,\"storeyHeight\":6,\"bay\":4,\"footprints\":[\"" + footprint
                            + "\"],\"mixedWindows\":true,\"windows\":[{\"width\":1,\"height\":3},{\"width\":3,\"height\":4,\"shape\":\"POINTED\"},{\"width\":3,\"height\":3,\"shape\":\"ROUND\"}]," + settings + ",\"roofs\":[{\"shape\":\"FLAT\"}]}}]}"));
                    Set<Long> glass = house.blocks().entrySet().stream().filter(block -> block.getValue().contains("glass_pane")).map(Map.Entry::getKey).collect(Collectors.toSet());
                    for (long pane : glass) {
                        if (!glass.contains(BlockWalk.key(BlockWalk.x(pane), BlockWalk.y(pane) - 1, BlockWalk.z(pane)))) {
                            rows.add(Math.floorMod(BlockWalk.y(pane) - house.groundY() + 1, 6));
                        }
                    }
                    for (int y = house.groundY(); y < house.groundY() + 24; y++) {
                        int row = y;
                        widths.add((int) glass.stream().filter(pane -> BlockWalk.y(pane) == row).count());
                    }
                    assertEquals(footprint + " " + settings, List.of(), house.unframedPanes());
                    assertEquals(footprint + " " + settings, List.of(), house.blockedPanes());
                }
                assertTrue(footprint + " " + settings + " starts windows in rows " + rows, rows.containsAll(Set.of(1, 2, 3)));
                assertTrue(footprint + " " + settings, widths.size() > 4);
            }
        }
    }

    @Test
    public void theSlantedPartsOfRoundWallsHaveWindows() {
        for (String footprint : List.of("ROUND", "OCTAGON")) {
            for (int width = 11; width <= 23; width += 2) {
                for (String settings : List.of("\"raised\":0", "\"lean\":1", "\"sway\":1,\"swell\":0.5", "\"mixedWindows\":true,\"windows\":[{\"height\":1,\"boxes\":1},{\"width\":3,\"height\":3,\"shape\":\"ROUND\"}]")) {
                    String name = footprint + " " + width + " " + settings;
                    BlockWalk house = new BlockWalk(bake("{\"variants\":1,\"seed\":" + width + "," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"building\":{\"width\":" + width + ",\"depth\":" + width + ",\"storeys\":2,\"storeyHeight\":5,\"roomSize\":200,\"slantedWindows\":1,\"footprints\":[\""
                            + footprint + "\"]," + settings + ",\"roofs\":[{\"shape\":\"CONE\",\"overhang\":1}]}}]}"));
                    Set<Long> outside = house.outsideAir();
                    List<Long> glass = house.blocks().entrySet().stream().filter(block -> block.getValue().equals("minecraft:glass")).map(Map.Entry::getKey).toList();
                    for (long block : glass) {
                        List<Long> beside = Stream.of(new int[]{1, 0}, new int[]{-1, 0}, new int[]{0, 1}, new int[]{0, -1})
                                .map(side -> BlockWalk.key(BlockWalk.x(block) + side[0], BlockWalk.y(block), BlockWalk.z(block) + side[1])).toList();
                        assertTrue(name + " has a window nobody looks out of", beside.stream().anyMatch(side -> !house.blocks().containsKey(side) && !outside.contains(side))
                                && beside.stream().anyMatch(side -> outside.contains(side) || house.blocks().containsKey(side) && !WHOLE.matcher(house.blocks().get(side)).matches()));
                    }
                    long windows = glass.stream().map(block -> BlockWalk.key(BlockWalk.x(block), 0, BlockWalk.z(block))).distinct().count();
                    assertTrue(name + " has " + windows + " windows in its slanted walls", windows >= 4);
                    assertTrue(name + " is open to the weather", outside.stream().noneMatch(house::isInside));
                }
            }
        }
    }

    @Test
    public void peopleWalkThroughRoundAndPointedDoors() {
        for (String shape : List.of("ROUND", "POINTED")) {
            for (int width = 1; width <= 3; width++) {
                for (int height = 4; height <= 6; height++) {
                    for (String more : List.of("", ",\"open\":true", ",\"surround\":true")) {
                        String name = shape + " " + width + " in " + height + more;
                        IrisObject house = bake("{\"variants\":1,\"seed\":3," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"building\":{\"width\":15,\"depth\":15,\"storeys\":1,\"storeyHeight\":" + height
                                + ",\"raised\":1,\"windows\":[{\"chance\":0}],\"doors\":[{\"width\":" + width + ",\"shape\":\"" + shape + "\",\"light\":false" + more + "}],\"roofs\":[{\"shape\":\"FLAT\",\"parapet\":0}]}}]}");
                        BlockWalk walk = new BlockWalk(house).from(house.getDetails().anchor(ObjectAnchor.ENTRANCE));
                        assertEquals(name, List.of(), walk.cutOff());
                        long stairs = walk.blocks().entrySet().stream().filter(block -> block.getValue().contains("_stairs") && block.getValue().contains("half=top")).count();
                        assertEquals(name, shape.equals("POINTED") && width == 2 ? 4 : 2, stairs);
                    }
                }
            }
        }
    }

    @Test
    public void aChimneyIsAsWideAndTallAndCrookedAsItsKind() {
        for (String walls : List.of("\"lean\":0", "\"lean\":1", "\"sway\":1,\"swell\":0.5", "\"footprints\":[\"ROUND\"]")) {
            for (int width = 1; width <= 3; width++) {
                for (int rise : new int[]{0, 3, 7}) {
                    for (boolean crooked : new boolean[]{false, true}) {
                        int least = width == 1 ? 1 : 2 * width;
                        String name = walls + " width " + width + " rise " + rise + (crooked ? " crooked" : "");
                        BlockWalk house = house(25, 25, walls + "," + ROOMS + ",\"chimneys\":[{\"width\":" + width + ",\"rise\":" + rise + ",\"crooked\":" + crooked + "}]", 5);
                        Set<Long> chimney = house.blocks().entrySet().stream().filter(block -> block.getValue().contains("chimney") || block.getValue().contains("campfire")).map(Map.Entry::getKey).collect(Collectors.toSet());
                        assertEquals(name + " falls apart", chimney.size(), joined(chimney).size());
                        assertTrue(name + " stands in a room", chimney.stream().filter(at -> BlockWalk.y(at) > house.groundY() + 3).noneMatch(house::isInside));
                        int roofY = house.blocks().keySet().stream().filter(at -> !chimney.contains(at)).mapToInt(BlockWalk::y).max().orElseThrow();
                        List<Set<Long>> rows = IntStream.rangeClosed(roofY + 1, chimney.stream().mapToInt(BlockWalk::y).max().orElseThrow())
                                .mapToObj(y -> chimney.stream().filter(at -> BlockWalk.y(at) == y && !house.blocks().get(at).contains("stairs")).map(at -> BlockWalk.key(BlockWalk.x(at), 0, BlockWalk.z(at))).collect(Collectors.toSet())).toList();
                        assertEquals(name, (crooked ? Math.max(3, rise) : rise) + (width == 1 ? 1 : 0), rows.size());
                        assertTrue(name + " is as wide as " + rows, rows.stream().mapToInt(Set::size).min().orElse(least) >= least);
                        assertEquals(name, crooked, rows.stream().distinct().count() > 1);
                    }
                }
            }
        }
    }

    /** What hangs together with the first of the blocks. */
    private static Set<Long> joined(Set<Long> blocks) {
        Set<Long> joined = new HashSet<>();
        Deque<Long> open = new ArrayDeque<>(List.of(blocks.iterator().next()));
        while (!open.isEmpty()) {
            long at = open.pop();
            if (!blocks.contains(at) || !joined.add(at)) {
                continue;
            }
            for (int[] side : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}}) {
                open.push(BlockWalk.key(BlockWalk.x(at) + side[0], BlockWalk.y(at) + side[1], BlockWalk.z(at) + side[2]));
            }
        }
        return joined;
    }

    @Test
    public void theSpaceUnderASteepRoofIsAFloorWithRooms() {
        for (String shape : List.of("GABLE", "GAMBREL", "HIP", "MANSARD")) {
            for (String walls : List.of("", ",\"storeys\":2,\"lean\":1", ",\"footprints\":[\"L\"],\"wingStoreys\":1", ",\"dormers\":1,\"openRoof\":true")) {
                String name = shape + walls;
                IrisObject house = bake("{\"variants\":1,\"seed\":4," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"building\":{\"width\":17,\"depth\":19,\"storeyHeight\":4,\"attic\":1,\"roofs\":[{\"shape\":\"" + shape + "\",\"pitch\":2}],"
                        + ROOMS + walls + "}}]}");
                BlockWalk walk = new BlockWalk(house).from(house.getDetails().anchor(ObjectAnchor.ENTRANCE));
                assertTrue(name + " cuts off " + walk.cutOff(), walk.cutOff().size() <= NOOK);
                int atticY = walk.groundY() + 4 * (walls.contains("storeys\":2") ? 2 : 1);
                long floor = IntStream.rangeClosed(-12, 12).boxed().flatMap(x -> IntStream.rangeClosed(-12, 12).mapToObj(z -> BlockWalk.key(x, atticY, z)))
                        .filter(at -> walk.isInside(at) && walk.blocks().getOrDefault(BlockWalk.key(BlockWalk.x(at), atticY - 1, BlockWalk.z(at)), "").contains("floor_block")).count();
                assertTrue(name + " has a floor of " + floor + " blocks", floor >= 20);
                assertTrue(name + " has no furniture", walk.blocks().entrySet().stream().anyMatch(block -> BlockWalk.y(block.getKey()) == atticY && block.getValue().contains("red_bed")));
                assertTrue(name + " is open to the weather", walk.outsideAir().stream().noneMatch(walk::isInside));
            }
        }
    }

    @Test
    public void aNarrowTowerThatLeansKeepsItsRoomsAndWindows() {
        for (String footprint : List.of("ROUND", "OCTAGON")) {
            for (double lean : new double[]{0.4, 0.75, 1}) {
                String name = footprint + " " + lean;
                BlockWalk tower = new BlockWalk(bake("{\"variants\":1,\"seed\":9," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"building\":{\"width\":11,\"depth\":15,\"footprints\":[\"" + footprint
                        + "\"],\"storeys\":4,\"storeyHeight\":" + STOREY + ",\"lean\":" + lean + ",\"leanSide\":\"NORTH\",\"windows\":[{\"width\":1,\"height\":2,\"chance\":1}],\"roofs\":[{\"shape\":\"FLAT\",\"parapet\":0}]}}]}"));
                for (int level = 0; level < 4; level++) {
                    int rowY = tower.groundY() + 2 + level * STOREY;
                    assertTrue(name + " floor " + level + " has no window", tower.blocks().entrySet().stream().anyMatch(block -> BlockWalk.y(block.getKey()) == rowY && block.getValue().contains("glass_pane")));
                    long room = IntStream.rangeClosed(-12, 12).boxed().flatMap(x -> IntStream.rangeClosed(-12, 12).mapToObj(z -> BlockWalk.key(x, rowY - 2, z))).filter(tower::isInside).count();
                    assertTrue(name + " floor " + level + " has room for " + room, room >= 20);
                }
            }
        }
    }

    @Test
    public void whatGrowsAroundAHouseStaysOutOfItsRooms() {
        for (BuildingFootprint footprint : BuildingFootprint.values()) {
            for (String settings : List.of("\"raised\":0", "\"raised\":2,\"basement\":1", "\"lean\":1,\"oriels\":1")) {
                BlockWalk house = new BlockWalk(bake("{\"variants\":1,\"seed\":9," + BuildingWalkTest.MATERIALS + ",\"decorations\":[{\"at\":\"GROUND\",\"radius\":3,\"palette\":{\"palette\":[{\"block\":\"minecraft:poppy\"}]}},"
                        + "{\"at\":\"SIDE\",\"palette\":{\"palette\":[{\"block\":\"minecraft:vine\"}]}}],\"parts\":[{\"building\":{\"width\":25,\"depth\":25,\"storeys\":2,\"storeyHeight\":" + STOREY + ",\"footprints\":[\"" + footprint + "\"]," + settings + "}}]}"));
                List<Long> plants = house.blocks().entrySet().stream().filter(block -> block.getValue().contains("poppy") || block.getValue().contains("vine")).map(Map.Entry::getKey).toList();
                assertTrue(footprint + " " + settings + " grows " + plants.size(), plants.size() > 40);
                assertEquals(footprint + " " + settings, 0, plants.stream().filter(house::isInside).count());
            }
        }
    }

    private static long panes(BlockWalk house) {
        return house.blocks().values().stream().filter(block -> block.contains("glass_pane")).count();
    }

    @Test
    public void aSwayingHouseBendsAboutAndStaysSmooth() {
        for (int sway = 1; sway <= 2; sway++) {
            for (int seed = 0; seed < 6; seed++) {
                List<int[]> walls = walls(house("\"sway\":" + sway, seed), 4);
                assertSmooth("sway " + sway, walls);
                int places = (int) walls.stream().map(layer -> layer[0] * 100 + layer[2]).distinct().count();
                assertTrue("sway " + sway + " seed " + seed + ": " + places + " places " + walls.stream().map(java.util.Arrays::toString).toList(), places >= 3);
                assertTrue(walls.stream().allMatch(layer -> layer[1] - layer[0] == walls.getFirst()[1] - walls.getFirst()[0]));
            }
        }
    }

    @Test
    public void aSwellingHouseFlaresTowardsTheTop() {
        for (String footprint : List.of("RECTANGLE", "ROUND", "OCTAGON", "L", "T")) {
            for (int swell = 1; swell <= 2; swell++) {
                List<int[]> walls = walls(house("\"swell\":" + swell + ",\"wingStoreys\":4,\"footprints\":[\"" + footprint + "\"]", 1), 4);
                assertSmooth(footprint, walls);
                List<Integer> moved = moved(walls);
                assertEquals(footprint, List.of(-moved.get(1), moved.get(1), -moved.get(1), moved.get(1)), moved);
                assertTrue(footprint + moved, moved.get(1) >= 3 * swell);
                assertTrue(footprint + " swells below", 2 * (walls.get(2 * STOREY)[1] - walls.getFirst()[1]) < moved.get(1) + 1);
            }
        }
    }

    @Test
    public void aSmallPlotKeepsItsFloorsAndBendsLess() {
        BlockWalk house = house(9, 9, "\"lean\":3,\"swell\":2", 1);

        assertEquals(List.of(0, 0, 0, 0), moved(walls(house, 4)));
        assertTrue(Math.abs(moved(walls(house(13, 9, "\"lean\":3", 1), 4)).getFirst()) >= 3);
    }

    @Test
    public void theSmallestPlotsStillHoldAHouse() {
        String everything = "\"lean\":3,\"sway\":2,\"swell\":2,\"foot\":4,\"skirt\":1,\"raised\":2,\"windows\":[{\"width\":3,\"shape\":\"ROUND\"}],\"doors\":[{\"width\":3,\"shape\":\"ROUND\",\"surround\":true}],\"chimneys\":[{\"width\":3,\"crooked\":true}],";
        for (BuildingFootprint footprint : BuildingFootprint.values()) {
            for (int size = 5; size <= 9; size++) {
                for (String more : List.of("", "\"oriels\":1,\"galleries\":1,")) {
                    IrisObject house = bake("{\"variants\":1,\"seed\":3," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"building\":{\"width\":" + size + ",\"depth\":" + (14 - size) + ",\"footprints\":[\"" + footprint
                            + "\"],\"storeys\":3,\"storeyHeight\":5," + (more.isEmpty() ? everything : everything.replace("\"skirt\":1,", "") + more) + ROOMS + "}}]}");
                    // A bed may close off the corner behind a stairwell.
                    assertTrue(footprint + " " + size + more, new BlockWalk(house).from(house.getDetails().anchor(ObjectAnchor.ENTRANCE)).cutOff().size() <= 2);
                }
            }
        }
    }

    @Test
    public void crookedHousesKeepTheFloorsTheyAskFor() {
        List<String> lower = new ArrayList<>();
        int houses = 0;
        for (BuildingFootprint footprint : List.of(BuildingFootprint.RECTANGLE, BuildingFootprint.ROUND, BuildingFootprint.OCTAGON, BuildingFootprint.L)) {
            for (String settings : List.of("\"lean\":1", "\"lean\":2", "\"lean\":3", "\"sway\":1", "\"sway\":2", "\"swell\":1", "\"lean\":2,\"swell\":1", "\"lean\":1,\"sway\":1,\"swell\":1")) {
                for (int size = 0; size < 6; size++) {
                    int width = 13 + 2 * size;
                    int depth = 11 + 2 * size;
                    houses++;
                    String recipe = "{\"variants\":1,\"seed\":" + size + "," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"building\":{\"width\":" + width + ",\"depth\":" + depth + ",\"footprints\":[\"" + footprint
                            + "\"],\"storeys\":4,\"wingStoreys\":4,\"storeyHeight\":" + STOREY + "," + settings + ",\"roofs\":[{\"shape\":\"FLAT\",\"parapet\":0}]," + ROOMS + "}}]}";
                    int height = bake(recipe).getH();
                    if (height < 4 * STOREY) {
                        lower.add(footprint + " " + width + "x" + depth + " " + settings + " is " + height + " high");
                    }
                }
            }
        }
        assertTrue(lower.size() + " of " + houses + "\n" + String.join("\n", lower), lower.isEmpty());
    }

    @Test
    public void everyRoomIsReachedOnFootFromTheEntrance() {
        List<String> failures = new ArrayList<>();
        for (Baked baked : BUILDINGS) {
            Map<Integer, List<BlockWalk.Surface>> cutOff = new BlockWalk(baked.building()).from(baked.building().getDetails().anchor(ObjectAnchor.ENTRANCE)).cutOff().stream()
                    .collect(Collectors.groupingBy(BlockWalk.Surface::height));
            cutOff.values().stream().filter(floor -> floor.size() > NOOK).forEach(floor -> failures.add(baked.name() + ": " + floor.size() + " spots cut off, such as " + floor.getFirst()));
        }
        assertEquals(List.of(), failures);
    }

    @Test
    public void nothingLeavesThePlot() {
        assertNone(baked -> baked.building().getW() > baked.width() || baked.building().getD() > baked.depth()
                ? List.of(baked.building().getW() + " by " + baked.building().getD() + " on " + baked.width() + " by " + baked.depth()) : List.of());
    }

    @Test
    public void wallsFloorsAndRoofsKeepTheWeatherOut() {
        assertNone(baked -> {
            BlockWalk walk = new BlockWalk(baked.building());
            return walk.outsideAir().stream().filter(walk::isInside).limit(1).map(key -> "open at " + BlockWalk.x(key) + " " + (BlockWalk.y(key) - walk.groundY()) + " " + BlockWalk.z(key)).toList();
        });
    }

    @Test
    public void nothingFloats() {
        assertNone(baked -> {
            LooseBlocks loose = LooseBlocks.in(baked.building());
            return loose.isEmpty() ? List.of() : List.of(loose.toString());
        });
    }

    @Test
    public void windowsDoorsAndLightsAreAsInAnyBuilding() {
        assertNone(baked -> new BlockWalk(baked.building()).blindWindows());
        assertNone(baked -> new BlockWalk(baked.building()).unframedPanes());
        assertNone(baked -> new BlockWalk(baked.building()).unheld());
        assertNone(baked -> new BlockWalk(baked.building()).blockedDoors());
        BUILDINGS.forEach(baked -> BuildingWalkTest.assertWhole(baked.name(), new BlockWalk(baked.building())));
    }

    private static void assertNone(Function<Baked, List<String>> flaws) {
        List<String> found = new ArrayList<>();
        for (Baked baked : BUILDINGS) {
            flaws.apply(baked).forEach(flaw -> found.add(baked.name() + ": " + flaw));
        }
        assertTrue(found.size() + " flaws\n" + String.join("\n", found), found.isEmpty());
    }
}
