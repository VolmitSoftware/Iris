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

import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.generation.procedural.built.BlockShape;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineMode;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.IrisMaterialPalette;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.GroundColumn;
import art.arcane.iris.structure.layout.GroundColumn.Kind;
import art.arcane.iris.structure.layout.GroundFinish;
import art.arcane.iris.structure.layout.GroundRun;
import art.arcane.iris.structure.layout.GroundSurface;
import art.arcane.iris.structure.layout.GroundWorks;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.ObjectDetails;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.IrisStructurePlacement;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.structure.placement.StructurePlacementMarker;
import art.arcane.iris.testsupport.MantleChunks;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.iris.world.storage.matter.CoveredObjects;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.math.BlockPosition;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntPredicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Land at y 70 of a world that starts at -64, with a river ten blocks deep east of x 20. */
public class IrisStructureGroundWorksTest {
    private static final int BOTTOM = -64;
    private static final int HEIGHT = 256;
    private static final int LAND = 70;
    private static final int BED = 56;
    private static final int WATER = 66;
    private static final int SHORE_X = 20;
    private static final int CROWN = 76;
    private static final String LOG = "minecraft:oak_log[axis=y]";
    private static final String LEAVES = "minecraft:oak_leaves[distance=1,persistent=false,waterlogged=false]";
    private static final Oak WEST = new Oak(-4, "trees/oak@5");
    private static final Oak EAST = new Oak(4, "trees/oak@6");

    private final MantleChunks chunks = new MantleChunks(HEIGHT);
    private final GroundWorks works = new GroundWorks();
    private IntPredicate reached = chunkX -> true;
    private IrisData data;
    private MantleWriter writer;
    private IrisStructureComponent component;

    @Before
    public void setUp() {
        new GameLikeBlocks().bind();
        data = MockPackData.create();
        EngineMode mode = mock(EngineMode.class);
        doAnswer(call -> {
            paint(call.getArgument(0), call.getArgument(3));
            return null;
        }).when(mode).paintTerrainColumn(anyInt(), anyInt(), anyInt(), any());
        SeedManager seeds = mock(SeedManager.class);
        when(seeds.getMantle()).thenReturn(11L);
        IrisComplex complex = mock(IrisComplex.class);
        Engine engine = mock(Engine.class);
        EngineMantle engineMantle = mock(EngineMantle.class);
        when(engine.getMinHeight()).thenReturn(BOTTOM);
        when(engine.getHeight()).thenReturn(HEIGHT);
        when(engine.getComplex()).thenReturn(complex);
        when(engine.getDimension()).thenReturn(new IrisDimension());
        when(engine.getSeedManager()).thenReturn(seeds);
        when(engine.getMode()).thenReturn(mode);
        when(engine.getMantle()).thenReturn(engineMantle);
        when(engine.getData()).thenReturn(data);
        when(engineMantle.getEngine()).thenReturn(engine);
        when(engineMantle.getComplex()).thenReturn(complex);
        when(engineMantle.getData()).thenReturn(data);
        when(engineMantle.trueHeight(anyInt(), anyInt())).thenAnswer(call -> ground(call.getArgument(0)) - BOTTOM);
        when(engineMantle.getFluidHeight(anyInt(), anyInt())).thenReturn(WATER - BOTTOM);
        IrisStructureComponent starts = mock(IrisStructureComponent.class);
        when(starts.isEnabled()).thenReturn(true);
        when(starts.touches(anyInt(), anyInt())).thenAnswer(call -> reached.test(call.getArgument(0)));
        when(engineMantle.getRegisteredComponents()).thenReturn(Map.of(ReservedFlag.JIGSAW, starts));
        writer = new MantleWriter(engineMantle, chunks.mantle(), 0, 0, 3, false);
        component = new IrisStructureComponent(engineMantle);
    }

    @After
    public void tearDown() {
        writer.close();
        IrisPlatforms.unbind();
    }

    @Test
    public void everyColumnEndsAtItsPlannedHeight() {
        for (int x = 0; x < 16; x++) {
            works.set(x, 3, new GroundColumn(62 + x, Kind.GROUND, GroundSurface.NATURAL, 4));
        }

        component.shapeGround(writer, works);

        for (int x = 0; x < 16; x++) {
            int planned = 62 + x;
            assertEquals("surface of " + x, "minecraft:grass_block", generated(x, planned, 3));
            for (int y = planned + 1; y <= LAND + 10; y++) {
                assertNull("open at " + x + "," + y, generated(x, y, 3));
            }
            for (int y = LAND - 6; y < planned; y++) {
                assertNotNull("solid at " + x + "," + y, generated(x, y, 3));
            }
            assertEquals(planned == LAND ? GroundFinish.KEPT : GroundFinish.PLANTED, chunks.at(x, planned - BOTTOM, 3, GroundFinish.class));
        }
    }

    @Test
    public void whatStoodOnTheColumnsIsRemovedWhole() {
        String oak = "trees/oak@5";
        for (int y = 71; y <= 78; y++) {
            stand(4, y, 4, "minecraft:oak_log[axis=y]", oak);
        }
        stand(6, 78, 4, "minecraft:oak_leaves[distance=1,persistent=false,waterlogged=false]", oak);
        stand(12, 71, 4, "minecraft:oak_log[axis=y]", "trees/oak@6");
        works.set(4, 4, new GroundColumn(LAND, Kind.GROUND, GroundSurface.BARE, 3));

        component.shapeGround(writer, works);

        for (int y = 71; y <= 78; y++) {
            assertNull("trunk at " + y, generated(4, y, 4));
            assertNull(chunks.at(4, y - BOTTOM, 4, String.class));
        }
        assertNull("its crown beside the column", generated(6, 78, 4));
        assertNotNull("another tree beside it", generated(12, 71, 4));
        assertEquals(GroundFinish.BARE, chunks.at(4, LAND - BOTTOM, 4, GroundFinish.class));
    }

    @Test
    public void aGreatTreeGoesFromItsRootsToItsFarthestLeaf() {
        String giant = "trees/giant@5";
        for (int y = LAND - 6; y <= 110; y++) {
            stand(-20, y, 4, "minecraft:oak_log[axis=y]", giant);
        }
        for (int x = -43; x <= 3; x++) {
            stand(x, 74, 4, "minecraft:oak_leaves[distance=1,persistent=false,waterlogged=false]", giant);
        }
        works.set(3, 4, new GroundColumn(LAND, Kind.GROUND, GroundSurface.BARE, 4));

        component.shapeGround(writer, works);

        for (int y = LAND - 6; y <= 110; y++) {
            assertNull("trunk at " + y, chunks.at(-20, y - BOTTOM, 4, String.class));
        }
        for (int x = -43; x <= 3; x++) {
            assertNull("branch at " + x, generated(x, 74, 4));
        }
    }

    @Test
    public void aTreeBesideAClearedOneKeepsEveryBlock() {
        for (Oak cleared : new Oak[]{WEST, EAST}) {
            growBoth();
            Oak kept = cleared == WEST ? EAST : WEST;

            component.shapeGround(writer, under(cleared));

            assertStandsAlone(kept, cleared);
        }
    }

    @Test
    public void twoTreesClearedOneAfterTheOtherLeaveNothing() {
        for (Oak first : new Oak[]{WEST, EAST}) {
            growBoth();

            component.shapeGround(writer, under(first));
            component.shapeGround(writer, under(first == WEST ? EAST : WEST));

            assertEquals("first " + first.marker(), Set.of(), standing());
        }
    }

    @Test
    public void aBlockTwoTreesShareTakesBothAway() {
        growBoth();
        works.set(0, 4, new GroundColumn(LAND, Kind.GROUND, GroundSurface.BARE, CROWN - LAND));

        component.shapeGround(writer, works);

        assertEquals(Set.of(), standing());
    }

    @Test
    public void aLeafThatGaveWayToABranchReturnsWithoutIt() {
        NativeBlockState branch = mock(NativeBlockState.class);
        when(branch.key()).thenReturn(LOG);
        when(branch.isSolid()).thenReturn(true);
        ObjectDestinationTransaction sameSource = new ObjectDestinationTransaction(writer, 1, 0);
        sameSource.set(3, 75 - BOTTOM, 4, branch);
        sameSource.setData(3, 75 - BOTTOM, 4, EAST.marker());
        assertTrue(sameSource.beginCovered(new BlockPosition(3, 75 - BOTTOM, 4)));
        put(sameSource, 3, 75, 4, LEAVES, WEST.marker());
        sameSource.endCovered();
        ObjectDestinationTransaction otherSource = new ObjectDestinationTransaction(writer, 1, 0);
        assertTrue(otherSource.beginTreeCanopy(new BlockPosition(5, 75 - BOTTOM, 4)));
        put(otherSource, 5, 75, 4, LEAVES, WEST.marker());
        otherSource.endTreeCanopy();

        ObjectDestinationTransaction chunk = new ObjectDestinationTransaction(writer, 0, 0);
        put(chunk, 4, 71, 4, LOG, EAST.marker());
        chunk.set(5, 75 - BOTTOM, 4, branch);
        chunk.setData(5, 75 - BOTTOM, 4, EAST.marker());
        chunk.apply(sameSource.sourcePlanSince(0));
        chunk.apply(otherSource.sourcePlanSince(0));
        chunk.commit();
        for (int x : new int[]{3, 5}) {
            assertEquals(LOG, generated(x, 75, 4));
        }

        component.shapeGround(writer, under(EAST));

        for (int x : new int[]{3, 5}) {
            assertEquals(LEAVES, generated(x, 75, 4));
            assertEquals(WEST.marker(), chunks.at(x, 75 - BOTTOM, 4, String.class));
        }
    }

    @Test
    public void aPlacedTreeWhoseBranchCrossesACrownLeavesThatCrownWhole() {
        IrisObject oak = crossedOak();
        for (boolean firstKept : new boolean[]{true, false}) {
            place(oak, firstKept, !firstKept);
            Map<Cell, String> alone = blocks();
            assertEquals(oak.getBlocks().size(), alone.size());
            component.shapeGround(writer, trunks(firstKept, !firstKept));
            assertEquals(Map.of(), blocks());
            place(oak, true, true);
            assertNotEquals(alone, blocks());

            component.shapeGround(writer, trunks(!firstKept, firstKept));

            assertEquals(firstKept ? "without the later one" : "without the earlier one", alone, blocks());
            component.shapeGround(writer, trunks(true, true));
        }
    }

    @Test
    public void whatThreeObjectsShareGoesToTheLastOneLeft() {
        ObjectDestinationTransaction chunk = new ObjectDestinationTransaction(writer, 0, 0);
        for (int x = 1; x <= 3; x++) {
            put(chunk, 4 * x, 71, 4, LOG, "trees/oak@" + x);
            put(chunk, 6, 80, 4, x == 1 ? "minecraft:oak_leaves" : x == 2 ? "minecraft:birch_leaves" : "minecraft:spruce_leaves", "trees/oak@" + x);
        }
        chunk.commit();

        for (int x = 3; x >= 1; x--) {
            assertEquals("trees/oak@" + x, chunks.at(6, 80 - BOTTOM, 4, String.class));
            GroundWorks street = new GroundWorks();
            street.set(4 * x, 4, new GroundColumn(LAND, Kind.GROUND, GroundSurface.BARE, 1));
            component.shapeGround(writer, street);
        }

        assertNull(generated(6, 80, 4));
        assertNull(chunks.at(6, 80 - BOTTOM, 4, CoveredObjects.class));
    }

    @Test
    public void onlyChunksAStructureReachesKeepWhatIsCovered() {
        growBoth();
        Map<Cell, String> everywhere = blocks();
        assertFalse(covered(-1).isEmpty());
        assertFalse(covered(0).isEmpty());
        component.shapeGround(writer, under(WEST));
        component.shapeGround(writer, under(EAST));

        reached = chunkX -> chunkX == 0;
        growBoth();

        assertEquals(Set.of(), covered(-1));
        assertFalse(covered(0).isEmpty());
        assertEquals("the forest itself", everywhere, blocks());
    }

    @Test
    public void aPlacedTreeCoversNothingWhereNoStructureComes() {
        IrisObject oak = crossedOak();
        place(oak, true, true);
        assertFalse(covered(0).isEmpty());
        Map<Cell, String> kept = blocks();
        component.shapeGround(writer, trunks(true, true));

        reached = chunkX -> false;
        place(oak, true, true);

        assertEquals(Set.of(), covered(0));
        assertEquals("the forest itself", kept, blocks());
    }

    @Test
    public void noChunkIsTouchedInAWorldWithoutStructures() {
        EngineMantle engineMantle = component.getEngineMantle();
        MantleComponent starts = engineMantle.getRegisteredComponents().get(ReservedFlag.JIGSAW);
        assertTrue(writer.isTouchedByStructure(0, 0));

        when(starts.isEnabled()).thenReturn(false);
        assertFalse("structures turned off", writer.isTouchedByStructure(0, 0));

        when(engineMantle.getRegisteredComponents()).thenReturn(Map.of());
        assertFalse("no structures registered", writer.isTouchedByStructure(0, 0));
    }

    /** Planning a site may wait for another chunk, whose thread may wait for this one. */
    @Test
    public void aSiteIsNotLookedUpWhileTheChunkIsLocked() {
        List<Boolean> locked = new ArrayList<>();
        reached = chunkX -> {
            locked.add(Thread.holdsLock(writer.acquireChunk(0, 0)));
            return true;
        };
        ObjectDestinationTransaction chunk = new ObjectDestinationTransaction(writer, 0, 0);
        chunk.set(4, 71 - BOTTOM, 4, B.getState("minecraft:stone"));
        chunk.set(4, 71 - BOTTOM, 4, B.getState("minecraft:oak_planks"));

        chunk.commit();

        assertEquals(List.of(false), locked);
    }

    /** A plan is built once, by whichever chunk around its source comes first, and then serves them all. */
    @Test
    public void aSharedPlanCoversByTheChunkOfTheBlockNotOfItsBuilder() {
        reached = chunkX -> chunkX == 0;
        IrisObject oak = crossedOak();
        for (int builder = -1; builder <= 1; builder++) {
            ObjectDestinationTransaction source = new ObjectDestinationTransaction(writer, builder, 0);
            grow(source, oak, -3, true, true);
            ObjectSourcePlan plan = source.sourcePlanSince(0);

            assertEquals("built at " + builder, 0, coveredCells(plan, -1));
            assertTrue("built at " + builder, coveredCells(plan, 0) > 0);
        }
    }

    @Test
    public void aBuildingOnARockOutlivesIt() {
        stand(4, 71, 4, "minecraft:stone", "rocks/boulder@5");
        stand(5, 71, 4, "minecraft:stone", "rocks/boulder@5");
        IrisObject wall = new IrisObject(1, 1, 1);
        wall.setLoadKey("town/wall");
        wall.setUnsigned(0, 0, 0, B.getState("minecraft:oak_planks"));
        build(wall, 4, 71, 4);
        works.set(5, 4, new GroundColumn(LAND, Kind.GROUND, GroundSurface.BARE, 1));

        component.shapeGround(writer, works);

        assertEquals("minecraft:oak_planks", generated(4, 71, 4));
        assertNull(generated(5, 71, 4));
    }

    @Test
    public void aTowerThroughACrownTakesTheTreeWhole() {
        growBoth();
        works.raise(-9, 4, new GroundRun(LAND + 1, CROWN + 1, palette("stone_bricks"), BlockShape.FULL, 0));

        component.shapeGround(writer, works);

        Set<Cell> left = EAST.cells();
        for (int y = LAND + 1; y <= CROWN + 1; y++) {
            left.add(new Cell(-9, y, 4));
        }
        assertEquals("the other tree and the tower", left, standing());
    }

    /** The crown stands in another chunk than the trunk the building meets. */
    @Test
    public void aBuildingThatMeetsATrunkOfTerracottaTakesTheTree() {
        for (int x = 14; x <= 17; x++) {
            stand(x, 71, 4, "minecraft:brown_terracotta", "trees/great@5");
        }
        chunks.set(17, 71 - BOTTOM, 4, NativeBlockState.class, plant(LEAVES, false));
        stand(12, 71, 4, "minecraft:stone", "rocks/boulder@5");
        TouchedObjects trees = new TouchedObjects(writer);
        trees.touchTrees(14, 71 - BOTTOM, 4);
        trees.touchTrees(12, 71 - BOTTOM, 4);

        trees.clear();

        for (int x = 14; x <= 17; x++) {
            assertNull("at x " + x, generated(x, 71, 4));
        }
        assertNotNull("a rock", generated(12, 71, 4));
    }

    @Test
    public void aBuildingThatMeetsAGiantMushroomOrACactusTakesItWhole() {
        for (String block : List.of("minecraft:mushroom_stem", "minecraft:red_mushroom_block", "minecraft:cactus")) {
            stand(4, 71, 4, block, "plants/great@5");
            stand(5, 71, 4, block, "plants/great@5");
            TouchedObjects plants = new TouchedObjects(writer);
            plants.touchTrees(4, 71 - BOTTOM, 4);

            plants.clear();

            assertNull(block, generated(4, 71, 4));
            assertNull(block, generated(5, 71, 4));
        }
    }

    @Test
    public void aRemovedRuinGivesItsPitBack() {
        for (GroundWorks street : new GroundWorks[]{column(4, 4, LAND), column(6, 4, LAND - 2)}) {
            ruin();
            assertNull("the pit", generated(6, LAND, 4));
            assertNull("the pit", generated(6, LAND - 1, 4));
            assertNotNull("its wall", generated(4, LAND + 1, 4));

            component.shapeGround(writer, street);

            assertEquals("minecraft:grass_block", generated(5, LAND, 4));
            assertEquals("minecraft:dirt", generated(5, LAND - 1, 4));
            assertNull(generated(4, LAND + 1, 4));
            assertNull(chunks.at(5, LAND - BOTTOM, 4, String.class));
        }
    }

    @Test
    public void aBuildingWithAClearedRoomKeepsItWhenTheRockUnderItGoes() {
        stand(4, 71, 4, "minecraft:stone", "rocks/boulder@5");
        stand(5, 71, 4, "minecraft:stone", "rocks/boulder@5");
        stand(8, 71, 4, "minecraft:stone", "rocks/boulder@5");
        IrisObject house = new IrisObject(3, 1, 1);
        house.setLoadKey("town/house");
        house.setUnsigned(0, 0, 0, B.getState("minecraft:oak_planks"));
        house.setDetails(new ObjectDetails(new IrisBlockVector(0, 0, 0), Map.of(), List.of(new IrisBlockVector(0, 0, 0)), List.of(), false));
        build(house, 5, 71, 4);
        assertEquals("minecraft:oak_planks", generated(4, 71, 4));
        assertEquals("minecraft:air", chunks.at(5, 71 - BOTTOM, 4, NativeBlockState.class).key());

        component.shapeGround(writer, column(8, 4, LAND));

        assertNull(generated(8, 71, 4));
        assertEquals("minecraft:oak_planks", generated(4, 71, 4));
        assertEquals("the room", "minecraft:air", chunks.at(5, 71 - BOTTOM, 4, NativeBlockState.class).key());
    }

    /** The second structure clears its tree while the first has read a cell both trees share, but not written it. */
    @Test
    public void structuresThatClearInterlockedTreesAtOnceLeaveNoLeaf() throws Exception {
        for (Oak first : new Oak[]{WEST, EAST}) {
            growBoth();
            GroundWorks second = under(first == WEST ? EAST : WEST);
            Thread[] other = new Thread[1];
            Meddling meddling = new Meddling((x, y, z, type, value) -> {
                if (other[0] == null && type == CoveredObjects.class && value != null) {
                    other[0] = Thread.ofPlatform().start(() -> clear(second));
                    other[0].join(500L);
                }
            });
            try (meddling) {
                component.shapeGround(meddling, under(first));
            }
            other[0].join();

            assertEquals("first " + first.marker(), Set.of(), standing());
        }
    }

    /** Between a wall block and the listener that hears of it, another structure removes the rock the wall stands in. */
    @Test
    public void aFreshWallBlockIsNotTakenForTheRockItReplaced() throws Exception {
        stand(4, 71, 4, "minecraft:stone", "rocks/boulder@5");
        stand(5, 71, 4, "minecraft:stone", "rocks/boulder@5");
        IrisObject wall = new IrisObject(1, 1, 1);
        wall.setLoadKey("town/wall");
        wall.setUnsigned(0, 0, 0, B.getState("minecraft:oak_planks"));
        Thread[] other = new Thread[1];
        MantleWriter own = writer;
        try (Meddling meddling = new Meddling((x, y, z, type, value) -> {
        }) {
            @Override
            public void set(int x, int y, int z, NativeBlockState state) {
                super.set(x, y, z, state);
                other[0] = Thread.ofPlatform().start(() -> clear(column(5, 4, LAND)));
                join(other[0]);
            }
        }) {
            writer = meddling;
            build(wall, 4, 71, 4);
        } finally {
            writer = own;
        }

        assertEquals("minecraft:oak_planks", generated(4, 71, 4));
        assertNull(generated(5, 71, 4));
    }

    @Test
    public void anObjectTouchedAtItsChestGoesToo() {
        stand(4, 71, 4, "minecraft:chest[facing=north,type=single,waterlogged=false]",
                StructurePlacementMarker.withLoot("camp/crates@9", "camp/crates", "camp/supplies"));
        stand(5, 71, 4, "minecraft:oak_planks", "camp/crates@9");
        works.set(4, 4, new GroundColumn(LAND, Kind.GROUND, GroundSurface.BARE, 3));

        component.shapeGround(writer, works);

        assertNull(generated(4, 71, 4));
        assertNull(generated(5, 71, 4));
    }

    @Test
    public void aRiverKeepsItsWater() {
        works.set(24, 3, new GroundColumn(50, Kind.GROUND, GroundSurface.BARE, 30));
        works.set(25, 3, new GroundColumn(68, Kind.DECK, GroundSurface.paved(palette("oak_planks")), 3));

        component.shapeGround(writer, works);

        for (int y = BED + 1; y <= WATER; y++) {
            assertEquals("minecraft:water", generated(24, y, 3));
            assertEquals("minecraft:water", generated(25, y, 3));
        }
        assertEquals("minecraft:oak_planks", generated(25, 68, 3));
        assertEquals("the bed under a bridge", "minecraft:gravel", generated(25, BED, 3));
    }

    @Test
    public void pavingOverACaveHasGroundUnderIt() {
        for (int y = 64; y <= LAND; y++) {
            chunks.set(2, y - BOTTOM, 2, MatterCavern.class, new MatterCavern(true, "", (byte) 0));
        }
        works.set(2, 2, new GroundColumn(LAND, Kind.GROUND, GroundSurface.paved(palette("stone_bricks")), 3));

        component.shapeGround(writer, works);

        assertEquals("minecraft:stone_bricks", generated(2, LAND, 2));
        for (int y = 64; y < LAND; y++) {
            assertNotNull("ground at " + y, generated(2, y, 2));
        }
    }

    @Test
    public void groundInOtherChunksIsKeptForWhenTheyGenerate() throws IOException {
        for (int x = 12; x < 20; x++) {
            works.set(x, 3, new GroundColumn(LAND - 2, Kind.GROUND, GroundSurface.paved(palette("stone_bricks")), 3));
        }

        try (MantleWriter.ObjectPlacementCapture capture = writer.captureObjectPlacement(
                new ObjectContinuationBundle.PlacementKey(ObjectContinuationBundle.Kind.STRUCTURE, 0, 0, 0))) {
            component.shapeGround(writer, works);
            capture.commit();
        }

        ObjectContinuationBundle bundle = chunks.at(16, 0, 0, ObjectContinuationBundle.class);
        assertEquals(1, bundle.fragments().size());
        Matter later = bundle.fragments().getFirst().decode();
        for (int x = 0; x < 4; x++) {
            assertEquals("minecraft:stone_bricks", later.<NativeBlockState>getSlice(NativeBlockState.class).get(x, LAND - 2 - BOTTOM, 3).key());
            assertNotNull(later.<MatterCavern>getSlice(MatterCavern.class).get(x, LAND - BOTTOM, 3));
            assertEquals(GroundFinish.BARE, later.<GroundFinish>getSlice(GroundFinish.class).get(x, LAND - 2 - BOTTOM, 3));
        }
    }

    /** Walls at x 3, 4 and 7 on the land around a pit two deep from x 5 to 6. */
    private void ruin() {
        IrisObject ruin = new IrisObject(5, 4, 1);
        ruin.setLoadKey("ruins/tomb");
        for (int x : new int[]{0, 1, 4}) {
            ruin.setUnsigned(x, 2, 0, B.getState("minecraft:stone_bricks"));
        }
        List<IrisBlockVector> pit = new ArrayList<>();
        for (int x = 0; x <= 1; x++) {
            for (int y = -2; y <= -1; y++) {
                pit.add(new IrisBlockVector(x, y, 0));
            }
        }
        ruin.setDetails(new ObjectDetails(new IrisBlockVector(0, 0, 0), Map.of(), pit, List.of(), false));
        ObjectDestinationTransaction chunk = new ObjectDestinationTransaction(writer, 0, 0);
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setForcePlace(true);
        ruin.place(5, LAND + 1 - BOTTOM, 4, chunk, placement, new RNG(1L),
                (position, state) -> chunk.setData(position.getX(), position.getY(), position.getZ(), "ruins/tomb@3"), null, data);
        chunk.commit();
    }

    private void build(IrisObject piece, int x, int y, int z) {
        IrisStructure town = new IrisStructure();
        town.setLoadKey("town");
        try (MantleWriter.ObjectPlacementCapture ignored = writer.captureObjectPlacement(
                new ObjectContinuationBundle.PlacementKey(ObjectContinuationBundle.Kind.STRUCTURE, 0, 0, 0))) {
            assertEquals(0, component.placePieces(writer, new IrisStructurePlacement(), town,
                    new KList<>(new PlacedStructurePiece(null, piece, x, y, z, new IrisObjectRotation(), x, y, z, x, y, z)), new RNG(1L)));
        }
    }

    private void clear(GroundWorks works) {
        try (MantleWriter own = new MantleWriter(component.getEngineMantle(), chunks.mantle(), 0, 0, 3, false)) {
            component.shapeGround(own, works);
        }
    }

    private static GroundWorks column(int x, int z, int y) {
        GroundWorks works = new GroundWorks();
        works.set(x, z, new GroundColumn(y, Kind.GROUND, GroundSurface.BARE, 3));
        return works;
    }

    private void growBoth() {
        for (int chunkX = -1; chunkX <= 0; chunkX++) {
            ObjectDestinationTransaction chunk = new ObjectDestinationTransaction(writer, chunkX, 0);
            for (Oak oak : new Oak[]{WEST, EAST}) {
                for (Cell cell : oak.cells()) {
                    if (cell.x() >> 4 == chunkX) {
                        put(chunk, cell.x(), cell.y(), cell.z(), oak.state(cell), oak.marker());
                    }
                }
            }
            chunk.commit();
        }
    }

    private static void put(ObjectDestinationTransaction chunk, int x, int y, int z, String state, String marker) {
        chunk.set(x, y - BOTTOM, z, B.getState(state));
        chunk.setData(x, y - BOTTOM, z, marker);
    }

    /** Branches run through its crown, so two of them side by side cross. */
    private static IrisObject crossedOak() {
        NativeBlockState log = plant(LOG, true);
        NativeBlockState leaves = plant(LEAVES, false);
        IrisObject oak = new IrisObject(9, 7, 9);
        oak.setLoadKey("trees/oak");
        for (int x = 0; x <= 8; x++) {
            for (int z = 3; z <= 5; z++) {
                oak.setUnsigned(x, 6, z, z == 4 ? log : leaves);
                oak.setUnsigned(x, 5, z, z == 5 ? log : leaves);
            }
        }
        for (int y = 0; y <= 5; y++) {
            oak.setUnsigned(4, y, 4, log);
        }
        return oak;
    }

    /** Places a tree at 4, 4 and then one at 7, 5, whose crowns cross. */
    private void place(IrisObject tree, boolean first, boolean second) {
        ObjectDestinationTransaction chunk = new ObjectDestinationTransaction(writer, 0, 0);
        grow(chunk, tree, 4, first, second);
        chunk.commit();
    }

    private void grow(ObjectDestinationTransaction chunk, IrisObject tree, int x, boolean first, boolean second) {
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setForcePlace(true);
        for (int index = first ? 0 : 1; index < (second ? 2 : 1); index++) {
            String marker = tree.getLoadKey() + "@" + index;
            tree.place(x + 3 * index, 74 - BOTTOM, 4 + index, chunk, placement, new RNG(1L),
                    (position, state) -> chunk.setData(position.getX(), position.getY(), position.getZ(), marker), null, data);
        }
    }

    private Set<Cell> covered(int chunkX) {
        Set<Cell> cells = new HashSet<>();
        for (int x = chunkX << 4; x < chunkX + 1 << 4; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = LAND; y <= CROWN + 6; y++) {
                    if (chunks.at(x, y - BOTTOM, z, CoveredObjects.class) != null) {
                        cells.add(new Cell(x, y, z));
                    }
                }
            }
        }
        return cells;
    }

    private static int coveredCells(ObjectSourcePlan plan, int chunkX) {
        int slot = plan.destinationSlot(chunkX, 0);
        int cells = 0;
        for (int index = slot < 0 ? 0 : plan.slotStart(slot); index < (slot < 0 ? 0 : plan.slotEnd(slot)); index++) {
            cells += ObjectSourcePlan.isCovered(plan.cellAt(index)) ? 1 : 0;
        }
        return cells;
    }

    private static GroundWorks trunks(boolean first, boolean second) {
        GroundWorks works = new GroundWorks();
        for (int index = first ? 0 : 1; index < (second ? 2 : 1); index++) {
            works.set(4 + 3 * index, 4 + index, new GroundColumn(LAND, Kind.GROUND, GroundSurface.BARE, 3));
        }
        return works;
    }

    private static NativeBlockState plant(String key, boolean log) {
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.key()).thenReturn(key);
        when(state.withProperty(any(), any())).thenReturn(state);
        when(state.isTreeBlock()).thenReturn(true);
        when(state.isLog()).thenReturn(log);
        when(state.isLeaves()).thenReturn(!log);
        when(state.isSolid()).thenReturn(true);
        return state;
    }

    private static GroundWorks under(Oak oak) {
        GroundWorks works = new GroundWorks();
        works.set(oak.x(), 4, new GroundColumn(LAND, Kind.GROUND, GroundSurface.BARE, 1));
        return works;
    }

    private void assertStandsAlone(Oak kept, Oak cleared) {
        assertEquals("without " + cleared.marker(), kept.cells(), standing());
        for (Cell cell : kept.cells()) {
            assertEquals(kept.state(cell), generated(cell.x(), cell.y(), cell.z()));
            assertEquals(kept.marker(), chunks.at(cell.x(), cell.y() - BOTTOM, cell.z(), String.class));
        }
    }

    private Set<Cell> standing() {
        return blocks().keySet();
    }

    /** Every block above the land around both trees. */
    private Map<Cell, String> blocks() {
        Map<Cell, String> blocks = new HashMap<>();
        for (int x = -12; x <= 12; x++) {
            for (int z = 0; z <= 8; z++) {
                for (int y = LAND + 1; y <= CROWN + 6; y++) {
                    String block = generated(x, y, z);
                    if (block != null) {
                        blocks.put(new Cell(x, y, z), block);
                    }
                }
            }
        }
        return blocks;
    }

    private void stand(int x, int y, int z, String state, String marker) {
        chunks.set(x, y - BOTTOM, z, NativeBlockState.class, B.getState(state));
        chunks.set(x, y - BOTTOM, z, String.class, marker);
    }

    /** The block the chunk ends up with: what the mantle holds, then what it carves, then the terrain; null for air. */
    private String generated(int x, int y, int z) {
        NativeBlockState written = chunks.at(x, y - BOTTOM, z, NativeBlockState.class);
        if (written != null) {
            return written.isAir() ? null : written.key();
        }
        return chunks.at(x, y - BOTTOM, z, MatterCavern.class) == null ? terrain(x, y) : null;
    }

    private static int ground(int x) {
        return x < SHORE_X ? LAND : BED;
    }

    private static String terrain(int x, int y) {
        int ground = ground(x);
        if (y > ground) {
            return x >= SHORE_X && y <= WATER ? "minecraft:water" : null;
        }
        return y == ground ? x < SHORE_X ? "minecraft:grass_block" : "minecraft:gravel" : y > ground - 4 ? "minecraft:dirt" : "minecraft:stone";
    }

    private static void paint(int x, Hunk<NativeBlockState> column) {
        for (int y = 0; y < column.getHeight(); y++) {
            String state = terrain(x, y + BOTTOM);
            if (state != null) {
                column.setRaw(0, y, 0, B.getState(state));
            }
        }
    }

    private static IrisMaterialPalette palette(String block) {
        return new IrisMaterialPalette().qclear().qadd("minecraft:" + block);
    }

    private record Cell(int x, int y, int z) {
    }

    /** An oak at z 4 whose crown reaches five blocks from its trunk. */
    /** Lets a test act right after this writer has read a cell. */
    private class Meddling extends MantleWriter {
        private final Read read;

        private Meddling(Read read) {
            super(component.getEngineMantle(), chunks.mantle(), 0, 0, 3, false);
            this.read = read;
        }

        @Override
        public <T> T getDataIfPresent(int x, int y, int z, Class<T> type) {
            T value = super.getDataIfPresent(x, y, z, type);
            try {
                read.after(x, y, z, type, value);
            } catch (InterruptedException interrupted) {
                throw new IllegalStateException(interrupted);
            }
            return value;
        }

        static void join(Thread thread) {
            try {
                thread.join();
            } catch (InterruptedException interrupted) {
                throw new IllegalStateException(interrupted);
            }
        }
    }

    @FunctionalInterface
    private interface Read {
        void after(int x, int y, int z, Class<?> type, Object value) throws InterruptedException;
    }

    private record Oak(int x, String marker) {
        private Set<Cell> cells() {
            Set<Cell> cells = new LinkedHashSet<>();
            for (int y = LAND + 1; y <= CROWN + 2; y++) {
                cells.add(new Cell(x, y, 4));
            }
            for (int dx = -5; dx <= 5; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    for (int y = CROWN; y <= CROWN + 2; y++) {
                        cells.add(new Cell(x + dx, y, 4 + dz));
                    }
                }
            }
            return cells;
        }

        private String state(Cell cell) {
            return cell.x() == x && cell.z() == 4 ? LOG : LEAVES;
        }
    }
}
