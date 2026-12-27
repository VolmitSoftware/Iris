package art.arcane.iris.pack.validation;

import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.biome.IrisFloatingChildBiomes;
import art.arcane.iris.generation.decoration.IrisDepositGenerator;
import art.arcane.iris.generation.decoration.IrisDepositVariant;
import art.arcane.iris.generation.subterrain.IrisSubterrainFamily;
import art.arcane.iris.generation.subterrain.IrisSubterrainFeature;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainPlanner;
import art.arcane.iris.generation.subterrain.SubterrainRasterizer;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** Blocks named outside a palette take the blockFallbacks of the pack as well. */
public class BlockFallbackSitesTest {
    @BeforeClass
    public static void bindPlatform() {
        CompatFixtures.bind(CompatFixtures.registries("minecraft:sulfur", "minecraft:cinnabar", "minecraft:sulfur_ore", "minecraft:brine"));
    }

    @AfterClass
    public static void unbindPlatform() {
        CompatFixtures.unbind();
    }

    private static IrisData pack(String fallbacks) throws Exception {
        File folder = Files.createTempDirectory("iris-fallback-sites").toFile();
        File dimensions = new File(folder, "dimensions");
        assertTrue(dimensions.mkdirs());
        Files.writeString(new File(dimensions, "overworld.json").toPath(), "{\"blockFallbacks\":" + fallbacks + "}");
        return IrisData.get(folder);
    }

    private static NativeBlockState block(String key) {
        return new CompatFixtures.FakeBlockState(key);
    }

    @Test
    public void aRoomIsCheckedAndBuiltWithTheFallbackOfItsRock() throws Exception {
        List<IrisSubterrainFeature> features = List.of(new IrisSubterrainFeature().setId("colonnades")
                .setFamily(IrisSubterrainFamily.GALLERY).setSolid("minecraft:sulfur").setAccent("minecraft:cinnabar"));
        IrisData data = pack("{\"minecraft:sulfur\":\"minecraft:yellow_terracotta\",\"minecraft:cinnabar\":\"minecraft:granite\"}");

        SubterrainRasterizer.validateMaterials(features, data);

        SubterrainPlanner planner = new SubterrainPlanner(new SubterrainPlanner.Options(features, 1L, -64, 128,
                (int x, int z) -> "region", (String block) -> ContentGate.stateOrNull(data, block)));
        assertEquals("minecraft:yellow_terracotta",
                planner.state(new SubterrainCell(SubterrainCell.Kind.SOLID, "minecraft:sulfur", null)).key());
    }

    @Test
    public void theFallbackOfARoomHasToBeAFullBlockToo() throws Exception {
        List<IrisSubterrainFeature> features = List.of(new IrisSubterrainFeature().setId("colonnades").setSolid("minecraft:sulfur"));

        IllegalArgumentException partial = assertThrows(IllegalArgumentException.class, () -> SubterrainRasterizer.validateMaterials(
                features, pack("{\"minecraft:sulfur\":\"minecraft:sandstone_slab\"}")));
        assertTrue(partial.getMessage(), partial.getMessage().contains("colonnades"));
        assertThrows(IllegalArgumentException.class, () -> SubterrainRasterizer.validateMaterials(features, pack("{}")));
    }

    @Test
    public void oresReplaceTheFallbackOfTheirHost() throws Exception {
        IrisData data = pack("{\"minecraft:cinnabar\":\"minecraft:granite\"}");
        IrisDepositGenerator ore = new IrisDepositGenerator();
        ore.setReplaceableBlocks(new KList<String>().qadd("minecraft:cinnabar"));
        ore.setSurfaceReplaceableBlocks(new KList<String>().qadd("minecraft:cinnabar"));

        assertTrue(ore.canReplace(block("minecraft:granite"), data));
        assertFalse(ore.canReplace(block("minecraft:stone"), data));
        assertTrue(ore.canReplaceSurface(block("minecraft:granite"), null, data));

        IrisBiome biome = new IrisBiome();
        biome.setLoader(data);
        biome.setSurfaceOreReplaceableBlocks(new KList<String>().qadd("minecraft:cinnabar"));
        assertTrue(biome.canReplaceSurfaceOre(block("minecraft:granite")));
    }

    @Test
    public void aDepositVariantPlacesTheFallbackOfItsOre() throws Exception {
        IrisData data = pack("{\"minecraft:sulfur_ore\":\"minecraft:gold_ore\"}");
        IrisDepositVariant variant = new IrisDepositVariant()
                .setRemap(new KMap<String, String>().qput("minecraft:iron_ore", "minecraft:sulfur_ore"));

        assertEquals("minecraft:gold_ore", variant.remapOrNull(block("minecraft:iron_ore"), data).key());
        assertNull(variant.remapOrNull(block("minecraft:coal_ore"), data));
    }

    @Test
    public void thePoolOfAnIslandTakesTheFallbackOfItsFluid() throws Exception {
        IrisFloatingChildBiomes island = new IrisFloatingChildBiomes().setFluidBlock("minecraft:brine");

        assertEquals("minecraft:lava", island.resolveFluid(pack("{\"minecraft:brine\":\"minecraft:lava\"}")).key());
        assertEquals("minecraft:water", new IrisFloatingChildBiomes().setFluidBlock("minecraft:brine").resolveFluid(pack("{}")).key());
    }
}
