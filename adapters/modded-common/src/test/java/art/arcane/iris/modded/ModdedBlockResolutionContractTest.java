package art.arcane.iris.modded;

import art.arcane.volmlib.nativelib.minecraft26_2.modded.NativeBlockProperties;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.ModdedBlockState;
import art.arcane.iris.generation.decoration.DecoratorPlatformHooks;
import art.arcane.iris.generation.decoration.IrisSpeleothems;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SpeleothemBlock;
import net.minecraft.world.level.block.state.properties.SpeleothemThickness;
import org.junit.BeforeClass;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The SPI splits block resolution into a null-returning lookup and an air-falling-back lookup. Modded used to
 * collapse both onto air, so an unknown key produced no output at all.
 */
public class ModdedBlockResolutionContractTest {
    private static final String UNKNOWN = "minecraft:definitely_not_a_real_block";

    @BeforeClass
    public static void bootstrapMinecraftRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    public void getOrNullReturnsNullForUnknownKey() {
        assertNull(ModdedBlockResolution.BLOCKS.getOrNull(UNKNOWN));
        assertNull(ModdedBlockResolution.BLOCKS.getOrNull(UNKNOWN, true));
    }

    @Test
    public void getFallsBackToAirForUnknownKey() {
        ModdedBlockState state = ModdedBlockResolution.BLOCKS.get(UNKNOWN);
        assertNotNull(state);
        assertEquals(Blocks.AIR, state.handle().getBlock());
    }

    @Test
    public void getOrNullResolvesKnownKeyWithProperties() {
        ModdedBlockState state = ModdedBlockResolution.BLOCKS.getOrNull("minecraft:oak_log[axis=x]", true);
        assertNotNull(state);
        assertEquals(Blocks.OAK_LOG, state.handle().getBlock());
    }

    @Test
    public void unknownPropertyFallsBackToDefaultState() {
        ModdedBlockState state = ModdedBlockResolution.BLOCKS.getOrNull("minecraft:oak_log[not_a_property=x]", true);
        assertNotNull(state);
        assertEquals(Blocks.OAK_LOG, state.handle().getBlock());
    }

    @Test
    public void copperChestVariantsReceiveIrisLootAndPostLoadUpdates() {
        for (String key : new String[]{"copper_chest", "exposed_copper_chest", "weathered_copper_chest",
                "oxidized_copper_chest", "waxed_copper_chest", "waxed_exposed_copper_chest",
                "waxed_weathered_copper_chest", "waxed_oxidized_copper_chest"}) {
            ModdedBlockState state = ModdedBlockResolution.BLOCKS.getOrNull("minecraft:" + key);
            assertNotNull(key, state);
            assertTrue(key, state.isStorage());
            assertTrue(key, state.isStorageChest());
            assertTrue(key, NativeBlockProperties.isUpdatable(state.handle()));
            assertTrue(key, ((EntityBlock) state.handle().getBlock()).newBlockEntity(BlockPos.ZERO, state.handle())
                    instanceof RandomizableContainer);
        }
    }

    @Test
    public void lootContainerClassificationPreservesExistingContainerBoundaries() {
        for (String key : new String[]{"chest", "trapped_chest", "barrel", "shulker_box",
                "blue_shulker_box", "dispenser", "dropper", "hopper"}) {
            ModdedBlockState state = ModdedBlockResolution.BLOCKS.getOrNull("minecraft:" + key);
            assertNotNull(key, state);
            assertTrue(key, state.isStorage());
            assertTrue(key, state.isStorageChest());
        }
        for (Block block : new Block[]{Blocks.FURNACE, Blocks.BLAST_FURNACE, Blocks.SMOKER}) {
            assertTrue(block.toString(), NativeBlockProperties.isStorage(block.defaultBlockState()));
            assertFalse(block.toString(), NativeBlockProperties.isStorageChest(block.defaultBlockState()));
        }
        for (String key : new String[]{"stone", "air", "ender_chest", "copper_block"}) {
            ModdedBlockState state = ModdedBlockResolution.BLOCKS.getOrNull("minecraft:" + key);
            assertNotNull(key, state);
            assertFalse(key, state.isStorage());
            assertFalse(key, state.isStorageChest());
        }
    }

    @Test
    public void cactusPlacementRequiresNativeCactusSupport() {
        assertTrue(NativeBlockProperties.canPlaceOnto(Blocks.CACTUS, Blocks.CACTUS));
        assertTrue(NativeBlockProperties.canPlaceOnto(Blocks.CACTUS, Blocks.SAND));
        assertTrue(NativeBlockProperties.canPlaceOnto(Blocks.CACTUS, Blocks.RED_SAND));
        assertFalse(NativeBlockProperties.canPlaceOnto(Blocks.CACTUS, Blocks.STONE));
        assertTrue(NativeBlockProperties.isDecorant(Blocks.CACTUS.defaultBlockState()));
    }

    @Test
    public void sugarCanePlacementRequiresNativeSubstrate() {
        for (Block block : new Block[]{Blocks.SUGAR_CANE, Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.COARSE_DIRT,
                Blocks.PODZOL, Blocks.MYCELIUM, Blocks.ROOTED_DIRT, Blocks.MOSS_BLOCK, Blocks.PALE_MOSS_BLOCK,
                Blocks.MUD, Blocks.MUDDY_MANGROVE_ROOTS, Blocks.SAND, Blocks.RED_SAND, Blocks.SUSPICIOUS_SAND}) {
            assertTrue(block.toString(), NativeBlockProperties.canPlaceOnto(Blocks.SUGAR_CANE, block));
        }
        for (Block block : new Block[]{Blocks.STONE, Blocks.GRAVEL, Blocks.CLAY, Blocks.DIRT_PATH,
                Blocks.FARMLAND, Blocks.AIR, Blocks.WATER}) {
            assertFalse(block.toString(), NativeBlockProperties.canPlaceOnto(Blocks.SUGAR_CANE, block));
        }
    }

    @Test
    public void netherGroundCoverAcceptsNyliumAndSoulSoilButRejectsBarrenBlocks() {
        for (Block plant : new Block[]{Blocks.CRIMSON_ROOTS, Blocks.WARPED_ROOTS, Blocks.NETHER_SPROUTS}) {
            for (Block substrate : new Block[]{Blocks.CRIMSON_NYLIUM, Blocks.WARPED_NYLIUM,
                    Blocks.SOUL_SOIL, Blocks.GRASS_BLOCK, Blocks.COARSE_DIRT, Blocks.PODZOL}) {
                assertTrue(plant + " on " + substrate, NativeBlockProperties.canPlaceOnto(plant, substrate));
            }
            for (Block substrate : new Block[]{Blocks.NETHERRACK, Blocks.SOUL_SAND,
                    Blocks.STONE, Blocks.GRAVEL, Blocks.AIR, Blocks.WATER}) {
                assertFalse(plant + " on " + substrate, NativeBlockProperties.canPlaceOnto(plant, substrate));
            }
        }
        for (Block fungus : new Block[]{Blocks.CRIMSON_FUNGUS, Blocks.WARPED_FUNGUS}) {
            for (Block substrate : new Block[]{Blocks.CRIMSON_NYLIUM, Blocks.WARPED_NYLIUM, Blocks.SOUL_SOIL}) {
                assertTrue(fungus + " on " + substrate, NativeBlockProperties.canPlaceOnto(fungus, substrate));
            }
        }
    }

    @Test
    public void speleothemTipsReceivePostLoadUpdates() {
        for (Block block : new Block[]{Blocks.SULFUR_SPIKE, Blocks.POINTED_DRIPSTONE, Blocks.ICICLE}) {
            for (SpeleothemThickness thickness : SpeleothemThickness.values()) {
                assertEquals(thickness == SpeleothemThickness.TIP,
                        NativeBlockProperties.isUpdatable(block.defaultBlockState()
                                .setValue(SpeleothemBlock.THICKNESS, thickness)));
            }
        }
        assertFalse(NativeBlockProperties.isUpdatable(Blocks.STONE.defaultBlockState()));
    }

    @Test
    public void iceCrystalsAreLitAndIceMasonryIsNot() {
        assertTrue(NativeBlockProperties.isLit(Blocks.ICE_CRYSTAL.defaultBlockState()));
        for (Block block : new Block[]{Blocks.BRITTLE_ICE, Blocks.PACKED_ICE_BRICKS, Blocks.POLISHED_CALCITE,
                Blocks.SNOW_BRICKS, Blocks.CHISELED_PACKED_ICE}) {
            assertFalse(NativeBlockProperties.isLit(block.defaultBlockState()));
            assertFalse(NativeBlockProperties.isUpdatable(block.defaultBlockState()));
        }
    }
    @Test
    public void nativeSpikesUseModdedSupportFaces() {
        ModdedDecoratorHooks hooks = new ModdedDecoratorHooks();
        DecoratorPlatformHooks.Bindings previous = DecoratorPlatformHooks.bind(hooks, hooks);
        try {
            for (String material : new String[]{"minecraft:sulfur_spike", "minecraft:pointed_dripstone"}) {
                for (boolean upward : new boolean[]{true, false}) {
                    Hunk<NativeBlockState> output = Hunk.newArrayHunk(1, 3, 1);
                    NativeBlockState spike = ModdedBlockResolution.BLOCKS.get(material
                            + "[vertical_direction=" + (upward ? "up" : "down") + ",thickness=tip]");
                    int supportY = upward ? 0 : 2;
                    output.set(0, 1, 0, spike);
                    output.set(0, supportY, 0, ModdedBlockResolution.BLOCKS.get("minecraft:stone_slab[type=top]"));
                    assertEquals(upward, IrisSpeleothems.isSupported(spike, output, 0, 0, 1));
                    output.set(0, supportY, 0, ModdedBlockResolution.BLOCKS.get("minecraft:stone_slab[type=bottom]"));
                    assertEquals(!upward, IrisSpeleothems.isSupported(spike, output, 0, 0, 1));
                }
            }
        } finally {
            DecoratorPlatformHooks.restore(previous);
        }
    }

}
