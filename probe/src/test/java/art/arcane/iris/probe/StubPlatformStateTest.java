package art.arcane.iris.probe;

import art.arcane.iris.BuildConstants;
import art.arcane.iris.generation.decoration.IrisSpeleothems;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.spi.PlatformRegistries;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.testsupport.PlatformLeakGuard;
import art.arcane.volmlib.util.hunk.Hunk;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public final class StubPlatformStateTest {
    @ClassRule
    public static final PlatformLeakGuard LEAK_GUARD = PlatformLeakGuard.clean();

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @BeforeClass
    public static void bindPlatform() {
        IrisPlatforms.bind(new StubPlatform());
        StubPlatform.bindGenerationStateHandlers();
    }

    @AfterClass
    public static void unbindPlatform() {
        IrisPlatforms.unbind();
    }

    @Test
    public void reportsTheBuildVersion() {
        assertEquals(BuildConstants.VERSION, IrisPlatforms.get().irisVersion());
    }

    @Test
    public void aNameWithoutANamespaceIsAMinecraftBlock() {
        assertSame(state("minecraft:air"), state("AIR"));
        assertSame(state("minecraft:oak_log[axis=x]"), state("oak_log[axis=x]"));
        assertEquals("custom:lamp", state("custom:lamp").key());
        assertTrue(state("WATER").isWater());
    }

    @Test
    public void claimsNoSpawnCategoryForAMob() {
        assertEquals("", IrisPlatforms.get().registries().entity("minecraft:cow").spawnCategory());
    }

    @Test
    public void rotatesFacingAxisAndConnectedFaces() {
        IrisObjectRotation rotation = IrisObjectRotation.of(0, 90, 0);

        assertEquals("minecraft:oak_stairs[facing=west,half=bottom]",
                StubPlatform.rotateForTest(rotation, state("minecraft:oak_stairs[facing=north,half=bottom]")).key());
        assertEquals("minecraft:oak_log[axis=x]",
                StubPlatform.rotateForTest(rotation, state("minecraft:oak_log[axis=z]")).key());
        assertEquals("minecraft:oak_fence[north=false,east=false,south=false,west=true]",
                StubPlatform.rotateForTest(rotation,
                        state("minecraft:oak_fence[north=true,east=false,south=false,west=false]")).key());
    }

    @Test
    public void aBareNameIsTheSameStateAsItsFullKey() {
        assertSame(state("minecraft:bedrock"), state("BEDROCK"));
        assertEquals("minecraft:oak_log[axis=x]", state("oak_log[axis=x]").key());
        assertEquals("example:rock", state("example:rock").key());
    }

    @Test
    public void oresTakeTheVariantOfTheirRockAsOnAServer() {
        PlatformRegistries registries = IrisPlatforms.get().registries();
        NativeBlockState deepslate = registries.block("minecraft:deepslate[axis=y]");
        NativeBlockState stone = registries.block("minecraft:stone");
        NativeBlockState iron = registries.block("minecraft:iron_ore");
        NativeBlockState deepRedstone = registries.block("minecraft:deepslate_redstone_ore[lit=false]");
        assertTrue(iron.isOre());
        assertTrue(deepRedstone.isOre() && deepRedstone.isDeepSlate() && deepslate.isDeepSlate());
        assertFalse(stone.isOre() || stone.isDeepSlate());
        assertEquals("minecraft:deepslate_iron_ore", registries.deepSlateOre(deepslate, iron).key());
        assertEquals("minecraft:deepslate_iron_ore", registries.deepSlateOre(deepRedstone, iron).key());
        assertEquals("minecraft:redstone_ore", registries.deepSlateOre(stone, deepRedstone).key());
        assertSame(stone, registries.deepSlateOre(deepslate, stone));
        assertEquals("minecraft:nether_gold_ore", registries.deepSlateOre(deepslate, registries.block("minecraft:nether_gold_ore")).key());
    }

    @Test
    public void propertyUpdatesAndMergesPreserveCanonicalState() {
        NativeBlockState base = state("minecraft:oak_leaves[distance=7,persistent=false]");
        NativeBlockState updated = base.withProperty("distance", "2").withProperty("persistent", "true");

        assertEquals("minecraft:oak_leaves[distance=2,persistent=true]", updated.key());

        NativeBlockState merged = StubPlatform.mergeForTest(
                base, state("minecraft:oak_leaves[persistent=true]"));
        assertEquals("minecraft:oak_leaves[distance=7,persistent=true]", merged.key());
    }

    @Test
    public void noOpStateTransformsReuseTheCanonicalInstance() {
        NativeBlockState stone = state("minecraft:stone");
        NativeBlockState leaves = state("minecraft:oak_leaves[distance=7,persistent=false]");

        assertSame(stone, StubPlatform.rotateForTest(IrisObjectRotation.of(0, 90, 0), stone));
        assertSame(leaves, leaves.withProperty("distance", "7"));
        assertSame(leaves, StubPlatform.mergeForTest(
                leaves,
                state("minecraft:oak_leaves[persistent=false]")
        ));
    }

    @Test
    public void classifiesVanillaFluidStates() {
        NativeBlockState water = state("minecraft:water[level=0]");
        NativeBlockState lava = state("minecraft:lava[level=0]");
        NativeBlockState stone = state("minecraft:stone");

        assertTrue(water.isFluid());
        assertTrue(water.isWater());
        assertFalse(water.isSolid());
        assertTrue(lava.isFluid());
        assertFalse(lava.isWater());
        assertFalse(lava.isSolid());
        assertFalse(stone.isFluid());
        assertTrue(stone.isSolid());
    }

    @Test
    public void vanillaSolidityLeavesPlantsVinesAndCaneOpenAndTheDefaultUnchanged() {
        String[] open = {"minecraft:vine[east=false,north=true,south=false,up=false,west=false]", "minecraft:short_grass",
                "minecraft:sugar_cane[age=0]", "minecraft:seagrass", "minecraft:oak_sapling[stage=0]"};
        String[] solid = {"minecraft:oak_log[axis=y]", "minecraft:oak_leaves[distance=1,persistent=false,waterlogged=false]",
                "minecraft:oak_stairs[facing=north,half=bottom,shape=straight,waterlogged=true]"};
        for (String key : open) {
            assertTrue(key, state(key).isSolid());
        }
        StubPlatform.vanillaSolidity(true);
        try {
            for (String key : open) {
                assertFalse(key, state(key).isSolid());
            }
            for (String key : solid) {
                assertTrue(key, state(key).isSolid());
            }
        } finally {
            StubPlatform.vanillaSolidity(false);
        }
    }

    @Test
    public void theTableSaysWhichBlocksAreOccluding() throws IOException {
        Path registries = folder.newFile("registries.json").toPath();
        Files.writeString(registries, """
                {"block": {"minecraft:stone": {}, "minecraft:rail": {}, "minecraft:azalea": {}}, "occluding_block": ["minecraft:stone"]}""");
        assertTrue(state("minecraft:rail").isOccluding());
        StubPlatform.blocks(BlockTable.read(registries).with(Set.of("somemod:marble", "minecraft:azalea")));
        try {
            assertTrue(state("minecraft:stone").isOccluding());
            assertTrue(state("somemod:marble").isOccluding());
            assertFalse(state("minecraft:rail").isOccluding());
            assertFalse(state("minecraft:azalea").isOccluding());
        } finally {
            StubPlatform.blocks(null);
        }
    }

    @Test
    public void classifiesCanonicalWaterloggedProperty() {
        assertTrue(state("minecraft:brain_coral_fan[waterlogged=true]").isWaterLogged());
        assertFalse(state("minecraft:brain_coral_fan[waterlogged=false]").isWaterLogged());
        assertFalse(state("minecraft:brain_coral_fan").isWaterLogged());
    }

    @Test
    public void resolvesSpikeSupportWithoutServerClasses() {
        Hunk<NativeBlockState> blocks = Hunk.newArrayHunk(1, 3, 1);
        NativeBlockState spike = state("minecraft:pointed_dripstone[vertical_direction=up,thickness=tip]");
        blocks.set(0, 0, 0, state("minecraft:stone"));
        assertTrue(IrisSpeleothems.isSupported(spike, blocks, 0, 0, 1));
        blocks.set(0, 0, 0, state("minecraft:water[level=0]"));
        assertFalse(IrisSpeleothems.isSupported(spike, blocks, 0, 0, 1));
        blocks.set(0, 0, 0, state("minecraft:air"));
        assertFalse(IrisSpeleothems.isSupported(spike, blocks, 0, 0, 1));
    }

    @Test
    public void sugarCaneUsesNativeSubstratesInGeneratedChunkProbes() {
        NativeBlockState cane = state("minecraft:sugar_cane[age=0]");
        for (String substrate : new String[]{"sugar_cane", "grass_block", "dirt", "coarse_dirt", "podzol",
                "mycelium", "rooted_dirt", "moss_block", "pale_moss_block", "mud", "muddy_mangrove_roots",
                "sand", "red_sand", "suspicious_sand"}) {
            assertTrue(substrate, cane.canPlaceOnto(state("minecraft:" + substrate)));
        }
        for (String substrate : new String[]{"stone", "gravel", "clay", "farmland", "dirt_path", "air", "water"}) {
            assertFalse(substrate, cane.canPlaceOnto(state("minecraft:" + substrate)));
        }
    }

    private NativeBlockState state(String key) {
        return IrisPlatforms.get().registries().block(key);
    }

}
