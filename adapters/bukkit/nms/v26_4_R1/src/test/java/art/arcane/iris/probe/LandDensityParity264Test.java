package art.arcane.iris.probe;

import art.arcane.iris.generation.datapack.density.DensityCompiler;
import art.arcane.iris.generation.datapack.density.DensityEvaluator;
import art.arcane.iris.generation.datapack.height.Heights;
import art.arcane.iris.generation.datapack.noise.Volume;
import art.arcane.iris.generation.datapack.noise.WorldNoise;
import art.arcane.iris.generation.datapack.pack.Json;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Every density function of vanilla and one of each type that vanilla leaves out, bit for bit against the game. */
public final class LandDensityParity264Test {
    @ClassRule
    public static final PaperRegistryIsolation registryIsolation = new PaperRegistryIsolation();

    private static final String FOLDER = "data/land_test/worldgen/density_function/";
    private static final long[] SEEDS = {0L, 8_675_309L, -4_611_686_018_427_387_904L};
    private static final int VALUES = 60;

    private static LandGame game;

    @BeforeClass
    public static void open() throws IOException {
        Map<String, String> pack = new LinkedHashMap<>();
        LandDensityPack.functions().forEach((name, json) -> pack.put(FOLDER + name + ".json", json));
        game = LandGame.of(pack);
    }

    @AfterClass
    public static void close() throws IOException {
        if (game != null) {
            game.close();
        }
    }

    @Test
    public void vanillaRoutersAreEqual() {
        compareSettings("overworld");
        compareSettings("large_biomes");
        compareSettings("amplified");
        compareSettings("nether");
        compareSettings("end");
        compareSettings("caves");
        compareSettings("floating_islands");
    }

    private static void compareSettings(String name) {
        NoiseGeneratorSettings settings = game.settings(name);
        NoiseRouter router = settings.noiseRouter();
        Json json = game.files().get("worldgen/noise_settings", "minecraft:" + name).json().get("noise_router");
        Map<Json, DensityFunction> functions = new LinkedHashMap<>();
        functions.put(json.get("temperature"), router.temperature());
        functions.put(json.get("vegetation"), router.vegetation());
        functions.put(json.get("continents"), router.continents());
        functions.put(json.get("erosion"), router.erosion());
        functions.put(json.get("depth"), router.depth());
        functions.put(json.get("ridges"), router.ridges());
        functions.put(json.get("chunk_surface_level"), router.chunkSurfaceLevel());
        functions.put(json.get("final_density"), router.finalDensity());
        compare(name, settings, functions);
    }

    @Test
    public void functionsByNameAreEqual() {
        Map<Json, DensityFunction> functions = new LinkedHashMap<>();
        for (Holder.Reference<DensityFunction> holder : game.registries().lookupOrThrow(Registries.DENSITY_FUNCTION).listElements().toList()) {
            functions.put(Json.of(holder.key().identifier().toString()), new DensityFunctions.HolderHolder(holder));
        }
        assertTrue(functions.size() > LandDensityPack.functions().size() + 30);
        compare("functions", game.settings("overworld"), functions);
        compare("functions of the nether", game.settings("nether"), functions);
    }

    private static void compare(String name, NoiseGeneratorSettings settings, Map<Json, DensityFunction> functions) {
        NoiseSettings area = settings.noiseSettings();
        Heights heights = new Heights(area.minY(), area.height(), settings.seaLevel());
        List<String> report = new ArrayList<>();
        for (long seed : SEEDS) {
            RandomState state = RandomState.createForTesting(game.registries().lookupOrThrow(Registries.NOISE), seed, settings);
            DensityCompiler compiler = new DensityCompiler(game.files(), new WorldNoise(game.files(), seed, settings.useLegacyRandomSource()), heights);
            List<Compared> compared = new ArrayList<>();
            functions.forEach((json, function) -> compared.add(new Compared(json.toString(), compiler.compile(compiler.parse(json)),
                    state.getSampler(function))));
            for (boolean caching : new boolean[]{true, false}) {
                DensityEvaluator evaluator = new DensityEvaluator(compiler.finish(), caching);
                SamplerContext context = caching ? SamplerContext.builder().enableCaches().build() : SamplerContext.EMPTY_UNCACHED;
                SplittableRandom random = new SplittableRandom(seed);
                for (int range : new int[]{40, 1_800_000}) {
                    int chunkX = random.nextInt(-range, range);
                    int chunkZ = random.nextInt(-range, range);
                    evaluator.clear();
                    for (Compared function : compared) {
                        int wrong = function.different(evaluator, context, heights, chunkX << 4, chunkZ << 4, random);
                        if (wrong > 0) {
                            report.add(name + " seed " + seed + " caching " + caching + ": " + wrong + " of " + function.name());
                        }
                    }
                    context = caching ? SamplerContext.builder().enableCaches().build() : SamplerContext.EMPTY_UNCACHED;
                }
            }
        }
        assertEquals(List.of(), report);
    }

    private record Compared(String name, int step, DensitySampler sampler) {
        int different(DensityEvaluator evaluator, SamplerContext context, Heights heights, int x, int z, SplittableRandom random) {
            int wrong = volume(evaluator, context, new DensityVolume(16, heights.height(), 16, x, heights.minY(), z))
                    + volume(evaluator, context, new DensityVolume(4, heights.height() / 4, 4, x, heights.minY(), z, 4, 4, 4))
                    + volume(evaluator, context, new DensityVolume(1, heights.height(), 1, x + 5, heights.minY(), z + 11))
                    + volume(evaluator, context, new DensityVolume(4, 1, 4, x, 0, z, 4, 1, 4))
                    + volume(evaluator, context, new DensityVolume(3, 7, 5, x + 3, 9, z - 3, 3, 5, 7));
            for (int i = 0; i < VALUES; i++) {
                int blockX = x + random.nextInt(-20, 40);
                int blockY = random.nextInt(heights.minY() - 8, heights.maxY() + 8);
                int blockZ = z + random.nextInt(-20, 40);
                if (Float.compare(evaluator.value(step, blockX, blockY, blockZ), sampler.sampleValue(context, blockX, blockY, blockZ)) != 0) {
                    wrong++;
                }
            }
            return wrong;
        }

        private int volume(DensityEvaluator evaluator, SamplerContext context, DensityVolume volume) {
            float[] values = new float[volume.size()];
            evaluator.fill(step, values, new Volume(volume.sizeX(), volume.sizeY(), volume.sizeZ(), volume.minBlockX(), volume.minBlockY(),
                    volume.minBlockZ(), volume.stepBlockX(), volume.stepBlockY(), volume.stepBlockZ()));
            DensityBuffer expected = DensityBuffer.createUnpooled(volume.size());
            sampler.sampleVolume(context, expected, volume);
            int wrong = 0;
            for (int i = 0; i < values.length; i++) {
                if (Float.compare(values[i], expected.get(i)) != 0) {
                    wrong++;
                }
            }
            return wrong;
        }
    }
}
