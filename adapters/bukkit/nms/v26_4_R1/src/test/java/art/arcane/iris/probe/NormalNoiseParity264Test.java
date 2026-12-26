package art.arcane.iris.probe;

import art.arcane.iris.generation.datapack.noise.NoiseParameters;
import art.arcane.iris.generation.datapack.noise.NormalNoise;
import art.arcane.iris.generation.datapack.pack.Json;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.Noise;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** The noises that packs name, against those of the running game. */
public final class NormalNoiseParity264Test {
    @ClassRule
    public static final PaperRegistryIsolation registryIsolation = new PaperRegistryIsolation();

    private static final int POINTS = 4096;
    private static final List<Long> WORLD_SEEDS = List.of(0L, 8_675_309L, -4_611_686_018_427_387_904L);
    private static final List<Entry> NOISES = List.of(
            new Entry("iris_test:single", "{\"base_octave\": -7, \"normalize\": false}"),
            new Entry("iris_test:four", """
                    {"base_octave": -9, "octave_count": 4, "amplitude_modifiers": [1, 1, 0.5, 0.25], "base_amplitude": 1.0, "normalize": false}"""),
            new Entry("iris_test:sparse", """
                    {"base_octave": -10, "octave_count": 6, "amplitude_modifiers": [1.5, 0, 1, 0, 0, 0], "normalize": false}"""),
            new Entry("iris_test:starts_late", """
                    {"base_octave": -6, "octave_count": 4, "amplitude_modifiers": [0, 0, 1, 2], "normalize": false}"""),
            new Entry("iris_test:positive", "{\"base_octave\": 2, \"octave_count\": 2, \"amplitude_modifiers\": [1, 0.5], \"normalize\": false}"),
            new Entry("iris_test:normalized", """
                    {"base_octave": -10, "octave_count": 6, "amplitude_modifiers": [1.5, 0, 1, 0, 0, 0], "base_amplitude": 1.2453007926713473}"""),
            new Entry("iris_test:legacy", """
                    {"base_octave": -9, "octave_count": 3, "amplitude_modifiers": [1, 0, 1], "normalize": "legacy"}"""),
            new Entry("iris_test:defaults", "{\"base_octave\": -5}"),
            new Entry("iris_test:quiet", "{\"base_octave\": -6, \"octave_count\": 2, \"normalize\": false, \"base_amplitude\": 0.5}"));

    private static HeadlessNativeRegistries registries;

    @BeforeClass
    public static void loadNoiseDefinitions() throws IOException {
        Map<String, String> definitions = new LinkedHashMap<>();
        for (Entry entry : NOISES) {
            definitions.put(resourcePath(entry.id()), entry.json());
        }
        registries = HeadlessNativeRegistries.load(definitions);
    }

    @AfterClass
    public static void closeRegistries() throws IOException {
        if (registries != null) {
            registries.close();
        }
    }

    @Test
    public void valuesAreEqual() {
        for (long seed : WORLD_SEEDS) {
            RandomState state = randomState(seed);
            for (Entry entry : NOISES) {
                Noise expected = state.getOrCreateNoise(key(entry.id()));
                NormalNoise actual = NormalNoise.forWorld(entry.id(), entry.parameters(), seed);
                SplittableRandom random = new SplittableRandom(seed ^ entry.id().hashCode());
                float peak = 0F;
                for (int i = 0; i < POINTS; i++) {
                    double range = random.nextInt(4) == 0 ? 30_000_000D : 100_000D;
                    double x = random.nextDouble(-range, range);
                    double y = random.nextDouble(-2_048D, 2_048D);
                    double z = random.nextDouble(-range, range);
                    float value = expected.get(x, y, z);
                    assertEquals(entry.id() + " of seed " + seed, value, actual.get(x, y, z), 0F);
                    peak = Math.max(peak, Math.abs(value));
                }
                assertTrue(entry.id() + " of seed " + seed + " is flat", peak > 0.05F);
            }
        }
    }

    private static RandomState randomState(long seed) {
        HolderGetter<net.minecraft.world.level.levelgen.synth.NormalNoise> noises = registries.registries().lookupOrThrow(Registries.NOISE);
        NoiseGeneratorSettings settings = registries.registries().lookupOrThrow(Registries.NOISE_SETTINGS)
                .getOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
        return RandomState.createForTesting(noises, seed, settings);
    }

    private static ResourceKey<net.minecraft.world.level.levelgen.synth.NormalNoise> key(String id) {
        return ResourceKey.create(Registries.NOISE, Identifier.parse(id));
    }

    private static String resourcePath(String id) {
        Identifier identifier = Identifier.parse(id);
        return "data/" + identifier.getNamespace() + "/worldgen/noise/" + identifier.getPath() + ".json";
    }

    private record Entry(String id, String json) {
        private NoiseParameters parameters() {
            return NoiseParameters.read(Json.parse(json));
        }
    }
}
