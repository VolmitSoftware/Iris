/*
 * Iris is a World Generator for Minecraft Servers
 * Copyright (c) 2026 Arcane Arts (Volmit Software)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package art.arcane.iris.structure.layout;

import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.GroundColumn.Kind;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.iris.testsupport.RecordedWorld;
import art.arcane.iris.testsupport.RecordedWorld.Cell;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class LoadedGroundTest {
    private static final int GROUND = 70;
    private static final NativeBlockState STONE = block(true, false, false);
    private static final NativeBlockState TREE = block(true, true, false);
    private static final NativeBlockState WATER = block(false, false, true);
    private static final NativeBlockState AIR = block(false, false, false);
    private static final NativeBlockState ICE = block(true, false, false);
    private final IObjectPlacer world = mock(IObjectPlacer.class);
    private final List<Runnable> chunkTasks = new ArrayList<>();
    private RecordedWorld land;

    /** Ground at 70 with a lake over x 0 to 7, up to 73, and an oak standing at 20, 4. */
    @Before
    public void fillWorld() {
        new GameLikeBlocks().bind();
        land = new RecordedWorld();
        when(world.getHighest(anyInt(), anyInt(), any(), eq(false))).thenAnswer(call -> {
            int x = call.getArgument(0);
            return isLake(x) ? 73 : isTree(x, call.getArgument(1)) ? 78 : GROUND + Math.floorDiv(x, 16);
        });
        when(world.get(anyInt(), anyInt(), anyInt())).thenAnswer(call -> {
            int x = call.getArgument(0);
            int y = call.getArgument(1);
            int ground = GROUND + Math.floorDiv(x, 16);
            if (y <= ground) {
                return STONE;
            }
            if (isLake(x) && y <= 73) {
                return WATER;
            }
            return isTree(x, call.getArgument(2)) && y <= 78 ? TREE : AIR;
        });
    }

    @After
    public void unbind() {
        IrisPlatforms.unbind();
    }

    /** The lake under two blocks of ice, and a sheet of ice on dry land from x 9 to 12. */
    @Test
    public void aFrozenLakeIsWaterAndIceOnLandIsGround() {
        when(ICE.key()).thenReturn("minecraft:packed_ice");
        when(world.getHighest(anyInt(), anyInt(), any(), eq(false))).thenReturn(74);
        when(world.get(anyInt(), anyInt(), anyInt())).thenAnswer(call -> {
            int x = call.getArgument(0);
            int y = call.getArgument(1);
            if (y <= GROUND) {
                return STONE;
            }
            return isLake(x) && y <= 74 ? y > 72 ? ICE : WATER : x > 8 && x < 13 && y <= 72 ? ICE : AIR;
        });
        CompletableFuture<LoadedGround> reading = read();
        chunkTasks.forEach(Runnable::run);
        LoadedGround ground = reading.join();

        assertTrue(ground.isWater(3, -5));
        assertEquals("one walks on the ice", 74, ground.waterSurface(3, -5));
        assertEquals("the lake bed", GROUND, ground.ground(3, -5));
        assertFalse(ground.isWater(10, 5));
        assertEquals("a sheet of ice", 72, ground.ground(10, 5));
    }

    private static boolean isLake(int x) {
        return x >= 0 && x < 8;
    }

    private static boolean isTree(int x, int z) {
        return x == 20 && z == 4;
    }

    @Test
    public void everyChunkIsReadOnItsOwnThreadAndTheGroundIsKnownAfterwards() {
        CompletableFuture<LoadedGround> reading = read();
        verifyNoInteractions(world);
        assertEquals(9, chunkTasks.size());
        for (Runnable task : chunkTasks) {
            assertFalse(reading.isDone());
            task.run();
        }
        LoadedGround ground = reading.join();
        clearInvocations(world);

        assertEquals("under a tree", GROUND + 1, ground.ground(20, 4));
        assertEquals("dry", LayoutTerrain.DRY, ground.waterSurface(20, 4));
        assertEquals("the lake bed", GROUND, ground.ground(3, -5));
        assertEquals("the lake", 73, ground.waterSurface(3, -5));
        assertEquals("the lowest corner", GROUND - 1, ground.ground(-16, -16));
        verifyNoInteractions(world);
    }

    @Test
    public void columnsFartherOutCountAsTheNearestOneThatWasRead() {
        CompletableFuture<LoadedGround> reading = read();
        chunkTasks.forEach(Runnable::run);
        LoadedGround ground = reading.join();

        assertEquals(ground.ground(31, 5), ground.ground(400, 5));
        assertEquals(ground.ground(-16, 31), ground.ground(-17, 90));
    }

    @Test
    public void aChunkThatCanNotBeReadFailsTheWholeArea() {
        CompletableFuture<LoadedGround> reading = read();
        when(world.getHighest(anyInt(), anyInt(), any(), eq(false))).thenThrow(new IllegalStateException("unloaded"));
        chunkTasks.forEach(Runnable::run);
        assertThrows(CompletionException.class, reading::join);

        assertTrue(LoadedGround.read(world, null, null, 0, 0, 0, 0, 100, (chunkX, chunkZ, turn, task) -> false).isCompletedExceptionally());
    }

    /** Fallen trunks, bamboo and giant mushrooms, in a world nothing is recorded in. */
    @Test
    public void whatGrowsOnTheGroundIsNotTheGround() {
        for (String plant : List.of("oak_log[axis=x]", "oak_leaves", "bamboo", "cactus", "mushroom_stem", "red_mushroom_block", "mangrove_roots", "nether_wart_block")) {
            land.build(3, RecordedWorld.LAND + 1, 3, "minecraft:" + plant);
            land.build(3, RecordedWorld.LAND + 9, 3, "minecraft:" + plant);
            assertEquals(plant, RecordedWorld.LAND, land(null).ground(3, 3));
        }
        land.build(3, RecordedWorld.LAND + 9, 3, "minecraft:stone_bricks");
        assertEquals("what a player built", RecordedWorld.LAND + 9, land(null).ground(3, 3));
    }

    /** The packs have trees of terracotta, wool and concrete. */
    @Test
    public void theGroundIsUnderARecordedTreeWhateverItIsMadeOf() {
        for (int x = 2; x <= 4; x++) {
            for (int z = 2; z <= 4; z++) {
                for (int y = RecordedWorld.LAND + 1; y <= RecordedWorld.LAND + 40; y++) {
                    land.grow(new Cell(x, y, z), "minecraft:brown_terracotta", "trees/great@5");
                }
            }
        }
        land.grow(new Cell(9, RecordedWorld.LAND + 30, 3), "minecraft:oak_fence", "trees/great@5");
        LoadedGround ground = land(land.getEngine());

        for (int x = 0; x <= 10; x++) {
            assertEquals("at x " + x, RecordedWorld.LAND, ground.ground(x, 3));
        }
    }

    /** On a slope the uphill side of a thick trunk stands in the ground. */
    @Test
    public void aTrunkSunkIntoTheGroundLeavesNoPit() {
        for (int y = RecordedWorld.LAND - 5; y <= RecordedWorld.LAND + 20; y++) {
            land.grow(new Cell(3, y, 3), y % 2 == 0 ? RecordedWorld.LOG : "minecraft:brown_terracotta", "trees/great@5");
        }
        assertEquals(RecordedWorld.LAND, land(land.getEngine()).ground(3, 3));

        for (int y = RecordedWorld.LAND - 2; y <= RecordedWorld.LAND + 20; y++) {
            land.build(3, y, 3, RecordedWorld.AIR);
        }
        assertEquals("felled, and dug out down to its roots", RecordedWorld.LAND - 3, land(land.getEngine()).ground(3, 3));
    }

    @Test
    public void theLandOfTheCurrentPackSaysNothingAboutAChunkOfAnOlderOne() {
        for (int y = RecordedWorld.LAND - 5; y <= RecordedWorld.LAND + 20; y++) {
            land.grow(new Cell(3, y, 3), RecordedWorld.LOG, "trees/great@5");
        }
        land.updatePack();
        assertEquals(RecordedWorld.LAND - 6, land(land.getEngine()).ground(3, 3));
    }

    /** Sinkholes: an empty one, one with a pond and one with a lava pool. */
    @Test
    public void aCaveThatOpensInTheLandIsAMouthAtTheHeightOfTheLand() {
        for (int x : new int[]{3, 6, 9}) {
            land.cave(x, 3, RecordedWorld.LAND - 8, RecordedWorld.LAND);
        }
        land.build(6, RecordedWorld.LAND - 8, 3, "minecraft:water[level=0]");
        land.build(9, RecordedWorld.LAND - 8, 3, "minecraft:lava[level=0]");
        LoadedGround ground = land(land.getEngine());

        for (int x : new int[]{3, 6, 9}) {
            assertTrue("at x " + x, ground.isMouth(x, 3));
            assertEquals("at x " + x, RecordedWorld.LAND, ground.ground(x, 3));
            assertFalse("at x " + x, ground.isWater(x, 3));
            assertEquals("minecraft:grass_block", ground.carved(x, RecordedWorld.LAND, 3).key());
            assertEquals("minecraft:stone", ground.carved(x, RecordedWorld.LAND - 8, 3).key());
            assertNull("the cave floor is still there", ground.carved(x, RecordedWorld.LAND - 9, 3));
        }
        assertFalse(ground.isMouth(4, 3));
        assertNull(ground.carved(4, RecordedWorld.LAND, 3));
    }

    /** The game's own lava lakes come after the caves of the seed, and leave the air of a cave over them. */
    @Test
    public void aLavaLakeInTheLandIsAMouthButNoPoolOrPitOfAPlayer() {
        for (int y = RecordedWorld.LAND - 5; y <= RecordedWorld.LAND; y++) {
            land.build(9, y, 3, "minecraft:lava[level=0]");
        }
        for (int y = RecordedWorld.LAND - 5; y <= RecordedWorld.LAND + 2; y++) {
            land.build(3, y, 3, y < RecordedWorld.LAND - 2 ? "minecraft:lava[level=0]" : RecordedWorld.CAVE_AIR);
            land.build(6, y, 3, y < RecordedWorld.LAND - 2 ? RecordedWorld.CAVE_AIR : RecordedWorld.AIR);
        }
        LoadedGround ground = land(land.getEngine());

        assertTrue(ground.isMouth(3, 3));
        assertEquals(RecordedWorld.LAND, ground.ground(3, 3));
        assertEquals("minecraft:stone", ground.carved(3, RecordedWorld.LAND - 5, 3).key());
        assertFalse(ground.isMouth(6, 3));
        assertEquals("dug down to a cave", RecordedWorld.LAND - 6, ground.ground(6, 3));
        assertFalse("filled with lava to the brim", ground.isMouth(9, 3));
    }

    @Test
    public void aSinkholeBesideAStreetIsFilledWithTheLandThatWasThere() {
        for (int x = 8; x <= 10; x++) {
            land.cave(x, 5, RecordedWorld.LAND - 8, RecordedWorld.LAND);
        }
        land.build(9, RecordedWorld.LAND - 8, 5, "minecraft:lava[level=0]");
        LoadedGround ground = land(land.getEngine());
        GroundWorks works = new GroundWorks();
        for (int x = 2; x <= 13; x++) {
            works.set(x, 2, new GroundColumn(RecordedWorld.LAND, Kind.GROUND, GroundSurface.NATURAL, 3));
        }
        for (long mouth : new CaveMouths(works, ground, new LayoutBounds(0, 0, 15, 15)).columns().toLongArray()) {
            int x = GroundWorks.x(mouth);
            int z = GroundWorks.z(mouth);
            works.set(x, z, new GroundColumn(ground.ground(x, z), Kind.GROUND, GroundSurface.NATURAL, 0));
        }

        GroundWriter.write(MockPackData.create(), works, ground, new PlacerGroundSpace(land, ground), 1);

        for (int x = 8; x <= 10; x++) {
            for (int y = RecordedWorld.LAND - 9; y <= RecordedWorld.LAND; y++) {
                assertEquals("at " + x + "," + y, land.at(1, y, 5), land.at(x, y, 5));
            }
        }
        land.undo();
        assertEquals("undone", RecordedWorld.AIR, land.at(8, RecordedWorld.LAND, 5));
    }

    @Test
    public void aPitSomebodyDugStaysGroundAsItIsAndSoDoesAMouthSomebodyFilled() {
        for (int y = RecordedWorld.LAND - 5; y <= RecordedWorld.LAND; y++) {
            land.build(3, y, 3, RecordedWorld.AIR);
        }
        land.cave(9, 3, RecordedWorld.LAND - 8, RecordedWorld.LAND);
        land.build(9, RecordedWorld.LAND, 3, "minecraft:stone_bricks");
        LoadedGround ground = land(land.getEngine());

        assertFalse(ground.isMouth(3, 3));
        assertEquals(RecordedWorld.LAND - 6, ground.ground(3, 3));
        assertFalse(ground.isMouth(9, 3));
        assertEquals(RecordedWorld.LAND, ground.ground(9, 3));
    }

    @Test
    public void theCavesOfTheCurrentPackSayNothingAboutAChunkOfAnOlderOne() {
        land.cave(3, 3, RecordedWorld.LAND - 8, RecordedWorld.LAND);
        land.cave(6, 3, RecordedWorld.LAND - 8, RecordedWorld.LAND - 1);
        land.updatePack();
        LoadedGround ground = land(land.getEngine());

        assertFalse(ground.isMouth(3, 3));
        assertEquals(RecordedWorld.LAND - 9, ground.ground(3, 3));
        assertEquals(0, ground.hole(6, RecordedWorld.LAND, 3));
    }

    @Test
    public void aCaveRightUnderTheLandIsAHoleUnlessTheGroundWasChanged() {
        for (int x : new int[]{3, 6, 9}) {
            land.cave(x, 3, RecordedWorld.LAND - 8, RecordedWorld.LAND - 2);
        }
        land.build(6, RecordedWorld.LAND, 3, RecordedWorld.AIR);
        land.build(9, RecordedWorld.LAND + 1, 3, "minecraft:dirt");
        LoadedGround ground = land(land.getEngine());

        assertEquals(7, ground.hole(3, RecordedWorld.LAND, 3));
        assertEquals("a floor laid lower", 4, ground.hole(3, RecordedWorld.LAND - 5, 3));
        assertEquals("firm ground", 0, ground.hole(4, RecordedWorld.LAND, 3));
        assertEquals("dug", 0, ground.hole(6, RecordedWorld.LAND, 3));
        assertEquals("raised", 0, ground.hole(9, RecordedWorld.LAND + 1, 3));
        assertFalse(ground.isMouth(3, 3));
    }

    private LoadedGround land(Engine engine) {
        return LoadedGround.read(land, engine, null, 0, 0, 0, RecordedWorld.BOTTOM, 200, (chunkX, chunkZ, turn, task) -> {
            task.run();
            return true;
        }).join();
    }

    private CompletableFuture<LoadedGround> read() {
        return LoadedGround.read(world, null, null, 0, 0, 1, 0, 100, (chunkX, chunkZ, turn, task) -> {
            assertEquals(chunkTasks.size(), turn);
            return chunkTasks.add(task);
        });
    }

    private static NativeBlockState block(boolean solid, boolean tree, boolean water) {
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.key()).thenReturn("minecraft:stone");
        when(state.isSolid()).thenReturn(solid);
        when(state.isTreeBlock()).thenReturn(tree);
        when(state.isWater()).thenReturn(water);
        when(state.isAirOrFluid()).thenReturn(!solid);
        return state;
    }
}
