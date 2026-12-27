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
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Bakes the roofs of slopes whose ridge sags, leans or tilts and whose corners curl up. */
public class CurvedRoofTest {
    private static final int WALL_HEIGHT = 5;
    private static ProceduralFixture fixture;

    @BeforeClass
    public static void bindPlatform() throws Exception {
        fixture = ProceduralFixture.bind();
    }

    @AfterClass
    public static void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    private static IrisObject bake(String part, int seed) {
        return fixture.written("{\"variants\":1,\"seed\":4," + BuildingWalkTest.MATERIALS + ",\"parts\":[{\"role\":\"wall\"," + part + "}]}").bake(ProceduralInputs.NONE, seed).orElseThrow();
    }

    private static IrisObject onWalls(int width, int depth, String roof) {
        return bake("\"box\":{\"width\":" + width + ",\"height\":" + WALL_HEIGHT + ",\"depth\":" + depth + ",\"walls\":1},\"children\":[{\"role\":\"roof\",\"roof\":{" + roof + "}}]", 1);
    }

    @Test
    public void theyCloseTheHouseUnderThemAndHoldTogether() {
        List<String> flaws = new ArrayList<>();
        for (String shape : List.of("GABLE", "HIP", "GAMBREL", "MANSARD", "SHED")) {
            for (int width = 5; width <= 21; width += width < 9 ? 1 : 4) {
                for (double pitch = 0.5; pitch <= 2; pitch += 0.5) {
                    int mix = width + (int) (pitch * 2);
                    int sweep = mix % 5;
                    int sag = shape.equals("SHED") ? 0 : (mix + 2) % 5;
                    int overhang = mix % 4;
                    int depth = width + mix % 3 * 3;
                    int bend = shape.equals("SHED") ? 0 : (mix + 1) % 7;
                    int tilt = shape.equals("SHED") ? 0 : mix % 3 * 2;
                    String roof = "\"shape\":\"" + shape + "\",\"pitch\":" + pitch + ",\"overhang\":" + overhang + ",\"flare\":" + mix % 3 + ",\"sweep\":" + sweep + ",\"sag\":" + sag + ",\"bend\":" + bend + ",\"tilt\":" + tilt + ",\"crest\":" + (mix % 2 == 0);
                    String name = width + "x" + depth + " " + roof;
                    IrisObject object = onWalls(width, depth, roof);
                    if (BuildingWalkTest.isOpenInside(new BlockWalk(object))) {
                        flaws.add(name + " is open");
                    }
                    LooseBlocks loose = LooseBlocks.in(object);
                    if (!loose.isEmpty()) {
                        flaws.add(name + ": " + loose);
                    }
                    if (object.getW() > width + 2 * overhang || object.getD() > depth + 2 * overhang) {
                        flaws.add(name + " reaches too far");
                    }
                }
            }
        }
        assertTrue(flaws.size() + " flaws\n" + String.join("\n", flaws), flaws.isEmpty());
    }

    @Test
    public void theCornersOfAnEaveCurlUpWithoutJumps() {
        for (int sweep = 1; sweep <= 4; sweep++) {
            Map<Integer, Integer> eave = eave(onWalls(15, 15, "\"shape\":\"HIP\",\"overhang\":3,\"sweep\":" + sweep));
            int previous = eave.get(0);
            assertTrue("sweep " + sweep + " " + eave, eave.get(0) - eave.get(10) >= 2 * sweep - 1);
            for (int along = 1; along <= 10; along++) {
                int step = previous - eave.get(along);
                assertTrue("sweep " + sweep + " " + eave, step >= -1 && step <= 3);
                previous = eave.get(along);
            }
        }
    }

    @Test
    public void theRidgeSagsInTheMiddle() {
        for (String shape : List.of("GABLE", "GAMBREL")) {
            for (int sag = 1; sag <= 3; sag++) {
                Map<Integer, Integer> ridge = ridge(onWalls(13, 21, "\"shape\":\"" + shape + "\",\"overhang\":1,\"sag\":" + sag));
                assertEquals(shape + " " + ridge, 2 * sag, ridge.get(0) - ridge.get(ridge.size() / 2), 1);
            }
        }
    }

    @Test
    public void oneEndOfTheRidgeIsHigher() {
        for (String shape : List.of("GABLE", "GAMBREL")) {
            for (int tilt = 1; tilt <= 8; tilt += 2) {
                Map<Integer, Integer> ridge = ridge(onWalls(11, 21, "\"shape\":\"" + shape + "\",\"overhang\":1,\"tilt\":" + tilt));
                assertEquals(shape + " " + ridge, 2 * tilt, Math.abs(ridge.get(0) - ridge.get(ridge.size() - 1)), 1);
            }
        }
    }

    @Test
    public void aBentRidgeLeansOverToOneSide() {
        for (String shape : List.of("GABLE", "HIP", "GAMBREL")) {
            for (int bend = 1; bend <= 5; bend++) {
                IrisObject object = onWalls(13, 17, "\"shape\":\"" + shape + "\",\"pitch\":1.5,\"overhang\":1,\"bend\":" + bend);
                BlockWalk walk = new BlockWalk(object);
                int top = walk.blocks().keySet().stream().mapToInt(BlockWalk::y).max().orElseThrow();
                int away = walk.blocks().keySet().stream().filter(key -> BlockWalk.y(key) == top).mapToInt(key -> Math.abs(BlockWalk.x(key) - object.getDetails().origin().getBlockX())).max().orElseThrow();
                assertEquals(shape, bend, away, 1);
            }
        }
    }

    @Test
    public void aRailingRunsAroundAFlatTop() {
        for (boolean round : new boolean[]{false, true}) {
            for (int width = 9; width <= 21; width += 3) {
                BlockWalk walk = new BlockWalk(bake("\"box\":{\"width\":" + width + ",\"height\":5,\"depth\":" + width + ",\"walls\":1,\"round\":" + round
                        + "},\"children\":[{\"role\":\"roof\",\"roof\":{\"shape\":\"MANSARD\",\"overhang\":2,\"crest\":true,\"finial\":3,\"round\":" + round + "}}]", 1));
                List<Long> railing = walk.blocks().entrySet().stream().filter(block -> block.getValue().contains("_wall") || block.getValue().contains("_fence")).map(Map.Entry::getKey).toList();
                String name = width + (round ? " round" : "");
                assertTrue(name, railing.size() > 12);
                for (long key : railing) {
                    long beside = railing.stream().filter(other -> BlockWalk.y(other) == BlockWalk.y(key)
                            && Math.abs(BlockWalk.x(other) - BlockWalk.x(key)) + Math.abs(BlockWalk.z(other) - BlockWalk.z(key)) == 1).count();
                    boolean isPost = railing.contains(BlockWalk.key(BlockWalk.x(key), BlockWalk.y(key) - 1, BlockWalk.z(key)));
                    assertTrue(name + " has a gap", isPost || beside >= 2);
                }
            }
        }
    }

    @Test
    public void housesUnderThemAreClosed() {
        List<String> flaws = new ArrayList<>();
        for (String shape : List.of("GABLE", "HIP", "GAMBREL", "MANSARD")) {
            for (String footprint : List.of("RECTANGLE", "L", "T", "U")) {
                for (int width = 15; width <= 27; width += 6) {
                    for (boolean isOpen : new boolean[]{false, true}) {
                        IrisObject house = bake("\"building\":{\"width\":" + width + ",\"depth\":" + (width - 2) + ",\"storeys\":2,\"footprints\":[\"" + footprint + "\"],\"doors\":[{\"porch\":\"NONE\"}],"
                                + "\"dormers\":1,\"openRoof\":" + isOpen + ",\"roofs\":[{\"shape\":\"" + shape + "\",\"pitch\":1.5,\"overhang\":2,\"sweep\":2,\"sag\":1,\"bend\":3,\"tilt\":2}]}", width);
                        String name = shape + " " + footprint + " " + width + (isOpen ? " open" : "");
                        if (BuildingWalkTest.isOpenInside(new BlockWalk(house))) {
                            flaws.add(name + " is open");
                        }
                        LooseBlocks loose = LooseBlocks.in(house);
                        if (!loose.isEmpty()) {
                            flaws.add(name + ": " + loose);
                        }
                        if (house.getW() > width || house.getD() > width - 2) {
                            flaws.add(name + " leaves its plot");
                        }
                    }
                }
            }
        }
        assertTrue(flaws.size() + " flaws\n" + String.join("\n", flaws), flaws.isEmpty());
    }

    @Test
    public void wingsUnderTheGableOfAHigherOneAreClosed() {
        List<String> flaws = new ArrayList<>();
        for (String footprint : List.of("L", "T", "U")) {
            for (String shape : List.of("GABLE", "GAMBREL")) {
                for (int sag = 0; sag <= 2; sag++) {
                    for (int overhang = 0; overhang <= 3; overhang++) {
                        String name = shape + " " + footprint + " sag " + sag + " overhang " + overhang;
                        IrisObject house = bake("\"building\":{\"width\":21,\"depth\":19,\"storeys\":1,\"footprints\":[\"" + footprint + "\"],\"doors\":[{\"porch\":\"NONE\"}],"
                                + "\"openRoof\":true,\"roofs\":[{\"shape\":\"" + shape + "\",\"ridge\":\"FRONT_TO_BACK\",\"overhang\":" + overhang + ",\"sag\":" + sag + "}]}", overhang);
                        if (BuildingWalkTest.isOpenInside(new BlockWalk(house))) {
                            flaws.add(name);
                        }
                    }
                }
            }
        }
        assertTrue(flaws.size() + " open\n" + String.join("\n", flaws), flaws.isEmpty());
    }

    /** Stairs and slabs in the upper half leave half a block open over the wall below them. */
    @Test
    public void gablesReachUpToEverySlabOverThem() {
        List<String> flaws = new ArrayList<>();
        for (String shape : List.of("GABLE", "GAMBREL")) {
            for (double pitch = 0.5; pitch <= 1.5; pitch += 0.5) {
                for (int sag = 0; sag <= 2; sag++) {
                    String name = shape + " " + pitch + " sag " + sag;
                    BlockWalk walk = new BlockWalk(onWalls(11, 13, "\"shape\":\"" + shape + "\",\"pitch\":" + pitch + ",\"overhang\":2,\"sag\":" + sag));
                    walk.blocks().forEach((key, state) -> {
                        String below = walk.blocks().get(BlockWalk.key(BlockWalk.x(key), BlockWalk.y(key) - 1, BlockWalk.z(key)));
                        if ((state.contains("type=top") || state.contains("half=top")) && below != null) {
                            flaws.add(name + ": " + state + " on " + below);
                        }
                    });
                }
            }
        }
        assertTrue(flaws.size() + " gaps\n" + String.join("\n", flaws), flaws.isEmpty());
    }

    /** The height of the roof in half blocks along its northern edge. */
    private static Map<Integer, Integer> eave(IrisObject object) {
        BlockWalk walk = new BlockWalk(object);
        int north = walk.blocks().keySet().stream().mapToInt(BlockWalk::z).min().orElseThrow();
        Map<Integer, Integer> tops = new TreeMap<>();
        walk.blocks().forEach((key, state) -> {
            if (BlockWalk.z(key) == north) {
                tops.merge(BlockWalk.x(key), topOf(key, state), Math::max);
            }
        });
        return fromZero(tops);
    }

    /** The highest point of the roof in half blocks from north to south. */
    private static Map<Integer, Integer> ridge(IrisObject object) {
        Map<Integer, Integer> tops = new TreeMap<>();
        new BlockWalk(object).blocks().forEach((key, state) -> tops.merge(BlockWalk.z(key), topOf(key, state), Math::max));
        return fromZero(tops);
    }

    private static int topOf(long key, String state) {
        return 2 * BlockWalk.y(key) + (state.contains("type=bottom") ? 1 : 2);
    }

    private static Map<Integer, Integer> fromZero(Map<Integer, Integer> tops) {
        Map<Integer, Integer> moved = new TreeMap<>();
        tops.values().forEach(top -> moved.put(moved.size(), top));
        return moved;
    }
}
