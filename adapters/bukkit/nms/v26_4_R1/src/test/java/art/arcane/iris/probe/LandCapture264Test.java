package art.arcane.iris.probe;

import art.arcane.iris.studio.editor.LandArchives;
import art.arcane.iris.studio.land.LandCapture;
import art.arcane.volmlib.nativelib.terrain.land.LandLoss;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import net.minecraft.world.level.levelgen.material.condition.BiomeCondition;
import net.minecraft.world.level.levelgen.material.rule.BlockRule;
import net.minecraft.world.level.levelgen.material.rule.ConditionRule;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.RuleEvaluator;
import net.minecraft.world.level.levelgen.material.rule.SequenceRule;
import org.junit.ClassRule;
import org.junit.Test;
import org.mockito.Mockito;
import terrablender.api.Region;
import terrablender.worldgen.IExtendedParameterList;

import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** What is captured from the game's memory gives the same land when the game loads it as a datapack. */
public final class LandCapture264Test {
    @ClassRule
    public static final PaperRegistryIsolation registryIsolation = new PaperRegistryIsolation();

    private static final long[] SEEDS = {0L, 1337L, -7_046_029_254_386_353_131L};
    private static final int[][] CHUNKS = {{0, 0}, {-41, 17}, {260, -333}};
    private static final String OVERWORLD = HeadlessLand.VANILLA.get(0);
    /** Not land: what villages and the ancient city place, and the biome of the flat world without ground. */
    private static final String KEPT = "void_start_platform|bamboo_in_structure|birch(_checked)?[.]|cherry(_checked)?[.]|orange_poplar|red_poplar"
            + "|yellow_poplar|patch_berry_bush|patch_cactus|patch_taiga_grass|pile_hay|pile_ice|pile_melon|pile_pumpkin|pile_snow"
            + "|sculk_patch_ancient_city";
    /** Hides the game's own files, so that nothing the capture forgot can come from there. */
    private static final String FILTER = "{\"block\":[{\"namespace\":\"minecraft\",\"path\":"
            + "\"^(tags/)?worldgen/(world_preset|flat_level_generator_preset)/.*\"},{\"namespace\":\"minecraft\",\"path\":"
            + "\"^worldgen/(noise_settings|density_function|noise|material_rule|material_condition|block_state_provider|carver)/.*\"},"
            + "{\"namespace\":\"minecraft\",\"path\":\"^worldgen/biome/(?!the_void).*\"},{\"namespace\":\"minecraft\",\"path\":"
            + "\"^worldgen/(placed_)?feature/(?!(" + KEPT + ")).*\"}]}";

    private static void assertSameLand(HeadlessLand expected, HeadlessLand actual, List<String> dimensions) {
        for (String dimension : dimensions) {
            for (long seed : SEEDS) {
                for (int[] at : CHUNKS) {
                    HeadlessLand.Chunk wanted = expected.chunk(dimension, seed, at[0], at[1]);
                    HeadlessLand.Chunk given = actual.chunk(dimension, seed, at[0], at[1]);
                    String where = dimension + " seed " + seed + " chunk " + at[0] + ", " + at[1];
                    assertEquals(where, wanted.biomes(), given.biomes());
                    for (int index = 0; index < wanted.blocks().size(); index++) {
                        assertEquals(where + " block " + index, wanted.blocks().get(index), given.blocks().get(index));
                    }
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> void replace(Holder<T> entry, T value) throws ReflectiveOperationException {
        Method bind = Holder.Reference.class.getDeclaredMethod("bindValue", Object.class);
        bind.setAccessible(true);
        bind.invoke(entry, value);
    }

    private static NoiseGeneratorSettings with(NoiseGeneratorSettings settings, MaterialRule rule) {
        return new NoiseGeneratorSettings(settings.noiseSettings(), settings.defaultFluid(), settings.noiseRouter(), Holder.direct(rule),
                settings.spawnTarget(), settings.seaLevel(), settings.disableMobGeneration(), settings.aquifers(),
                settings.useLegacyRandomSource(), settings.debugFunctions());
    }

    /** Puts a rule in front of the ones of the overworld, as mods do. */
    private static void before(HeadlessLand game, MaterialRule rule) throws ReflectiveOperationException {
        Holder.Reference<NoiseGeneratorSettings> settings = game.registries().lookupOrThrow(Registries.NOISE_SETTINGS)
                .getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        MaterialRule vanilla = new MaterialRule.HolderHolder(settings.value().materialRule());
        replace(settings, with(settings.value(), new SequenceRule(List.of(rule, vanilla))));
    }

    private static MaterialRule diamondIn(HolderSet<Biome> biomes) {
        return new ConditionRule(new BiomeCondition(biomes), new BlockRule(Blocks.DIAMOND_BLOCK.defaultBlockState()));
    }

    /** The biomes at the places that the tests compare. */
    private static HolderSet<Biome> visited(HeadlessLand game) {
        return HolderSet.direct(Stream.of(CHUNKS).flatMap(at -> game.chunk(OVERWORLD, SEEDS[1], at[0], at[1]).biomes().stream())
                .distinct().map(game::gameBiome).toList());
    }

    private static Map<String, Long> kinds(LandCapture capture) {
        return capture.files().keySet().stream().map(path -> path.replaceFirst("^data/[^/]+/((worldgen|tags)/)?([^/]+)/.*", "$1$3"))
                .collect(Collectors.groupingBy(Function.identity(), TreeMap::new, Collectors.counting()));
    }

    @Test
    public void capture_vanilla_loadsWithoutTheGamesFilesAndGivesTheSameBlocks() throws IOException {
        SortedMap<String, JsonElement> files = new TreeMap<>();
        try (HeadlessLand game = HeadlessLand.vanilla()) {
            for (String dimension : HeadlessLand.VANILLA) {
                LandCapture capture = game.capture(dimension);
                assertEquals(List.of(), capture.missing());
                files.putAll(capture.files());
                System.out.println("26.4.1 " + dimension + ": " + capture.files().size() + " files, "
                        + LandArchives.of(capture.files()).length + " bytes " + kinds(capture));
            }
            files.get("pack.mcmeta").getAsJsonObject().add("filter", JsonParser.parseString(FILTER));
            try (HeadlessLand reloaded = HeadlessLand.datapack(files)) {
                assertSameLand(game, reloaded, HeadlessLand.VANILLA);
                for (String dimension : HeadlessLand.VANILLA) {
                    SortedMap<String, JsonElement> again = new TreeMap<>(reloaded.capture(dimension).files());
                    again.remove("pack.mcmeta");
                    again.forEach((path, json) -> assertEquals(path, files.get(path), json));
                }
            }
        }
    }

    @Test
    public void capture_rulesChangedInMemory_givesTheChangedBlocks() throws Exception {
        try (HeadlessLand game = HeadlessLand.vanilla(); HeadlessLand vanilla = HeadlessLand.vanilla()) {
            before(game, diamondIn(visited(game)));
            LandCapture capture = game.capture(OVERWORLD);
            assertEquals(List.of(), capture.missing());
            try (HeadlessLand reloaded = HeadlessLand.datapack(capture.files())) {
                assertSameLand(game, reloaded, List.of(OVERWORLD));
            }
            boolean changed = Stream.of(CHUNKS).anyMatch(at -> !vanilla.chunk(OVERWORLD, 1337L, at[0], at[1]).blocks()
                    .equals(game.chunk(OVERWORLD, 1337L, at[0], at[1]).blocks()));
            assertTrue("The rule has to change something", changed);
        }
    }

    @Test
    public void capture_settingsInNoRegistry_areWrittenIntoTheDimension() throws Exception {
        try (HeadlessLand game = HeadlessLand.vanilla()) {
            NoiseBasedChunkGenerator generator = (NoiseBasedChunkGenerator) game.generator(OVERWORLD);
            NoiseGeneratorSettings settings = generator.generatorSettings().value();
            MaterialRule rule = new SequenceRule(List.of(diamondIn(visited(game)), new MaterialRule.HolderHolder(settings.materialRule())));
            game.generator(OVERWORLD, new NoiseBasedChunkGenerator(generator.getBiomeSource(), Holder.direct(with(settings, rule))));
            LandCapture capture = game.capture(OVERWORLD);
            assertEquals(List.of(), capture.missing());
            assertTrue(capture.files().get("data/minecraft/dimension/overworld.json").getAsJsonObject()
                    .getAsJsonObject("generator").get("settings").isJsonObject());
            try (HeadlessLand reloaded = HeadlessLand.datapack(capture.files())) {
                assertSameLand(game, reloaded, List.of(OVERWORLD));
            }
        }
    }

    @Test
    public void capture_ruleWithoutCodec_isNamedAndTheRestStays() throws Exception {
        try (HeadlessLand game = HeadlessLand.vanilla(); HeadlessLand vanilla = HeadlessLand.vanilla()) {
            before(game, new SequenceRule(List.of(new CodeRule())));
            LandCapture capture = game.capture(OVERWORLD);
            assertEquals(capture.missing().toString(), 1, capture.missing().size());
            LandLoss loss = capture.missing().get(0);
            assertEquals("worldgen/noise_settings/minecraft:overworld", loss.part());
            assertEquals(CodeRule.class.getName(), loss.type());
            assertEquals("testmod", loss.owner());
            try (HeadlessLand reloaded = HeadlessLand.datapack(capture.files())) {
                assertSameLand(vanilla, reloaded, List.of(OVERWORLD));
            }
        }
    }

    @Test
    public void capture_terraBlenderRegions_haveAFileOfTheirOwn() throws Exception {
        try (HeadlessLand game = HeadlessLand.vanilla()) {
            Climate.ParameterPoint point = Climate.parameters(0.5F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F);
            Region land = new Region("mod:land", 7, List.of(Pair.of(point, game.gameBiome("minecraft:cherry_grove").unwrapKey().orElseThrow())));
            RegionList list = new RegionList(List.of(Pair.of(point, game.gameBiome("minecraft:plains"))), land);
            NoiseBasedChunkGenerator generator = (NoiseBasedChunkGenerator) game.generator(OVERWORLD);
            game.generator(OVERWORLD, new NoiseBasedChunkGenerator(MultiNoiseBiomeSource.createFromList(list), generator.generatorSettings()));
            LandCapture capture = game.capture(OVERWORLD);
            assertEquals(List.of(), capture.missing());
            assertEquals(List.of("minecraft:cherry_grove", "minecraft:plains"), List.copyOf(capture.biomes()));
            JsonObject regions = capture.files().get("data/minecraft/iris/biome_placement/overworld.json").getAsJsonObject()
                    .getAsJsonObject("regions");
            assertEquals(3, regions.get("size").getAsInt());
            assertEquals(JsonParser.parseString("{\"name\":\"minecraft:overworld\",\"weight\":10}"), regions.getAsJsonArray("list").get(0));
            JsonObject second = regions.getAsJsonArray("list").get(1).getAsJsonObject();
            assertEquals("mod:land", second.get("name").getAsString());
            assertEquals(7, second.get("weight").getAsInt());
            JsonObject placed = second.getAsJsonArray("biomes").get(0).getAsJsonObject();
            assertEquals("minecraft:cherry_grove", placed.get("biome").getAsString());
            assertEquals(Climate.ParameterPoint.CODEC.parse(JsonOps.INSTANCE, placed.get("parameters")).getOrThrow(), point);
            assertTrue(capture.files().containsKey("data/minecraft/worldgen/biome/cherry_grove.json"));
        }
    }

    @Test
    public void capture_biomeSourceOfAMod_writesTheListInsideAndNamesTheRest() throws Exception {
        try (HeadlessLand game = HeadlessLand.vanilla()) {
            NoiseBasedChunkGenerator generator = (NoiseBasedChunkGenerator) game.generator(OVERWORLD);
            CodeBiomes biomes = new CodeBiomes(generator.getBiomeSource(), game.gameBiome("minecraft:warped_forest"));
            game.generator(OVERWORLD, new NoiseBasedChunkGenerator(biomes, generator.generatorSettings()));
            LandCapture capture = game.capture(OVERWORLD);
            assertEquals(2, capture.missing().size());
            assertTrue(capture.missing().stream().allMatch(loss -> loss.type().equals(CodeBiomes.class.getName())));
            assertTrue(capture.missing().get(1).reason().endsWith("minecraft:warped_forest"));
            JsonObject source = capture.files().get("data/minecraft/dimension/overworld.json").getAsJsonObject()
                    .getAsJsonObject("generator").getAsJsonObject("biome_source");
            assertEquals("minecraft:multi_noise", source.get("type").getAsString());
            assertTrue(source.getAsJsonArray("biomes").size() > 1000);
        }
    }

    @Test
    public void capture_generatorWithoutCodec_keepsItsBiomes() throws Exception {
        try (HeadlessLand game = HeadlessLand.vanilla()) {
            NoiseBasedChunkGenerator generator = (NoiseBasedChunkGenerator) game.generator(OVERWORLD);
            game.generator(OVERWORLD, Mockito.mock(ChunkGenerator.class, call ->
                    call.getMethod().getName().equals("getBiomeSource") ? generator.getBiomeSource() : null));
            LandCapture capture = game.capture(OVERWORLD);
            assertEquals(List.of("generator"), capture.missing().stream().map(LandLoss::part).toList());
            assertNull(capture.files().get("data/minecraft/dimension/overworld.json"));
            assertTrue(capture.files().containsKey("data/minecraft/worldgen/biome/plains.json"));
        }
    }

    /** A rule that exists only as code: it never matches. */
    private static final class CodeRule implements MaterialRule {
        @Override
        public RuleEvaluator compile(MaterialRuleContext context) {
            return (x, y, z) -> null;
        }

        @Override
        public MapCodec<? extends MaterialRule> codec() {
            throw new UnsupportedOperationException("Only code");
        }
    }

    private static final class CodeBiomes extends BiomeSource {
        private final BiomeSource wrapped;
        private final Holder<Biome> added;

        private CodeBiomes(BiomeSource wrapped, Holder<Biome> added) {
            this.wrapped = wrapped;
            this.added = added;
        }

        @Override
        protected MapCodec<? extends BiomeSource> codec() {
            return MapCodec.unit(this);
        }

        @Override
        protected Stream<Holder<Biome>> collectPossibleBiomes() {
            return Stream.concat(wrapped.possibleBiomes().stream(), Stream.of(added));
        }

        @Override
        public NoiseBiomeResolver createResolver(Climate.Sampler sampler) {
            return wrapped.createResolver(sampler);
        }
    }

    private static final class RegionList extends Climate.ParameterList<Holder<Biome>> implements IExtendedParameterList<Holder<Biome>> {
        private final List<Region> regions = new ArrayList<>();

        private RegionList(List<Pair<Climate.ParameterPoint, Holder<Biome>>> values, Region added) {
            super(values);
            regions.add(new Region("minecraft:overworld", 10, List.of()));
            regions.add(added);
        }

        @Override
        public boolean isInitialized() {
            return true;
        }

        @Override
        public int getTreeCount() {
            return regions.size();
        }

        @Override
        public Region getRegion(int uniqueness) {
            return regions.get(uniqueness);
        }
    }
}
