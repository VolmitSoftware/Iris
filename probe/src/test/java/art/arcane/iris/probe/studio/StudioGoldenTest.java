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

package art.arcane.iris.probe.studio;

import art.arcane.iris.generation.cave.CavePillarShape;
import art.arcane.iris.generation.procedural.BlockFace;
import art.arcane.iris.generation.procedural.part.HandPose;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.DoubleStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class StudioGoldenTest {
    @Test
    public void everyNoiseStyleHasFiniteValuesForEverySeedAndPoint() {
        JsonObject noise = StudioDataFixture.json("golden/noise.json").getAsJsonObject();
        int seeds = noise.getAsJsonArray("seeds").size();
        int points = noise.getAsJsonArray("points").size();
        JsonObject values = noise.getAsJsonObject("values");
        assertEquals(StudioDataFixture.json("options.json").getAsJsonObject().getAsJsonArray("noiseStyles").size(), values.size());
        for (Map.Entry<String, JsonElement> style : values.entrySet()) {
            JsonArray rows = style.getValue().getAsJsonArray();
            assertEquals(style.getKey(), seeds, rows.size());
            for (JsonElement row : rows) {
                assertEquals(style.getKey(), points, row.getAsJsonArray().size());
                for (JsonElement value : row.getAsJsonArray()) {
                    assertTrue(style.getKey() + " " + value, Double.isFinite(value.getAsDouble()));
                }
            }
        }
        assertEquals("a flat style is one everywhere", "[1.0,1.0,1.0,1.0]", values.getAsJsonArray("FLAT").get(0).toString());
    }

    @Test
    public void everyPillarShapeHasRockAndAir() {
        JsonArray pillars = StudioDataFixture.json("golden/engine.json").getAsJsonObject().getAsJsonArray("pillars");
        Map<String, Set<Boolean>> found = new HashMap<>();
        for (JsonElement element : pillars) {
            JsonObject pillar = element.getAsJsonObject();
            for (JsonElement block : pillar.getAsJsonArray("blocks")) {
                double outside = block.getAsJsonArray().get(4).getAsDouble();
                assertTrue(pillar.get("shape").getAsString(), Double.isFinite(outside));
                found.computeIfAbsent(pillar.get("shape").getAsString(), shape -> new HashSet<>()).add(outside <= 0D);
            }
        }
        assertEquals(CavePillarShape.values().length, found.size());
        found.forEach((shape, sides) -> assertEquals(shape, 2, sides.size()));
    }

    @Test
    public void expressionsCoverEveryFunctionAndTheSyntax() {
        JsonArray cases = StudioDataFixture.json("golden/expressions.json").getAsJsonArray();
        Set<String> sources = new HashSet<>();
        for (JsonElement element : cases) {
            JsonObject expression = element.getAsJsonObject();
            sources.add(expression.get("expression").getAsString());
            assertTrue(expression.toString(), expression.has("value") != expression.has("error"));
        }
        for (JsonElement function : StudioDataFixture.json("options.json").getAsJsonObject().getAsJsonArray("expressionFunctions")) {
            String name = function.getAsJsonObject().get("name").getAsString();
            assertTrue(name, sources.stream().anyMatch(source -> source.startsWith(name + "(")));
        }
        assertEquals(14D, value(cases, "2 + 3 * 4"), 0D);
        assertEquals(64D, value(cases, "2 ^ 3 ^ 2"), 0D);
        assertEquals(2500D, value(cases, "2.5k"), 0D);
        assertTrue(find(cases, "1 +").get("error").getAsBoolean());
        assertTrue(find(cases, "missing + 1").get("error").getAsBoolean());
        assertTrue("Iris leaves let bindings off", find(cases, "let a := 3 in a * a").get("error").getAsBoolean());
    }

    @Test
    public void strandsHangFromWhatCarriesThem() {
        Set<String> hung = new HashSet<>();
        for (JsonElement element : StudioDataFixture.json("golden/strands.json").getAsJsonArray()) {
            for (JsonElement block : element.getAsJsonObject().getAsJsonArray("blocks")) {
                hung.add(block.getAsJsonArray().get(3).getAsString().split("\\[")[0]);
            }
        }
        assertTrue(hung.toString(), hung.containsAll(Set.of("minecraft:vine", "minecraft:glow_lichen", "minecraft:ladder",
                "minecraft:weeping_vines", "minecraft:weeping_vines_plant", "minecraft:cave_vines_plant", "minecraft:pale_hanging_moss")));
        List<String> whole = blocks("wholeBlocks");
        assertTrue(whole.containsAll(List.of("minecraft:stone", "minecraft:glass", "minecraft:oak_log", "minecraft:glowstone")));
        List<String> open = List.of("minecraft:vine", "minecraft:oak_slab", "minecraft:oak_leaves", "minecraft:rail", "minecraft:powered_rail",
                "minecraft:detector_rail", "minecraft:activator_rail", "minecraft:azalea", "minecraft:flowering_azalea", "minecraft:bamboo");
        assertEquals(List.of(), open.stream().filter(whole::contains).toList());
    }

    @Test
    public void stairsAndSlabsCarryOnTheirWholeSides() {
        Map<String, JsonObject> groups = new HashMap<>();
        for (JsonElement element : StudioDataFixture.json("options.json").getAsJsonObject().getAsJsonArray("partlyWhole")) {
            JsonObject group = element.getAsJsonObject();
            group.getAsJsonArray("blocks").forEach(block -> groups.put(block.getAsString(), group));
        }
        JsonObject slab = groups.get("minecraft:oak_slab");
        assertEquals("{\"type\":\"bottom\"}", slab.get("usual").toString());
        assertEquals("[\"down\"]", slab.getAsJsonObject("sides").get("bottom").toString());
        assertEquals(BlockFace.values().length, slab.getAsJsonObject("sides").getAsJsonArray("double").size());
        JsonObject stairs = groups.get("minecraft:stone_stairs");
        assertEquals(Set.of("facing", "half", "shape"), stairs.getAsJsonObject("usual").keySet());
        assertEquals(40, stairs.getAsJsonObject("sides").size());
        assertTrue(Collections.disjoint(groups.keySet(), blocks("wholeBlocks")));
    }

    @Test
    public void whatNeedsAHoldIsNamed() {
        assertTrue(blocks("fastenedBlocks").containsAll(List.of("minecraft:vine", "minecraft:ladder", "minecraft:torch", "minecraft:lantern")));
        assertFalse(blocks("fastenedBlocks").contains("minecraft:sea_lantern"));
        assertTrue(blocks("clingingBlocks").contains("minecraft:vine"));
        assertFalse(blocks("clingingBlocks").contains("minecraft:ladder"));
        assertTrue(blocks("standingBlocks").contains("minecraft:lantern"));
        assertFalse(blocks("standingBlocks").contains("minecraft:vine"));
        assertTrue(blocks("postBlocks").containsAll(List.of("minecraft:oak_fence", "minecraft:iron_chain", "minecraft:cobblestone_wall")));
    }

    @Test
    public void whatFencesAndWallsJoinIsNamed() {
        assertTrue(blocks("joinRefusingBlocks").containsAll(List.of("minecraft:oak_leaves", "minecraft:melon", "minecraft:shulker_box")));
        assertTrue(blocks("wallPostBlocks").containsAll(List.of("minecraft:torch", "minecraft:oak_sign")));
        assertEquals(List.of("minecraft:honey_block"), blocks("wallSideBlocks"));
        assertEquals(List.of("minecraft:end_stone"), blocks("chorusSoilBlocks"));
        assertTrue(blocks("woodenFences").contains("minecraft:oak_fence"));
        assertFalse(blocks("woodenFences").contains("minecraft:nether_brick_fence"));
    }

    @Test
    public void blocksThatStandOrLieAreNamed() {
        List<String> along = blocks("axisBlocks");
        assertTrue(along.containsAll(List.of("minecraft:oak_log", "minecraft:stripped_oak_wood", "minecraft:hay_block", "minecraft:quartz_pillar", "minecraft:iron_chain")));
        List<String> others = List.of("minecraft:oak_planks", "minecraft:oak_stairs", "minecraft:barrel", "minecraft:nether_portal");
        assertEquals(List.of(), others.stream().filter(along::contains).toList());
    }

    private static List<String> blocks(String option) {
        return StudioDataFixture.json("options.json").getAsJsonObject().getAsJsonArray(option).asList().stream().map(JsonElement::getAsString).toList();
    }

    @Test
    public void joinedBlocksGetOthersBetweenThem() {
        int more = 0;
        for (JsonElement element : StudioDataFixture.json("golden/joined.json").getAsJsonArray()) {
            JsonArray parts = element.getAsJsonObject().getAsJsonObject("recipe").getAsJsonArray("parts");
            boolean single = parts.asList().stream().allMatch(part -> part.getAsJsonObject().has("blob"));
            if (single && element.getAsJsonObject().getAsJsonArray("blocks").size() > parts.size()) {
                more++;
            }
        }
        assertTrue(more + " with added blocks", more > 30);
        List<String> loose = blocks("looseBlocks");
        assertTrue(loose.toString(), loose.containsAll(List.of("minecraft:air", "minecraft:water", "minecraft:oak_leaves", "minecraft:vine",
                "minecraft:iron_chain", "minecraft:pointed_dripstone", "minecraft:short_grass")));
        assertFalse(loose.contains("minecraft:stone") || loose.contains("minecraft:oak_slab") || loose.contains("minecraft:lantern"));
    }

    @Test
    public void handsInEveryPoseShowAllTheirRoles() {
        Set<String> blocks = new HashSet<>();
        for (JsonElement element : StudioDataFixture.json("golden/hands.json").getAsJsonArray()) {
            JsonArray drawn = element.getAsJsonObject().getAsJsonArray("blocks");
            assertTrue(element.getAsJsonObject().get("recipe").toString(), drawn.size() > 30);
            drawn.forEach(block -> blocks.add(block.getAsJsonArray().get(3).getAsString().split("\\[")[0]));
        }
        assertEquals("every role is seen", 9, blocks.size());
        JsonArray poses = StudioDataFixture.json("options.json").getAsJsonObject().getAsJsonArray("handPoses");
        assertEquals(HandPose.values().length, poses.size());
        JsonObject creating = poses.get(HandPose.CREATING.ordinal()).getAsJsonObject();
        assertEquals("TIPS AWAKENING", creating.get("pair").getAsString() + " " + creating.get("partner").getAsString());
        assertEquals("a bend for each finger", 4, creating.getAsJsonObject("numbers").getAsJsonArray("bend").size());
        assertEquals(22, creating.getAsJsonObject("numbers").get("lean").getAsDouble(), 0);
    }

    @Test
    public void everyVisibleBlockHasAShape() {
        Set<String> shaped = StudioDataFixture.json("shapes.json").getAsJsonObject().keySet();
        JsonObject blocks = StudioDataFixture.json("registries.json").getAsJsonObject().getAsJsonObject("block");
        Set<String> invisible = Set.of("air", "cave_air", "void_air", "barrier", "light", "structure_void", "moving_piston");
        for (String name : blocks.keySet()) {
            String block = name.split(":")[1];
            assertEquals(block, !invisible.contains(block), shaped.contains("assets/minecraft/blockstates/" + block + ".json"));
        }
    }

    @Test
    public void tintsFollowTheStateTheyBelongTo() {
        JsonObject tints = StudioDataFixture.json("tints.json").getAsJsonObject();
        assertEquals("{\"0\":{\"\":9551193}}", tints.get("grass_block").toString());
        assertEquals("only the stems are tinted", Set.of("1"), tints.getAsJsonObject("pink_petals").keySet());
        assertEquals(Set.of("-1", "0", "1"), tints.getAsJsonObject("water").keySet());
        JsonObject dust = tints.getAsJsonObject("redstone_wire").getAsJsonObject("0");
        assertEquals(16, dust.size());
        assertTrue(dust.get("power=15").getAsInt() > dust.get("power=0").getAsInt());
        assertFalse(tints.has("stone"));
    }

    @Test
    public void comparedShapesLieWhereTheirStateSays() {
        Map<String, JsonArray> drawn = new HashMap<>();
        for (JsonElement element : StudioDataFixture.json("golden/shapes.json").getAsJsonArray()) {
            drawn.put(element.getAsJsonObject().get("block").getAsString(), element.getAsJsonObject().getAsJsonArray("faces"));
        }
        assertTrue("the torch leans on the block to its west", middle(drawn.get("minecraft:wall_torch[facing=east]"), 0) < 0.4D);
        assertTrue("the torch leans on the block to its east", middle(drawn.get("minecraft:wall_torch[facing=west]"), 0) > 0.6D);
        JsonArray chain = drawn.get("minecraft:iron_chain[axis=x,waterlogged=false]");
        assertEquals("the chain runs along x", 1D, reach(chain, 0), 1e-4D);
        assertTrue(reach(chain, 1) < 0.5D);
        assertEquals("only a wall without its post and its sides shows nothing",
                List.of("minecraft:cobblestone_wall[east=none,north=none,south=none,up=false,waterlogged=false,west=none]"),
                drawn.keySet().stream().filter(block -> drawn.get(block).isEmpty()).toList());
    }

    private static double middle(JsonArray faces, int axis) {
        return faces.asList().stream().map(JsonElement::getAsJsonArray)
                .mapToDouble(face -> face.get(axis).getAsDouble() + (face.get(3 + axis).getAsDouble() + face.get(6 + axis).getAsDouble()) / 2D)
                .average().orElseThrow();
    }

    private static double reach(JsonArray faces, int axis) {
        double[] ends = faces.asList().stream().map(JsonElement::getAsJsonArray)
                .flatMapToDouble(face -> DoubleStream.of(0D, face.get(3 + axis).getAsDouble(), face.get(6 + axis).getAsDouble(),
                        face.get(3 + axis).getAsDouble() + face.get(6 + axis).getAsDouble()).map(edge -> edge + face.get(axis).getAsDouble()))
                .toArray();
        return Arrays.stream(ends).max().orElseThrow() - Arrays.stream(ends).min().orElseThrow();
    }

    @Test
    public void doorCasesHoldEveryVerdictOnEverySide() {
        Set<String> verdicts = new HashSet<>();
        Set<String> joined = new HashSet<>();
        for (JsonElement element : StudioDataFixture.json("golden/doors.json").getAsJsonArray()) {
            JsonObject verdict = element.getAsJsonObject();
            String side = verdict.getAsJsonObject("door").get("side").getAsString();
            verdicts.add(side + " " + verdict.get("inside") + " " + verdict.get("overlaps"));
            joined.add(side + " " + verdict.get("joins"));
        }
        assertEquals(verdicts.toString(), 24, verdicts.size());
        assertEquals(joined.toString(), 12, joined.size());
    }

    @Test
    public void validationCasesHoldBothVerdictsForEveryCheck() {
        JsonArray cases = StudioDataFixture.json("golden/validation.json").getAsJsonArray();
        Set<String> names = new HashSet<>();
        Set<String> verdicts = new HashSet<>();
        for (JsonElement element : cases) {
            JsonObject verdict = element.getAsJsonObject();
            String name = verdict.get("name").getAsString();
            assertTrue(name, names.add(name));
            boolean valid = verdict.get("valid").getAsBoolean();
            assertEquals(name, valid, verdict.getAsJsonArray("errors").isEmpty());
            assertEquals(name, name.startsWith("valid "), valid);
            verdicts.add(verdict.get("check").getAsString() + " " + valid);
        }
        assertEquals(Set.of("height true", "height false", "hydrology true", "hydrology false"), verdicts);
    }

    @Test
    public void validationCasesKeepTheirNullAndCoverTheReachOfEveryChannel() {
        List<JsonObject> cases = StudioDataFixture.json("golden/validation.json").getAsJsonArray().asList().stream()
                .map(JsonElement::getAsJsonObject).toList();
        assertEquals("{\"dimensionHeight\":null}", named(cases, "height null").get("dimension").toString());
        assertEquals(1, named(cases, "height null").getAsJsonArray("errors").size());
        for (Map.Entry<String, String> expected : Map.of(
                "tier step above its limit", "tiers[0].stepHeight must stay within 1..2, got 3",
                "delta past its reach", "a delta channel and its banks must stay within 512 blocks",
                "climate dryness above one", "climate.dryness must be within 0..1, got 1.5",
                "climate transition below zero", "climate.transition must be within 0..1, got -0.5",
                "climate rainfall above one", "climate.dryRainfall must be within 0..1, got 1.5",
                "inlets past their reach", "an inlet must stay within 512 blocks",
                "wide inlets past their reach", "an inlet must stay within 512 blocks",
                "inlets below the world bottom", "puts the inlet floor below the world bottom").entrySet()) {
            String errors = named(cases, expected.getKey()).get("errors").toString();
            assertTrue(expected.getKey() + " " + errors, errors.contains(expected.getValue()));
        }
    }

    private static JsonObject named(List<JsonObject> cases, String name) {
        return cases.stream().filter(entry -> entry.get("name").getAsString().equals(name)).findFirst().orElseThrow();
    }

    @Test
    public void validationErrorsNameTheSettingAndNoLocalPath() {
        List<JsonElement> cases = StudioDataFixture.json("golden/validation.json").getAsJsonArray().asList();
        for (JsonElement element : cases) {
            for (JsonElement error : element.getAsJsonObject().getAsJsonArray("errors")) {
                assertFalse(error.getAsString(), error.getAsString().contains(System.getProperty("java.io.tmpdir")));
                assertTrue(error.getAsString(), error.getAsString().contains("Dimension 'golden'"));
            }
        }
    }

    private static double value(JsonArray cases, String expression) {
        return find(cases, expression).get("value").getAsDouble();
    }

    private static JsonObject find(JsonArray cases, String expression) {
        return cases.asList().stream().map(JsonElement::getAsJsonObject)
                .filter(entry -> entry.get("expression").getAsString().equals(expression)).findFirst().orElseThrow();
    }
}
