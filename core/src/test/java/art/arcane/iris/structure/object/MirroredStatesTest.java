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

package art.arcane.iris.structure.object;

import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KMap;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Every block state that has an east and a west, or a left and a right, shows the same picture in a mirror. */
public class MirroredStatesTest {
    private static final List<String> SIDES = List.of("north", "east", "south", "west");
    private static final List<String> ALL_SIDES = List.of("north", "east", "south", "west", "up", "down");
    private static final List<String> FLAGS = List.of("true", "false");
    private static final List<String> WALLS = List.of("none", "low", "tall");

    @Before
    public void bindGameLikePlatform() {
        new GameLikeBlocks().bind();
    }

    @After
    public void unbindPlatform() {
        IrisPlatforms.unbind();
    }

    /** Something to see on a block, and how far east and south of its middle it is. */
    private record Mark(String what, double east, double south) {
        // Adding zero makes one zero of the two a double has.
        private Mark {
            east += 0.0;
            south += 0.0;
        }

        Mark mirrored() {
            return new Mark(what, -east, south);
        }
    }

    /**
     * Blocks that look alike.
     *
     * @param properties what tells their states apart, with every value
     * @param marks      what a state shows, and where
     */
    private record Family(String block, Map<String, List<String>> properties, Function<Map<String, String>, Set<Mark>> marks) {
    }

    private static Map<String, List<String>> properties(Object... namesAndValues) {
        Map<String, List<String>> properties = new LinkedHashMap<>();
        for (int index = 0; index < namesAndValues.length; index += 2) {
            @SuppressWarnings("unchecked")
            List<String> values = (List<String>) namesAndValues[index + 1];
            properties.put((String) namesAndValues[index], values);
        }
        return properties;
    }

    private static BlockFace side(String name) {
        return BlockFace.valueOf(name.toUpperCase());
    }

    private static Mark toward(String what, String side) {
        return new Mark(what, side(side).stepX(), side(side).stepZ());
    }

    /** What lies {@code left} of the middle, for someone looking at the front. */
    private static Mark leftOf(String what, String front, double left) {
        BlockFace face = side(front).turned(1);
        return new Mark(what, face.stepX() * left + side(front).stepX() * 0.5, face.stepZ() * left + side(front).stepZ() * 0.5);
    }

    /** A quarter of the block seen from above, {@code quarters} counterclockwise from the one left behind its facing. */
    private static Mark quarter(String facing, int quarters) {
        BlockFace ahead = side(facing).turned(-quarters);
        BlockFace beside = ahead.turned(-1);
        return new Mark("quarter", (ahead.stepX() + beside.stepX()) * 0.5, (ahead.stepZ() + beside.stepZ()) * 0.5);
    }

    private static Set<Mark> joins(Map<String, String> state) {
        return SIDES.stream().map(side -> toward(state.get(side), side)).collect(Collectors.toSet());
    }

    private static Set<Mark> books(Map<String, String> state) {
        Set<Mark> books = new HashSet<>(Set.of(toward("front", state.get("facing"))));
        for (int slot = 0; slot < 6; slot++) {
            if (state.get("slot_" + slot + "_occupied").equals("true")) {
                books.add(leftOf("row " + slot / 3, state.get("facing"), 1 - slot % 3));
            }
        }
        return books;
    }

    private static Set<Mark> handed(String front, String hand) {
        double left = hand.equals("left") ? 1 : hand.equals("right") ? -1 : 0;
        return Set.of(toward("front", front), leftOf("hand", front, left));
    }

    private static Set<Mark> steps(Map<String, String> state) {
        String[] shape = state.get("shape").split("_");
        String facing = state.get("facing");
        Mark aheadLeft = quarter(facing, 0);
        Mark aheadRight = quarter(facing, 3);
        return switch (shape[0]) {
            case "outer" -> Set.of(shape[1].equals("left") ? aheadLeft : aheadRight);
            case "inner" -> Set.of(aheadLeft, aheadRight, shape[1].equals("left") ? quarter(facing, 1) : quarter(facing, 2));
            default -> Set.of(aheadLeft, aheadRight);
        };
    }

    private static Set<Mark> petals(String facing, int amount) {
        Set<Mark> petals = new HashSet<>();
        for (int quarters = 0; quarters < amount; quarters++) {
            petals.add(quarter(facing, quarters));
        }
        return petals;
    }

    private static Set<Mark> rails(String shape) {
        String[] words = shape.split("_");
        return words[0].equals("ascending") ? Set.of(toward("up", words[1]), toward("down", side(words[1]).opposite().key()))
                : Set.of(toward("end", words[0]), toward("end", words[1]));
    }

    private static Set<Mark> turned(int sixteenths) {
        double angle = Math.toRadians(sixteenths * 22.5);
        return Set.of(new Mark("front", Math.round(-Math.sin(angle) * 1000), Math.round(Math.cos(angle) * 1000)));
    }

    private static List<Family> families() {
        List<Family> families = new ArrayList<>();
        families.add(new Family("chiseled_bookshelf", properties("facing", SIDES, "slot_0_occupied", FLAGS, "slot_1_occupied", FLAGS,
                "slot_2_occupied", FLAGS, "slot_3_occupied", FLAGS, "slot_4_occupied", FLAGS, "slot_5_occupied", FLAGS), MirroredStatesTest::books));
        families.add(new Family("oak_shelf", properties("facing", SIDES, "side_chain", List.of("unconnected", "left", "center", "right")),
                state -> handed(state.get("facing"), state.get("side_chain"))));
        families.add(new Family("chest", properties("facing", SIDES, "type", List.of("single", "left", "right")),
                state -> handed(state.get("facing"), state.get("type"))));
        families.add(new Family("oak_door", properties("facing", SIDES, "half", List.of("lower", "upper"), "hinge", List.of("left", "right"), "open", FLAGS),
                state -> handed(state.get("facing"), state.get("hinge"))));
        families.add(new Family("oak_stairs", properties("facing", SIDES, "half", List.of("bottom", "top"),
                "shape", List.of("straight", "inner_left", "inner_right", "outer_left", "outer_right")), MirroredStatesTest::steps));
        families.add(new Family("pink_petals", properties("facing", SIDES, "flower_amount", List.of("1", "2", "3", "4")),
                state -> petals(state.get("facing"), Integer.parseInt(state.get("flower_amount")))));
        families.add(new Family("leaf_litter", properties("facing", SIDES, "segment_amount", List.of("1", "2", "3", "4")),
                state -> petals(state.get("facing"), Integer.parseInt(state.get("segment_amount")))));
        families.add(new Family("rail", properties("shape", List.of("north_south", "east_west", "ascending_east", "ascending_west", "ascending_north",
                "ascending_south", "south_east", "south_west", "north_west", "north_east")), state -> rails(state.get("shape"))));
        families.add(new Family("oak_sign", properties("rotation", List.of("0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14", "15")),
                state -> turned(Integer.parseInt(state.get("rotation")))));
        families.add(new Family("crafter", properties("orientation", List.of("down_east", "down_north", "down_south", "down_west", "up_east", "up_north",
                "up_south", "up_west", "west_up", "east_up", "north_up", "south_up")), state -> {
            String[] words = state.get("orientation").split("_");
            return Set.of(toward("front", words[0]), toward("top", words[1]));
        }));
        families.add(new Family("barrel", properties("facing", ALL_SIDES), state -> Set.of(toward(state.get("facing").equals("up") ? "up" : "side", state.get("facing")))));
        families.add(new Family("vine", properties("east", FLAGS, "north", FLAGS, "south", FLAGS, "west", FLAGS), MirroredStatesTest::joins));
        families.add(new Family("brick_wall", properties("east", WALLS, "north", WALLS, "south", WALLS, "west", WALLS), MirroredStatesTest::joins));
        families.add(new Family("redstone_wire", properties("east", List.of("up", "side", "none"), "north", List.of("up", "side", "none"),
                "south", List.of("up", "side", "none"), "west", List.of("up", "side", "none")), MirroredStatesTest::joins));
        families.add(new Family("oak_log", properties("axis", List.of("x", "y", "z")), state -> Set.of(new Mark(state.get("axis"), 0, 0))));
        return families;
    }

    private static List<Map<String, String>> states(Family family) {
        List<Map<String, String>> states = List.of(Map.of());
        for (Map.Entry<String, List<String>> property : family.properties().entrySet()) {
            List<Map<String, String>> more = new ArrayList<>();
            for (Map<String, String> state : states) {
                for (String value : property.getValue()) {
                    Map<String, String> with = new LinkedHashMap<>(state);
                    with.put(property.getKey(), value);
                    more.add(with);
                }
            }
            states = more;
        }
        return states;
    }

    private static Map<String, String> read(NativeBlockState state) {
        Map<String, String> properties = new LinkedHashMap<>();
        for (String property : state.key().substring(state.key().indexOf('[') + 1, state.key().length() - 1).split(",")) {
            properties.put(property.split("=")[0], property.split("=")[1]);
        }
        return properties;
    }

    private static NativeBlockState block(String name, Map<String, String> state) {
        return IrisPlatforms.get().registries().block("minecraft:" + name + state.entrySet().stream()
                .map(property -> property.getKey() + "=" + property.getValue()).collect(Collectors.joining(",", "[", "]")));
    }

    @Test
    public void everyStateShowsItsPictureInAMirror() {
        for (Family family : families()) {
            for (Map<String, String> state : states(family)) {
                NativeBlockState image = MirrorImages.flipped(block(family.block(), state));
                Map<String, String> shown = read(image);
                family.properties().forEach((name, values) ->
                        assertTrue(family.block() + " can not have " + name + "=" + shown.get(name), values.contains(shown.get(name))));
                assertEquals(family.block() + state, family.marks().apply(state).stream().map(Mark::mirrored).collect(Collectors.toSet()),
                        family.marks().apply(shown));
                assertEquals("twice is as it was", block(family.block(), state), MirrorImages.flipped(image));
            }
        }
    }

    private static Map<String, Object> item(long slot, String id) {
        return new KMap<String, Object>().qput("Slot", slot).qput("id", id);
    }

    private static TileData heldIn(String block, Map<String, String> state, KMap<String, Object> properties) {
        IrisObject object = new IrisObject(1, 1, 1);
        object.setLoadKey("held");
        IrisBlockVector middle = new IrisBlockVector(0, 0, 0);
        object.getBlocks().put(middle, block(block, state));
        object.getStates().put(middle, new TileData("minecraft:" + block, properties));
        return MirrorImages.of(object).getStates().get(middle);
    }

    @Test
    public void whatStandsInASlotMovesWithIt() {
        Map<String, String> filled = Map.of("facing", "north", "slot_0_occupied", "true", "slot_4_occupied", "true", "slot_5_occupied", "true",
                "slot_1_occupied", "false", "slot_2_occupied", "false", "slot_3_occupied", "false");
        KMap<String, Object> books = new KMap<>();
        books.put("Items", List.of(item(0, "minecraft:book"), item(4, "minecraft:enchanted_book"), item(5, "minecraft:written_book")));
        assertEquals(List.of(item(2, "minecraft:book"), item(4, "minecraft:enchanted_book"), item(3, "minecraft:written_book")),
                heldIn("chiseled_bookshelf", filled, books).getProperties().get("Items"));
        assertEquals("the object keeps its own", 0L, ((Map<?, ?>) ((List<?>) books.get("Items")).getFirst()).get("Slot"));

        KMap<String, Object> shelf = new KMap<>();
        shelf.put("Items", List.of(item(2, "minecraft:clock")));
        assertEquals(List.of(item(0, "minecraft:clock")),
                heldIn("oak_shelf", Map.of("facing", "east", "side_chain", "unconnected"), shelf).getProperties().get("Items"));

        KMap<String, Object> pot = new KMap<>();
        pot.put("sherds", List.of("minecraft:back", "minecraft:left", "minecraft:right", "minecraft:front"));
        pot.put("nbt", "{sherds:[\"minecraft:back\",\"minecraft:left\",\"minecraft:right\",\"minecraft:front\"]}");
        assertEquals("the text with the old order is gone",
                Map.of("sherds", List.of("minecraft:back", "minecraft:right", "minecraft:left", "minecraft:front")),
                heldIn("decorated_pot", Map.of("facing", "south", "cracked", "false"), pot).getProperties());

        KMap<String, Object> chest = new KMap<>();
        chest.put("Items", List.of(item(0, "minecraft:book")));
        chest.put("nbt", "{Items:[{Slot:0b,id:\"minecraft:book\"}]}");
        assertEquals("a chest keeps its order", chest, heldIn("chest", Map.of("facing", "north", "type", "single"), chest).getProperties());
    }
}
