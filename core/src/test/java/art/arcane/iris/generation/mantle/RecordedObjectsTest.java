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

package art.arcane.iris.generation.mantle;

import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.FlatLayoutTerrain;
import art.arcane.iris.structure.layout.GroundColumn;
import art.arcane.iris.structure.layout.GroundColumn.Kind;
import art.arcane.iris.structure.layout.GroundRun;
import art.arcane.iris.structure.layout.GroundSurface;
import art.arcane.iris.structure.layout.GroundWorks;
import art.arcane.iris.testsupport.RecordedWorld;
import art.arcane.iris.testsupport.RecordedWorld.Cell;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static art.arcane.iris.testsupport.RecordedWorld.AIR;
import static art.arcane.iris.testsupport.RecordedWorld.CROWN;
import static art.arcane.iris.testsupport.RecordedWorld.LAND;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class RecordedObjectsTest {
    private static final String OAK = "trees/oak@5";
    private static final RecordedObjects.Chunks LOADED = (chunkX, chunkZ) -> CompletableFuture.completedFuture(null);

    private RecordedWorld world;

    @Before
    public void setUp() {
        new GameLikeBlocks().bind();
        world = new RecordedWorld();
    }

    @After
    public void unbind() {
        IrisPlatforms.unbind();
    }

    /** A wall runs north to south along x 0. */
    @Test
    public void aTreeRootedBesideAWallGoesWithItsTrunkAndCrown() {
        world.tree(5, 4, OAK);
        world.tree(40, 4, "trees/oak@6");
        Map<Cell, String> other = world.standing(30, 50);

        clear(strip(0), LOADED);

        assertEquals("nothing of the tree is left", Map.of(), world.standing(-20, 20));
        assertEquals("a tree the wall does not meet", other, world.standing(30, 50));
    }

    /** A tower reaches higher than its ground is cleared, and stands on a column nothing else shapes. */
    @Test
    public void aTreeWhoseCrownATowerMeetsGoesWhole() {
        world.tree(5, 4, OAK);
        GroundWorks tower = new GroundWorks();
        tower.raise(0, 4, new GroundRun(LAND + 1, CROWN + 1, null, BlockShape.FULL, 0));

        clear(tower, LOADED);

        assertEquals(Map.of(), world.standing(-20, 20));
    }

    /** Streets with houses between them: the works leave columns out, over which the crown stayed. */
    @Test
    public void noPieceOfACrownFloatsBetweenTwoStreets() {
        world.tree(5, 4, OAK);

        clear(strip(3, 8), LOADED);

        assertEquals(Map.of(), world.standing(-20, 20));
    }

    @Test
    public void aTreeThatReachesFartherIsFollowedIntoChunksThatAreLoadedForIt() {
        world.tree(12, 4, OAK);
        Set<String> loaded = new HashSet<>();

        clear(strip(8), (chunkX, chunkZ) -> {
            loaded.add(chunkX + "," + chunkZ);
            return CompletableFuture.completedFuture(null);
        });

        assertEquals(Map.of(), world.standing(-20, 40));
        assertTrue("the crown reaches the next chunk", loaded.contains("1,0"));
        assertTrue("it may go on beside that one", loaded.contains("2,0"));
        assertFalse("nothing leads there", loaded.contains("4,0"));
    }

    @Test
    public void whatIsRecordedOnceItsChunkIsGeneratedGoesToo() {
        world.tree(12, 4, OAK);
        Map<Cell, String> late = world.standing(16, 40);
        late.keySet().forEach(world::ungrow);

        clear(strip(8), (chunkX, chunkZ) -> {
            if (chunkX == 1 && chunkZ == 0) {
                late.forEach((cell, block) -> world.grow(cell, block, OAK));
            }
            return CompletableFuture.completedFuture(null);
        });

        assertEquals(Map.of(), world.standing(-20, 40));
    }

    @Test
    public void aTreeStaysWholeWhenAChunkItReachesCanNotBeLoaded() {
        world.tree(12, 4, OAK);
        Map<Cell, String> whole = world.standing(-20, 40);

        assertThrows(CompletionException.class, () -> clear(strip(8), (chunkX, chunkZ) -> chunkX == 1
                ? CompletableFuture.failedFuture(new IllegalStateException("no chunk")) : CompletableFuture.completedFuture(null)));

        assertEquals(whole, world.standing(-20, 40));
    }

    @Test
    public void anUndoneTreeIsFoundAgain() {
        world.tree(5, 4, OAK);
        Map<Cell, String> grown = world.standing(-20, 20);
        clear(strip(0), LOADED);

        world.undo();
        assertEquals(grown, world.standing(-20, 20));

        clear(strip(0), LOADED);
        assertEquals("placed a second time", Map.of(), world.standing(-20, 20));
    }

    @Test
    public void aTrunkSunkIntoTheGroundLeavesGroundAndARootInACaveLeavesTheCave() {
        world.tree(5, 4, OAK);
        for (int y = LAND - 8; y <= LAND; y++) {
            world.grow(new Cell(5, y, 4), RecordedWorld.LOG, OAK);
        }
        for (int x = 3; x <= 7; x++) {
            for (int z = 2; z <= 6; z++) {
                for (int y = LAND - 8; y <= LAND - 5; y++) {
                    if (x != 5 || z != 4) {
                        world.build(x, y, z, AIR);
                    }
                }
            }
        }

        clear(strip(0), LOADED);

        assertEquals("minecraft:grass_block", world.at(5, LAND, 4));
        assertEquals("minecraft:dirt", world.at(5, LAND - 1, 4));
        assertEquals("minecraft:stone", world.at(5, LAND - 4, 4));
        for (int y = LAND - 8; y <= LAND - 5; y++) {
            assertEquals("the cave at " + y, AIR, world.at(5, y, 4));
        }
    }

    @Test
    public void whatAPlayerBuiltWhereATreeStoodIsLeftAlone() {
        world.tree(5, 4, OAK);
        world.standing(-20, 20).keySet().forEach(cell -> world.build(cell.x(), cell.y(), cell.z(), AIR));
        world.build(5, LAND + 1, 4, "minecraft:stone_bricks");
        world.build(0, CROWN, 4, "minecraft:stone_bricks");
        Map<Cell, String> built = world.standing(-20, 20);

        clear(strip(0), LOADED);

        assertEquals(built, world.standing(-20, 20));
    }

    @Test
    public void snowOnACrownGoesWithIt() {
        world.tree(5, 4, OAK);
        world.build(5, CROWN + 3, 4, "minecraft:snow[layers=1]");

        clear(strip(0), LOADED);

        assertEquals(Map.of(), world.standing(-20, 20));
    }

    /** The packs have trees of terracotta and wool, giant mushrooms, cacti and boulders. */
    @Test
    public void aBuildingTakesEveryObjectItMeetsWhateverItIsMadeOf() {
        for (String block : List.of(RecordedWorld.LOG, "minecraft:brown_terracotta", "minecraft:red_mushroom_block", "minecraft:cactus[age=0]", "minecraft:andesite")) {
            for (int y = LAND + 1; y < LAND + 5; y++) {
                world.grow(new Cell(5, y, 4), block, "objects/one@7");
                world.grow(new Cell(6, y, 4), block, "objects/one@7");
            }
            cut(5, LAND + 2, 4);

            assertEquals(block, Map.of(), world.standing(-20, 20));
        }
    }

    /** Where two trees cross only the later one is recorded, so the other can not get back what it had there. */
    @Test
    public void aCrownWhoseTrunkRanThroughTheRemovedTreeGoesWithIt() {
        world.tree(20, 4, "trees/oak@6");
        world.tree(40, 4, "trees/oak@7");
        for (int x = 5; x <= 20; x++) {
            world.grow(new Cell(x, LAND + 4, 4), RecordedWorld.LOG, OAK);
        }
        Map<Cell, String> other = world.standing(30, 50);

        clear(strip(5), LOADED);

        assertEquals(Map.of(), world.standing(-20, 29));
        assertEquals("a tree that stands on its own", other, world.standing(30, 50));
        world.undo();
        assertEquals(RecordedWorld.LOG, world.at(20, LAND + 1, 4));
    }

    @Test
    public void leavesThatHungOnTheRemovedTreeGoWithoutTheirOwn() {
        world.tree(20, 4, "trees/oak@6");
        Map<Cell, String> kept = world.standing(-20, 40);
        world.grow(new Cell(28, CROWN, 4), "minecraft:oak_leaves[distance=1]", "trees/oak@6");
        for (int y = LAND + 1; y <= CROWN; y++) {
            world.grow(new Cell(27, y, 4), RecordedWorld.LOG, OAK);
        }

        clear(strip(27), LOADED);

        assertEquals(kept, world.standing(-20, 40));
    }

    /** The removed trunk ran through a branch, whose end then hung in the air among a few leaves. */
    @Test
    public void theEndOfABranchTheRemovedTreeCutGoesWithTheLeavesAroundIt() {
        world.tree(20, 4, "trees/oak@6");
        Cell knot = new Cell(24, CROWN + 2, 7);
        world.grow(knot, RecordedWorld.LOG, "trees/oak@6");
        for (int y = LAND + 1; y <= CROWN + 2; y++) {
            world.grow(new Cell(16, y, 4), RecordedWorld.LOG, OAK);
        }

        cut(16, LAND + 2, 4);

        Map<Cell, String> left = world.standing(-20, 40);
        for (int x = 14; x <= 26; x++) {
            assertEquals("the branch at " + x, x > 16, left.containsKey(new Cell(x, CROWN + 1, 4)));
        }
        assertFalse("leaves of the end", left.containsKey(new Cell(14, CROWN, 1)));
        assertTrue("leaves of the crown", left.containsKey(new Cell(20, CROWN, 1)));
        assertTrue("the trunk", left.containsKey(new Cell(20, LAND + 1, 4)));
        assertTrue("wood the tree had among its leaves", left.containsKey(knot));
    }

    @Test
    public void aTreeWhoseCutTrunkIsHeldByLeavesOrVinesOnlyGoesWhole() {
        for (String held : List.of("minecraft:oak_leaves[distance=1]", "minecraft:vine[north=true]")) {
            world = new RecordedWorld();
            world.tree(20, 4, "trees/oak@6");
            for (int y = LAND + 2; y <= LAND + 6; y++) {
                world.grow(new Cell(21, y, 4), held, "trees/oak@6");
            }
            for (int x = 5; x <= 20; x++) {
                world.grow(new Cell(x, LAND + 4, 4), RecordedWorld.LOG, OAK);
            }

            clear(strip(5), LOADED);

            assertEquals(held, Map.of(), world.standing(-20, 40));
        }
    }

    /** The removed tree had taken the place of the other trunk, down to the ground. */
    @Test
    public void leavesAndVinesDownToTheGroundHoldNoCrown() {
        for (String held : List.of("minecraft:oak_leaves[distance=1]", "minecraft:vine[north=true]")) {
            world = new RecordedWorld();
            world.tree(20, 4, "trees/oak@6");
            for (int y = LAND + 1; y < CROWN; y++) {
                world.grow(new Cell(24, y, 4), held, "trees/oak@6");
                world.grow(new Cell(20, y, 4), RecordedWorld.LOG, OAK);
            }

            cut(20, LAND + 1, 4);

            assertEquals(held, Map.of(), world.standing(-20, 40));
        }
    }

    @Test
    public void aTallFernGoesWithTheRootItStandsOn() {
        world.grow(new Cell(5, LAND + 1, 4), RecordedWorld.LOG, OAK);
        world.build(5, LAND + 2, 4, "minecraft:large_fern[half=lower]");
        world.build(5, LAND + 3, 4, "minecraft:large_fern[half=upper]");

        cut(5, LAND + 1, 4);

        assertEquals(Map.of(), world.standing(-20, 20));
    }

    /** The removed tree covered all of a bush but its top. */
    @Test
    public void whatIsLeftOfAnObjectOnTheRemovedTreeGoesToo() {
        for (int x = 5; x <= 9; x++) {
            world.grow(new Cell(x, LAND + 1 + (x - 5), 4), RecordedWorld.LOG, x < 9 ? OAK : "clutter/bush@6");
        }

        clear(strip(5), LOADED);

        assertEquals(Map.of(), world.standing(-20, 20));
    }

    /** The land the engine paints has no floating islands. */
    @Test
    public void aTreeOnAFloatingIslandBesideTheRemovedCrownStays() {
        world.tree(5, 4, OAK);
        world.build(12, CROWN - 1, 4, "minecraft:stone");
        for (int y = CROWN; y <= CROWN + 8; y++) {
            world.grow(new Cell(12, y, 4), RecordedWorld.LOG, "trees/oak@6");
        }
        Map<Cell, String> island = world.standing(12, 20);

        clear(strip(5), LOADED);

        assertEquals(island, world.standing(-20, 20));
    }

    /** Two stems of one bush, and a trunk between them. */
    @Test
    public void whatStandsOnTheGroundOnItsOwnStays() {
        for (int x : new int[]{4, 6}) {
            world.grow(new Cell(x, LAND + 1, 4), RecordedWorld.LOG, "clutter/bush@6");
        }
        Map<Cell, String> bush = world.standing(-20, 20);
        world.grow(new Cell(5, LAND + 1, 4), RecordedWorld.LOG, OAK);

        clear(strip(5), LOADED);

        assertEquals(bush, world.standing(-20, 20));
    }

    /** The current pack would have ground here, and that must not turn a trunk into a pillar of dirt. */
    @Test
    public void aTreeOfAnOlderPackLeavesNoLandOfTheCurrentOne() {
        int land = LAND - 9;
        for (int x = 2; x <= 9; x++) {
            for (int z = 1; z <= 8; z++) {
                for (int y = land + 1; y <= LAND; y++) {
                    world.build(x, y, z, AIR);
                }
            }
        }
        for (int y = land + 1; y <= LAND + 10; y++) {
            for (int side = 0; side < 4; side++) {
                world.grow(new Cell(5 + side / 2, y, 4 + side % 2), RecordedWorld.LOG, OAK);
            }
        }
        world.updatePack();

        cut(5, LAND + 1, 4);

        for (int y = land + 1; y <= LAND + 10; y++) {
            for (int side = 0; side < 4; side++) {
                assertEquals("y " + y, AIR, world.at(5 + side / 2, y, 4 + side % 2));
            }
        }
    }

    /** Removes what one block of a structure meets. */
    private void cut(int x, int y, int z) {
        RecordedObjects objects = new RecordedObjects(world.getEngine());
        try (RecordedMantles mantles = new RecordedMantles(world.getEngine())) {
            objects.touch(mantles, x, z, y, y);
        }
        objects.follow(LOADED).join();
        objects.remove(world);
    }

    private void clear(GroundWorks works, RecordedObjects.Chunks chunks) {
        RecordedObjects objects = new RecordedObjects(world.getEngine());
        try (RecordedMantles mantles = new RecordedMantles(world.getEngine())) {
            works.forEachCleared(new FlatLayoutTerrain(LAND, RecordedWorld.BOTTOM, RecordedWorld.BOTTOM + RecordedWorld.HEIGHT - 1),
                    (x, z, from, to) -> objects.touch(mantles, x, z, from, to));
        }
        objects.follow(chunks).join();
        objects.remove(world);
    }

    private static GroundWorks strip(int... columns) {
        GroundWorks works = new GroundWorks();
        for (int x : columns) {
            for (int z = -8; z <= 16; z++) {
                works.set(x, z, new GroundColumn(LAND, Kind.GROUND, GroundSurface.BARE, 64));
            }
        }
        return works;
    }
}
