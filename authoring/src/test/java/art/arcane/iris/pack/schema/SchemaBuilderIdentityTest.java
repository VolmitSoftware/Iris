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

import art.arcane.iris.generation.cave.IrisCave;
import art.arcane.iris.generation.procedural.part.ProceduralObject;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.pack.loading.IrisRegistrant;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.subterrain.IrisSubterrainFeature;
import art.arcane.iris.generation.subterrain.IrisSubterrainFamily;
import art.arcane.iris.generation.subterrain.IrisSubterrainFluid;
import art.arcane.iris.world.entity.IrisEntity;
import art.arcane.iris.generation.noise.IrisExpression;
import art.arcane.iris.generation.noise.IrisGenerator;
import art.arcane.iris.generation.hydrology.config.IrisHydrology;
import art.arcane.iris.generation.image.IrisImageMap;
import art.arcane.iris.world.loot.IrisLootTable;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.structure.layout.IrisObjectDoors;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.IrisStructurePlacement;
import art.arcane.iris.structure.nativegen.IrisVanillaStructureAdjustment;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.LogLevel;
import art.arcane.volmlib.nativelib.terrain.NativeBiome;
import art.arcane.iris.spi.PlatformBiomeWriter;
import art.arcane.volmlib.nativelib.terrain.NativeBlockProperty;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.nativelib.entity.NativeEntityType;
import art.arcane.volmlib.nativelib.item.NativeItem;
import art.arcane.volmlib.nativelib.terrain.NativeNumericRange;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.iris.spi.PlatformScheduler;
import art.arcane.iris.spi.PlatformStructureHooks;
import art.arcane.volmlib.nativelib.terrain.NativeWorld;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.json.JSONArray;
import art.arcane.volmlib.util.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;
import com.google.gson.Gson;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class SchemaBuilderIdentityTest {
    @ClassRule
    public static final PlatformLeakGuard PLATFORM_GUARD = PlatformLeakGuard.clean();

    private static final String EXPECTED_SCHEMA_DIGEST = "f7036089f1b433f4a2652dec31d9d40bb68dddf3cabb803ba8d6877e122691c4";

    private static final List<Class<?>> SCHEMA_ROOTS = List.of(
            IrisDimension.class,
            IrisRegion.class,
            IrisBiome.class,
            IrisGenerator.class,
            IrisHydrology.class,
            IrisObjectPlacement.class,
            IrisCave.class,
            ProceduralObject.class,
            IrisStructure.class,
            IrisObjectDoors.class,
            IrisStructurePlacement.class,
            IrisVanillaStructureAdjustment.class,
            IrisEntity.class,
            IrisLootTable.class,
            IrisBlockData.class,
            IrisImageMap.class,
            IrisExpression.class);

    private IrisPlatform previous;

    @Before
    public void bindFakePlatform() {
        previous = IrisPlatforms.isBound() ? IrisPlatforms.get() : null;
        if (previous != null) {
            IrisPlatforms.unbind();
        }
        IrisPlatforms.bind(new FakePlatform());
    }

    @After
    public void restorePlatform() {
        IrisPlatforms.unbind();
        if (previous != null) {
            IrisPlatforms.bind(previous);
        }
    }

    @Test
    public void studioSchemaOutputIsByteIdentical() {
        StringBuilder canonical = new StringBuilder();
        for (Class<?> root : SCHEMA_ROOTS) {
            canonical.append(root.getSimpleName()).append('\n');
            canonical.append(canonicalize(new SchemaBuilder(root, schemaData()).construct()));
            canonical.append('\n');
        }
        assertEquals(EXPECTED_SCHEMA_DIGEST, digest(canonical.toString()));
    }

    @Test
    public void proceduralObjectsOfferAnOrderedListOfMaskedModifiers() {
        JSONObject schema = new SchemaBuilder(ProceduralObject.class, schemaData()).construct();
        JSONObject warps = schema.getJSONObject("properties").getJSONObject("warps");
        assertEquals("array", warps.getString("type"));
        String reference = warps.getJSONObject("items").getString("$ref");
        JSONObject properties = schema.getJSONObject("definitions")
                .getJSONObject(reference.substring("#/definitions/".length())).getJSONObject("properties");
        for (String field : List.of("enabled", "noise", "x", "y", "z", "fade", "mode", "mask", "when", "amount", "span", "pivotX", "pivotY", "pivotZ", "salt")) {
            assertTrue(field, properties.has(field));
        }
        String mask = properties.getJSONObject("mask").getString("$ref");
        JSONObject selection = schema.getJSONObject("definitions")
                .getJSONObject(mask.substring("#/definitions/".length())).getJSONObject("properties");
        for (String field : List.of("on", "region", "bottom", "top", "threshold", "stencil", "overhead", "invert")) {
            assertTrue(field, selection.has(field));
        }
    }

    @Test
    public void dimensionParsesAndSerializesNestedSubterrainFeatures() {
        Gson gson = new Gson();
        IrisDimension dimension = gson.fromJson("""
                {"subterrainFeatures":[{"id":"flooded-vault","family":"CENOTE",
                "biome":"pack/cavern","fluid":"LAVA","worldYRange":{"min":-40,"max":24},
                "spacing":384,"probability":0.75,"radius":28,"fluidDepth":6,"shapeWarp":0.94,"allowedRegions":["hot"]}]}
                """, IrisDimension.class);
        assertEquals(1, dimension.getSubterrainFeatures().size());
        IrisSubterrainFeature feature = dimension.getSubterrainFeatures().get(0);
        assertEquals("flooded-vault", feature.getId());
        assertEquals(IrisSubterrainFamily.CENOTE, feature.getFamily());
        assertEquals("pack/cavern", feature.getBiome());
        assertEquals(IrisSubterrainFluid.LAVA, feature.getFluid());
        assertEquals(-40D, feature.getWorldYRange().getMin(), 0D);
        assertEquals(24D, feature.getWorldYRange().getMax(), 0D);
        assertEquals(384, feature.getSpacing());
        assertEquals(0.75D, feature.getProbability(), 0D);
        assertEquals(28, feature.getRadius());
        assertEquals(6, feature.getFluidDepth());
        assertEquals(0.94D, feature.getShapeWarp(), 0D);
        assertEquals(List.of("hot"), feature.getAllowedRegions());
        IrisDimension restored = gson.fromJson(gson.toJson(dimension), IrisDimension.class);
        assertEquals(feature, restored.getSubterrainFeatures().get(0));
        assertTrue(new IrisDimension().getSubterrainFeatures().isEmpty());
    }

    @Test
    public void selectionSchemasOfferKeysAndBoundedWeights() {
        for (Class<?> type : List.of(IrisDimension.class, IrisRegion.class, IrisBiome.class)) {
            JSONObject schema = new SchemaBuilder(type, schemaData()).construct();
            String field = type == IrisDimension.class ? "regions" : type == IrisRegion.class ? "landBiomes" : "children";
            JSONArray alternatives = schema.getJSONObject("properties").getJSONObject(field)
                    .getJSONObject("items").getJSONArray("anyOf");
            assertEquals("string", alternatives.getJSONObject(0).getString("type"));
            String reference = alternatives.getJSONObject(1).getString("$ref");
            JSONObject entry = schema.getJSONObject("definitions").getJSONObject(reference.substring("#/definitions/".length()));
            JSONObject properties = entry.getJSONObject("properties");
            assertTrue(properties.has(type == IrisDimension.class ? "region" : "biome"));
            assertEquals(1, properties.getJSONObject("weight").getInt("minimum"));
            assertEquals(1000, properties.getJSONObject("weight").getInt("maximum"));
        }
        JSONObject placement = new SchemaBuilder(IrisObjectPlacement.class, schemaData()).construct().getJSONArray("anyOf").getJSONObject(0).getJSONObject("properties");
        assertTrue(placement.has("chanceStyle"));
        assertEquals(128, placement.getJSONObject("separation").getInt("maximum"));
    }

    @Test
    public void dimensionSchemaExposesNestedSubterrainFeatureConfiguration() {
        JSONObject schema = new SchemaBuilder(IrisDimension.class, schemaData()).construct();
        JSONObject features = schema.getJSONObject("properties").getJSONObject("subterrainFeatures");
        assertEquals("array", features.getString("type"));
        assertEquals(1, features.getInt("minItems"));
        String reference = features.getJSONObject("items").getString("$ref");
        JSONObject featureSchema = schema.getJSONObject("definitions")
                .getJSONObject(reference.substring("#/definitions/".length()));
        JSONArray alternatives = featureSchema.getJSONArray("anyOf");
        assertEquals(2, alternatives.length());
        assertEquals("object", alternatives.getJSONObject(0).getString("type"));
        assertEquals("string", alternatives.getJSONObject(1).getString("type"));
        assertEquals("#/definitions/enum-snippet-subterrain-feature",
                alternatives.getJSONObject(1).getString("$ref"));
        JSONObject properties = alternatives.getJSONObject(0).getJSONObject("properties");
        assertTrue(properties.has("id"));
        assertTrue(properties.has("family"));
        assertTrue(properties.has("biome"));
        assertTrue(properties.has("fluid"));
        assertTrue(properties.has("worldYRange"));
        assertEquals("array", properties.getJSONObject("allowedRegions").getString("type"));
        assertEquals(32, properties.getJSONObject("spacing").getInt("minimum"));
        assertEquals(8192, properties.getJSONObject("spacing").getInt("maximum"));
        assertEquals(0D, properties.getJSONObject("probability").getDouble("minimum"), 0D);
        assertEquals(1D, properties.getJSONObject("probability").getDouble("maximum"), 0D);
        assertEquals(32, properties.getJSONObject("fluidDepth").getInt("maximum"));
        assertEquals(0D, properties.getJSONObject("shapeWarp").getDouble("minimum"), 0D);
        assertEquals(1D, properties.getJSONObject("shapeWarp").getDouble("maximum"), 0D);
    }

    private static String digest(String value) {
        MessageDigest sha256;
        try {
            sha256 = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        byte[] hash = sha256.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            hex.append(Character.forDigit((b >> 4) & 0xF, 16));
            hex.append(Character.forDigit(b & 0xF, 16));
        }
        return hex.toString();
    }

    private static String canonicalize(Object value) {
        StringBuilder out = new StringBuilder();
        appendCanonical(out, value);
        return out.toString();
    }

    private static void appendCanonical(StringBuilder out, Object value) {
        if (value instanceof JSONObject object) {
            out.append('{');
            boolean first = true;
            for (String key : new TreeSet<>(object.keySet())) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                out.append('"').append(key).append("\":");
                appendCanonical(out, object.get(key));
            }
            out.append('}');
            return;
        }
        if (value instanceof JSONArray array) {
            out.append('[');
            for (int index = 0; index < array.length(); index++) {
                if (index > 0) {
                    out.append(',');
                }
                appendCanonical(out, array.get(index));
            }
            out.append(']');
            return;
        }
        out.append('<').append(value == null ? "null" : value.getClass().getSimpleName()).append(':');
        out.append(String.valueOf(value)).append('>');
    }

    private static IrisData schemaData() {
        IrisData data = mock(IrisData.class);
        ResourceLoader<IrisStructure> structureLoader = mock(ResourceLoader.class);
        ResourceLoader<IrisExpression> expressionLoader = mock(ResourceLoader.class);
        ResourceLoader<IrisBlockData> blockLoader = mock(ResourceLoader.class);
        KMap<Class<? extends IrisRegistrant>, ResourceLoader<? extends IrisRegistrant>> loaders = new KMap<>();
        loaders.put(IrisExpression.class, expressionLoader);
        when(data.getStructureLoader()).thenReturn(structureLoader);
        when(data.getBlockLoader()).thenReturn(blockLoader);
        when(data.getLoaders()).thenReturn(loaders);
        when(data.getPossibleSnippets(anyString())).thenReturn(new KList<String>().qadd("alpha").qadd("beta"));
        when(structureLoader.getPossibleKeys()).thenReturn(new String[]{"pack/tower", "pack/keep"});
        when(blockLoader.getPossibleKeys()).thenReturn(new String[]{"pack/mossy_stone"});
        when(expressionLoader.getPossibleKeys()).thenReturn(new String[]{"pack/height"});
        when(expressionLoader.getFolderName()).thenReturn("expressions");
        when(expressionLoader.getResourceTypeName()).thenReturn("Expression");
        return data;
    }

    private static final class FakeRegistries implements PlatformRegistries {
        private static final List<NativeBlockProperty> STONE_PROPERTIES = List.of(
                new NativeBlockProperty("waterlogged", "boolean", Boolean.FALSE, List.of(Boolean.TRUE, Boolean.FALSE), null),
                new NativeBlockProperty("level", "integer", 0, List.of(0, 1, 2),
                        new NativeNumericRange(0D, 2D, false, false)));
        private static final List<NativeBlockProperty> LOG_PROPERTIES = List.of(
                new NativeBlockProperty("axis", "string", "y", List.of("x", "y", "z"), null));

        @Override
        public NativeBlockState decodeBlockState(String key) {
            return blockOrNull(key);
        }

        @Override
        public NativeBlockState block(String key) {
            return null;
        }

        @Override
        public NativeBlockState blockOrNull(String key) {
            return null;
        }

        @Override
        public NativeBlockState blockOrNull(String key, boolean warn) {
            return null;
        }

        @Override
        public NativeBlockState air() {
            return null;
        }

        @Override
        public NativeBlockState deepSlateOre(NativeBlockState block, NativeBlockState ore) {
            return null;
        }

        @Override
        public NativeBiome biome(String key) {
            return null;
        }

        @Override
        public NativeItem item(String key) {
            return null;
        }

        @Override
        public NativeEntityType entity(String key) {
            return null;
        }

        @Override
        public List<String> blockKeys() {
            return List.of("minecraft:stone", "minecraft:oak_log");
        }

        @Override
        public List<String> biomeKeys() {
            return List.of("minecraft:plains", "minecraft:desert", "cool_mod:sky_meadow");
        }

        @Override
        public List<String> specialEntityKeys() {
            return List.of("mythicmobs:skeleton_king");
        }

        @Override
        public List<String> structureKeys() {
            return List.of("minecraft:monument", "minecraft:stronghold", "cool_mod:sky_temple");
        }

        @Override
        public List<String> itemKeys() {
            return List.of("minecraft:stone", "minecraft:diamond_sword", "cool_mod:ruby");
        }

        @Override
        public List<String> entityKeys() {
            return List.of("minecraft:zombie", "cool_mod:grizzly_bear");
        }

        @Override
        public List<String> blockTypeKeys() {
            return List.of("minecraft:stone", "minecraft:oak_log");
        }

        @Override
        public List<String> enchantmentKeys() {
            return List.of("minecraft:sharpness", "cool_mod:vorpal");
        }

        @Override
        public List<String> potionEffectKeys() {
            return List.of("minecraft:speed", "minecraft:slow_falling", "sniffer_mod:mega_boost");
        }

        @Override
        public List<String> lootTableKeys() {
            return List.of("minecraft:chests/simple_dungeon", "cool_mod:chests/sky_temple");
        }

        @Override
        public List<String> placedFeatureKeys() {
            return List.of();
        }

        @Override
        public List<String> dimensionTypeKeys() {
            return List.of();
        }

        @Override
        public List<String> biomeTagKeys() {
            return List.of();
        }

        @Override
        public List<String> blockTagKeys() {
            return List.of();
        }

        @Override
        public List<String> attributeKeys() {
            return List.of();
        }

        @Override
        public List<String> particleKeys() {
            return List.of();
        }

        @Override
        public List<String> soundKeys() {
            return List.of();
        }

        @Override
        public Map<String, List<NativeBlockProperty>> blockStateProperties() {
            Map<String, List<NativeBlockProperty>> properties = new LinkedHashMap<>();
            properties.put("minecraft:stone", STONE_PROPERTIES);
            properties.put("minecraft:andesite", STONE_PROPERTIES);
            properties.put("minecraft:oak_log", LOG_PROPERTIES);
            return properties;
        }
    }

    private static final class FakePlatform implements IrisPlatform {
        private final PlatformRegistries registries = new FakeRegistries();

        @Override
        public String platformName() {
            return "fake";
        }

        @Override
        public String minecraftVersion() {
            return "0.0.0";
        }

        @Override
        public PlatformRegistries registries() {
            return registries;
        }

        @Override
        public PlatformScheduler scheduler() {
            return null;
        }

        @Override
        public PlatformStructureHooks structureHooks() {
            return null;
        }

        @Override
        public PlatformBiomeWriter biomeWriter() {
            return null;
        }

        @Override
        public File dataFolder() {
            return new File(".");
        }

        @Override
        public File dataFile(String... path) {
            return new File(".");
        }

        @Override
        public File pluginJar() {
            return new File(".");
        }

        @Override
        public String irisVersion() {
            return "0.0.0";
        }

        @Override
        public void callEvent(Object event) {
        }

        @Override
        public void dispatchConsoleCommand(String command) {
        }

        @Override
        public boolean spawnEntity(NativeWorld world, String entityKey, double x, double y, double z) {
            return false;
        }

        @Override
        public void log(LogLevel level, String message) {
        }

        @Override
        public void msg(String message) {
        }

        @Override
        public void reportError(Throwable error) {
        }
    }
}
