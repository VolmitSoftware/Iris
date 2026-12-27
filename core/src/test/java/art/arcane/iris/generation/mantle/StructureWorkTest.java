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
import art.arcane.iris.generation.memory.MemoryBudget;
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
import art.arcane.iris.structure.layout.CaveWorks;
import art.arcane.iris.structure.layout.GroundColumn;
import art.arcane.iris.structure.layout.GroundColumn.Kind;
import art.arcane.iris.structure.layout.GroundFinish;
import art.arcane.iris.structure.layout.GroundRun;
import art.arcane.iris.structure.layout.GroundSurface;
import art.arcane.iris.structure.layout.GroundWorks;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.ObjectDetails;
import art.arcane.iris.structure.object.ObjectWaterRule;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.IrisStructureAnchorMode;
import art.arcane.iris.structure.placement.IrisStructurePlacement;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.structure.placement.StructurePlacementMarker;
import art.arcane.iris.testsupport.MantleChunks;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.mantle.flag.ReservedFlag;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterCavern;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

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
public class StructureWorkTest {
    private static final int BOTTOM = -64;
    private static final int HEIGHT = 256;
    private static final int LAND = 70;
    private static final int BED = 56;
    private static final int WATER = 66;
    private static final int SHORE_X = 20;
    private static final int CROWN = 76;
    private static final int CHUNKS = 3;
    private static final String LOG = "minecraft:oak_log[axis=y]";
    private static final String LEAVES = "minecraft:oak_leaves[distance=1,persistent=false,waterlogged=false]";
    private static final Oak WEST = new Oak(-4, "trees/oak@5");
    private static final Oak EAST = new Oak(4, "trees/oak@6");

    private final List<StructureWork> structures = new ArrayList<>();
    private MantleChunks chunks = new MantleChunks(HEIGHT);
    private Runnable asked = () -> {
    };
    private IrisData data;
    private EngineMantle engineMantle;
    private IrisStructureComponent component;
    private MantleWriter writer;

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
        engineMantle = mock(EngineMantle.class);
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
        when(engineMantle.getMantle()).thenAnswer(call -> chunks.mantle());
        when(engineMantle.trueHeight(anyInt(), anyInt())).thenAnswer(call -> ground(call.getArgument(0)) - BOTTOM);
        when(engineMantle.getFluidHeight(anyInt(), anyInt())).thenReturn(WATER - BOTTOM);
        component = mock(IrisStructureComponent.class);
        when(component.isEnabled()).thenReturn(true);
        when(component.structures(anyInt(), anyInt())).thenAnswer(call -> {
            asked.run();
            return List.copyOf(structures);
        });
        when(engineMantle.getRegisteredComponents()).thenReturn(Map.of(ReservedFlag.JIGSAW, component));
        writer = new MantleWriter(engineMantle, chunks.mantle(), 0, 0, CHUNKS, false);
    }

    @After
    public void tearDown() {
        writer.close();
        IrisPlatforms.unbind();
    }

    @Test
    public void everyColumnEndsAtItsPlannedHeight() {
        GroundWorks works = new GroundWorks();
        for (int x = 0; x < 16; x++) {
            works.set(x, 3, new GroundColumn(62 + x, Kind.GROUND, GroundSurface.NATURAL, 4));
        }

        stand(works);
        generate();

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
    public void whatWouldStandOnTheColumnsIsLeftOutWhole() {
        String oak = "trees/oak@5";
        stand(column(4, 4, LAND));

        generate(placer -> {
            for (int y = 71; y <= 78; y++) {
                put(placer, 4, y, 4, LOG, oak);
            }
            put(placer, 6, 78, 4, LEAVES, oak);
        }, placer -> put(placer, 12, 71, 4, LOG, "trees/oak@6"));

        for (int y = 71; y <= 78; y++) {
            assertNull("trunk at " + y, generated(4, y, 4));
            assertNull(chunks.at(4, y - BOTTOM, 4, String.class));
        }
        assertNull("its crown beside the column", generated(6, 78, 4));
        assertNotNull("another tree beside it", generated(12, 71, 4));
        assertEquals(GroundFinish.BARE, chunks.at(4, LAND - BOTTOM, 4, GroundFinish.class));
    }

    /** Every chunk decides for itself, and most of them have nothing of the structure. */
    @Test
    public void aGreatTreeIsMissingFromItsRootsToItsFarthestLeaf() {
        String giant = "trees/giant@5";
        GroundWorks works = new GroundWorks();
        works.set(3, 4, new GroundColumn(LAND, Kind.GROUND, GroundSurface.BARE, 4));
        stand(works);

        generate(placer -> {
            for (int y = LAND - 6; y <= 110; y++) {
                put(placer, -20, y, 4, LOG, giant);
            }
            for (int x = -43; x <= 3; x++) {
                put(placer, x, 74, 4, LEAVES, giant);
            }
        });

        for (int y = LAND - 6; y <= 110; y++) {
            assertNull("trunk at " + y, chunks.at(-20, y - BOTTOM, 4, String.class));
        }
        for (int x = -43; x <= 3; x++) {
            assertNull("branch at " + x, generated(x, 74, 4));
        }
    }

    @Test
    public void aTreeBesideOneInTheWayKeepsEveryBlock() {
        for (Oak inTheWay : new Oak[]{WEST, EAST}) {
            Oak kept = inTheWay == WEST ? EAST : WEST;
            for (boolean oneSource : new boolean[]{true, false}) {
                fresh();
                stand(under(inTheWay));

                growBoth(oneSource);

                assertEquals("without " + inTheWay.marker(), kept.cells(), standing());
                for (Cell cell : kept.cells()) {
                    assertEquals(kept.state(cell), generated(cell.x(), cell.y(), cell.z()));
                    assertEquals(kept.marker(), chunks.at(cell.x(), cell.y() - BOTTOM, cell.z(), String.class));
                }
            }
        }
    }

    @Test
    public void aBlockTwoTreesShareTakesBothAway() {
        GroundWorks works = new GroundWorks();
        works.set(0, 4, new GroundColumn(LAND, Kind.GROUND, GroundSurface.BARE, CROWN - LAND));
        stand(works);

        growBoth(true);

        assertEquals(Set.of(), standing());
    }

    @Test
    public void aTreeWhoseCrownCrossesOneInTheWayGrowsAsIfThatWereNotThere() {
        IrisObject oak = crossedOak();
        for (boolean oneSource : new boolean[]{true, false}) {
            for (boolean firstKept : new boolean[]{true, false}) {
                fresh();
                place(oak, oneSource, firstKept, !firstKept);
                Map<Cell, String> alone = blocks();
                assertEquals(oak.getBlocks().size(), alone.size());
                fresh();
                place(oak, oneSource, true, true);
                assertNotEquals(alone, blocks());

                fresh();
                stand(trunks(!firstKept, firstKept));
                place(oak, oneSource, true, true);

                assertEquals(firstKept ? "without the later one" : "without the earlier one", alone, blocks());
            }
        }
    }

    /** What was written over an object that stays has to show again. */
    @Test
    public void nothingIsLeftOfAnObjectInTheWayForTheNextOneToSee() {
        stand(column(8, 4, LAND));
        ObjectDestinationTransaction source = new ObjectDestinationTransaction(writer, 0, 0);
        placed(source, placer -> put(placer, 4, 75, 4, LOG, "trees/oak@1"));
        placed(source, placer -> {
            put(placer, 4, 75, 4, LEAVES, "trees/oak@2");
            put(placer, 5, 75, 4, LEAVES, "trees/oak@2");
            put(placer, 8, 71, 4, LOG, "trees/oak@2");
        });

        assertEquals(LOG, source.get(4, 75 - BOTTOM, 4).key());
        assertEquals("trees/oak@1", source.getDataIfPresent(4, 75 - BOTTOM, 4, String.class));
        assertTrue(source.get(5, 75 - BOTTOM, 4).isAir());
        assertNull(source.getDataIfPresent(5, 75 - BOTTOM, 4, String.class));
        ObjectSourcePlan plan = source.sourcePlanSince(0);
        assertEquals("a block and its marker", 2, plan.slotEnd(0));
    }

    @Test
    public void aWorldWithoutStructuresKeepsItsObjects() {
        stand(under(WEST));
        assertFalse(writer.structures(0, 0).isEmpty());

        when(component.isEnabled()).thenReturn(false);
        assertEquals("structures turned off", List.of(), writer.structures(0, 0));

        when(engineMantle.getRegisteredComponents()).thenReturn(Map.of());
        assertEquals("no structures registered", List.of(), writer.structures(0, 0));
        ObjectDestinationTransaction source = new ObjectDestinationTransaction(writer, 0, 0);
        placed(source, placer -> grow(placer, WEST));
        assertFalse(source.sourcePlanSince(0).isEmpty());
    }

    /** Working one out may wait for another chunk, whose thread may wait for this one. */
    @Test
    public void aStructureIsNotLookedUpWhileTheChunkIsLocked() {
        List<Boolean> locked = new ArrayList<>();
        asked = () -> locked.add(Thread.holdsLock(writer.acquireChunk(0, 0)));
        ObjectSourcePlanCache plans = new ObjectSourcePlanCache("test", ObjectContinuationBundle.Kind.BIOME, new MemoryBudget(() -> 1L << 20));

        plans.write(writer, 0, 0, 0, (chunkX, chunkZ) -> 0, false, (placer, sourceX, sourceZ) -> placed(placer, own -> put(own, 4, 71, 4, LOG, "trees/oak@1")));

        assertEquals(LOG, generated(4, 71, 4));
        assertFalse(locked.isEmpty());
        assertFalse(locked.contains(true));
    }

    @Test
    public void aBuildingOnARockLeavesTheRestOfItUnlessTheGroundIsClearedForIt() {
        Consumer<ObjectPassPlacer> rock = placer -> {
            put(placer, 4, 71, 4, "minecraft:stone", "rocks/boulder@5");
            put(placer, 5, 71, 4, "minecraft:stone", "rocks/boulder@5");
        };
        stand(new GroundWorks(), piece(wall(), 4, 71, 4));
        generate(rock);
        assertEquals("minecraft:oak_planks", generated(4, 71, 4));
        assertEquals("minecraft:stone", generated(5, 71, 4));

        fresh();
        stand(column(5, 4, LAND), piece(wall(), 4, 71, 4));
        generate(rock);
        assertEquals("minecraft:oak_planks", generated(4, 71, 4));
        assertNull(generated(5, 71, 4));
    }

    @Test
    public void aTowerThroughACrownTakesTheTreeWhole() {
        GroundWorks works = new GroundWorks();
        works.raise(-9, 4, new GroundRun(LAND + 1, CROWN + 1, palette("stone_bricks"), BlockShape.FULL, 0));
        stand(works);

        growBoth(false);

        Set<Cell> left = EAST.cells();
        for (int y = LAND + 1; y <= CROWN + 1; y++) {
            left.add(new Cell(-9, y, 4));
        }
        assertEquals("the other tree and the tower", left, standing());
    }

    /** The crown stands in another chunk than the trunk the building meets. */
    @Test
    public void aBuildingThatMeetsATrunkOfTerracottaTakesTheTree() {
        stand(new GroundWorks(), piece(wall(), 14, 71, 4), piece(wall(), 12, 71, 4));

        generate(placer -> {
            for (int x = 14; x <= 17; x++) {
                put(placer, x, 71, 4, x == 17 ? LEAVES : "minecraft:brown_terracotta", "trees/great@5");
            }
        }, placer -> {
            for (int x = 11; x <= 12; x++) {
                put(placer, x, 71, 4, "minecraft:stone", "rocks/boulder@5");
            }
        });

        assertEquals("minecraft:oak_planks", generated(14, 71, 4));
        for (int x = 15; x <= 17; x++) {
            assertNull("at x " + x, generated(x, 71, 4));
        }
        assertNotNull("a rock", generated(11, 71, 4));
    }

    @Test
    public void aBuildingThatMeetsAGiantMushroomOrACactusTakesItWholeUnlessItIsBuried() {
        for (IrisStructureAnchorMode anchor : new IrisStructureAnchorMode[]{IrisStructureAnchorMode.SURFACE, IrisStructureAnchorMode.HEIGHT_BAND}) {
            for (String block : List.of("minecraft:mushroom_stem", "minecraft:red_mushroom_block", "minecraft:cactus")) {
                fresh();
                stand(new IrisStructurePlacement().setAnchor(anchor), new GroundWorks(), piece(wall(), 4, 71, 4));

                generate(placer -> {
                    put(placer, 4, 71, 4, block, "plants/great@5");
                    put(placer, 5, 71, 4, block, "plants/great@5");
                });

                assertEquals("minecraft:oak_planks", generated(4, 71, 4));
                assertEquals(block, anchor == IrisStructureAnchorMode.SURFACE, generated(5, 71, 4) == null);
            }
        }
    }

    @Test
    public void aRuinInTheWayDigsNoPit() {
        for (GroundWorks street : new GroundWorks[]{column(4, 4, LAND), column(6, 4, LAND - 2)}) {
            fresh();
            generate(this::ruin);
            assertNull("the pit", generated(6, LAND, 4));
            assertNotNull("its wall", generated(4, LAND + 1, 4));

            fresh();
            stand(street);
            generate(this::ruin);

            assertEquals("minecraft:grass_block", generated(5, LAND, 4));
            assertEquals("minecraft:dirt", generated(5, LAND - 1, 4));
            assertNull(generated(4, LAND + 1, 4));
            assertNull(chunks.at(5, LAND - BOTTOM, 4, String.class));
        }
    }

    @Test
    public void aBuildingWithAClearedRoomKeepsItInsideARock() {
        IrisObject house = new IrisObject(3, 1, 1);
        house.setLoadKey("town/house");
        house.setUnsigned(0, 0, 0, B.getState("minecraft:oak_planks"));
        house.setDetails(new ObjectDetails(new IrisBlockVector(0, 0, 0), Map.of(), List.of(new IrisBlockVector(0, 0, 0)), List.of(), false));
        stand(new GroundWorks(), piece(house, 5, 71, 4));

        generate(placer -> {
            for (int x : new int[]{4, 5, 8}) {
                put(placer, x, 71, 4, "minecraft:stone", "rocks/boulder@5");
            }
        });

        assertEquals("minecraft:stone", generated(8, 71, 4));
        assertEquals("minecraft:oak_planks", generated(4, 71, 4));
        assertEquals("the room", "minecraft:air", chunks.at(5, 71 - BOTTOM, 4, NativeBlockState.class).key());
        assertNull("the rock no longer owns it", chunks.at(5, 71 - BOTTOM, 4, String.class));
    }

    @Test
    public void anObjectWithItsChestInTheWayIsLeftOutToo() {
        stand(column(4, 4, LAND));

        generate(placer -> {
            put(placer, 4, 71, 4, "minecraft:chest[facing=north,type=single,waterlogged=false]",
                    StructurePlacementMarker.withLoot("camp/crates@9", "camp/crates", "camp/supplies"));
            put(placer, 5, 71, 4, "minecraft:oak_planks", "camp/crates@9");
        });

        assertNull(generated(4, 71, 4));
        assertNull(generated(5, 71, 4));
    }

    @Test
    public void aPieceStandsAtTheHeightOfItsPlan() {
        stand(new GroundWorks(), piece(wall(), 4, -1, 4));

        generate();

        assertEquals("minecraft:oak_planks", generated(4, -1, 4));
        assertEquals("minecraft:stone", generated(4, -2, 4));
        assertEquals("minecraft:stone", generated(4, 0, 4));
    }

    @Test
    public void aRiverKeepsItsWater() {
        GroundWorks works = new GroundWorks();
        works.set(24, 3, new GroundColumn(50, Kind.GROUND, GroundSurface.BARE, 30));
        works.set(25, 3, new GroundColumn(68, Kind.DECK, GroundSurface.paved(palette("oak_planks")), 3));
        stand(works);

        generate();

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
        GroundWorks works = new GroundWorks();
        works.set(2, 2, new GroundColumn(LAND, Kind.GROUND, GroundSurface.paved(palette("stone_bricks")), 3));
        stand(works);

        generate();

        assertEquals("minecraft:stone_bricks", generated(2, LAND, 2));
        for (int y = 64; y < LAND; y++) {
            assertNotNull("ground at " + y, generated(2, y, 2));
        }
    }

    @Test
    public void theOtherChunksOfAStructureKeepTheirPartForWhenTheyGenerate() throws IOException {
        GroundWorks works = new GroundWorks();
        for (int x = 12; x < 20; x++) {
            works.set(x, 3, new GroundColumn(LAND - 2, Kind.GROUND, GroundSurface.paved(palette("stone_bricks")), 3));
        }
        stand(works, piece(wall(), 18, LAND - 1, 3));

        writeStructures(0, 0);

        assertNull("its own chunk writes it", chunks.at(16, LAND - 2 - BOTTOM, 3, NativeBlockState.class));
        ObjectContinuationBundle bundle = chunks.at(16, 0, 0, ObjectContinuationBundle.class);
        assertEquals(1, bundle.fragments().size());
        Matter later = bundle.fragments().getFirst().decode();
        for (int x = 0; x < 4; x++) {
            assertEquals("minecraft:stone_bricks", later.<NativeBlockState>getSlice(NativeBlockState.class).get(x, LAND - 2 - BOTTOM, 3).key());
            assertNotNull(later.<MatterCavern>getSlice(MatterCavern.class).get(x, LAND - BOTTOM, 3));
            assertEquals(GroundFinish.BARE, later.<GroundFinish>getSlice(GroundFinish.class).get(x, LAND - 2 - BOTTOM, 3));
        }
        assertEquals("minecraft:oak_planks", later.<NativeBlockState>getSlice(NativeBlockState.class).get(2, LAND - 1 - BOTTOM, 3).key());
    }

    @Test
    public void theChunksOfAStructureMayGenerateInAnyOrder() {
        List<int[]> order = new ArrayList<>();
        for (int chunkX = -CHUNKS; chunkX <= CHUNKS; chunkX++) {
            for (int chunkZ = -1; chunkZ <= 1; chunkZ++) {
                order.add(new int[]{chunkX, chunkZ});
            }
        }
        Map<Cell, String> known = null;
        for (int turn = 0; turn < 3; turn++) {
            fresh();
            GroundWorks street = new GroundWorks();
            for (int x = -14; x <= 14; x++) {
                street.set(x, 4, new GroundColumn(LAND + (x & 3), Kind.GROUND, GroundSurface.paved(palette("stone_bricks")), 3));
            }
            stand(street, piece(crossedOak(), 14, 74, 8));
            stand(column(-9, 4, LAND + 5), piece(crossedOak(), 1, 74, 0));
            List<ObjectSourcePlan> plans = plans(placer -> grow(placer, WEST), placer -> grow(placer, EAST),
                    placer -> put(placer, 15, 72, 9, LOG, "trees/bush@1"));
            for (int[] chunk : order) {
                generate(plans, chunk[0], chunk[1]);
            }
            Map<Cell, String> blocks = blocks();
            assertFalse(blocks.isEmpty());
            assertEquals(known == null ? blocks : known, blocks);
            known = blocks;
            Collections.rotate(order, 8);
            Collections.reverse(order);
        }
    }

    private void fresh() {
        writer.close();
        structures.clear();
        chunks = new MantleChunks(HEIGHT);
        writer = new MantleWriter(engineMantle, chunks.mantle(), 0, 0, CHUNKS, false);
    }

    private void stand(GroundWorks works, PlacedStructurePiece... pieces) {
        stand(new IrisStructurePlacement(), works, pieces);
    }

    private void stand(IrisStructurePlacement placement, GroundWorks works, PlacedStructurePiece... pieces) {
        IrisStructure town = new IrisStructure();
        town.setLoadKey("town");
        RNG rng = new RNG(1L);
        StructureWork.Pieces recorded = StructureWork.Pieces.record(engineMantle, placement, town, new KList<>(pieces), rng);
        assertEquals(0, recorded.failed());
        structures.add(new StructureWork(engineMantle, StructureStart.of(0, 0, structures.size(), placement), "town",
                new LayoutBounds(-60, -60, 60, 60), works, null, recorded, CaveWorks.NONE, StructureStandIns.NONE, rng));
    }

    /** Every object from a source chunk of its own, and then all chunks with the structures in them. */
    @SafeVarargs
    private void generate(Consumer<ObjectPassPlacer>... objects) {
        List<ObjectSourcePlan> plans = plans(objects);
        for (int chunkX = -CHUNKS; chunkX <= CHUNKS; chunkX++) {
            for (int chunkZ = -1; chunkZ <= 1; chunkZ++) {
                generate(plans, chunkX, chunkZ);
            }
        }
    }

    @SafeVarargs
    private List<ObjectSourcePlan> plans(Consumer<ObjectPassPlacer>... objects) {
        List<ObjectSourcePlan> plans = new ArrayList<>();
        for (Consumer<ObjectPassPlacer> object : objects) {
            ObjectDestinationTransaction source = new ObjectDestinationTransaction(writer, 0, 0);
            placed(source, object);
            plans.add(source.sourcePlanSince(0));
        }
        return plans;
    }

    private static void placed(ObjectPassPlacer source, Consumer<ObjectPassPlacer> object) {
        int checkpoint = source.beginObjectPlacement(ObjectWaterRule.KEEP_OUT);
        object.accept(source);
        source.recordObjectPlacement(checkpoint);
        source.endObjectPlacement();
    }

    private void generate(List<ObjectSourcePlan> plans, int chunkX, int chunkZ) {
        ObjectDestinationTransaction chunk = new ObjectDestinationTransaction(writer, chunkX, chunkZ);
        plans.forEach(chunk::apply);
        chunk.commit();
        writeStructures(chunkX, chunkZ);
    }

    private void writeStructures(int chunkX, int chunkZ) {
        writer.withComponentPriority(IrisStructureComponent.PRIORITY, () -> structures.forEach(structure -> structure.write(writer, chunkX, chunkZ)));
    }

    /** Walls at x 3, 4 and 7 on the land around a pit two deep from x 5 to 6. */
    private void ruin(ObjectPassPlacer placer) {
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
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setForcePlace(true);
        ruin.place(5, LAND + 1 - BOTTOM, 4, placer, placement, new RNG(1L),
                (position, state) -> placer.setData(position.getX(), position.getY(), position.getZ(), "ruins/tomb@3"), null, data);
    }

    private static IrisObject wall() {
        IrisObject wall = new IrisObject(1, 1, 1);
        wall.setLoadKey("town/wall");
        wall.setUnsigned(0, 0, 0, B.getState("minecraft:oak_planks"));
        return wall;
    }

    private static PlacedStructurePiece piece(IrisObject object, int x, int y, int z) {
        return new PlacedStructurePiece(object, x, y, z, new IrisObjectRotation(), x, y, z, x, y, z);
    }

    private static GroundWorks column(int x, int z, int y) {
        GroundWorks works = new GroundWorks();
        works.set(x, z, new GroundColumn(y, Kind.GROUND, GroundSurface.BARE, 3));
        return works;
    }

    private void growBoth(boolean oneSource) {
        if (!oneSource) {
            generate(placer -> grow(placer, WEST), placer -> grow(placer, EAST));
            return;
        }
        ObjectDestinationTransaction source = new ObjectDestinationTransaction(writer, 0, 0);
        placed(source, placer -> grow(placer, WEST));
        placed(source, placer -> grow(placer, EAST));
        generateFrom(source);
    }

    private void generateFrom(ObjectDestinationTransaction source) {
        List<ObjectSourcePlan> plans = List.of(source.sourcePlanSince(0));
        for (int chunkX = -CHUNKS; chunkX <= CHUNKS; chunkX++) {
            generate(plans, chunkX, 0);
        }
    }

    private static void grow(ObjectPassPlacer placer, Oak oak) {
        for (Cell cell : oak.cells()) {
            put(placer, cell.x(), cell.y(), cell.z(), oak.state(cell), oak.marker());
        }
    }

    private static void put(ObjectPassPlacer placer, int x, int y, int z, String state, String marker) {
        placer.set(x, y - BOTTOM, z, state.equals(LOG) || state.equals(LEAVES) ? plant(state, state.equals(LOG)) : B.getState(state));
        placer.setData(x, y - BOTTOM, z, marker);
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
    private void place(IrisObject tree, boolean oneSource, boolean first, boolean second) {
        List<Consumer<ObjectPassPlacer>> trees = new ArrayList<>();
        if (first) {
            trees.add(placer -> place(tree, placer, 0));
        }
        if (second) {
            trees.add(placer -> place(tree, placer, 1));
        }
        if (oneSource) {
            ObjectDestinationTransaction source = new ObjectDestinationTransaction(writer, 0, 0);
            trees.forEach(own -> placed(source, own));
            generateFrom(source);
        } else {
            List<ObjectSourcePlan> plans = new ArrayList<>();
            trees.forEach(own -> plans.addAll(plans(own)));
            generate(plans, 0, 0);
        }
    }

    private void place(IrisObject tree, ObjectPassPlacer placer, int index) {
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setForcePlace(true);
        String marker = tree.getLoadKey() + "@" + index;
        tree.place(4 + 3 * index, 74 - BOTTOM, 4 + index, placer, placement, new RNG(1L),
                (position, state) -> placer.setData(position.getX(), position.getY(), position.getZ(), marker), null, data);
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

    private Set<Cell> standing() {
        return blocks().keySet();
    }

    /** Every block above the land around both trees. */
    private Map<Cell, String> blocks() {
        Map<Cell, String> blocks = new HashMap<>();
        for (int x = -19; x <= 19; x++) {
            for (int z = -8; z <= 14; z++) {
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
