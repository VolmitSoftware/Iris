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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Bakes the roofs that swell, curl and hang over, on boxes and on houses. */
public class RoundedRoofTest {
    private static final List<String> SHAPES = List.of("WITCH_HAT", "ONION", "MUSHROOM", "CONE");
    private static final int WALL_HEIGHT = 5;
    private static final String MATERIALS = BuildingWalkTest.MATERIALS.replace("}]",
            "},{\"role\":\"spot\",\"block\":\"minecraft:spot_block\"},{\"role\":\"gill\",\"block\":\"minecraft:gill_block\"},{\"role\":\"finial\",\"block\":\"minecraft:lightning_rod\"}]");
    private static ProceduralFixture fixture;

    /** A roof over walls with a floor and no ceiling, and what it was drawn from. */
    private record Roofed(String name, int width, int depth, int reach, IrisObject object) {
    }

    @BeforeClass
    public static void bindPlatform() throws Exception {
        fixture = ProceduralFixture.bind();
    }

    @AfterClass
    public static void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    private static IrisObject bake(String part, int seed) {
        return fixture.written("{\"variants\":1,\"seed\":4," + MATERIALS + ",\"parts\":[{\"role\":\"wall\"," + part + "}]}").bake(ProceduralInputs.NONE, seed).orElseThrow();
    }

    private static String onWalls(int width, int depth, boolean round, String roof) {
        return "\"box\":{\"width\":" + width + ",\"height\":" + WALL_HEIGHT + ",\"depth\":" + depth + ",\"walls\":1,\"round\":" + round + "},\"children\":[{\"role\":\"roof\",\"roof\":{"
                + roof + ",\"round\":" + round + "}}]";
    }

    private static List<Roofed> roofs() {
        List<Roofed> roofs = new ArrayList<>();
        for (String shape : SHAPES) {
            for (int width = 5; width <= 21; width += width < 9 ? 1 : 3) {
                for (double pitch = 0.75; pitch <= 3; pitch += 0.75) {
                    int seed = (int) (width * 10 + pitch * 4);
                    int depth = width + seed % 3 * width / 2;
                    boolean round = depth == width && seed % 2 == 0;
                    int bend = shape.equals("CONE") ? 1 + seed % 6 : seed % 7;
                    int bulge = seed % 5;
                    String roof = "\"shape\":\"" + shape + "\",\"pitch\":" + pitch + ",\"overhang\":2,\"bulge\":" + bulge + ",\"bend\":" + bend + ",\"spots\":0.2";
                    int reach = switch (shape) {
                        case "ONION" -> bulge;
                        case "MUSHROOM" -> 2 + bulge;
                        default -> 2;
                    };
                    roofs.add(new Roofed(shape + " " + width + "x" + depth + (round ? " round" : "") + " pitch " + pitch + " bend " + bend + " bulge " + bulge, width, depth, reach,
                            bake(onWalls(width, depth, round, roof), seed)));
                }
            }
        }
        return roofs;
    }

    @Test
    public void theyCloseTheHouseUnderThemAndHoldTogether() {
        List<String> flaws = new ArrayList<>();
        for (Roofed roofed : roofs()) {
            BlockWalk walk = new BlockWalk(roofed.object());
            if (BuildingWalkTest.isOpenInside(walk)) {
                flaws.add(roofed.name() + " is open");
            }
            LooseBlocks loose = LooseBlocks.in(roofed.object());
            if (!loose.isEmpty()) {
                flaws.add(roofed.name() + ": " + loose);
            }
        }
        assertTrue(flaws.size() + " flaws\n" + String.join("\n", flaws), flaws.isEmpty());
    }

    @Test
    public void theyReachNoFurtherPastTheWallsThanTheySay() {
        for (Roofed roofed : roofs()) {
            assertTrue(roofed.name(), roofed.object().getW() <= roofed.width() + 2 * roofed.reach() && roofed.object().getD() <= roofed.depth() + 2 * roofed.reach());
        }
    }

    @Test
    public void aBentTipHangsOverToOneSide() {
        for (String shape : List.of("WITCH_HAT", "ONION", "CONE")) {
            for (int bend = 2; bend <= 5; bend++) {
                IrisObject object = bake(onWalls(11, 11, false, "\"shape\":\"" + shape + "\",\"pitch\":2,\"overhang\":2,\"bend\":" + bend), bend);
                BlockWalk walk = new BlockWalk(object);
                int top = walk.groundY() + walk.height() - 1;
                int away = walk.blocks().keySet().stream().filter(key -> BlockWalk.y(key) >= top - 1).mapToInt(key -> Math.max(
                        Math.abs(BlockWalk.x(key) - object.getDetails().origin().getBlockX()), Math.abs(BlockWalk.z(key) - object.getDetails().origin().getBlockZ()))).max().orElseThrow();
                assertEquals(shape + " bend " + bend, bend, away, 1);
            }
        }
    }

    @Test
    public void theyLookTheSameWhateverWayTheirPartIsTurned() {
        for (String shape : SHAPES) {
            String roof = "\"roof\":{\"width\":9,\"depth\":13,\"shape\":\"" + shape + "\",\"pitch\":1.5,\"overhang\":2,\"bend\":3,\"spots\":0.3,\"finial\":2,\"turrets\":3}";
            Map<String, Integer> straight = shapes(bake(roof, 5));
            for (int turn = 90; turn < 360; turn += 90) {
                assertEquals(shape + " turned " + turn, straight, shapes(bake("\"turn\":" + turn + "," + roof, 5)));
            }
        }
    }

    /** How often every kind of block is there at every height, without the way it faces. */
    private static Map<String, Integer> shapes(IrisObject object) {
        Map<String, Integer> shapes = new HashMap<>();
        new BlockWalk(object).blocks().forEach((key, state) -> shapes.merge(BlockWalk.y(key) + " " + state.replaceAll("(facing|axis|north|east|south|west)=\\w+", ""), 1, Integer::sum));
        return shapes;
    }

    @Test
    public void aPostStandsOnTheTip() {
        for (String shape : List.of("WITCH_HAT", "ONION")) {
            for (int width = 7; width <= 10; width++) {
                BlockWalk walk = new BlockWalk(bake(onWalls(width, width, false, "\"shape\":\"" + shape + "\",\"pitch\":2,\"finial\":3"), 1));
                List<Long> posts = walk.blocks().entrySet().stream().filter(block -> block.getValue().contains("lightning_rod")).map(Map.Entry::getKey).sorted().toList();

                assertEquals(shape + " " + width, 3, posts.size());
                assertEquals(1, posts.stream().map(key -> List.of(BlockWalk.x(key), BlockWalk.z(key))).distinct().count());
                long lowest = posts.stream().min((first, second) -> Integer.compare(BlockWalk.y(first), BlockWalk.y(second))).orElseThrow();
                assertTrue(walk.blocks().get(BlockWalk.key(BlockWalk.x(lowest), BlockWalk.y(lowest) - 1, BlockWalk.z(lowest))).contains("roof_"));
            }
        }
    }

    @Test
    public void turretsStandOnTheBrim() {
        for (String shape : List.of("WITCH_HAT", "CONE")) {
            for (int width = 7; width <= 19; width += width < 12 ? 1 : 3) {
                for (int turrets = 0; turrets <= 4; turrets++) {
                    boolean round = (width + turrets) % 2 == 0;
                    String name = shape + " " + width + (round ? " round" : "") + " with " + turrets;
                    IrisObject object = bake(onWalls(width, width, round, "\"shape\":\"" + shape + "\",\"pitch\":2,\"overhang\":2,\"bend\":" + turrets + ",\"finial\":1,\"turrets\":" + turrets), turrets);
                    BlockWalk walk = new BlockWalk(object);

                    assertEquals(name, turrets + 1, walk.blocks().values().stream().filter(state -> state.contains("lightning_rod")).count());
                    assertTrue(name + " " + LooseBlocks.in(object), LooseBlocks.in(object).isEmpty());
                    assertTrue(name + " is closed", !BuildingWalkTest.isOpenInside(walk));
                    assertTrue(name, object.getW() <= width + 4 && object.getD() <= width + 4);
                }
            }
        }
    }

    @Test
    public void gillsShowOnlyFromBelowAndSpotsCoverTheirShare() {
        for (int width = 7; width <= 19; width += 4) {
            BlockWalk walk = new BlockWalk(bake(onWalls(width, width, true, "\"shape\":\"MUSHROOM\",\"overhang\":2,\"bulge\":2,\"spots\":0.25"), 3));
            Map<String, Long> kinds = walk.blocks().values().stream().collect(Collectors.groupingBy(state -> BlockWalk.nameOf(state).replaceAll(".*:(\\w+?)_.*", "$1"), Collectors.counting()));
            assertTrue(width + " has gills", kinds.getOrDefault("gill", 0L) > width);
            assertTrue(width + " has spots", kinds.getOrDefault("spot", 0L) > 0.05 * kinds.get("roof"));
            walk.blocks().forEach((key, state) -> {
                if (state.contains("gill")) {
                    for (int[] side : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                        assertTrue("a gill at the edge", walk.blocks().containsKey(BlockWalk.key(BlockWalk.x(key) + side[0], BlockWalk.y(key), BlockWalk.z(key) + side[1])));
                    }
                }
            });
        }
    }

    @Test
    public void housesUnderThemStayInsideTheirPlot() {
        for (String shape : SHAPES) {
            for (String footprint : List.of("RECTANGLE", "L", "T", "U", "OCTAGON", "ROUND")) {
                for (int width = 13; width <= 25; width += 6) {
                    IrisObject house = bake("\"building\":{\"width\":" + width + ",\"depth\":" + (width - 2) + ",\"storeys\":2,\"footprints\":[\"" + footprint + "\"],\"doors\":[{\"porch\":\"NONE\"}],"
                            + "\"roofs\":[{\"shape\":\"" + shape + "\",\"pitch\":1.5,\"overhang\":2,\"bulge\":1,\"bend\":4,\"turrets\":3}]}", width);
                    String name = shape + " " + footprint + " " + width;
                    assertTrue(name, house.getW() <= width && house.getD() <= width - 2);
                    assertTrue(name + " is closed", !BuildingWalkTest.isOpenInside(new BlockWalk(house)));
                    assertTrue(name + " " + LooseBlocks.in(house), LooseBlocks.in(house).isEmpty());
                }
            }
        }
    }
}
