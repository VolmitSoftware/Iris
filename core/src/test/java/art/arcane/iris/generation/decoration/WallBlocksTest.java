package art.arcane.iris.generation.decoration;

import art.arcane.iris.testsupport.PlantBlockState;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class WallBlocksTest {
    private static final Set<String> FULL_BLOCKS = Set.of("minecraft:packed_ice", "minecraft:basalt", "minecraft:observer", "minecraft:sand",
            "minecraft:stone", "minecraft:brown_mushroom_block");

    private DecoratorPlatformHooks.Bindings hooks;

    @Before
    public void bindSturdiness() {
        hooks = DecoratorPlatformHooks.bind(null, (NativeBlockState surface, boolean upward) -> FULL_BLOCKS.contains(surface.materialKey()));
    }

    @After
    public void restoreSturdiness() {
        DecoratorPlatformHooks.restore(hooks);
    }

    @Test
    public void directionalBlocksPointAwayFromTheWall() {
        assertAttached("minecraft:amethyst_cluster[facing=south,waterlogged=false]", "minecraft:amethyst_cluster[facing=up,waterlogged=false]", WallSide.NORTH);
        assertAttached("minecraft:ladder[facing=west,waterlogged=false]", "minecraft:ladder[facing=north,waterlogged=false]", WallSide.EAST);
        assertAttached("minecraft:fire_coral_wall_fan[facing=north,waterlogged=true]", "minecraft:fire_coral_wall_fan[facing=east,waterlogged=true]", WallSide.SOUTH);
        assertAttached("minecraft:tripwire_hook[attached=false,facing=east,powered=false]", "minecraft:tripwire_hook[attached=false,facing=north,powered=false]", WallSide.WEST);
        assertAttached("minecraft:observer[facing=east,powered=false]", "minecraft:observer[facing=down,powered=false]", WallSide.WEST);
    }

    @Test
    public void buttonsAndLeversTakeTheirWallFace() {
        assertAttached("minecraft:stone_button[face=wall,facing=west,powered=false]", "minecraft:stone_button[face=floor,facing=north,powered=false]", WallSide.EAST);
    }

    @Test
    public void stairsKeepTheirBackToTheWall() {
        assertAttached("minecraft:stone_stairs[facing=east,half=top,shape=straight]", "minecraft:stone_stairs[facing=north,half=top,shape=straight]", WallSide.EAST);
    }

    @Test
    public void vineLikeBlocksClingToEveryWallThatCarriesThem() {
        PlantBlockState lichen = PlantBlockState.of("minecraft:glow_lichen[down=true,east=false,north=true,south=false,up=true,waterlogged=false,west=false]");
        assertEquals("minecraft:glow_lichen[down=false,east=true,north=false,south=false,up=false,waterlogged=false,west=false]",
                WallBlocks.attach(lichen, WallSide.EAST.bit(), WallSide.EAST).key());
        assertEquals("minecraft:glow_lichen[down=false,east=true,north=false,south=true,up=false,waterlogged=false,west=false]",
                WallBlocks.attach(lichen, WallSide.EAST.bit() | WallSide.SOUTH.bit(), WallSide.EAST).key());
        PlantBlockState vine = PlantBlockState.of("minecraft:vine[east=false,north=false,south=false,up=false,west=false]");
        assertEquals("minecraft:vine[east=false,north=false,south=false,up=false,west=true]",
                WallBlocks.attach(vine, WallSide.WEST.bit(), WallSide.WEST).key());
    }

    @Test
    public void axisBlocksPointOutOfTheWallUnlessTheyAreFull() {
        assertAttached("minecraft:iron_chain[axis=z,waterlogged=false]", "minecraft:iron_chain[axis=y,waterlogged=false]", WallSide.NORTH);
        assertAttached("minecraft:iron_chain[axis=x,waterlogged=false]", "minecraft:iron_chain[axis=y,waterlogged=false]", WallSide.WEST);
        assertAttached("minecraft:basalt[axis=y]", "minecraft:basalt[axis=y]", WallSide.WEST);
    }

    @Test
    public void fullBlocksLeavesAndSlabsStayAsTheyAre() {
        for (String key : new String[]{"minecraft:packed_ice", "minecraft:azalea_leaves[distance=7,persistent=true,waterlogged=false]",
                "minecraft:stone_slab[type=top,waterlogged=false]", "minecraft:brown_mushroom_block[down=true,east=true,north=true,south=true,up=true,west=true]"}) {
            PlantBlockState state = PlantBlockState.of(key);
            assertSame(state, WallBlocks.attach(state, WallSide.NORTH.bit() | WallSide.WEST.bit(), WallSide.NORTH));
        }
    }

    @Test
    public void blocksThatNeedAFloorOrACeilingAreRefused() {
        for (String key : new String[]{"minecraft:pointed_dripstone[thickness=tip,vertical_direction=up,waterlogged=false]",
                "minecraft:sulfur_spike[thickness=tip,vertical_direction=down,waterlogged=false]", "minecraft:lantern[hanging=true,waterlogged=false]",
                "minecraft:torch", "minecraft:brown_mushroom", "minecraft:cave_vines[age=1,berries=true]", "minecraft:hanging_moss[tip=true]",
                "minecraft:big_dripleaf[facing=north,tilt=none,waterlogged=false]", "minecraft:small_dripleaf[facing=north,half=lower,waterlogged=false]",
                "minecraft:pink_petals[facing=north,flower_amount=1]", "minecraft:leaf_litter[facing=north,segment_amount=1]",
                "minecraft:pale_moss_carpet[bottom=true,east=none,north=low,south=none,west=tall]", "minecraft:sand",
                "minecraft:repeater[delay=1,facing=north,locked=false,powered=false]", "minecraft:comparator[facing=north,mode=compare,powered=false]",
                "minecraft:big_dripleaf_stem[facing=north,waterlogged=false]", "minecraft:attached_melon_stem[facing=north]",
                "minecraft:attached_pumpkin_stem[facing=north]", "minecraft:piston_head[facing=north,short=false,type=normal]",
                "minecraft:cocoa[age=0,facing=north]", "minecraft:fire[age=0,east=false,north=false,south=false,up=false,west=false]"}) {
            assertNull(key, WallBlocks.attach(PlantBlockState.of(key), WallSide.NORTH.bit(), WallSide.NORTH));
        }
    }

    private static void assertAttached(String expected, String palette, WallSide side) {
        assertEquals(expected, WallBlocks.attach(PlantBlockState.of(palette), side.bit(), side).key());
    }
}
