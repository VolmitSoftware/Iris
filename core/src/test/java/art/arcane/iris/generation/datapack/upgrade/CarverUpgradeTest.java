package art.arcane.iris.generation.datapack.upgrade;

import art.arcane.iris.generation.datapack.pack.Json;
import art.arcane.iris.generation.datapack.pack.PackFormat;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class CarverUpgradeTest {
    private static final String CAVE = """
            {"type": "%s", "config": {"probability": 0.2, "y": {"type": "uniform", "min_inclusive": {"above_bottom": 8}, "max_inclusive": {"absolute": 90}},
             "yScale": 0.5, "horizontal_radius_multiplier": 1.5, "vertical_radius_multiplier": 0.75, "floor_level": -0.4,
             "lava_level": %s, "replaceable": %s}}""";
    private static final String CANYON = """
            {"type": "minecraft:canyon", "config": {"probability": 0.01, "y": {"absolute": 20}, "yScale": 3.0, "vertical_rotation": 0.1,
             "shape": {"thickness": 2.5, "width_smoothness": 3, "distance_factor": 0.8, "horizontal_radius_factor": 1,
              "vertical_radius_default_factor": 1, "vertical_radius_center_factor": 0},
             "lava_level": {"above_bottom": 8}, "replaceable": "#minecraft:overworld_carver_replaceables"}}""";
    private static final String NORMAL_LAVA = "{\"above_bottom\": 8}";
    private static final String NORMAL_BLOCKS = "\"#minecraft:nether_carver_replaceables\"";

    private final List<String> notes = new ArrayList<>();

    private Json upgrade(String registry, String file) {
        return FormatSteps.upgrade(PackFormat.of(107), registry, "t:c", Json.parse(file), notes::add);
    }

    @Test
    public void cavesKeepTheirSizes() {
        Json cave = upgrade("worldgen/carver", CAVE.formatted("cave", NORMAL_LAVA, NORMAL_BLOCKS));
        assertEquals("minecraft:cave", cave.need("type").asString());
        assertEquals(0.2F, cave.need("probability").asFloat(), 0F);
        assertEquals(90, cave.need("y").need("max_inclusive").need("absolute").asInt());
        assertEquals(0.5F, cave.need("room_vertical_radius_multiplier").asFloat(), 0F);
        assertEquals(1.5F, cave.need("horizontal_radius_multiplier").asFloat(), 0F);
        assertEquals(0.75F, cave.need("vertical_radius_multiplier").asFloat(), 0F);
        assertEquals(-0.4F, cave.need("floor_level").asFloat(), 0F);
        // The code of the old game drew random.nextInt(random.nextInt(random.nextInt(15) + 1) + 1) caves.
        assertEquals(14, cave.need("count").need("max_inclusive").asInt());
        Json nether = upgrade("worldgen/carver", CAVE.formatted("minecraft:nether_cave", NORMAL_LAVA, NORMAL_BLOCKS));
        assertEquals("minecraft:cave", nether.need("type").asString());
        assertEquals(9, nether.need("count").need("max_inclusive").asInt());
        assertEquals(5F, nether.need("start_vertical_radius_multiplier").asFloat(), 0F);
        assertEquals(List.of(), notes);
    }

    @Test
    public void minecraft1201FloatProvidersKeepTheirBounds() {
        String nested = """
                {"type":"minecraft:trapezoid","value":{"min":0.0,"max":6.0,"plateau":2.0}}""";
        Json canyon = FormatSteps.upgrade(PackFormat.of(15), "worldgen/carver", "minecraft:canyon",
                Json.parse(CANYON.replace("2.5", nested)), notes::add);
        Json thickness = canyon.need("shape").need("thickness");
        assertEquals("minecraft:trapezoid", thickness.need("type").asString());
        assertEquals(6F, thickness.need("max").asFloat(), 0F);
        assertEquals(2F, thickness.need("plateau").asFloat(), 0F);
    }

    @Test
    public void canyonsKeepTheirShape() {
        Json canyon = upgrade("worldgen/carver", CANYON);
        assertEquals(0.1F, canyon.need("vertical_rotation").asFloat(), 0F);
        assertEquals(3F, canyon.need("shape").need("y_scale").asFloat(), 0F);
        assertEquals(2.5F, canyon.need("shape").need("thickness").asFloat(), 0F);
        assertEquals(List.of(), notes);
    }

    @Test
    public void whatHasNoCounterpartIsNoted() {
        upgrade("worldgen/carver", CAVE.formatted("cave", "{\"absolute\": 5}", "[\"minecraft:stone\"]"));
        assertEquals(2, notes.size());
        assertTrue(notes.toString(), notes.getFirst().contains("lava_level") && notes.getLast().contains("replaceable"));
    }

    @Test
    public void unknownCarversAreRefused() {
        String message = assertThrows(IllegalArgumentException.class,
                () -> upgrade("worldgen/carver", CAVE.formatted("mod:worm", NORMAL_LAVA, NORMAL_BLOCKS))).getMessage();
        assertTrue(message, message.contains("mod:worm"));
    }

    @Test
    public void biomesListTheCarversOfTheirOnlyStep() {
        Json biome = upgrade("worldgen/biome", "{\"temperature\": 0.5, \"carvers\": {\"air\": [\"minecraft:cave\", \"t:c\"]}}");
        assertEquals(2, biome.need("carvers").elements().size());
        assertEquals("t:c", biome.need("carvers").elements().getLast().asString());
        assertEquals(0.5F, biome.need("temperature").asFloat(), 0F);
        assertEquals(0, upgrade("worldgen/biome", "{\"carvers\": {}}").need("carvers").elements().size());
        assertEquals("minecraft:cave", upgrade("worldgen/biome", "{\"carvers\": {\"air\": [" + CAVE.formatted("nether_cave", NORMAL_LAVA, NORMAL_BLOCKS)
                + "]}}").need("carvers").elements().getFirst().need("type").asString());
        assertThrows(IllegalArgumentException.class, () -> upgrade("worldgen/biome", "{\"carvers\": {\"liquid\": []}}"));
    }
}
