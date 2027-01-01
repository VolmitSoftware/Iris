package art.arcane.iris.generation.stage;

import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.subterrain.SubterrainCell;
import art.arcane.iris.generation.subterrain.SubterrainRoom;
import art.arcane.iris.generation.decoration.IrisCeilingDecorator;
import art.arcane.iris.generation.decoration.IrisSurfaceDecorator;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.SeedManager;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.generation.terrain.transform.TerrainTransformRuntime;
import art.arcane.iris.generation.terrain.Terrain3DColumn;
import art.arcane.iris.generation.context.ChunkContext;
import art.arcane.iris.generation.mantle.CaveTerrainSnapshot;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.iris.generation.biome.IrisBiome;
import art.arcane.iris.generation.decoration.IrisDecorationPart;
import art.arcane.iris.generation.decoration.IrisDecorator;
import art.arcane.iris.generation.decoration.IrisWallDecorator;
import art.arcane.iris.generation.decoration.WallSide;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.hunk.Hunk;
import art.arcane.iris.generation.block.B;
import art.arcane.iris.generation.chunk.SectionBuffer;
import art.arcane.iris.generation.chunk.ColumnExtentListeningHunk;
import art.arcane.iris.spi.IrisPlatform;
import art.arcane.iris.spi.IrisPlatforms;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.slices.MarkerMatter;
import org.junit.Test;
import org.junit.Before;
import org.junit.After;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

public class IrisNaturalCaveScanTest {
    private MockedStatic<B> blocks;

    @Before
    public void prepareBlocks() {
        blocks = mockStatic(B.class, CALLS_REAL_METHODS);
        blocks.when(() -> B.getState(anyString())).thenReturn(null);
    }

    @After
    public void releaseBlocks() {
        blocks.close();
    }

    @Test
    public void narrowScanPreservesDecoratedBlocksMarkersAndMutationOrder() throws Exception {
        verifyScan(5, 3, true);
    }

    @Test
    public void chunkScanPreservesDecoratedBlocksMarkersAndMutationOrder() throws Exception {
        verifyScan(16, 16, true);
    }

    @Test
    public void scanWithoutCaveSpawnersWritesNoCaveMarkers() throws Exception {
        verifyScan(16, 16, false);
    }

    @Test
    public void reservedWalkingPassageKeepsFloorClearAndDecoratesHighCeiling() throws Exception {
        Fixture fixture = new Fixture();
        SubterrainRoom room = mock(SubterrainRoom.class);
        doReturn(true).when(room).reservedPassage();
        SubterrainCell passage = new SubterrainCell(SubterrainCell.Kind.AIR, "minecraft:cave_air", room);
        Engine engine = fixture.modifier.getEngine();
        doReturn(passage).when(engine).getSubterrainCell(-32, 2, 48);
        Hunk<NativeBlockState> output = Hunk.newArrayHunk(1, 32, 1);
        for (int y = 0; y < 32; y++) {
            output.setRaw(0, y, 0, y >= 2 && y <= 12 ? fixture.air : fixture.stone);
        }

        fixture.modifier.decorateNaturalCaves(-32, 48, output, null);

        assertEquals(List.of("ceiling:0:0:12:6:11"), fixture.calls);
        assertSame(fixture.air, output.getRaw(0, 2, 0));
        assertSame(fixture.air, output.getRaw(0, 3, 0));
        assertSame(fixture.air, output.getRaw(0, 4, 0));
        assertSame(fixture.ceiling, output.getRaw(0, 12, 0));
    }

    @Test
    public void decorationReusesOnlyTheCarveSnapshotOfItsOwnChunk() throws Exception {
        Fixture fixture = new Fixture();
        ChunkContext context = mock(ChunkContext.class);
        doReturn(CaveTerrainSnapshot.capture(fixture.chunk, -2, 3)).when(context).getCaveTerrain();
        clearInvocations(fixture.mantle);
        fixture.modifier.decorateNaturalCaves(-32, 48, fixture.output(3, 2), context);
        verify(fixture.mantle, never()).useChunk(anyInt(), anyInt());
        verify(context).setCaveTerrain(null);
        assertFalse(fixture.calls.isEmpty());

        Fixture other = new Fixture();
        ChunkContext stale = mock(ChunkContext.class);
        doReturn(CaveTerrainSnapshot.capture(other.chunk, 5, 5)).when(stale).getCaveTerrain();
        clearInvocations(other.mantle);
        other.modifier.decorateNaturalCaves(-32, 48, other.output(3, 2), stale);
        verify(other.mantle).useChunk(-2, 3);
        assertEquals(fixture.calls, other.calls);
    }

    @Test
    public void listenerFailureReleasesMantleChunk() throws Exception {
        Fixture fixture = new Fixture();
        IllegalStateException failure = new IllegalStateException("listener rejected decoration");
        Hunk<NativeBlockState> output = fixture.output(3, 2).listen((x, y, z, state) -> {
            throw failure;
        });
        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> fixture.modifier.decorateNaturalCaves(-32, 48, output, null)));
        verify(fixture.chunk).release();
    }

    @Test
    @SuppressWarnings("unchecked")
    public void dimensionFailureReleasesMantleChunk() throws Exception {
        Fixture fixture = new Fixture();
        Hunk<NativeBlockState> output = mock(Hunk.class);
        doReturn(3).when(output).getWidth();
        doReturn(2).when(output).getDepth();
        IllegalStateException failure = new IllegalStateException("height unavailable");
        doAnswer(call -> { throw failure; }).when(output).getHeight();
        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> fixture.modifier.decorateNaturalCaves(-32, 48, output, null)));
        verify(fixture.chunk).release();
    }

    @Test
    public void columnExtentScanMatchesFullScanWhenDecorationBuildsAboveTheColumnTop() throws Exception {
        IrisPlatforms.bind(mock(IrisPlatform.class));
        try {
            Fixture full = new Fixture(true);
            Hunk<NativeBlockState> fullOutput = full.sparseOutput(Hunk.newArrayHunk(16, 32, 16));
            List<String> fullWrites = new ArrayList<>();
            full.modifier.decorateNaturalCaves(-32, 48,
                    fullOutput.listen((x, y, z, state) -> fullWrites.add(x + ":" + y + ":" + z + ":" + state.key())), null);

            Fixture bounded = new Fixture(true);
            SectionBuffer holder = new SectionBuffer(32);
            bounded.sparseOutput(holder);
            List<String> boundedWrites = new ArrayList<>();
            bounded.modifier.decorateNaturalCaves(-32, 48, new ColumnExtentListeningHunk<>(holder,
                    (x, y, z, state) -> boundedWrites.add(x + ":" + y + ":" + z + ":" + state.key())), null);

            assertTrue("fixture must decorate a zone above the initial column top",
                    full.calls.contains("floor:0:0:27:1:3"));
            assertEquals(full.calls, bounded.calls);
            assertEquals(fullWrites, boundedWrites);
            assertEquals(full.markers, bounded.markers);
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = 0; y < 32; y++) {
                        NativeBlockState expected = fullOutput.getRaw(x, y, z);
                        NativeBlockState actual = holder.getStoredRaw(x, y, z);
                        assertEquals("block " + x + ":" + y + ":" + z,
                                expected == null ? null : expected.key(), actual == null ? null : actual.key());
                    }
                }
            }
        } finally {
            IrisPlatforms.unbind();
        }
    }

    @Test
    public void transformedCavesDecorateOnlyTheirRemainingFloorAndCeiling() throws Exception {
        Fixture fixture = new Fixture();
        fixture.transform();
        Hunk<NativeBlockState> output = fixture.cavity();
        output.setRaw(0, 4, 0, fixture.stone);
        output.setRaw(0, 5, 0, fixture.stone);
        fixture.modifier.decorateNaturalCaves(-32, 48, output, null);
        assertEquals(List.of("floor:0:0:5:1:3", "ceiling:0:0:8:1:3"), fixture.calls);
        assertSame(fixture.stone, output.getRaw(0, 4, 0));
        assertSame(fixture.stone, output.getRaw(0, 5, 0));
        assertSame(fixture.floor, output.getRaw(0, 6, 0));
        assertSame(fixture.ceiling, output.getRaw(0, 8, 0));
    }

    @Test
    public void transformedFilledCavesAndRemovedBoundariesRemainUndecorated() throws Exception {
        Fixture filled = new Fixture();
        filled.transform();
        Hunk<NativeBlockState> filledOutput = filled.cavity();
        for (int y = 4; y <= 8; y++) {
            filledOutput.setRaw(0, y, 0, filled.stone);
        }
        filled.modifier.decorateNaturalCaves(-32, 48, filledOutput, null);
        assertTrue(filled.calls.isEmpty());
        assertTrue(filled.markers.isEmpty());

        Fixture openRoof = new Fixture();
        openRoof.transform();
        Hunk<NativeBlockState> openRoofOutput = openRoof.cavity();
        for (int y = 9; y < 32; y++) {
            openRoofOutput.setRaw(0, y, 0, openRoof.air);
        }
        openRoof.modifier.decorateNaturalCaves(-32, 48, openRoofOutput, null);
        assertTrue(openRoof.calls.isEmpty());

        Fixture openFloor = new Fixture();
        openFloor.transform();
        Hunk<NativeBlockState> openFloorOutput = openFloor.cavity();
        for (int y = 0; y < 4; y++) {
            openFloorOutput.setRaw(0, y, 0, openFloor.air);
        }
        openFloor.modifier.decorateNaturalCaves(-32, 48, openFloorOutput, null);
        assertTrue(openFloor.calls.isEmpty());
    }

    @Test
    public void transformKeepsNaturalTerrainOpeningsOutOfCaveDecoration() throws Exception {
        Fixture fixture = new Fixture();
        fixture.transform();
        doReturn(true).when(fixture.complex).hasTerrain3D();
        Terrain3DColumn natural = Terrain3DColumn.fromOccupancy(31, 32, y -> y < 4 || y > 8);
        doReturn(natural).when(fixture.complex).naturalTerrainColumn(anyInt(), anyInt());
        fixture.modifier.decorateNaturalCaves(-32, 48, fixture.cavity(), null);
        assertTrue(fixture.calls.isEmpty());
        assertTrue(fixture.markers.isEmpty());
    }

    @Test
    public void blendedShiftedNaturalOpeningRetainsSurfaceDecorationOwnership() throws Exception {
        Fixture fixture = new Fixture();
        Terrain3DColumn natural = Terrain3DColumn.fromOccupancy(31, 32, y -> y <= 5 || y >= 12);
        Terrain3DColumn blended = Terrain3DColumn.fromOccupancy(31, 32, y -> y < 4 || y > 8);
        doReturn(natural).when(fixture.complex).naturalTerrainColumn(anyInt(), anyInt());
        ChunkContext context = mock(ChunkContext.class);
        doReturn(new ChunkContext.TransitionTerrainColumn(blended, 31))
                .when(context).getTransitionTerrain(0, 0);

        fixture.modifier.decorateNaturalCaves(-32, 48, fixture.cavity(), context);

        assertTrue(fixture.calls.isEmpty());
        assertTrue(fixture.markers.isEmpty());
    }

    @Test
    public void blendedUnrelatedCaveRemainsDecorated() throws Exception {
        Fixture fixture = new Fixture();
        Terrain3DColumn natural = Terrain3DColumn.fromOccupancy(31, 32, y -> y <= 18 || y >= 25);
        Terrain3DColumn blended = Terrain3DColumn.fromOccupancy(31, 32, y -> y < 4 || y > 8);
        doReturn(natural).when(fixture.complex).naturalTerrainColumn(anyInt(), anyInt());
        ChunkContext context = mock(ChunkContext.class);
        doReturn(new ChunkContext.TransitionTerrainColumn(blended, 31))
                .when(context).getTransitionTerrain(0, 0);

        fixture.modifier.decorateNaturalCaves(-32, 48, fixture.cavity(), context);

        assertEquals(List.of("floor:0:0:3:3:5", "ceiling:0:0:8:3:5"), fixture.calls);
    }

    @Test
    public void wallsAreDecoratedAfterFloorAndCeilingFromTheWallsBeforeThem() throws Exception {
        Fixture fixture = new Fixture();
        doReturn(true).when(fixture.dimension).hasWallDecorators(any());
        Hunk<NativeBlockState> output = Hunk.newArrayHunk(3, 32, 3);
        output.fill(fixture.stone);
        for (int y = 4; y <= 7; y++) {
            output.setRaw(1, y, 0, fixture.air);
            output.setRaw(1, y, 1, fixture.air);
        }

        fixture.modifier.decorateNaturalCaves(-32, 48, output, null);

        assertEquals(List.of("floor:1:0:3:2:4", "ceiling:1:0:7:2:4", "floor:1:1:3:2:4", "ceiling:1:1:7:2:4",
                "wall:1:7:0:EAST,WEST", "wall:1:6:0:EAST,WEST", "wall:1:5:0:EAST,WEST", "wall:1:4:0:EAST,WEST",
                "wall:1:7:1:EAST,SOUTH,WEST", "wall:1:6:1:EAST,SOUTH,WEST", "wall:1:5:1:EAST,SOUTH,WEST", "wall:1:4:1:EAST,SOUTH,WEST"),
                fixture.calls);
    }

    @Test
    public void aChunkThatFailsPartwayLeavesNothingForTheNext() throws Exception {
        List<String> expected = List.of("floor:1:1:3:2:4", "ceiling:1:1:7:2:4", "floor:2:1:3:2:4", "ceiling:2:1:7:2:4",
                "wall:1:7:1:NORTH,SOUTH,WEST", "wall:1:6:1:NORTH,SOUTH,WEST", "wall:1:5:1:NORTH,SOUTH,WEST", "wall:1:4:1:NORTH,SOUTH,WEST",
                "wall:2:7:1:NORTH,EAST,SOUTH", "wall:2:6:1:NORTH,EAST,SOUTH", "wall:2:5:1:NORTH,EAST,SOUTH", "wall:2:4:1:NORTH,EAST,SOUTH");
        IrisPlatforms.bind(mock(IrisPlatform.class));
        try {
            assertEquals(expected, decorateTwoColumns(Integer.MAX_VALUE));
            // The second column fails at its ceiling, when the first one is already recorded.
            assertThrows(IllegalStateException.class, () -> decorateTwoColumns(3));
            assertEquals(expected, decorateTwoColumns(Integer.MAX_VALUE));
            assertEquals(expected, decorateTwoColumns(Integer.MAX_VALUE));
        } finally {
            IrisPlatforms.unbind();
        }
    }

    /** Decorates two open columns side by side in solid stone and fails after {@code writes} blocks. */
    private static List<String> decorateTwoColumns(int writes) throws Exception {
        Fixture fixture = new Fixture();
        doReturn(true).when(fixture.dimension).hasWallDecorators(any());
        SectionBuffer blocks = new SectionBuffer(32);
        for (int column = 0; column < 256; column++) {
            blocks.fillColumnRun(column & 15, column >> 4, 0, 31, fixture.stone);
        }
        blocks.fillColumnRun(1, 1, 4, 7, fixture.air);
        blocks.fillColumnRun(2, 1, 4, 7, fixture.air);
        int[] written = new int[1];
        fixture.modifier.decorateNaturalCaves(-32, 48, new ColumnExtentListeningHunk<>(blocks, (x, y, z, state) -> {
            if (written[0]++ == writes) {
                throw new IllegalStateException("write refused");
            }
        }), null);
        return fixture.calls;
    }

    private static void verifyScan(int width, int depth, boolean caveSpawners) throws Exception {
        Fixture fixture = new Fixture(false, caveSpawners);
        Hunk<NativeBlockState> output = fixture.output(width, depth);
        List<String> writes = new ArrayList<>();
        fixture.modifier.decorateNaturalCaves(-32, 48,
                output.listen((x, y, z, state) -> writes.add(x + ":" + y + ":" + z + ":" + state.key())), null);
        List<String> expectedCalls = new ArrayList<>();
        List<String> expectedMarkers = new ArrayList<>();
        List<String> expectedWrites = new ArrayList<>();
        Method markerRoll = IrisCarveModifier.class.getDeclaredMethod("markerRoll", int.class, int.class, int.class, long.class);
        markerRoll.setAccessible(true);
        for (int x = 0; x < width; x++) {
            for (int z = 0; z < depth; z++) {
                for (int floor : new int[]{2, 20}) {
                    int ceiling = floor == 2 ? 5 : 22;
                    expectedCalls.add("floor:" + x + ":" + z + ":" + (floor - 1) + ":" + (ceiling - floor - 1) + ":" + (ceiling - floor + 1));
                    expectedCalls.add("ceiling:" + x + ":" + z + ":" + ceiling + ":" + (ceiling - floor - 1) + ":" + (ceiling - floor + 1));
                    expectedWrites.add(x + ":" + floor + ":" + z + ":minecraft:moss_block");
                    if (floor == 2) {
                        expectedWrites.add(x + ":15:" + z + ":minecraft:stone");
                        for (int y = 20; y <= 22; y++) {
                            expectedWrites.add(x + ":" + y + ":" + z + ":minecraft:cave_air");
                        }
                    }
                    expectedWrites.add(x + ":" + ceiling + ":" + z + ":minecraft:calcite");
                    if (caveSpawners
                            && (boolean) markerRoll.invoke(fixture.modifier, x - 32, floor, z + 48, 0xC2B2AE3D27D4EB4FL)) {
                        expectedMarkers.add((x - 32) + ":" + floor + ":" + (z + 48) + ":" + MarkerMatter.CAVE_FLOOR);
                    }
                }
                for (int y = 0; y < 32; y++) {
                    NativeBlockState expected = initialState(fixture, y);
                    if (y == 2 || y == 20) {
                        expected = fixture.floor;
                    } else if (y == 5 || y == 22) {
                        expected = fixture.ceiling;
                    } else if (y == 15) {
                        expected = fixture.stone;
                    } else if (y == 21) {
                        expected = fixture.air;
                    }
                    assertSame("block " + x + ":" + y + ":" + z, expected, output.getRaw(x, y, z));
                }
            }
        }
        assertEquals(expectedCalls, fixture.calls);
        assertEquals(expectedWrites, writes);
        assertEquals(expectedMarkers, fixture.markers);
        assertEquals("fixture must exercise marker writes", caveSpawners, !expectedMarkers.isEmpty());
        verify(fixture.mantle).useChunk(-2, 3);
        verify(fixture.chunk).release();
    }

    private static NativeBlockState initialState(Fixture fixture, int y) {
        return y >= 2 && y <= 5 || y == 10 || y >= 14 && y <= 17 || y >= 28
                ? fixture.air : fixture.stone;
    }

    private static NativeBlockState block(String key, boolean solid) {
        NativeBlockState state = mock(NativeBlockState.class);
        doReturn(key).when(state).key();
        doReturn(key).when(state).materialKey();
        doReturn(solid).when(state).isSolid();
        return state;
    }

    private static final class Fixture {
        private final NativeBlockState air = block("minecraft:cave_air", false);
        private final NativeBlockState stone = block("minecraft:stone", true);
        private final NativeBlockState floor = block("minecraft:moss_block", true);
        private final NativeBlockState ceiling = block("minecraft:calcite", true);
        private final IrisCarveModifier modifier = mock(IrisCarveModifier.class, CALLS_REAL_METHODS);
        private final IrisComplex complex = mock(IrisComplex.class);
        private final IrisDimension dimension = mock(IrisDimension.class);
        private final Mantle<Matter> mantle;
        private final MantleChunk<Matter> chunk;
        private final List<String> calls = new ArrayList<>();
        private final List<String> markers = new ArrayList<>();

        private Fixture() throws Exception {
            this(false);
        }

        private Fixture(boolean buildAboveTop) throws Exception {
            this(buildAboveTop, true);
        }

        @SuppressWarnings("unchecked")
        private Fixture(boolean buildAboveTop, boolean caveSpawners) throws Exception {
            Engine engine = mock(Engine.class);
            doReturn(new KList<>()).when(dimension).getDisabledComponents();
            doReturn(dimension).when(engine).getDimension();
            doReturn(caveSpawners).when(dimension).hasUndergroundSpawners(engine);
            EngineMantle engineMantle = mock(EngineMantle.class);
            mantle = mock(Mantle.class);
            chunk = mock(MantleChunk.class);
            doReturn(engine).when(modifier).getEngine();
            doReturn(complex).when(modifier).getComplex();
            doReturn(complex).when(engine).getComplex();
            doReturn(32).when(engine).getHeight();
            doReturn(new SeedManager(1337L)).when(engine).getSeedManager();
            doReturn(engineMantle).when(engine).getMantle();
            doReturn(mantle).when(engineMantle).getMantle();
            doReturn(chunk).when(mantle).useChunk(-2, 3);
            doAnswer(call -> {
                markers.add(call.getArgument(0) + ":" + call.getArgument(1) + ":" + call.getArgument(2) + ":" + call.getArgument(3));
                return null;
            }).when(mantle).set(anyInt(), anyInt(), anyInt(), any());
            IrisBiome biome = mock(IrisBiome.class);
            doReturn(new IrisDecorator[]{new IrisDecorator()}).when(biome).getDecoratorBucket(IrisDecorationPart.NONE);
            doReturn(new IrisDecorator[]{new IrisDecorator()}).when(biome).getDecoratorBucket(IrisDecorationPart.CEILING);
            doReturn(biome).when(modifier).resolveCaveBoundaryBiome(argThat((CaveTerrainSnapshot terrain) -> terrain != null && terrain.covers(-2, 3)), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), any(), any(), any());
            IrisDecorantActuator decorant = mock(IrisDecorantActuator.class);
            IrisSurfaceDecorator surface = mock(IrisSurfaceDecorator.class);
            IrisCeilingDecorator roof = mock(IrisCeilingDecorator.class);
            doReturn(surface).when(decorant).getSurfaceDecorator();
            doReturn(roof).when(decorant).getCeilingDecorator();
            IrisWallDecorator wall = mock(IrisWallDecorator.class);
            doReturn(wall).when(decorant).getWallDecorator();
            doAnswer(call -> {
                IrisWallDecorator.Walls walls = call.getArgument(1);
                int x = call.getArgument(3);
                int y = call.getArgument(4);
                int z = call.getArgument(5);
                List<String> sides = new ArrayList<>();
                for (WallSide side : WallSide.values()) {
                    if ((walls.sides(x, y, z) & side.bit()) != 0) {
                        assertSame(stone, walls.block(x, y, z, side));
                        sides.add(side.name());
                    }
                }
                assertEquals(x - 32, (int) call.getArgument(6));
                assertEquals(z + 48, (int) call.getArgument(7));
                calls.add("wall:" + x + ":" + y + ":" + z + ":" + String.join(",", sides));
                return null;
            }).when(wall).decorate(any(), any(), eq(biome), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt());
            Field field = IrisCarveModifier.class.getDeclaredField("decorant");
            field.setAccessible(true);
            field.set(modifier, decorant);
            doAnswer(call -> {
                int x = call.getArgument(0);
                int z = call.getArgument(1);
                int y = call.getArgument(11);
                Hunk<NativeBlockState> output = call.getArgument(8);
                calls.add("floor:" + x + ":" + z + ":" + y + ":" + call.getArgument(12) + ":" + call.getArgument(13));
                output.setRaw(x, y + 1, z, floor);
                if (y == 1) {
                    output.setRaw(x, 15, z, stone);
                    for (int height = 20; height <= 22; height++) {
                        output.setRaw(x, height, z, air);
                    }
                    if (buildAboveTop) {
                        output.setRaw(x, 31, z, stone);
                    }
                }
                return null;
            }).when(surface).decorate(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), any(), eq(biome), any(), anyInt(), anyInt(), anyInt());
            doAnswer(call -> {
                int x = call.getArgument(0);
                int z = call.getArgument(1);
                int y = call.getArgument(11);
                Hunk<NativeBlockState> output = call.getArgument(8);
                calls.add("ceiling:" + x + ":" + z + ":" + y + ":" + call.getArgument(12) + ":" + call.getArgument(13));
                output.setRaw(x, y, z, ceiling);
                return null;
            }).when(roof).decorate(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), any(), eq(biome), any(), anyInt(), anyInt(), anyInt());
        }

        private <H extends Hunk<NativeBlockState>> H sparseOutput(H output) {
            for (int x = 0; x < output.getWidth(); x++) {
                for (int z = 0; z < output.getDepth(); z++) {
                    for (int y = 0; y < 32; y++) {
                        NativeBlockState state = initialState(this, y);
                        if (state != air) {
                            output.setRaw(x, y, z, state);
                        }
                    }
                }
            }
            return output;
        }

        private void transform() {
            doReturn(mock(TerrainTransformRuntime.class)).when(complex).getTerrainTransform();
            doReturn(true).when(complex).isTerrain3DOpening(anyInt(), anyInt(), anyInt());
        }

        private Hunk<NativeBlockState> cavity() {
            Hunk<NativeBlockState> output = Hunk.newArrayHunk(1, 32, 1);
            output.fill(stone);
            for (int y = 4; y <= 8; y++) {
                output.setRaw(0, y, 0, air);
            }
            return output;
        }

        private Hunk<NativeBlockState> output(int width, int depth) {
            Hunk<NativeBlockState> output = Hunk.newArrayHunk(width, 32, depth);
            for (int x = 0; x < width; x++) {
                for (int z = 0; z < depth; z++) {
                    for (int y = 0; y < 32; y++) {
                        output.setRaw(x, y, z, initialState(this, y));
                    }
                }
            }
            return output;
        }
    }
}
