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
import art.arcane.iris.structure.object.ObjectAnchor;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** What a ruin still has for whoever finds it: walls that stand, whole ground, open doors, dark corners and a way down. */
public class RuinUseTest {
    private static final double[] DECAYS = {0.35, 0.45, 0.5, 0.6, 0.7};
    private static final int SEEDS = 12;
    /** The fewest columns next to each other that look like a piece of wall. */
    private static final int LEAST_WALL = 4;
    private static final Pattern FORM = Pattern.compile("_(wall|fence|slab|stairs)(?=\\[|$)");
    private static final Pattern WHOLE = Pattern.compile("minecraft:(mossy_|cracked_)?(\\w+_block|sand)");
    private static final Set<String> TRAP = Set.of("tripwire_hook", "tripwire", "dispenser", "stone_pressure_plate", "tnt");
    /** A slab in the ground that holds every variant of an object at the same spot. */
    private static final String GROUND = "{\"role\":\"foundation\",\"offset\":{\"y\":-1},\"box\":{\"width\":13,\"depth\":13,\"height\":1}}";
    private static final String ROOMS = "\"roomSize\":[14,24],\"rooms\":[{\"name\":\"room\"}]";
    private static final String CELLAR = "{\"building\":{\"width\":[9,15],\"depth\":[9,14],\"footprints\":[\"RECTANGLE\",\"L\",\"ROUND\"],\"storeys\":[1,3],\"basement\":1,\"raised\":[1,2]," + ROOMS + "}}";

    private static ProceduralFixture fixture;

    @BeforeClass
    public static void bindPlatform() throws Exception {
        fixture = ProceduralFixture.bind();
    }

    @AfterClass
    public static void unbindPlatform() {
        ProceduralFixture.unbind();
    }

    private static ProceduralVariants recipe(String parts, String wear) {
        return fixture.written("{\"variants\":1," + BuildingWalkTest.MATERIALS.replace("[{", "[{\"role\":\"gable\",\"block\":\"minecraft:roof_block\"},{")
                + ",\"parts\":[" + parts + "],\"wear\":{\"keep\":[\"foundation\"]," + wear + "}}");
    }

    private static BlockWalk bake(ProceduralVariants recipe, double decay, int seed) {
        return new BlockWalk(object(recipe, decay, seed));
    }

    private static IrisObject object(ProceduralVariants recipe, double decay, int seed) {
        return recipe.bake(new ProceduralInputs(Map.of(), null, OptionalDouble.of(decay)), seed).orElseThrow();
    }

    /** The columns whose wall stands so high above the ground. */
    private static long columns(BlockWalk ruin, int height) {
        Map<Long, Integer> tops = new HashMap<>();
        ruin.blocks().forEach((key, state) -> {
            if (state.contains("wall_block") || state.contains("trim_block")) {
                tops.merge(BlockWalk.key(BlockWalk.x(key), 0, BlockWalk.z(key)), BlockWalk.y(key) - ruin.groundY() + 1, Math::max);
            }
        });
        return tops.values().stream().filter(top -> top >= height).count();
    }

    @Test
    public void aWornTowerKeepsAWallOverHalfItsHeight() {
        List<String> low = new ArrayList<>();
        for (String footprint : List.of("RECTANGLE", "ROUND", "OCTAGON")) {
            ProceduralVariants towers = recipe("{\"building\":{\"width\":[7,10],\"depth\":[7,10],\"footprints\":[\"" + footprint + "\"],\"storeys\":[3,4],\"roofs\":[{\"shape\":\"FLAT\",\"battlements\":true}],"
                    + "\"windows\":[{\"width\":1,\"height\":2,\"chance\":0.6}]," + ROOMS + "}}", "\"rubble\":0.4");
            for (int seed = 0; seed < SEEDS; seed++) {
                int whole = bake(towers, 0, seed).height();
                for (double decay : DECAYS) {
                    long standing = columns(bake(towers, decay, seed), whole / 2 + 1);
                    if (standing < LEAST_WALL) {
                        low.add(footprint + " " + seed + " at " + decay + ": " + standing + " columns over half of " + whole);
                    }
                }
            }
        }
        assertTrue(low.size() + " low towers\n" + String.join("\n", low), low.isEmpty());
    }

    @Test
    public void aWornHouseKeepsACornerToTheEaves() {
        List<String> low = new ArrayList<>();
        for (int storeys = 1; storeys <= 2; storeys++) {
            for (String frame : List.of("NONE", "TIMBER", "PILASTERS")) {
                ProceduralVariants houses = recipe("{\"building\":{\"width\":[9,12],\"depth\":[9,12],\"footprints\":[\"RECTANGLE\",\"L\"],\"storeys\":" + storeys + ",\"wingStoreys\":" + storeys + ",\"storeyHeight\":4,\"raised\":1,"
                        + "\"frames\":[\"" + frame + "\"],\"windows\":[{\"width\":1,\"height\":2},{\"width\":2,\"height\":2}]," + ROOMS + "}}", "\"rubble\":0.4");
                for (int seed = 0; seed < SEEDS; seed++) {
                    for (double decay : DECAYS) {
                        long standing = columns(bake(houses, decay, seed), 4 * storeys);
                        if (standing < LEAST_WALL) {
                            low.add(frame + " with " + storeys + " storeys, " + seed + " at " + decay + ": " + standing + " columns");
                        }
                    }
                }
            }
        }
        assertTrue(low.size() + " low houses\n" + String.join("\n", low), low.isEmpty());
    }

    /** A passage over the ground with a string across it, hooks at both ends and a dispenser beside one of them, and a plate over powder. */
    @Test
    public void aTrapKeepsAllThatMakesItWork() {
        String recipe = "{\"role\":\"foundation\",\"offset\":{\"y\":-1},\"box\":{\"width\":7,\"depth\":13,\"height\":2}},"
                + "{\"role\":\"wall\",\"offset\":{\"y\":1},\"box\":{\"width\":7,\"depth\":13,\"height\":5,\"walls\":1}},"
                + "{\"role\":\"wall\",\"offset\":{\"y\":2},\"blocks\":["
                + "{\"right\":-2,\"fixture\":{\"block\":\"minecraft:tripwire_hook[attached=true,facing=east]\"}},{\"right\":2,\"fixture\":{\"block\":\"minecraft:tripwire_hook[attached=true,facing=west]\"}},"
                + "{\"right\":-1,\"fixture\":{\"block\":\"minecraft:tripwire[attached=true]\"}},{\"fixture\":{\"block\":\"minecraft:tripwire[attached=true]\"}},{\"right\":1,\"fixture\":{\"block\":\"minecraft:tripwire[attached=true]\"}},"
                + "{\"right\":-3,\"up\":1,\"fixture\":{\"block\":\"minecraft:dispenser[facing=east]\"}}]},"
                + "{\"role\":\"wall\",\"offset\":{\"y\":2,\"z\":-4},\"blocks\":[{\"fixture\":{\"block\":\"minecraft:stone_pressure_plate\"}},{\"up\":-2,\"fixture\":{\"block\":\"minecraft:tnt\"}}]}";
        ProceduralVariants passages = recipe(recipe, "\"rubble\":0.6");
        for (int seed = 0; seed < SEEDS; seed++) {
            Map<String, Long> whole = trap(bake(passages, 0, seed));
            assertEquals(Map.of("tripwire_hook", 2L, "tripwire", 3L, "dispenser", 1L, "stone_pressure_plate", 1L, "tnt", 1L), whole);
            for (double decay : DECAYS) {
                BlockWalk ruin = bake(passages, decay, seed);
                assertEquals("passage " + seed + " at " + decay, whole, trap(ruin));
                ruin.blocks().forEach((key, state) -> {
                    if (state.contains("tripwire_hook")) {
                        int wall = BlockWalk.x(key) + (state.contains("facing=east") ? -1 : 1);
                        assertTrue("a hook of " + state + " hangs on nothing at " + decay, ruin.blocks().containsKey(BlockWalk.key(wall, BlockWalk.y(key), BlockWalk.z(key))));
                    }
                });
            }
        }
    }

    private static Map<String, Long> trap(BlockWalk object) {
        return object.blocks().values().stream().map(state -> state.replaceAll("minecraft:|\\[.*", "")).filter(TRAP::contains)
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
    }

    @Test
    public void nothingBelowTheGroundWears() {
        ProceduralVariants wells = recipe("{\"role\":\"wall\",\"offset\":{\"y\":-4},\"box\":{\"width\":5,\"depth\":5,\"height\":6,\"round\":true,\"walls\":1,\"floor\":false}},"
                + "{\"role\":\"chimney\",\"offset\":{\"y\":-4},\"box\":{\"width\":3,\"depth\":3,\"height\":2}}", "\"rubble\":0.5");
        for (int seed = 0; seed < SEEDS; seed++) {
            Set<String> whole = belowGround(bake(wells, 0, seed));
            for (double decay : new double[]{0.2, 0.5, 0.8, 1}) {
                assertEquals("well " + seed + " at " + decay, whole, belowGround(bake(wells, decay, seed)));
            }
        }
    }

    private static Set<String> belowGround(BlockWalk object) {
        List<Long> below = object.blocks().keySet().stream().filter(key -> BlockWalk.y(key) < object.groundY()).toList();
        int minX = below.stream().mapToInt(BlockWalk::x).min().orElseThrow();
        int minZ = below.stream().mapToInt(BlockWalk::z).min().orElseThrow();
        return below.stream().map(key -> (BlockWalk.x(key) - minX) + " " + (BlockWalk.y(key) - object.groundY()) + " " + (BlockWalk.z(key) - minZ)).collect(Collectors.toCollection(TreeSet::new));
    }

    @Test
    public void wornBlocksKeepTheirForm() {
        StringBuilder blocks = new StringBuilder();
        for (int index = 0; index < 16; index++) {
            blocks.append(index == 0 ? "" : ",").append("{\"right\":").append(index % 4 * 2 - 3).append(",\"out\":").append(index / 4 * 2 - 3).append(",\"form\":\"").append(List.of("WALL", "FENCE", "SLAB", "STAIRS").get(index % 4)).append("\"}");
            blocks.append(index % 4 == 0 ? ",{\"up\":1,\"right\":-3,\"out\":" + (index / 4 * 2 - 3) + ",\"form\":\"WALL\"}" : "");
        }
        ProceduralVariants pieces = recipe(GROUND + ",{\"role\":\"wall\",\"blocks\":[" + blocks + "]}", "\"rubble\":0");
        for (int seed = 0; seed < SEEDS; seed++) {
            Map<Long, String> whole = bake(pieces, 0, seed).blocks();
            for (double decay : DECAYS) {
                bake(pieces, decay, seed).blocks().forEach((key, state) -> assertEquals(state + " was " + whole.get(key), form(whole.getOrDefault(key, "")), form(state)));
            }
        }
    }

    private static String form(String state) {
        return FORM.matcher(state).results().map(form -> form.group(1)).findFirst().orElse("block");
    }

    /** A bench: a low seat between two posts. */
    @Test
    public void neitherRubbleNorDriftsLieHigherThanWhatStoodThere() {
        ProceduralVariants benches = recipe(GROUND + ",{\"role\":\"wall\",\"blocks\":[{\"right\":-1},{},{\"right\":1},{\"right\":-2},{\"right\":-2,\"up\":1},{\"right\":2},{\"right\":2,\"up\":1}]}",
                "\"rubble\":1,\"overgrowth\":[{\"at\":\"ABOVE\",\"chance\":1,\"on\":[\"wall\"],\"block\":\"minecraft:sand\"}]");
        int lying = 0;
        for (int seed = 0; seed < SEEDS; seed++) {
            for (double decay : DECAYS) {
                BlockWalk bench = bake(benches, decay, seed);
                for (Map.Entry<Long, String> block : bench.blocks().entrySet()) {
                    int height = BlockWalk.y(block.getKey()) - bench.groundY();
                    lying += block.getValue().contains("sand") ? 1 : 0;
                    assertTrue(block + " at " + decay + " seed " + seed, height < 2 || !WHOLE.matcher(block.getValue()).matches());
                }
            }
        }
        assertTrue("only " + lying + " blocks of sand", lying > SEEDS);
    }

    @Test
    public void aSpawnerHasARoofOverIt() {
        ProceduralVariants houses = recipe("{\"building\":{\"width\":[9,13],\"depth\":[9,13],\"storeys\":[1,3]," + ROOMS + "}}",
                "\"rubble\":0.4,\"overgrowth\":[{\"at\":\"ABOVE\",\"chance\":0.2,\"on\":[\"floor\"],\"block\":\"minecraft:spawner\",\"spawner\":\"minecraft:zombie\"}]");
        int spawners = 0;
        for (int seed = 0; seed < SEEDS; seed++) {
            for (double decay : DECAYS) {
                BlockWalk house = bake(houses, decay, seed);
                for (Map.Entry<Long, String> block : house.blocks().entrySet()) {
                    if (block.getValue().contains("spawner")) {
                        spawners++;
                        int roofed = roofed(house, block.getKey());
                        assertTrue("a spawner with roof over " + roofed + " of 9 at " + decay + " seed " + seed, roofed > 5);
                    }
                }
            }
        }
        assertTrue("only " + spawners + " spawners", spawners > SEEDS);
    }

    /** How many of the nine columns around a block have something solid over them. */
    private static int roofed(BlockWalk house, long key) {
        int roofed = 0;
        for (int step = 0; step < 9; step++) {
            for (int up = 1; up <= 5; up++) {
                String above = house.blocks().getOrDefault(BlockWalk.key(BlockWalk.x(key) + step % 3 - 1, BlockWalk.y(key) + up, BlockWalk.z(key) + step / 3 - 1), "");
                if (above.contains("_block") || above.contains("_stairs") || above.contains("_slab")) {
                    roofed++;
                    break;
                }
            }
        }
        return roofed;
    }

    @Test
    public void whatDoorsAreLeftCanBeWalkedThrough() {
        ProceduralVariants houses = recipe(CELLAR, "\"rubble\":1,\"overgrowth\":[{\"at\":\"ABOVE\",\"chance\":0.6,\"on\":[\"floor\",\"foundation\"],\"block\":\"minecraft:sand\"},"
                + "{\"at\":\"ABOVE\",\"chance\":0.6,\"on\":[\"floor\"],\"block\":\"minecraft:chest\",\"loot\":[\"ruin\"]}]");
        List<String> blocked = new ArrayList<>();
        for (int seed = 0; seed < SEEDS; seed++) {
            for (double decay : DECAYS) {
                String name = "house " + seed + " at " + decay + ": ";
                bake(houses, decay, seed).blockedDoors().forEach(door -> blocked.add(name + door));
            }
        }
        assertTrue(blocked.size() + " doors\n" + String.join("\n", blocked), blocked.isEmpty());
    }

    @Test
    public void theWayToTheCellarHoldsAndLeadsOutOfAllOfIt() {
        ProceduralVariants houses = recipe(CELLAR, "\"rubble\":1");
        List<String> lost = new ArrayList<>();
        for (int seed = 0; seed < SEEDS; seed++) {
            for (double decay : DECAYS) {
                String name = "house " + seed + " at " + decay + ": ";
                IrisObject house = object(houses, decay, seed);
                ObjectAnchor entrance = house.getDetails().anchor(ObjectAnchor.ENTRANCE);
                if (cellar(new BlockWalk(house).fromOutside(entrance).reached(), entrance).isEmpty()) {
                    lost.add(name + "no way down");
                }
                cellar(new BlockWalk(house).jumping().fromOutside(entrance).cutOff(), entrance).forEach(spot -> lost.add(name + spot));
            }
        }
        assertTrue(lost.size() + " flaws\n" + String.join("\n", lost), lost.isEmpty());
        assertFalse(cellar(bake(houses, 0, 0).fromOutside(object(houses, 0, 0).getDetails().anchor(ObjectAnchor.ENTRANCE)).reached(), object(houses, 0, 0).getDetails().anchor(ObjectAnchor.ENTRANCE)).isEmpty());
    }

    /** Those of the spots that are on the floor of a cellar. */
    private static List<BlockWalk.Surface> cellar(Collection<BlockWalk.Surface> spots, ObjectAnchor entrance) {
        int deepest = spots.stream().mapToInt(BlockWalk.Surface::height).min().orElse(0);
        return spots.stream().filter(spot -> spot.height() == deepest && spot.height() <= 2 * entrance.position().getBlockY() - 4).toList();
    }
}
