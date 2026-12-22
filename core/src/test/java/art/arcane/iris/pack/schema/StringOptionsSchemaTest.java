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

package art.arcane.iris.pack.schema;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.schema.annotation.ArrayType;
import art.arcane.iris.pack.schema.annotation.ColorValue;
import art.arcane.iris.pack.schema.annotation.FreeText;
import art.arcane.iris.pack.schema.annotation.LocalReference;
import art.arcane.iris.pack.schema.annotation.MapKeys;
import art.arcane.iris.pack.schema.annotation.ProviderKey;
import art.arcane.iris.pack.schema.annotation.RegistryKey;
import art.arcane.iris.pack.schema.annotation.RegistryListBlockFilter;
import art.arcane.iris.pack.schema.annotation.RegistryListBlockType;
import art.arcane.iris.pack.schema.annotation.RegistryListItemType;
import art.arcane.iris.pack.schema.annotation.RegistryListResource;
import art.arcane.iris.pack.schema.annotation.RegistryListSpecialEntity;
import art.arcane.iris.pack.schema.annotation.RegistryListVanillaStructure;
import art.arcane.iris.pack.schema.annotation.Snippet;
import art.arcane.iris.pack.schema.annotation.StringOptions;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StringOptionsSchemaTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    @Rule
    public final EmptySchemaPack pack = new EmptySchemaPack();

    private JSONObject schema;
    private JSONObject properties;

    @Before
    public void buildSchema() {
        schema = new SchemaBuilder(Model.class, pack.data()).construct();
        properties = schema.getJSONObject("properties");
    }

    @Test
    public void closedValuesAreAnEnumAndOptions() {
        assertEquals("[\"ADD\",\"REMOVE\"]", property("closed").getJSONArray("enum").toString());
        assertOptions("{open:false,sources:[{kind:values,values:[ADD,REMOVE]}]}", property("closed"));

        JSONObject items = property("closedList").getJSONObject("items");
        assertEquals("string", items.getString("type"));
        assertEquals("[\"ADD\",\"REMOVE\"]", items.getJSONArray("enum").toString());
        assertOptions("{open:false,sources:[{kind:values,values:[ADD,REMOVE]}]}", items);
    }

    @Test
    public void openValuesOnlySuggest() {
        assertFalse(property("suggested").has("enum"));
        assertOptions("{open:true,sources:[{kind:values,values:[stream,river]}]}", property("suggested"));
    }

    @Test
    public void registrySourcesAreWrittenWhenTheRegistryIsEmpty() {
        assertOptions("{open:true,sources:[{kind:registry,key:item,prefixes:false,namespaces:false,shortNames:true,tags:false}]}",
                property("item"));
        assertOptions("{open:true,sources:[{kind:registry,key:'worldgen/structure',prefixes:true,namespaces:true,shortNames:false,tags:false}]}",
                property("structures").getJSONObject("items"));
        assertOptions("{open:true,sources:[{kind:registry,key:'worldgen/biome',prefixes:false,namespaces:true,shortNames:false,tags:true}]}",
                property("registryBiomes").getJSONObject("items"));
    }

    @Test
    public void blockSourcesUseTheBlockKind() {
        assertOptions("{open:true,sources:[{kind:block}]}", property("block"));
        assertOptions("{open:true,sources:[{kind:block}]}", property("plainBlock"));
        assertOptions("{open:true,sources:[{kind:block},{kind:registry,key:block,prefixes:false,namespaces:false,shortNames:true,tags:true}]}",
                property("ground").getJSONObject("items"));
    }

    @Test
    public void oneFieldMayCombineResourcesWithOtherSources() {
        assertOptions("{open:false,sources:[{kind:resource,type:biomes}]}", property("biome"));
        assertOptions("{open:false,sources:[{kind:resource,type:biomes},{kind:local,path:'dimensions/carving[].id'}]}",
                property("carving"));
        JSONObject items = property("anyBiome").getJSONObject("items");
        assertOptions("{open:true,sources:[{kind:resource,type:biomes},{kind:registry,key:'worldgen/biome',"
                + "prefixes:false,namespaces:false,shortNames:true,tags:false}]}", items);
        assertFalse("a combined source has no single editor list", items.has("$ref"));
    }

    @Test
    public void otherKindsNameTheirSource() {
        assertOptions("{open:false,sources:[{kind:color}]}", property("color"));
        assertOptions("{open:true,sources:[{kind:provider,key:terrain-transform}]}", property("provider"));
        assertOptions("{open:true,sources:[{kind:provider,key:special-entity}]}", property("specialEntity"));
        assertOptions("{open:false,sources:[{kind:noise}]}", property("noise"));
        assertOptions("{open:false,sources:[{kind:values,values:[LEFT,RIGHT]}]}", property("side"));
        assertOptions("{open:false,sources:[{kind:values,values:[LEFT,RIGHT]}]}", property("sides").getJSONObject("items"));
        assertTrue(property("name").getBoolean("x-free-text"));
        assertFalse(property("name").has("x-options"));
    }

    @Test
    public void mapsDescribeKeysAndValuesSeparately() {
        JSONObject colors = property("colors");
        assertEquals("object", colors.getString("type"));
        assertJson("{open:false,sources:[{kind:color}]}", colors.getJSONObject("x-key-options"));
        assertEquals("string", colors.getJSONObject("additionalProperties").getString("type"));
        assertOptions("{open:true,sources:[{kind:resource,type:biomes},{kind:resource,type:regions},{kind:block}]}",
                colors.getJSONObject("additionalProperties"));

        JSONObject settings = property("settings");
        assertTrue(settings.getBoolean("x-free-text"));
        assertTrue(settings.getJSONObject("additionalProperties").getBoolean("x-free-text"));
        assertFalse(settings.getJSONObject("additionalProperties").has("type"));
    }

    @Test
    public void snippetReferencesNameTheirFolder() {
        JSONObject reference = property("part").getJSONArray("anyOf").getJSONObject(1);
        assertEquals("string", reference.getString("type"));
        assertOptions("{open:false,sources:[{kind:resource,type:'snippet/test-part'}]}", reference);
        assertEquals("A part.", property("part").getString("x-doc"));
    }

    @Test
    public void numberListsNameTheirItemType() {
        assertEquals("number", property("weights").getJSONObject("items").getString("type"));
        assertEquals("integer", property("counts").getJSONObject("items").getString("type"));
    }

    private JSONObject property(String name) {
        return properties.getJSONObject(name);
    }

    private static void assertOptions(String expected, JSONObject node) {
        assertFalse(node.has("x-free-text"));
        assertJson(expected, node.getJSONObject("x-options"));
    }

    private static void assertJson(String expected, JSONObject actual) {
        assertEquals(new JSONObject(expected).toString(), actual.toString());
    }

    public enum Side {
        LEFT,
        RIGHT
    }

    @Snippet("test-part")
    @Description("Part model.")
    public static class Part {
        @Description("Size.")
        private int size = 1;
    }

    @Description("String options model.")
    public static class Model {
        @StringOptions({"ADD", "REMOVE"})
        @Description("Closed.")
        private String closed = "ADD";

        @ArrayType(type = String.class)
        @StringOptions({"ADD", "REMOVE"})
        @Description("Closed list.")
        private KList<String> closedList = new KList<>();

        @StringOptions(value = {"stream", "river"}, open = true)
        @Description("Suggested.")
        private String suggested = "";

        @RegistryListItemType
        @Description("Item.")
        private String item = "";

        @ArrayType(type = String.class)
        @RegistryListVanillaStructure(prefixes = true)
        @Description("Structures.")
        private KList<String> structures = new KList<>();

        @ArrayType(type = String.class)
        @RegistryKey(value = "worldgen/biome", namespaces = true, tags = true, shortNames = false)
        @Description("Registry biomes.")
        private KList<String> registryBiomes = new KList<>();

        @RegistryListBlockType
        @Description("Block.")
        private String block = "";

        @RegistryKey("block")
        @Description("Plain block.")
        private String plainBlock = "";

        @ArrayType(type = String.class)
        @RegistryListBlockFilter
        @Description("Ground.")
        private KList<String> ground = new KList<>();

        @RegistryListResource(IrisBiome.class)
        @Description("Biome.")
        private String biome = "";

        @RegistryListResource(IrisBiome.class)
        @LocalReference("dimensions/carving[].id")
        @Description("Carving.")
        private String carving = "";

        @ArrayType(type = String.class)
        @RegistryListResource(IrisBiome.class)
        @RegistryKey("worldgen/biome")
        @Description("Any biome.")
        private KList<String> anyBiome = new KList<>();

        @ColorValue
        @Description("Color.")
        private String color = "";

        @ProviderKey("terrain-transform")
        @Description("Provider.")
        private String provider = "";

        @RegistryListSpecialEntity
        @Description("Special entity.")
        private String specialEntity = "";

        @Description("Noise.")
        private NoiseStyle noise = NoiseStyle.FLAT;

        @Description("Side.")
        private Side side = Side.LEFT;

        @ArrayType(type = Side.class)
        @Description("Sides.")
        private KList<Side> sides = new KList<>();

        @FreeText
        @Description("Name.")
        private String name = "";

        @MapKeys(MapKeys.Kind.COLOR)
        @RegistryListResource({IrisBiome.class, IrisRegion.class})
        @RegistryKey("block")
        @Description("Colors.")
        private KMap<String, String> colors = new KMap<>();

        @MapKeys(MapKeys.Kind.FREE_TEXT)
        @FreeText
        @Description("Settings.")
        private KMap<String, Object> settings = new KMap<>();

        @Description("A part.")
        private Part part = new Part();

        @ArrayType(type = Double.class)
        @Description("Weights.")
        private KList<Double> weights = new KList<>();

        @ArrayType(type = Integer.class)
        @Description("Counts.")
        private KList<Integer> counts = new KList<>();
    }
}
