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
import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.decoration.tree.TreeGrounding;
import art.arcane.iris.generation.geometry.IrisBlockVector;
import art.arcane.iris.generation.procedural.GameLikeBlocks;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.EngineMode;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.iris.structure.layout.IrisSiteLayout;
import art.arcane.iris.structure.layout.IrisStructureLayout;
import art.arcane.iris.structure.layout.SiteGround;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.ObjectDetails;
import art.arcane.iris.structure.object.ObjectFixture;
import art.arcane.iris.structure.object.ObjectWaterRule;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.IrisStructurePlacement;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.structure.placement.StructurePlacementMarker;
import art.arcane.iris.testsupport.MantleChunks;
import art.arcane.iris.testsupport.MockPackData;
import art.arcane.iris.world.storage.matter.TileWrapper;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.collection.KMap;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.matter.MatterMarker;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/** Pieces that are taken down once and written chunk by chunk leave what they leave when they are placed in one go. */
public class RecordedPiecesTest {
    private static final int HEIGHT = 64;
    private static final int LAND = 24;
    private static final int WATER = 30;
    private static final int SHORE_X = 3;
    private static final int REACH = 24;
    private static final List<Class<?>> KEPT = List.of(NativeBlockState.class, String.class, MatterMarker.class, TileWrapper.class, MatterCavern.class);

    private final EngineMantle engineMantle = mock(EngineMantle.class, withSettings().stubOnly());
    private NativeBlockState rock;
    private IrisData data;
    private MantleChunks chunks;

    @Before
    public void setUp() {
        new GameLikeBlocks().bind();
        rock = mock(NativeBlockState.class, withSettings().stubOnly());
        when(rock.key()).thenReturn("minecraft:tuff");
        when(rock.isSolid()).thenReturn(true);
        data = MockPackData.stubOnly();
        EngineMode mode = mock(EngineMode.class, withSettings().stubOnly());
        doAnswer(call -> {
            Hunk<NativeBlockState> column = call.getArgument(3);
            boolean river = call.<Integer>getArgument(0) >= SHORE_X;
            for (int y = 0; y <= (river ? WATER : LAND); y++) {
                column.setRaw(0, y, 0, river && y > LAND - 8 ? B.getState("minecraft:water") : rock);
            }
            return null;
        }).when(mode).paintTerrainColumn(anyInt(), anyInt(), anyInt(), any());
        SeedManager seeds = mock(SeedManager.class, withSettings().stubOnly());
        IrisComplex complex = mock(IrisComplex.class, withSettings().stubOnly());
        Engine engine = mock(Engine.class, withSettings().stubOnly());
        when(engine.getHeight()).thenReturn(HEIGHT);
        when(engine.getComplex()).thenReturn(complex);
        when(engine.getDimension()).thenReturn(new IrisDimension());
        when(engine.getSeedManager()).thenReturn(seeds);
        when(engine.getMode()).thenReturn(mode);
        when(engine.isTerrainSurfaceSolid(anyInt(), anyInt(), anyInt())).thenAnswer(call -> call.<Integer>getArgument(1) <= LAND);
        when(engine.getMantle()).thenReturn(engineMantle);
        when(engine.getData()).thenReturn(data);
        when(engineMantle.getEngine()).thenReturn(engine);
        when(engineMantle.getComplex()).thenReturn(complex);
        when(engineMantle.getData()).thenReturn(data);
        when(engineMantle.getMantle()).thenAnswer(call -> chunks.mantle());
    }

    @After
    public void tearDown() {
        IrisPlatforms.unbind();
    }

    @Test
    public void everyChunkGetsWhatPlacingAllPiecesAtOnceLeavesThere() {
        for (int seed = 0; seed < 60; seed++) {
            Random random = new Random(seed);
            KList<PlacedStructurePiece> pieces = new KList<>();
            for (int piece = 0; piece < 4; piece++) {
                pieces.add(piece(random));
            }
            for (boolean allowWater : new boolean[]{false, true}) {
                IrisStructurePlacement placement = new IrisStructurePlacement().setAllowWater(allowWater);

                land(seed);
                try (MantleWriter writer = writer()) {
                    writer.withComponentPriority(IrisStructureComponent.PRIORITY, () -> placeAtOnce(writer, placement, pieces));
                }
                Map<String, Object> expected = blocks();

                land(seed);
                try (MantleWriter writer = writer()) {
                    writer.withComponentPriority(IrisStructureComponent.PRIORITY, () -> writeByChunk(writer, placement, pieces, random));
                }

                assertEquals("seed " + seed + " with water " + allowWater, expected, blocks());
            }
        }
    }

    @Test
    public void onKeptLandOnlyClearedPositionsAndCaveAirDig() {
        IrisObject object = new IrisObject(5, 5, 5);
        object.setLoadKey("town/rock");
        object.getBlocks().put(new IrisBlockVector(0, 0, 0), B.getState("minecraft:oak_log"));
        object.getBlocks().put(new IrisBlockVector(0, 1, 0), B.getState("minecraft:air"));
        object.getBlocks().put(new IrisBlockVector(1, 1, 0), B.getState("minecraft:cave_air"));
        object.setDetails(new ObjectDetails(null, Map.of(), List.of(new IrisBlockVector(0, 2, 0)), List.of(), false));
        PlacedStructurePiece piece = new PlacedStructurePiece(object, SHORE_X + 2, LAND, 1, IrisObjectRotation.of(0, 0, 0), SHORE_X, LAND - 2, -1, SHORE_X + 4, LAND + 2, 3);
        IrisStructure structure = structure();
        structure.setLayout(new IrisStructureLayout().setSite(new IrisSiteLayout().setGround(SiteGround.KEEP)));
        chunks = new MantleChunks(HEIGHT);

        try (MantleWriter writer = writer()) {
            RNG rng = new RNG(5L);
            StructureWork.Pieces recorded = StructureWork.Pieces.record(engineMantle, new IrisStructurePlacement(), structure, new KList<>(piece), rng);
            writer.withComponentPriority(IrisStructureComponent.PRIORITY, () -> recorded.write(writer, engineMantle, new IrisStructurePlacement(), rng, 0, 0));
        }

        assertTrue(chunks.at(SHORE_X + 2, LAND, 1, NativeBlockState.class).key().startsWith("minecraft:oak_log"));
        assertNull(chunks.at(SHORE_X + 2, LAND + 1, 1, NativeBlockState.class));
        assertNull(chunks.at(SHORE_X + 3, LAND + 2, 1, NativeBlockState.class));
        assertTrue(chunks.at(SHORE_X + 2, LAND + 2, 1, NativeBlockState.class).isAir());
        assertTrue(chunks.at(SHORE_X + 3, LAND + 1, 1, NativeBlockState.class).isAir());
    }

    @Test
    public void whatAPieceClearedOfAMarkerStaysWithoutOne() {
        RecordedPieces pieces = new RecordedPieces();
        pieces.add(1, 30, 1, rock, 0);
        pieces.add(1, 30, 1, "town/old@1", 0);
        pieces.add(1, 30, 1, B.getState("minecraft:air"), 0);
        chunks = new MantleChunks(HEIGHT);

        try (MantleWriter writer = writer()) {
            writer.withComponentPriority(IrisStructureComponent.PRIORITY, () -> pieces.trimmed().write(writer, 0, 0, (x, y, z, state) -> {
            }));
        }

        assertTrue(chunks.at(1, 30, 1, NativeBlockState.class).isAir());
        assertEquals(null, chunks.at(1, 30, 1, String.class));
    }

    @Test
    public void whatBelongsToABlockThatDoesNotFitIsNotWrittenEither() {
        RecordedPieces pieces = new RecordedPieces();
        for (int x = 1; x <= 2; x++) {
            pieces.add(x, 30, 1, B.getState("minecraft:chest"), RecordedPieces.FREE);
            pieces.add(x, 30, 1, "town/chest@1", 0);
        }
        chunks = new MantleChunks(HEIGHT);
        chunks.set(2, 30, 1, NativeBlockState.class, rock);
        List<Integer> placed = new ArrayList<>();

        try (MantleWriter writer = writer()) {
            pieces.trimmed().write(writer, 0, 0, (x, y, z, state) -> placed.add(x));
        }

        assertEquals("town/chest@1", chunks.at(1, 30, 1, String.class));
        assertEquals(rock, chunks.at(2, 30, 1, NativeBlockState.class));
        assertEquals(null, chunks.at(2, 30, 1, String.class));
        assertEquals(List.of(1), placed);
    }

    @Test
    public void aPieceMeetsATreeWithItsBlocksNotWithItsAir() {
        RecordedPieces pieces = new RecordedPieces();
        pieces.add(-1, 30, -16, rock, 0);
        pieces.add(-1, 40, -16, B.getState("minecraft:air"), 0);
        pieces.add(-1, -1, -16, rock, 0);

        assertTrue(pieces.meets(-1, 30, -16));
        assertFalse(pieces.meets(-1, 31, -16));
        assertFalse(pieces.meets(-1, 29, -16));
        assertFalse(pieces.meets(-1, 40, -16));
        assertFalse(pieces.meets(-1, -1, -16));
        assertFalse("another chunk", pieces.meets(15, 30, -16));
        assertEquals(1, pieces.chunks().size());
    }

    @Test
    public void onlyWhatThePiecesDidThemselvesIsKnownBeforeAChunkIsWritten() {
        PieceRecorder recorder = new PieceRecorder(engineMantle);
        recorder.set(1, 30, 1, rock);
        recorder.setData(1, 30, 1, "town/chest@1");

        assertEquals("town/chest@1", recorder.getData(1, 30, 1, String.class));
        assertEquals(null, recorder.getData(1, 31, 1, String.class));
        for (Runnable look : new Runnable[]{() -> recorder.get(1, 30, 1), () -> recorder.isSolid(1, 30, 1), () -> recorder.isCarved(1, 30, 1),
                () -> recorder.getData(1, 30, 1, MatterCavern.class)}) {
            assertThrowsUnknown(look);
        }
    }

    private static void assertThrowsUnknown(Runnable look) {
        try {
            look.run();
        } catch (IllegalStateException expected) {
            return;
        }
        throw new AssertionError("A piece may not look at the world before its chunk is written");
    }

    private void placeAtOnce(MantleWriter writer, IrisStructurePlacement placement, KList<PlacedStructurePiece> pieces) {
        IrisStructure structure = structure();
        RNG rng = new RNG(5L);
        writer.beginObjectPlacement(placement.isAllowWater() ? ObjectWaterRule.ENTERS_WATER : ObjectWaterRule.KEEP_OUT);
        try {
            for (PlacedStructurePiece piece : pieces) {
                String key = piece.getObject().getLoadKey();
                String marker = StructurePlacementMarker.encodeStructure(key, StructureWork.structurePlacementId("town", key, piece.getX(), piece.getY(), piece.getZ()), "town");
                int placed = piece.getObject().place(piece.getX(), piece.getY(), piece.getZ(), writer, structure.piecePlacement(piece).setWaterloggable(placement.isAllowWater()), rng,
                        (position, state) -> {
                            if (StructureWork.shouldWriteStructureMarker(state)) {
                                writer.setData(position.getX(), position.getY(), position.getZ(), marker);
                            }
                        }, null, data);
                assertTrue(placed != -1);
            }
        } finally {
            writer.endObjectPlacement();
        }
    }

    private void writeByChunk(MantleWriter writer, IrisStructurePlacement placement, KList<PlacedStructurePiece> pieces, Random random) {
        RNG rng = new RNG(5L);
        StructureWork.Pieces recorded = StructureWork.Pieces.record(engineMantle, placement, structure(), pieces, rng);
        assertEquals(0, recorded.failed());
        List<int[]> order = new ArrayList<>();
        for (int chunkX = -2; chunkX <= 2; chunkX++) {
            for (int chunkZ = -2; chunkZ <= 2; chunkZ++) {
                order.add(new int[]{chunkX, chunkZ});
            }
        }
        Collections.shuffle(order, random);
        for (int[] chunk : order) {
            recorded.write(writer, engineMantle, placement, rng, chunk[0], chunk[1]);
        }
    }

    private static IrisStructure structure() {
        IrisStructure structure = new IrisStructure();
        structure.setLoadKey("town");
        return structure;
    }

    private MantleWriter writer() {
        return new MantleWriter(engineMantle, chunks.mantle(), 0, 0, 2, false);
    }

    /** Boulders with markers, puddles and caves on the land, always the same for a seed. */
    private void land(int seed) {
        chunks = new MantleChunks(HEIGHT);
        Random random = new Random(seed);
        for (int index = 0; index < 4_000; index++) {
            int x = random.nextInt(-REACH, REACH);
            int y = random.nextInt(LAND - 8, LAND + 16);
            int z = random.nextInt(-REACH, REACH);
            switch (random.nextInt(5)) {
                case 0 -> chunks.set(x, y, z, NativeBlockState.class, B.getState("minecraft:water"));
                case 1 -> chunks.set(x, y, z, NativeBlockState.class, B.getState("minecraft:oak_stairs[waterlogged=true]"));
                case 2 -> chunks.set(x, y, z, NativeBlockState.class, B.getState("minecraft:air"));
                case 3 -> chunks.set(x, y, z, MatterCavern.class, new MatterCavern(true, "", (byte) 0));
                default -> {
                    chunks.set(x, y, z, NativeBlockState.class, rock);
                    chunks.set(x, y, z, String.class, "rocks/boulder@5");
                }
            }
        }
    }

    /** A box of blocks that look at what stands there: some take in water, some hang on others, some are a crown, some are empty. */
    private PlacedStructurePiece piece(Random random) {
        List<String> palette = List.of("minecraft:oak_planks", "minecraft:oak_stairs", "minecraft:oak_stairs[waterlogged=true]", "minecraft:oak_leaves",
                "minecraft:oak_leaves[waterlogged=true]", "minecraft:chest", "minecraft:air", "minecraft:water", "minecraft:oak_log");
        IrisObject object = new IrisObject(9, 7, 9);
        object.setLoadKey("town/piece" + random.nextInt(3));
        Map<IrisBlockVector, IrisBlockVector> supports = new HashMap<>();
        Set<TreeGrounding.Cell> canopy = new HashSet<>();
        Map<IrisBlockVector, ObjectFixture> fixtures = new HashMap<>();
        List<IrisBlockVector> cleared = new ArrayList<>();
        for (int x = -4; x <= 4; x++) {
            for (int y = -3; y <= 3; y++) {
                for (int z = -4; z <= 4; z++) {
                    IrisBlockVector position = new IrisBlockVector(x, y, z);
                    if (random.nextInt(6) == 0) {
                        cleared.add(position);
                    }
                    if (random.nextBoolean()) {
                        continue;
                    }
                    NativeBlockState state = B.getState(palette.get(random.nextInt(palette.size())));
                    object.getBlocks().put(position, state);
                    switch (random.nextInt(6)) {
                        case 0 -> canopy.add(new TreeGrounding.Cell(x, y, z));
                        case 1 -> object.getStates().put(position, new TileData(state.key(), new KMap<>()));
                        case 2 -> fixtures.put(position, ObjectFixture.of(List.of("town/loot"), null, "guard", List.of()));
                        default -> {
                        }
                    }
                }
            }
        }
        for (IrisBlockVector position : object.getBlocks().keys()) {
            // Nothing hangs on a block that itself may not fit.
            if ((position.getBlockY() & 1) == 0 && random.nextInt(4) == 0) {
                supports.put(position.clone(), new IrisBlockVector(position.getBlockX(), position.getBlockY() - 1, position.getBlockZ()));
            }
        }
        canopy.removeIf(cell -> (cell.y() & 1) != 0);
        object.setAttachmentSupports(supports);
        object.setTreeGrounding(TreeGrounding.create(List.of(), 0, canopy));
        object.setDetails(new ObjectDetails(null, fixtures, cleared, List.of(), true));
        int x = random.nextInt(-12, 12);
        int y = random.nextInt(LAND - 4, LAND + 12);
        int z = random.nextInt(-12, 12);
        return new PlacedStructurePiece(object, x, y, z, IrisObjectRotation.of(0, 90 * random.nextInt(4), 0), x - 4, y - 3, z - 4, x + 4, y + 3, z + 4);
    }

    private Map<String, Object> blocks() {
        Map<String, Object> blocks = new HashMap<>();
        for (int x = -REACH; x < REACH; x++) {
            for (int z = -REACH; z < REACH; z++) {
                for (int y = 0; y < HEIGHT; y++) {
                    String position = " at " + x + "," + y + "," + z;
                    for (Class<?> type : KEPT) {
                        Object value = chunks.at(x, y, z, type);
                        if (value != null) {
                            blocks.put(type.getSimpleName() + position, value);
                        }
                    }
                }
            }
        }
        return blocks;
    }
}
