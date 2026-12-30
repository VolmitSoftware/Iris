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

import art.arcane.iris.BuildConstants;
import art.arcane.iris.generation.hydrology.query.HydrologyFeatureType;
import art.arcane.iris.generation.mantle.ComponentFlag;
import art.arcane.iris.generation.mantle.MantleHydrologyComponent;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.procedural.built.BuildRole;
import art.arcane.iris.generation.procedural.part.ProceduralPart;
import art.arcane.iris.generation.procedural.part.ProceduralValue;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.structure.layout.IrisSiteLayout;
import art.arcane.iris.studio.map.components.TileType;
import art.arcane.volmlib.util.interpolation.InterpolationMethod;
import art.arcane.volmlib.util.math.RNG;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public final class StudioOptionsTest {
    private final JsonObject options = StudioDataFixture.json("options.json").getAsJsonObject();

    @Test
    public void everyNoiseStyleHasATileADescriptionAndAFamily() {
        assertEquals(names(NoiseStyle.values()), texts("noiseStyles", "id"));
        for (JsonElement style : options.getAsJsonArray("noiseStyles")) {
            String id = style.getAsJsonObject().get("id").getAsString();
            assertFalse(id, style.getAsJsonObject().get("description").getAsString().isBlank());
            assertFalse(id, style.getAsJsonObject().get("family").getAsString().isBlank());
            assertEquals(id, 160 * 160, StudioDataFixture.entries().get("noise/" + id).length);
        }
        long tiles = StudioDataFixture.entries().keySet().stream().filter(name -> name.startsWith("noise/")).count();
        assertEquals(NoiseStyle.values().length, tiles);
    }

    @Test
    public void tilesShowTheStyleOverTheSameBlocks() {
        JsonObject golden = StudioDataFixture.json("golden/noise.json").getAsJsonObject();
        assertEquals("the first seed and point", "[1337][0.0,0.0]",
                "[" + golden.getAsJsonArray("seeds").get(0) + "]" + golden.getAsJsonArray("points").get(0));
        JsonObject values = golden.getAsJsonObject("values");
        for (NoiseStyle style : NoiseStyle.values()) {
            byte[] tile = StudioDataFixture.entries().get("noise/" + style.name());
            assertEquals(style.name(), grey(values.getAsJsonArray(style.name()).get(0).getAsJsonArray().get(0).getAsDouble()), tile[80 * 160 + 80]);
            Set<Byte> shades = new HashSet<>();
            for (byte shade : tile) {
                shades.add(shade);
            }
            assertEquals(style.name(), style == NoiseStyle.FLAT, shades.size() == 1);
        }
        double corner = NoiseStyle.SIMPLEX.create(new RNG(1337L)).noise(64D, -192D);
        assertEquals("512 blocks across, one row per Z", grey(corner), StudioDataFixture.entries().get("noise/SIMPLEX")[20 * 160 + 100]);
    }

    private static byte grey(double sample) {
        return (byte) Math.round(Math.clamp(sample, 0D, 1D) * 255D);
    }

    @Test
    public void everySchemaEnumIsListedWithTheSameValues() {
        JsonObject definitions = StudioDataFixture.json("schemas.json").getAsJsonObject().getAsJsonObject("definitions");
        JsonObject enums = options.getAsJsonObject("enums");
        int compared = 0;
        for (String key : definitions.keySet()) {
            if (key.startsWith("oneof-enum-art-") || key.startsWith("enum-art-")) {
                String simple = key.substring(key.lastIndexOf('-') + 1);
                List<String> matches = enums.keySet().stream().filter(name -> name.toLowerCase(Locale.ROOT).equals(simple)).toList();
                assertEquals(key, 1, matches.size());
                List<String> described = new ArrayList<>();
                JsonObject definition = definitions.getAsJsonObject(key);
                for (JsonElement value : definition.getAsJsonArray(definition.has("oneOf") ? "oneOf" : "enum")) {
                    described.add(value.isJsonObject() ? value.getAsJsonObject().get("const").getAsString() : value.getAsString());
                }
                assertEquals(key, described, texts(enums.getAsJsonArray(matches.getFirst()), "id"));
                compared++;
            }
        }
        assertEquals(enums.size(), compared);
    }

    @Test
    public void everyEnumValueHasADescription() {
        JsonObject enums = options.getAsJsonObject("enums");
        List<String> missing = new ArrayList<>();
        for (String type : enums.keySet()) {
            for (JsonElement value : enums.getAsJsonArray(type)) {
                JsonElement description = value.getAsJsonObject().get("description");
                if (description == null || description.getAsString().isBlank()) {
                    missing.add(type + "." + value.getAsJsonObject().get("id").getAsString());
                }
            }
        }
        assertEquals(List.of(), missing);
    }

    @Test
    public void interpolatorsAndCurvesCarryWhatIrisDeclares() {
        assertEquals(names(InterpolationMethod.values()), texts("interpolators", "id"));
        assertTrue(texts("interpolators", "description").stream().noneMatch(String::isBlank));
        List<String> shapes = Arrays.stream(ProceduralValue.CurveShape.values()).map(ProceduralValue.CurveShape::key).toList();
        assertEquals(shapes, texts("curveShapes", "id"));
        JsonObject sigmoid = options.getAsJsonArray("curveShapes").get(shapes.indexOf("sigmoid")).getAsJsonObject();
        assertEquals("[{\"name\":\"steepness\",\"default\":10.0},{\"name\":\"mid\",\"default\":0.5}]", sigmoid.get("parameters").toString());
    }

    @Test
    public void everyShapeOfAPartNamesTheRolesItPaintsWith() {
        assertEquals(ProceduralPart.shapeNames(), texts("partShapes", "id"));
        Map<String, String> built = new LinkedHashMap<>();
        Map<String, String> copies = new LinkedHashMap<>();
        for (JsonElement entry : options.getAsJsonArray("partShapes")) {
            JsonObject shape = entry.getAsJsonObject();
            if (!shape.get("copy").isJsonNull()) {
                copies.put(shape.get("id").getAsString(), shape.get("copy").getAsString());
            }
            assertEquals(shape.toString(), shape.get("built").getAsBoolean(), !shape.getAsJsonArray("roles").isEmpty());
            if (shape.get("built").getAsBoolean()) {
                built.put(shape.get("id").getAsString(), shape.getAsJsonArray("roles").toString());
            }
        }
        List<String> every = Arrays.stream(BuildRole.values()).map(BuildRole::key).toList();
        assertEquals(List.of("box", "wall", "roof", "steps", "building", "blocks", "drawing"), List.copyOf(built.keySet()));
        assertEquals("[\"floor\"]", built.get("box"));
        assertEquals("[\"trim\",\"window\"]", built.get("wall"));
        assertEquals("[\"fence\"]", built.get("steps"));
        assertEquals("[\"furniture\"]", built.get("blocks"));
        assertEquals("[\"furniture\"]", built.get("drawing"));
        assertEquals(new Gson().toJson(every), built.get("building"));
        assertEquals(Map.of("branches", "required", "cluster", "required", "colony", "optional", "hand", "optional"), copies);
    }

    @Test
    public void everyBuildingRoleNamesWhatStandsInForIt() {
        assertEquals(Arrays.stream(BuildRole.values()).map(BuildRole::key).toList(), texts("buildRoles", "id"));
        for (JsonElement entry : options.getAsJsonArray("buildRoles")) {
            JsonObject role = entry.getAsJsonObject();
            BuildRole source = BuildRole.of(role.get("id").getAsString());
            assertEquals(source.protectsAccess(), role.get("protectsAccess").getAsBoolean());
            assertEquals(source.next() == null ? null : source.next().key(), role.get("next").isJsonNull() ? null : role.get("next").getAsString());
            assertEquals(source.block(), role.get("block").isJsonNull() ? null : role.get("block").getAsString());
        }
    }

    @Test
    public void everyLayoutNamesTheRolesItPaintsItself() {
        Map<String, String> painted = new LinkedHashMap<>();
        for (JsonElement entry : options.getAsJsonArray("layoutRoles")) {
            painted.put(entry.getAsJsonObject().get("setting").getAsString(), entry.getAsJsonObject().get("roles").toString());
        }
        String wall = "[\"\",\"-trim\",\"-floor\"]";
        String roofs = "[\"gable\",\"trim\",\"frame\",\"roof\",\"spot\",\"gill\",\"finial\",\"light\"]";
        assertEquals(Map.of("town.wall.role", wall, "compound.wall.role", wall, "compound.ward.wall.role", wall,
                "town.wall.towers.roofs", roofs, "compound.wall.towers.roofs", roofs, "compound.ward.wall.towers.roofs", roofs, "assembly", "[\"wall\"]", "dungeon",
                "[\"wall\",\"floor\",\"ceiling\",\"trim\",\"pillar\",\"steps\",\"door\",\"frame\",\"light\",\"rubble\",\"path\",\"maze\",\"rock\",\"boards\",\"fence\"]"), painted);
    }

    @Test
    public void componentFlagsAreFoundAndSorted() {
        List<String> flags = strings("componentFlags");
        assertTrue(flags.contains(MantleHydrologyComponent.class.getAnnotation(ComponentFlag.class).value().toString()));
        assertTrue(flags.size() >= 5);
        assertEquals(new ArrayList<>(new TreeSet<>(flags)), flags);
    }

    @Test
    public void mapFactsCoverEveryTypeWithItsColour() {
        assertEquals(names(TileType.values()), texts("mapTileTypes", "id"));
        assertEquals(HydrologyFeatureType.keys(), texts("hydrologyFeatures", "id"));
        assertTrue(texts("hydrologyFeatures", "color").stream().allMatch(color -> color.matches("#[0-9a-f]{6}")));
        assertEquals("#60a6d6", texts("hydrologyFeatures", "color").getFirst());
        JsonObject terrain = options.getAsJsonArray("noisePalettes").get(0).getAsJsonObject();
        assertEquals("TERRAIN", terrain.get("id").getAsString());
        assertEquals("[\"#071a2f\",\"#155e75\",\"#2a9d8f\",\"#e9c46a\",\"#f4f1de\"]", terrain.get("stops").toString());
        assertEquals("{\"id\":\"UP_POSITIVE_Y\",\"x\":0,\"y\":1,\"z\":0}", options.getAsJsonArray("directions").get(0).toString());
    }

    @Test
    public void expressionFunctionsNameTheirArguments() {
        JsonArray functions = options.getAsJsonArray("expressionFunctions");
        assertTrue(functions.toString(), functions.toString().contains("{\"name\":\"sin\",\"arguments\":1}"));
        assertTrue(functions.toString(), functions.toString().contains("{\"name\":\"sigmoid\",\"arguments\":2}"));
        assertTrue(functions.toString(), functions.toString().contains("{\"name\":\"if\",\"arguments\":3}"));
        assertEquals(List.of("euler", "pi"), texts("expressionConstants", "name"));
    }

    @Test
    public void exportChoicesAndResourceTypesComeFromIris() {
        assertEquals(BuildConstants.MINECRAFT_VERSION, strings("exportTargets").getLast());
        assertEquals(List.of("preset", "dimension", "overworld"), strings("exportModes"));
        assertEquals("overworld", options.get("exportMode").getAsString());
        assertEquals("iris_export", options.get("exportNamespace").getAsString());
        String types = options.get("resourceTypes").toString();
        assertTrue(types, types.contains("{\"folder\":\"biomes\",\"extension\":\"json\",\"class\":\"IrisBiome\"}"));
        assertTrue(types, types.contains("{\"folder\":\"objects\",\"extension\":\"iob\",\"class\":\"IrisObject\"}"));
        assertTrue(types, types.contains("{\"folder\":\"images\",\"extension\":\"png\",\"class\":\"IrisImage\"}"));
    }

    @Test
    public void landReplacesSettingsThatARegionHas() throws NoSuchFieldException {
        List<String> replaced = strings("replacedByLand");
        assertTrue(replaced.toString(), replaced.containsAll(List.of("landBiomes", "seaBiomes", "hydrologyPolicy")));
        for (String setting : replaced) {
            assertNotNull(IrisRegion.class.getDeclaredField(setting));
        }
    }

    @Test
    public void landLeavesOutSettingsThatADimensionHas() throws NoSuchFieldException {
        List<String> refused = strings("refusedBesideLand");
        assertEquals(List.of("terrainTransform", "dimensionStack", "upperDimension"), refused);
        for (String setting : refused) {
            assertNotNull(IrisDimension.class.getDeclaredField(setting));
        }
    }

    @Test
    public void nothingIsLaidOnLandThatASiteKeeps() throws NoSuchFieldException {
        List<String> laid = strings("laidOnLand");
        assertEquals(List.of("path", "steps", "floor", "retaining", "fence"), laid);
        for (String setting : laid) {
            assertNotNull(IrisSiteLayout.class.getDeclaredField(setting));
        }
    }

    private static List<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }

    private List<String> strings(String name) {
        return options.getAsJsonArray(name).asList().stream().map(JsonElement::getAsString).toList();
    }

    private List<String> texts(String name, String field) {
        return texts(options.getAsJsonArray(name), field);
    }

    private static List<String> texts(JsonArray rows, String field) {
        return rows.asList().stream().map(row -> row.getAsJsonObject().get(field).getAsString()).toList();
    }
}
