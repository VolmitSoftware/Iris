package art.arcane.iris.generation.decoration;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.PackRuntime;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.block.VectorMap;
import art.arcane.iris.structure.object.IrisObject;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.util.documentation.Description;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.generation.block.B;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import com.google.gson.Gson;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

public class IrisDepositTuningTest {
    @Test
    public void everyDepositEnumAndValueHasSchemaDescription() throws ReflectiveOperationException {
        for (Field modelField : IrisDepositGenerator.class.getDeclaredFields()) {
            Class<?> enumType = modelField.getType();
            if (!enumType.isEnum()) {
                continue;
            }

            Description typeDescription = enumType.getAnnotation(Description.class);
            assertNotNull(enumType.getSimpleName(), typeDescription);
            assertFalse(typeDescription.value().isBlank());

            Object[] constants = enumType.getEnumConstants();
            for (Object constant : constants) {
                String constantName = ((Enum<?>) constant).name();
                Description constantDescription = enumType.getField(constantName).getAnnotation(Description.class);
                assertNotNull(enumType.getSimpleName() + "." + constantName, constantDescription);
                assertFalse(constantDescription.value().isBlank());
            }
        }
    }

    @Test
    public void depositSizesScaleAndRemainWithinSchemaLimit() {
        assertEquals(8, IrisDepositGenerator.scaledDepositSize(4, 2D));
        assertEquals(16, IrisDepositGenerator.scaledDepositSize(8, 2D));
        assertEquals(0, IrisDepositGenerator.scaledDepositSize(0, 2D));
        assertEquals(8192, IrisDepositGenerator.scaledDepositSize(8192, 2D));
    }

    @Test
    public void biomeOreTuningDefaultsPreserveExistingGeneration() {
        IrisBiome biome = new IrisBiome();

        assertEquals(1D, biome.getOreDepositFrequencyMultiplier(), 0D);
        assertEquals(1D, biome.getOreDepositSizeMultiplier(), 0D);
        assertNull(biome.getSurfaceOreReplaceableBlocks());
    }

    @Test
    public void surfaceHostFilterDefaultsToUnrestricted() {
        IrisDepositGenerator generator = new IrisDepositGenerator();

        assertTrue(generator.getSurfaceReplaceableBlocks().isEmpty());
        assertTrue(generator.canReplaceSurface(mock(NativeBlockState.class), null));
    }

    @Test
    public void surfaceHostFilterAllowsOnlyConfiguredMaterials() {
        IrisDepositGenerator generator = new IrisDepositGenerator();
        generator.setSurfaceReplaceableBlocks(new KList<String>().qadd("minecraft:stone"));
        NativeBlockState stone = mock(NativeBlockState.class);
        NativeBlockState dirt = mock(NativeBlockState.class);
        when(stone.key()).thenReturn("minecraft:stone");
        when(dirt.key()).thenReturn("minecraft:dirt");

        try (MockedStatic<B> blocks = mockStatic(B.class)) {
            blocks.when(() -> B.getStateOrNull("minecraft:stone", false)).thenReturn(stone);
            blocks.when(() -> B.getStateOrNull("minecraft:dirt", false)).thenReturn(dirt);

            assertTrue(generator.canReplaceSurface(stone, null));
            assertFalse(generator.canReplaceSurface(dirt, null));

            generator.setSurfaceReplaceableBlocks(new KList<String>().qadd("minecraft:dirt"));
            assertFalse(generator.canReplaceSurface(stone, null));
            assertTrue(generator.canReplaceSurface(dirt, null));
        }
    }

    @Test
    public void biomeSurfaceHostPolicyOverridesDepositPolicy() {
        IrisDepositGenerator generator = new IrisDepositGenerator();
        generator.setSurfaceReplaceableBlocks(new KList<String>().qadd("minecraft:stone"));
        IrisBiome inherited = new IrisBiome();
        IrisBiome desert = new IrisBiome();
        desert.setSurfaceOreReplaceableBlocks(
                new KList<String>().qadd("minecraft:stone").qadd("minecraft:sand"));
        IrisBiome disabled = new IrisBiome();
        disabled.setSurfaceOreReplaceableBlocks(new KList<>());
        NativeBlockState stone = mock(NativeBlockState.class);
        NativeBlockState sand = mock(NativeBlockState.class);
        when(stone.key()).thenReturn("minecraft:stone");
        when(sand.key()).thenReturn("minecraft:sand");

        try (MockedStatic<B> blocks = mockStatic(B.class)) {
            blocks.when(() -> B.getStateOrNull("minecraft:stone", false)).thenReturn(stone);
            blocks.when(() -> B.getStateOrNull("minecraft:sand", false)).thenReturn(sand);

            assertTrue(generator.canReplaceSurface(stone, inherited, null));
            assertFalse(generator.canReplaceSurface(sand, inherited, null));
            assertTrue(generator.canReplaceSurface(sand, desert, null));
            assertTrue(generator.hasSurfaceReplaceableBlocks(disabled));
            assertFalse(generator.canReplaceSurface(stone, disabled, null));
        }
    }

    @Test
    public void biomeSurfaceHostPolicyDistinguishesOmittedAndEmptyJson() {
        Gson gson = new Gson();
        IrisBiome inherited = gson.fromJson("{\"name\":\"Inherited\"}", IrisBiome.class);
        IrisBiome disabled = gson.fromJson(
                "{\"name\":\"Disabled\",\"surfaceOreReplaceableBlocks\":[]}", IrisBiome.class);

        assertNull(inherited.getSurfaceOreReplaceableBlocks());
        assertNotNull(disabled.getSurfaceOreReplaceableBlocks());
        assertTrue(disabled.getSurfaceOreReplaceableBlocks().isEmpty());
        assertFalse(inherited.hasSurfaceOreReplaceableBlocks());
        assertTrue(disabled.hasSurfaceOreReplaceableBlocks());
    }

    @Test
    public void biomeSurfaceHostPolicySetterInvalidatesResolvedHosts() {
        IrisBiome biome = new IrisBiome();
        NativeBlockState stone = mock(NativeBlockState.class);
        NativeBlockState sand = mock(NativeBlockState.class);
        when(stone.key()).thenReturn("minecraft:stone");
        when(sand.key()).thenReturn("minecraft:sand");

        try (MockedStatic<B> blocks = mockStatic(B.class)) {
            blocks.when(() -> B.getStateOrNull("minecraft:stone", false)).thenReturn(stone);
            blocks.when(() -> B.getStateOrNull("minecraft:sand", false)).thenReturn(sand);

            biome.setSurfaceOreReplaceableBlocks(new KList<String>().qadd("minecraft:stone"));
            assertTrue(biome.canReplaceSurfaceOre(stone));
            assertFalse(biome.canReplaceSurfaceOre(sand));

            biome.setSurfaceOreReplaceableBlocks(new KList<String>().qadd("minecraft:sand"));
            assertFalse(biome.canReplaceSurfaceOre(stone));
            assertTrue(biome.canReplaceSurfaceOre(sand));
        }
    }

    @Test
    public void clumpVariantsAreScopedByWorldSeedAndSize() {
        IrisData data = mock(IrisData.class);
        IrisDepositGenerator generator = paletteGenerator(data).setMinSize(4).setMaxSize(8);
        DepositRuntime firstWorld = PackRuntime.forEngine(engineWithDepositSeed(41L), data).deposit(generator);
        DepositRuntime secondWorld = PackRuntime.forEngine(engineWithDepositSeed(42L), data).deposit(generator);
        DepositRuntime sameSeedWorld = PackRuntime.forEngine(engineWithDepositSeed(41L), data).deposit(generator);

        assertSame(firstWorld.clumps(), firstWorld.clumps());
        assertSame(firstWorld.scaledClumps(4, 8), firstWorld.scaledClumps(4, 8));
        assertEquals(blocks(firstWorld.clumps()), blocks(sameSeedWorld.clumps()));
        assertNotEquals(blocks(firstWorld.clumps()), blocks(secondWorld.clumps()));
        assertNotEquals(blocks(firstWorld.scaledClumps(4, 8)), blocks(firstWorld.scaledClumps(8, 16)));
        assertNotEquals(blocks(firstWorld.clumps()), blocks(firstWorld.scaledClumps(4, 8)));
    }

    private static IrisDepositGenerator paletteGenerator(IrisData data) {
        IrisDepositGenerator generator = new IrisDepositGenerator();
        for (String key : new String[]{"minecraft:iron_ore", "minecraft:gold_ore", "minecraft:copper_ore"}) {
            IrisBlockData block = mock(IrisBlockData.class);
            NativeBlockState state = mock(NativeBlockState.class);
            when(block.getBlockData(data)).thenReturn(state);
            when(state.key()).thenReturn(key);
            generator.getPalette().add(block);
        }
        return generator;
    }

    private static Engine engineWithDepositSeed(long depositSeed) {
        SeedManager seeds = mock(SeedManager.class);
        when(seeds.getDeposit()).thenReturn(depositSeed);
        Engine engine = mock(Engine.class);
        when(engine.getSeedManager()).thenReturn(seeds);
        return engine;
    }

    private static List<String> blocks(KList<IrisObject> clumps) {
        List<String> blocks = new ArrayList<>();
        for (IrisObject clump : clumps) {
            VectorMap<NativeBlockState>.Cursor cursor = clump.getBlocks().cursor();
            while (cursor.next()) {
                blocks.add(cursor.key().getBlockX() + "," + cursor.key().getBlockY() + ","
                        + cursor.key().getBlockZ() + "=" + cursor.value().key());
            }
            blocks.add("|");
        }
        return blocks;
    }

    @Test
    public void clumpSaltIsStableAcrossEquivalentConfigInstances() {
        IrisData data = mock(IrisData.class);
        IrisDepositGenerator first = generatorWithState(data, false, "minecraft:granite");
        IrisDepositGenerator second = generatorWithState(data, false, "minecraft:granite");

        assertEquals(first.stableClumpSalt(data), second.stableClumpSalt(data));
    }

    @Test
    public void clumpSaltIncludesAuthoredConfigAndPalette() {
        IrisData data = mock(IrisData.class);
        IrisDepositGenerator granite = generatorWithState(data, false, "minecraft:granite");
        IrisDepositGenerator andesite = generatorWithState(data, false, "minecraft:andesite");
        IrisDepositGenerator alteredShape = generatorWithState(data, false, "minecraft:granite");
        alteredShape.setShape(IrisDepositShape.VANILLA_SCATTERED);

        assertEquals(3112546198474861350L, granite.stableClumpSalt(data));
        assertNotEquals(granite.stableClumpSalt(data), andesite.stableClumpSalt(data));
        assertNotEquals(granite.stableClumpSalt(data), alteredShape.stableClumpSalt(data));
    }

    @Test
    public void onlyOreDepositPalettesReceiveBiomeTuning() {
        IrisData data = mock(IrisData.class);
        IrisDepositGenerator oreGenerator = generatorWithState(data, true);
        IrisDepositGenerator stoneGenerator = generatorWithState(data, false);

        assertTrue(oreGenerator.isOre(data));
        assertFalse(stoneGenerator.isOre(data));
    }

    @Test
    public void vanillaEllipsoidSizeControlsGeometryRatherThanExactBlockCount() {
        IrisData data = mock(IrisData.class);
        IrisDepositGenerator generator = generatorWithState(data, true);
        long smallBlocks = 0L;
        long mediumBlocks = 0L;
        long largeBlocks = 0L;
        int samples = 500;
        for (int i = 0; i < samples; i++) {
            smallBlocks += generator.generateVanillaEllipsoid(new RNG(i), data, 4).getBlocks().size();
            mediumBlocks += generator.generateVanillaEllipsoid(new RNG(i), data, 8).getBlocks().size();
            largeBlocks += generator.generateVanillaEllipsoid(new RNG(i), data, 17).getBlocks().size();
        }

        assertTrue(smallBlocks > 0L);
        assertTrue(mediumBlocks > smallBlocks);
        assertTrue(largeBlocks > mediumBlocks);
        assertNotEquals(17L * samples, largeBlocks);
    }

    @Test
    public void ellipsoidFootprintConsumesTheBuildDrawsAndMatchesItsGeometry() {
        IrisData data = mock(IrisData.class);
        IrisDepositGenerator generator = generatorWithState(data, true);
        generator.setShape(IrisDepositShape.VANILLA_ELLIPSOID);
        for (int size : new int[]{0, 1, 3, 4, 9, 17, 25, 64}) {
            generator.setMinSize(size).setMaxSize(size);
            for (long seed = 0; seed < 300; seed++) {
                RNG built = new RNG(seed);
                IrisObject clump = generator.getClump(PackRuntime.standalone(data), built);
                RNG sampled = new RNG(seed);
                IrisDepositGenerator.ClumpFootprint footprint = generator.sampleClumpFootprint(sampled, data);
                assertNotNull(footprint);
                assertEquals(clump.getW(), footprint.width());
                assertEquals(clump.getBlocks().size() == 0, footprint.empty());
                if (!footprint.empty()) {
                    int minimumY = Integer.MAX_VALUE;
                    VectorMap<NativeBlockState>.Cursor cursor = clump.getBlocks().cursor();
                    while (cursor.next()) {
                        minimumY = Math.min(minimumY, cursor.key().getBlockY());
                    }
                    assertEquals(minimumY, footprint.minY());
                }
                assertEquals(built.nextLong(), sampled.nextLong());
            }
        }
        generator.setMinSize(65).setMaxSize(65);
        assertNull(generator.sampleClumpFootprint(new RNG(1L), data));
        generator.setShape(IrisDepositShape.VANILLA_SCATTERED).setMinSize(4).setMaxSize(4);
        assertNull(generator.sampleClumpFootprint(new RNG(1L), data));
    }

    @Test
    public void uniformEllipsoidFootprintCellsMatchTheBuiltClumpForEitherRandom() {
        IrisData data = mock(IrisData.class);
        IrisDepositGenerator generator = generatorWithState(data, true);
        generator.setShape(IrisDepositShape.VANILLA_ELLIPSOID);
        for (int size : new int[]{0, 1, 2, 3, 4, 9, 17, 20, 25, 48, 64}) {
            generator.setMinSize(size).setMaxSize(size);
            for (long seed = 0; seed < 300; seed++) {
                RNG built = new RNG(seed);
                IrisObject clump = generator.getClump(PackRuntime.standalone(data), built);
                long expectedNext = built.nextLong();
                List<String> expected = new ArrayList<>();
                VectorMap<NativeBlockState>.Cursor cursor = clump.getBlocks().cursor();
                while (cursor.next()) {
                    expected.add(cursor.key().getBlockX() + "," + cursor.key().getBlockY() + ","
                            + cursor.key().getBlockZ() + "=" + cursor.value().key());
                }
                for (RNG sampled : new RNG[]{new RNG(seed), new DepositRandom(seed)}) {
                    IrisDepositGenerator.ClumpFootprint footprint = generator.sampleClumpFootprint(sampled, data);
                    assertEquals(clump.getW(), footprint.width());
                    IrisDepositGenerator.ClumpCells cells = footprint.cells();
                    List<String> actual = new ArrayList<>();
                    for (int cell = 0; cell < cells.size(); cell++) {
                        actual.add(cells.x(cell) + "," + cells.y(cell) + "," + cells.z(cell) + "="
                                + cells.block(cell).key());
                    }
                    assertEquals("size " + size + " seed " + seed, expected, actual);
                    assertEquals("size " + size + " seed " + seed, expectedNext, sampled.nextLong());
                }
            }
        }
    }

    @Test
    public void footprintOffsetBoundNeverExceedsTheLowestEllipsoidCell() {
        IrisData data = mock(IrisData.class);
        IrisDepositGenerator generator = generatorWithState(data, true);
        generator.setShape(IrisDepositShape.VANILLA_ELLIPSOID);
        for (int size = 1; size <= 64; size++) {
            generator.setMinSize(size).setMaxSize(size);
            int bound = IrisDepositGenerator.lowestFootprintOffset(size);
            for (long seed = 0; seed < 400; seed++) {
                IrisDepositGenerator.ClumpFootprint footprint = generator.sampleClumpFootprint(new DepositRandom(seed), data);
                if (!footprint.empty()) {
                    assertTrue("size " + size + " seed " + seed, footprint.minY() >= bound);
                }
            }
        }
    }

    @Test
    public void ellipsoidFootprintCellsMatchTheBuiltClumpInPlacementOrder() {
        IrisData data = mock(IrisData.class);
        IrisDepositGenerator generator = new IrisDepositGenerator();
        for (String key : new String[]{"minecraft:iron_ore", "minecraft:gold_ore", "minecraft:copper_ore"}) {
            IrisBlockData block = mock(IrisBlockData.class);
            NativeBlockState state = mock(NativeBlockState.class);
            when(block.getBlockData(data)).thenReturn(state);
            when(state.key()).thenReturn(key);
            generator.getPalette().add(block);
        }
        generator.setShape(IrisDepositShape.VANILLA_ELLIPSOID);
        for (int size : new int[]{0, 1, 3, 4, 9, 17, 25, 64}) {
            generator.setMinSize(size).setMaxSize(size);
            for (long seed = 0; seed < 300; seed++) {
                IrisObject clump = generator.getClump(PackRuntime.standalone(data), new RNG(seed));
                List<String> expected = new ArrayList<>();
                VectorMap<NativeBlockState>.Cursor cursor = clump.getBlocks().cursor();
                while (cursor.next()) {
                    expected.add(cursor.key().getBlockX() + "," + cursor.key().getBlockY() + ","
                            + cursor.key().getBlockZ() + "=" + cursor.value().key());
                }
                RNG sampled = new RNG(seed);
                IrisDepositGenerator.ClumpCells cells = generator.sampleClumpFootprint(sampled, data).cells();
                List<String> actual = new ArrayList<>();
                for (int cell = 0; cell < cells.size(); cell++) {
                    actual.add(cells.x(cell) + "," + cells.y(cell) + "," + cells.z(cell) + "="
                            + cells.block(cell).key());
                }
                assertEquals("size " + size + " seed " + seed, expected, actual);
            }
        }
    }

    @Test
    public void vanillaScatteredSizeIsAnUpperCandidateBound() {
        IrisData data = mock(IrisData.class);
        IrisDepositGenerator generator = generatorWithState(data, true);
        boolean foundEmpty = false;
        boolean foundNonEmpty = false;
        RNG rng = new RNG(991L);
        for (int i = 0; i < 200; i++) {
            int blocks = generator.generateVanillaScattered(rng, data, 3).getBlocks().size();
            assertTrue(blocks <= 3);
            foundEmpty |= blocks == 0;
            foundNonEmpty |= blocks > 0;
        }

        assertTrue(foundEmpty);
        assertTrue(foundNonEmpty);
    }

    @Test
    public void biomeFiltersAcceptResourceKeysAndVanillaDerivatives() {
        IrisBiome mountain = new IrisBiome();
        mountain.setLoadKey("custom/mountain");
        mountain.setDerivative("minecraft:stony_peaks");
        IrisBiome plains = new IrisBiome();
        plains.setLoadKey("custom/plains");
        plains.setDerivative("minecraft:plains");
        IrisDepositGenerator generator = new IrisDepositGenerator();
        generator.setBiomeScope(IrisDepositBiomeScope.SURFACE);
        generator.getIncludedBiomes().add("minecraft:stony_peaks");

        assertTrue(generator.matchesBiome(mountain, plains));
        assertFalse(generator.matchesBiome(plains, mountain));
        assertFalse(generator.usesCaveBiomeFilter());

        generator.getIncludedBiomes().clear();
        generator.getExcludedBiomes().add("custom/mountain");
        assertFalse(generator.matchesBiome(mountain, plains));
        assertTrue(generator.matchesBiome(plains, mountain));

        generator.setBiomeScope(IrisDepositBiomeScope.CAVE);
        assertTrue(generator.usesCaveBiomeFilter());
    }

    @Test
    public void biomeFiltersCompareKeysExactlyAndAddOnlyTheVanillaNamespace() {
        String[] loadKeys = {null, "", "plains", " plains", "custom/plains", "minecraft:plains"};
        String[] derivatives = {null, "", " ", "plains", "minecraft:plains", " minecraft:plains ", "minecraft: plains",
                "minecraft:minecraft:plains", "minecraft:", "other:plains", "custom/plains", ":"};
        String[] configuredKeys = {"", " ", ":", "plains", " plains", "plains ", "Plains", "lains", "custom/plains",
                "minecraft:", "minecraft:plains", " minecraft:plains", "minecraft:plains ", "minecraft: plains",
                "minecraft:custom/plains", "minecraft:minecraft:plains", "other:plains"};
        int matches = 0;
        for (String loadKey : loadKeys) {
            for (String derivative : derivatives) {
                for (String vanillaDerivative : derivatives) {
                    IrisBiome biome = new IrisBiome();
                    biome.setLoadKey(loadKey);
                    biome.setDerivative(derivative);
                    biome.setVanillaDerivative(vanillaDerivative);
                    for (String configured : configuredKeys) {
                        String namespaced = configured.contains(":") ? configured : "minecraft:" + configured;
                        boolean expected = configured.equals(loadKey) || namespaced.equals(biome.getDerivativeKey())
                                || namespaced.equals(biome.getVanillaDerivativeKey());
                        String message = "'" + configured + "' for '" + loadKey + "', '" + derivative + "', '" + vanillaDerivative + "'";
                        IrisDepositGenerator included = surfaceFilter();
                        included.getIncludedBiomes().add("missing/first");
                        included.getIncludedBiomes().add(configured);
                        assertEquals(message, expected, included.matchesBiome(biome, null));
                        IrisDepositGenerator excluded = surfaceFilter();
                        excluded.getExcludedBiomes().add("missing/first");
                        excluded.getExcludedBiomes().add(configured);
                        assertEquals(message, !expected, excluded.matchesBiome(biome, null));
                        matches += expected ? 1 : 0;
                    }
                }
            }
        }
        assertTrue(matches > 0);
    }

    @Test
    public void biomeFiltersWithoutABiomeIncludeAndExcludeNothing() {
        IrisDepositGenerator included = surfaceFilter();
        included.getIncludedBiomes().add("plains");
        assertFalse(included.matchesBiome(null, new IrisBiome()));
        IrisDepositGenerator excluded = surfaceFilter();
        excluded.getExcludedBiomes().add("plains");
        assertTrue(excluded.matchesBiome(null, new IrisBiome()));
    }

    @Test
    public void biomeFiltersReadWholeListsOfKeysWithoutANamespace() {
        IrisBiome biome = new IrisBiome();
        biome.setLoadKey("custom/plains");
        biome.setDerivative("minecraft:plains");
        biome.setVanillaDerivative("minecraft:meadow");
        IrisDepositGenerator generator = surfaceFilter();
        generator.getIncludedBiomes().add("custom/mountain");
        generator.getIncludedBiomes().add("custom/plains");
        generator.getExcludedBiomes().add("custom/river");
        generator.getExcludedBiomes().add("custom/beach");

        assertTrue(generator.matchesBiome(biome, null));
        generator.getExcludedBiomes().add("custom/plains");
        assertFalse(generator.matchesBiome(biome, null));
    }

    private static IrisDepositGenerator surfaceFilter() {
        return new IrisDepositGenerator().setBiomeScope(IrisDepositBiomeScope.SURFACE);
    }

    private IrisDepositGenerator generatorWithState(IrisData data, boolean ore) {
        return generatorWithState(data, ore, ore ? "minecraft:iron_ore" : "minecraft:stone");
    }

    private IrisDepositGenerator generatorWithState(IrisData data, boolean ore, String key) {
        IrisBlockData block = mock(IrisBlockData.class);
        NativeBlockState state = mock(NativeBlockState.class);
        when(block.getBlockData(data)).thenReturn(state);
        when(state.isOre()).thenReturn(ore);
        when(state.key()).thenReturn(key);
        IrisDepositGenerator generator = new IrisDepositGenerator();
        generator.getPalette().add(block);
        return generator;
    }
}
