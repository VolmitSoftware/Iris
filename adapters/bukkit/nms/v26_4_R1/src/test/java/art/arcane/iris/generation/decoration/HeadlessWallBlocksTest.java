package art.arcane.iris.generation.decoration;

import art.arcane.iris.modded.ModdedDecoratorHooks;
import art.arcane.iris.probe.HeadlessNativeBootstrap;
import art.arcane.volmlib.nativelib.minecraft26_2.modded.ModdedBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Every block a WALL decorator accepts has to survive on a real stone wall by the server's own rule. */
public final class HeadlessWallBlocksTest {
    private static final BlockPos SPOT = new BlockPos(0, 64, 0);

    private DecoratorPlatformHooks.Bindings hooks;

    @BeforeClass
    public static void bootstrap() {
        HeadlessNativeBootstrap.initialize();
    }

    @Before
    public void bindSturdiness() {
        hooks = DecoratorPlatformHooks.bind(null, new ModdedDecoratorHooks());
    }

    @After
    public void restoreSturdiness() {
        DecoratorPlatformHooks.restore(hooks);
    }

    @Test
    public void everyAcceptedVanillaBlockSurvivesOnItsWall() {
        List<String> broken = new ArrayList<>();
        int accepted = 0;
        for (Block block : BuiltInRegistries.BLOCK) {
            // Paper's chorus plant reads Paper's global configuration, which only a running server loads.
            if (block == Blocks.CHORUS_PLANT || block.defaultBlockState().isAir()) {
                continue;
            }
            for (WallSide side : WallSide.values()) {
                NativeBlockState hung = WallBlocks.attach(wrap(block), side.bit(), side);
                if (hung == null) {
                    continue;
                }
                accepted++;
                if (!survives((BlockState) hung.nativeHandle(), side)) {
                    broken.add(hung.key() + " with its wall to the " + side.direction());
                }
            }
        }
        assertEquals(String.join("\n", broken), 0, broken.size());
        assertEquals("the four sides must agree", 0, accepted % 4);
    }

    @Test
    public void theBlocksCavesGrowOnTheirWallsAreAccepted() {
        for (Block block : new Block[]{Blocks.AMETHYST_CLUSTER, Blocks.SMALL_AMETHYST_BUD, Blocks.SHELF_MUSHROOM, Blocks.GLOW_LICHEN,
                Blocks.VINE, Blocks.SCULK_VEIN, Blocks.RESIN_CLUMP, Blocks.LADDER, Blocks.FIRE_CORAL_WALL_FAN, Blocks.STONE_BUTTON,
                Blocks.LEVER, Blocks.TRIPWIRE_HOOK, Blocks.WALL_TORCH, Blocks.PACKED_ICE, Blocks.AMETHYST_BLOCK, Blocks.BASALT,
                Blocks.IRON_CHAIN, Blocks.AZALEA_LEAVES, Blocks.STONE_SLAB}) {
            for (WallSide side : WallSide.values()) {
                assertNotNull(block + " on the " + side, WallBlocks.attach(wrap(block), side.bit(), side));
            }
        }
    }

    @Test
    public void blocksThatStandOrHangAreRefused() {
        for (Block block : new Block[]{Blocks.POINTED_DRIPSTONE, Blocks.LANTERN, Blocks.TORCH, Blocks.BROWN_MUSHROOM, Blocks.CAVE_VINES,
                Blocks.WEEPING_VINES, Blocks.HANGING_ROOTS, Blocks.SPORE_BLOSSOM, Blocks.BIG_DRIPLEAF, Blocks.SMALL_DRIPLEAF, Blocks.SAND,
                Blocks.MOSS_CARPET, Blocks.PALE_MOSS_CARPET, Blocks.PINK_PETALS, Blocks.SNOW, Blocks.COCOA, Blocks.FIRE_CORAL_FAN}) {
            for (WallSide side : WallSide.values()) {
                assertNull(block + " on the " + side, WallBlocks.attach(wrap(block), side.bit(), side));
            }
        }
    }

    private static boolean survives(BlockState state, WallSide side) {
        LevelReader level = mock(LevelReader.class);
        BlockPos wall = SPOT.offset(side.offsetX(), 0, side.offsetZ());
        when(level.getBlockState(any())).thenAnswer(asked ->
                (asked.getArgument(0).equals(wall) ? Blocks.STONE : Blocks.AIR).defaultBlockState());
        when(level.getFluidState(any())).thenAnswer(asked -> Blocks.AIR.defaultBlockState().getFluidState());
        return state.canSurvive(level, SPOT);
    }

    private static NativeBlockState wrap(Block block) {
        return ModdedBlockState.deferred(block.defaultBlockState(), Map.of(), "iris:test");
    }
}
