package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.block.IrisBlockData;
import art.arcane.iris.generation.concurrent.MultiBurst;
import art.arcane.iris.generation.decoration.IrisDepositGenerator;
import art.arcane.iris.generation.decoration.IrisDepositShape;
import art.arcane.iris.generation.decoration.IrisOreGenerator;
import art.arcane.iris.generation.land.SampleLand;
import art.arcane.iris.generation.noise.IrisGeneratorStyle;
import art.arcane.iris.generation.noise.NoiseStyle;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.generation.terrain.IrisRegion;
import art.arcane.iris.pack.loading.ResourceLoader;
import art.arcane.iris.pack.value.IrisRange;
import art.arcane.iris.testsupport.LandScene;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

public class LandDepositsTest {
    private static final int SOIL = 8;
    private static final int LAND_BOTTOM = SampleLand.MIN_Y + SampleLand.OFFSET - LandScene.MIN_HEIGHT;
    private static final int LAND_CHUNK = 3;
    private static final int BORDER_CHUNK = 0;

    @ClassRule
    public static final PlatformBinding PLATFORM = LandScene.platform();

    private final LandScene scene = new LandScene((x, z) -> (x - 60) / 4 + z / 16);
    private final MultiBurst burst = new MultiBurst("Land deposits", () -> 2);

    @Before
    @SuppressWarnings("unchecked")
    public void bindEngine() {
        MantleChunk<Matter> chunk = mock(MantleChunk.class, withSettings().stubOnly());
        Mantle<Matter> mantle = mock(Mantle.class, withSettings().stubOnly());
        doReturn(chunk).when(mantle).useChunk(anyInt(), anyInt());
        doReturn(mantle).when(scene.engineMantle).getMantle();
        ResourceLoader<IrisBiome> biomes = mock(ResourceLoader.class, withSettings().stubOnly());
        ResourceLoader<IrisRegion> regions = mock(ResourceLoader.class, withSettings().stubOnly());
        when(biomes.getPossibleKeys()).thenReturn(new String[0]);
        when(regions.getPossibleKeys()).thenReturn(new String[0]);
        when(scene.data.getBiomeLoader()).thenReturn(biomes);
        when(scene.data.getRegionLoader()).thenReturn(regions);
        when(scene.engine.burst()).thenReturn(burst);
    }

    @After
    public void closeBurst() {
        burst.close();
    }

    @Test
    public void depositsOfTheDimensionAndOfTheRegionAreInTheLand() {
        scene.dimension.setDeposits(new KList<>(deposit("iron_ore")));
        scene.landRegion.setDeposits(new KList<>(deposit("gold_ore")));
        scene.irisRegion.setDeposits(new KList<>(deposit("coal_ore")));

        Hunk<NativeBlockState> land = generate(LAND_CHUNK);
        assertTrue(count(land, "iron_ore", 0, 16) > 50);
        assertTrue(count(land, "gold_ore", 0, 16) > 50);
        assertEquals(0, count(land, "coal_ore", 0, 16));

        Hunk<NativeBlockState> border = generate(BORDER_CHUNK);
        assertTrue(count(border, "iron_ore", 0, SampleLand.FIRST) > 10);
        assertTrue(count(border, "iron_ore", SampleLand.FIRST, 16) > 10);
        assertTrue(count(border, "gold_ore", SampleLand.FIRST, 16) > 10);
        assertEquals(0, count(border, "gold_ore", 0, SampleLand.FIRST));
        assertTrue(count(border, "coal_ore", 0, SampleLand.FIRST) > 10);
        assertEquals(0, count(border, "coal_ore", SampleLand.FIRST, 16));
    }

    @Test
    public void oresOfTheDimensionAndOfTheRegionAreInTheRockOfTheLand() {
        scene.dimension.setOres(new KList<>(ore("copper_ore", NoiseStyle.STATIC, 0.2D, LAND_BOTTOM + 60, 500)));
        scene.landRegion.setOres(new KList<>(ore("emerald_ore", NoiseStyle.STATIC, 0.1D, LAND_BOTTOM + 60, 500)));
        scene.irisRegion.setOres(new KList<>(ore("coal_ore", NoiseStyle.STATIC, 0.1D, LAND_BOTTOM + 60, 500)));

        for (int chunkX : new int[]{LAND_CHUNK, BORDER_CHUNK}) {
            Hunk<NativeBlockState> blocks = generate(chunkX);
            int first = chunkX == BORDER_CHUNK ? SampleLand.FIRST : 0;
            for (String ore : new String[]{"copper_ore", "emerald_ore"}) {
                assertTrue(ore, count(blocks, ore, first, 16) > 200);
                assertEquals("Iris' columns got theirs with their terrain", 0, count(blocks, ore, 0, first));
            }
            assertEquals(0, count(blocks, "coal_ore", 0, 16));
            for (int x = first; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    int ground = scene.ground((chunkX << 4) + x, (LAND_CHUNK << 4) + z);
                    for (int y = ground - SOIL + 1; y <= ground; y++) {
                        assertTrue(!blocks.get(x, y, z).isOre());
                    }
                }
            }
        }
    }

    @Test
    public void rockThatAPackLaysAsAnOreStaysUnderTheLand() {
        scene.dimension.setOres(new KList<>(ore("deepslate", NoiseStyle.FLAT, 1D, 1, LAND_BOTTOM + 30)));

        Hunk<NativeBlockState> blocks = generate(LAND_CHUNK);
        assertEquals((LAND_BOTTOM - 1) * 256, count(blocks, "deepslate", 0, 16));
        assertEquals("minecraft:deepslate", blocks.get(5, LAND_BOTTOM - 1, 5).key());
        assertEquals("minecraft:stone", blocks.get(5, LAND_BOTTOM, 5).key());
    }

    @Test
    public void hiddenOresStayHiddenInTheLand() {
        scene.dimension.setHideOresForHiddenOre(true);
        scene.dimension.setOres(new KList<>(ore("copper_ore", NoiseStyle.STATIC, 0.1D, LAND_BOTTOM, 500)));

        assertEquals(0, count(generate(LAND_CHUNK), "copper_ore", 0, 16));
    }

    private Hunk<NativeBlockState> generate(int chunkX) {
        Hunk<NativeBlockState> blocks = scene.terrain(chunkX, LAND_CHUNK);
        new IrisDepositModifier(scene.engine).generateDeposits(blocks, chunkX, LAND_CHUNK, false, scene.context(chunkX, LAND_CHUNK));
        return blocks;
    }

    /** Single blocks, so that a deposit lies in the column where it begins. */
    private static IrisDepositGenerator deposit(String block) {
        return new IrisDepositGenerator().setPalette(new KList<>(new IrisBlockData(block))).setShape(IrisDepositShape.IRIS)
                .setMinSize(1).setMaxSize(1).setMinPerChunk(200).setMaxPerChunk(200)
                .setMinHeight(LAND_BOTTOM + 60).setMaxHeight(LAND_BOTTOM + 100).setReplaceableBlocks(new KList<>("minecraft:stone"));
    }

    private static IrisOreGenerator ore(String block, NoiseStyle style, double threshold, int lowest, int highest) {
        IrisMaterialPalette palette = new IrisMaterialPalette();
        palette.setPalette(new KList<>(new IrisBlockData(block)));
        return new IrisOreGenerator().setPalette(palette).setChanceStyle(new IrisGeneratorStyle(style)).setThreshold(threshold)
                .setRange(new IrisRange(lowest, highest));
    }

    private static int count(Hunk<NativeBlockState> blocks, String block, int firstX, int lastX) {
        int count = 0;
        for (int x = firstX; x < lastX; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 0; y < blocks.getHeight(); y++) {
                    NativeBlockState state = blocks.get(x, y, z);
                    if (state != null && state.key().equals("minecraft:" + block)) {
                        count++;
                    }
                }
            }
        }
        return count;
    }
}
