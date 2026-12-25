package art.arcane.volmlib.nativelib.minecraft26_2.land;

import art.arcane.volmlib.nativelib.terrain.land.LandLoss;
import art.arcane.volmlib.nativelib.terrain.land.LandPart;
import art.arcane.volmlib.nativelib.terrain.land.LandTerrain;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.junit.BeforeClass;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class LandEncoderTest {
    private static final LandGame GAME = new NativeLandGame();
    private static RegistryAccess.Frozen registries;
    private static RegistryOps<JsonElement> reading;
    private static RegistryOps<JsonElement> writing;
    private static LandEncoder encoder;

    @BeforeClass
    public static void load() {
        GameRegistries game = GameRegistries.load();
        registries = game.access();
        reading = RegistryOps.create(JsonOps.INSTANCE, game.reading());
        writing = RegistryOps.create(JsonOps.INSTANCE, registries);
        encoder = new LandEncoder(registries, GAME, type -> "testmod");
    }

    @Test
    public void element_everyLandFileOfVanilla_isWrittenAndReadsTheSameAgain() {
        int written = 0;
        for (RegistryDataLoader.RegistryData<?> data : GAME.registries()) {
            String registry = Registries.elementsDirPath(data.key());
            if (registry.startsWith("worldgen/") || registry.equals("dimension_type")) {
                for (String key : encoder.keys(registry)) {
                    LandPart part = encoder.element(registry, key);
                    assertEquals(registry + " " + key, List.of(), part.losses());
                    assertSameAgain(data.elementCodec(), JsonParser.parseString(part.json()), registry + " " + key);
                    written++;
                }
            }
        }
        assertTrue(written > 500);
        assertNull(encoder.element("worldgen/biome", "minecraft:nowhere"));
        assertNull(encoder.element("item", "minecraft:stone"));
    }

    private static <T> void assertSameAgain(Codec<T> codec, JsonElement json, String name) {
        T read = codec.parse(reading, json).getOrThrow();
        assertEquals(name, listed(json), listed(codec.encodeStart(writing, read).getOrThrow()));
    }

    /** The game writes a single carver without a list around it. */
    private static JsonElement listed(JsonElement json) {
        return JsonParser.parseString(json.toString().replaceAll("(\"carvers\":|\"air\":)(\"[^\"]*\")", "$1[$2]"));
    }

    @Test
    public void terrain_dimensionsOfVanilla_areCompleteAndReadAgain() {
        WorldPreset normal = registries.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).value();
        Map<ResourceKey<LevelStem>, LevelStem> dimensions = normal.createWorldDimensions().dimensions();
        assertEquals(3, dimensions.size());
        dimensions.forEach((id, stem) -> {
            LandTerrain terrain = encoder.terrain(stem.type(), stem.generator(), part -> part);
            assertEquals(List.of(), terrain.losses());
            assertNull(terrain.placement());
            JsonObject json = JsonParser.parseString(terrain.json()).getAsJsonObject();
            assertEquals(stem.generator().getBiomeSource().possibleBiomes(),
                    LevelStem.CODEC.parse(reading, json).getOrThrow().generator().getBiomeSource().possibleBiomes());
            JsonObject source = json.getAsJsonObject("generator").getAsJsonObject("biome_source");
            assertNull(source.get("preset"));
            assertEquals(!id.equals(LevelStem.END), source.has("biomes"));
        });
    }

    @Test
    public void writeOrRepair_ruleWithoutCodec_isReplacedAndNamed() throws ReflectiveOperationException {
        NoiseGeneratorSettings vanilla = registries.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        JsonObject whole = NoiseGeneratorSettings.DIRECT_CODEC.encodeStart(writing, vanilla).getOrThrow().getAsJsonObject();
        List<LandLoss> losses = new ArrayList<>();
        JsonElement json = encoder.writeOrRepair(NoiseGeneratorSettings.DIRECT_CODEC, withBrokenRule(vanilla), "settings", losses);
        assertNotNull(losses.toString(), json);
        assertEquals(losses.toString(), 1, losses.size());
        assertEquals("testmod", losses.get(0).owner());
        assertEquals(whole.get("noise_router"), json.getAsJsonObject().get("noise_router"));
        assertSameAgain(NoiseGeneratorSettings.DIRECT_CODEC, json, "repaired settings");
    }

    @Test
    public void loss_classOfTheGame_belongsToMinecraft() {
        assertEquals("minecraft", encoder.loss("part", registries, "why").owner());
        assertEquals("testmod", encoder.loss("part", this, "why").owner());
    }

    /** The field of the rule has another name and type in every other version, so it goes by what it holds. */
    private static NoiseGeneratorSettings withBrokenRule(NoiseGeneratorSettings settings) throws ReflectiveOperationException {
        RecordComponent[] components = NoiseGeneratorSettings.class.getRecordComponents();
        Class<?>[] types = new Class<?>[components.length];
        Object[] values = new Object[components.length];
        int broken = 0;
        for (int index = 0; index < components.length; index++) {
            types[index] = components[index].getType();
            values[index] = components[index].getAccessor().invoke(settings);
            Object part = values[index] instanceof Holder<?> holder ? holder.value() : values[index];
            if (GAME.partEncoder(part) != null) {
                Object rule = ruleOfAMod(part.getClass().getInterfaces()[0]);
                values[index] = values[index] instanceof Holder<?> ? Holder.direct(rule) : rule;
                broken++;
            }
        }
        assertEquals(1, broken);
        Constructor<NoiseGeneratorSettings> constructor = NoiseGeneratorSettings.class.getDeclaredConstructor(types);
        constructor.setAccessible(true);
        return constructor.newInstance(values);
    }

    private static Object ruleOfAMod(Class<?> type) {
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (rule, method, arguments) -> switch (method.getName()) {
            case "hashCode" -> System.identityHashCode(rule);
            case "equals" -> rule == arguments[0];
            case "toString" -> "rule of a mod";
            default -> throw new UnsupportedOperationException("no codec");
        });
    }
}
