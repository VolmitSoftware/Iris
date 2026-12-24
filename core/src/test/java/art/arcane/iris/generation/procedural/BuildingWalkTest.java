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

import art.arcane.iris.generation.procedural.built.BuildingFootprint;
import art.arcane.iris.generation.procedural.built.BuildingFrame;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.ObjectAnchor;
import art.arcane.volmlib.util.math.RNG;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** Bakes buildings of every outline and many sizes, and walks through them. */
public class BuildingWalkTest {
    static final String MATERIALS = """
            "materials":[{"role":"wall","block":"minecraft:wall_block"},{"role":"trim","block":"minecraft:trim_block"},
             {"role":"floor","block":"minecraft:floor_block"},{"role":"foundation","block":"minecraft:foundation_block"},
             {"role":"roof","block":"minecraft:roof_block"},{"role":"chimney","block":"minecraft:chimney_block"},{"role":"furniture","block":"minecraft:furniture_block"},
             {"role":"door","block":"minecraft:oak_planks"}]""";
    private static final String ROOMS = """
            "rooms":[{"name":"living","least":1,"hearth":true,"furniture":[
               {"at":"MIDDLE","blocks":[{"form":"FENCE"},{"up":1,"form":"PRESSURE_PLATE"},{"out":-1,"form":"STAIRS"}]},
               {"at":"WALL","count":3,"row":2,"blocks":[{"fixture":{"block":"minecraft:bookshelf"}},{"up":1,"fixture":{"block":"minecraft:bookshelf"}}]},
               {"at":"CEILING","blocks":[{"role":"light"}]},{"at":"CORNER","count":4,"blocks":[{"fixture":{"block":"minecraft:barrel"}}]}]},
              {"name":"bedroom","weight":3,"furniture":[{"at":"WALL","count":3,"blocks":[{"fixture":{"block":"minecraft:red_bed"}}]},
               {"at":"FAR_WALL","blocks":[{"fixture":{"block":"minecraft:lectern"}}]},{"at":"ROWS","count":4,"blocks":[{"form":"STAIRS"}]}]}]""";

    private static final List<String> ROOFS = List.of("GABLE", "HIP", "GAMBREL", "FLAT", "SHED", "CONE", "DOME");

    private static final int SIZES = 24;
    /** Blocks of a floor that may be out of reach, such as the corner behind a stairwell. */
    private static final int NOOK = 2;

    /** A baked building with the plot it was given. */
    private record Baked(String name, IrisObject building, int width, int depth, boolean standsOpen) {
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
                int width = size == 0 ? 5 : size == 1 ? 25 : 5 + rng.i(21);
                int depth = size == 0 ? 5 : size == 1 ? 21 : 5 + rng.i(17);
                String name = footprint + " " + width + "x" + depth + " seed " + seed;
                try {
                    String recipe = recipe(footprint, width, depth, seed);
                    BUILDINGS.add(new Baked(name, bake(recipe), width, depth, recipe.contains("\"doors\":[{\"width\":3")));
                } catch (IllegalArgumentException refused) {
                    throw new AssertionError(name, refused);
                }
            }
        }
    }

    @AfterClass
    public static void unbindPlatform() {
        BUILDINGS.clear();
        ProceduralFixture.unbind();
    }

    /** A building with settings drawn from the seed. */
    static String recipe(BuildingFootprint footprint, int width, int depth, long seed) {
        RNG rng = new RNG(seed);
        BuildingFrame frame = BuildingFrame.values()[rng.i(BuildingFrame.values().length)];
        String shape = ROOFS.get(rng.i(ROOFS.size()));
        return "{\"variants\":1,\"seed\":" + seed + "," + MATERIALS + ",\"parts\":[{\"building\":{\"width\":" + width + ",\"depth\":" + depth
                + ",\"footprints\":[\"" + footprint + "\"],\"storeys\":" + (1 + rng.i(4)) + ",\"storeyHeight\":" + (4 + rng.i(3))
                + ",\"basement\":" + (rng.i(3) == 0 ? 1 : 0) + ",\"raised\":" + rng.i(3) + ",\"jetty\":" + rng.i(2) + ",\"frames\":[\"" + frame
                + "\"],\"taper\":" + rng.i(3) / 2D + ",\"crown\":" + rng.i(2) + ",\"turret\":" + rng.i(2) + ",\"leanTo\":" + rng.i(2) + ",\"bay\":" + (2 + rng.i(4)) + ",\"balcony\":" + rng.i(2) + ",\"dormers\":" + rng.i(2) + ",\"openRoof\":" + rng.nextBoolean()
                + ",\"beamEnds\":" + rng.nextBoolean() + ",\"windows\":[{\"width\":" + (1 + rng.i(2)) + ",\"shutters\":" + rng.i(2) + ",\"boxes\":0.5}]"
                + ",\"doors\":[{\"width\":" + (1 + rng.i(3)) + ",\"shape\":\"ARCHED\",\"porch\":\"" + List.of("NONE", "CANOPY", "PORCH").get(rng.i(3)) + "\"}]"
                + ",\"roofs\":[{\"shape\":\"" + shape + "\",\"overhang\":" + rng.i(3) + "}],\"wingRoofs\":[{\"shape\":\"" + ROOFS.get(rng.i(ROOFS.size())) + "\"}],\"roomSize\":" + (9 + rng.i(20)) + "," + ROOMS + "}}]}";
    }

    private static IrisObject bake(String recipe) {
        Optional<IrisObject> baked = fixture.written(recipe).bake(ProceduralInputs.NONE, 1);
        assertTrue(baked.isPresent());
        return baked.get();
    }

    @Test
    public void everyRoomIsReachedOnFootFromTheEntrance() {
        List<String> failures = new ArrayList<>();
        for (Baked baked : BUILDINGS) {
            String name = baked.name();
            ObjectAnchor entrance = baked.building().getDetails().anchor(ObjectAnchor.ENTRANCE);
            assertNotNull(name, entrance);
            assertEquals(name, BlockFace.SOUTH, entrance.facing());
            Map<Integer, List<BlockWalk.Surface>> cutOff = new BlockWalk(baked.building()).from(entrance).cutOff().stream()
                    .collect(Collectors.groupingBy(BlockWalk.Surface::height));
            for (List<BlockWalk.Surface> onFloor : cutOff.values()) {
                if (onFloor.size() > NOOK) {
                    failures.add(name + ": " + onFloor.size() + " spots cut off, such as " + onFloor.getFirst());
                }
            }
        }
        assertTrue(failures.size() + " buildings\n" + String.join("\n", failures), failures.isEmpty());
    }

    @Test
    public void nothingLeavesThePlot() {
        List<String> failures = new ArrayList<>();
        for (Baked baked : BUILDINGS) {
            if (baked.building().getW() > baked.width() || baked.building().getD() > baked.depth()) {
                failures.add(baked.name() + " is " + baked.building().getW() + " by " + baked.building().getD());
            }
        }
        assertTrue(failures.size() + " buildings\n" + String.join("\n", failures), failures.isEmpty());
    }

    @Test
    public void wallsAndRoofsKeepTheWeatherOut() {
        List<String> failures = new ArrayList<>();
        for (Baked baked : BUILDINGS) {
            if (!baked.standsOpen() && isOpenInside(new BlockWalk(baked.building()))) {
                failures.add(baked.name());
            }
        }
        assertTrue(failures.size() + " buildings\n" + String.join("\n", failures), failures.isEmpty());
    }

    /** Whether air gets in from outside through a gap in a wall, floor or roof; doors and windows count as shut. */
    static boolean isOpenInside(BlockWalk building) {
        return building.outsideAir().stream().anyMatch(building::isInside);
    }

    @Test
    public void windowsHaveNothingRightBeforeOrBehindTheGlass() {
        assertNone(BlockWalk::blindWindows);
    }

    @Test
    public void everyPaneIsFramedOnBothSides() {
        assertNone(BlockWalk::unframedPanes);
    }

    @Test
    public void everyLanternHangsFromSomething() {
        assertNone(BlockWalk::unheld);
    }

    private static void assertNone(Function<BlockWalk, List<String>> flaws) {
        List<String> found = new ArrayList<>();
        for (Baked baked : BUILDINGS) {
            flaws.apply(new BlockWalk(baked.building())).forEach(flaw -> found.add(baked.name() + ": " + flaw));
        }
        assertTrue(found.size() + " flaws\n" + String.join("\n", found), found.isEmpty());
    }

    @Test
    public void doorsAndBedsAreWhole() {
        BUILDINGS.forEach(baked -> assertWhole(baked.name(), new BlockWalk(baked.building())));
    }

    static void assertWhole(String name, BlockWalk walk) {
        for (Map.Entry<Long, String> block : walk.blocks().entrySet()) {
            String state = block.getValue();
            int x = BlockWalk.x(block.getKey());
            int y = BlockWalk.y(block.getKey());
            int z = BlockWalk.z(block.getKey());
            if (BlockWalk.nameOf(state).endsWith("_door")) {
                boolean upper = state.contains("half=upper");
                String other = walk.blocks().get(BlockWalk.key(x, y + (upper ? -1 : 1), z));
                assertEquals(name + ": door at " + x + " " + y + " " + z, state.replace(upper ? "upper" : "lower", upper ? "lower" : "upper"), other);
            } else if (state.contains("part=foot") || state.contains("part=head")) {
                boolean head = state.contains("part=head");
                int step = head ? -1 : 1;
                int alongX = state.contains("facing=east") ? step : state.contains("facing=west") ? -step : 0;
                int alongZ = state.contains("facing=south") ? step : state.contains("facing=north") ? -step : 0;
                String other = walk.blocks().get(BlockWalk.key(x + alongX, y, z + alongZ));
                assertEquals(name + ": bed at " + x + " " + y + " " + z, state.replace(head ? "head" : "foot", head ? "foot" : "head"), other);
            }
        }
    }

    @Test
    public void theSameSeedGivesTheSameBuilding() {
        String recipe = recipe(BuildingFootprint.L, 17, 15, 5);
        assertEquals(new BlockWalk(bake(recipe)).blocks(), new BlockWalk(bake(recipe)).blocks());
    }
}
