package art.arcane.iris.generation.mantle;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.hydrology.engine.HydrologyRuntime;
import art.arcane.iris.generation.hydrology.raster.ChunkWaterRaster;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.integration.Identifier;
import art.arcane.iris.structure.layout.IrisSiteLayout;
import art.arcane.iris.structure.layout.IrisStructureLayout;
import art.arcane.iris.structure.layout.SiteGround;
import art.arcane.iris.structure.object.HydrologyWaterFixture;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.ObjectWaterRule;
import art.arcane.iris.structure.placement.IrisStructure;
import art.arcane.iris.structure.placement.IrisStructureAnchorMode;
import art.arcane.iris.structure.placement.IrisStructurePlacement;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.mantle.runtime.Mantle;
import art.arcane.volmlib.util.mantle.runtime.MantleChunk;
import art.arcane.volmlib.util.math.RNG;
import art.arcane.volmlib.util.matter.Matter;
import art.arcane.volmlib.util.matter.MatterSlice;
import art.arcane.volmlib.util.stream.ProceduralStream;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.InOrder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class StructureWorkWaterTest {
    private static final int X = 4;
    private static final int Z = 4;

    @Rule
    public final PlatformBinding platform = PlatformBinding.mockPlatform();

    private final HydrologyWaterFixture world = new HydrologyWaterFixture();
    private final List<Write> writes = new ArrayList<>();
    private final Map<Integer, Matter> sections = new HashMap<>();
    private IrisSettings previousSettings;
    private MantleWriter writer;
    private EngineMantle engineMantle;

    @Before
    @SuppressWarnings("unchecked")
    public void setUp() {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        Engine engine = world.data().getEngine();
        IrisComplex complex = world.complex();
        HydrologyRuntime runtime = mock(HydrologyRuntime.class);
        ChunkWaterRaster raster = mock(ChunkWaterRaster.class);
        ProceduralStream<Integer> floors = mock(ProceduralStream.class);
        when(floors.get(anyDouble(), anyDouble())).thenAnswer(call -> world.floorAt(block(call.getArgument(0)), block(call.getArgument(1))));
        when(complex.getRoundedHeighteightStream()).thenReturn(floors);
        when(complex.getHydrologyRuntime()).thenReturn(runtime);
        when(runtime.enabled()).thenReturn(true);
        when(runtime.raster(anyInt(), anyInt())).thenReturn(raster);
        when(raster.role(anyInt(), anyInt())).thenAnswer(call -> complex.getWaterRoleStream().get((double) call.<Integer>getArgument(0), (double) call.<Integer>getArgument(1)));
        when(raster.waterHead(anyInt(), anyInt())).thenAnswer(call -> world.headAt(call.getArgument(0), call.getArgument(1)));
        when(raster.terrainHeight(anyInt(), anyInt())).thenAnswer(call -> world.floorAt(call.getArgument(0), call.getArgument(1)));
        engineMantle = mock(EngineMantle.class);
        when(engineMantle.getEngine()).thenReturn(engine);
        when(engineMantle.getComplex()).thenReturn(complex);
        when(engineMantle.getData()).thenReturn(world.data());
        HydrologyWaterFixture.Placer heights = world.placer();
        when(engineMantle.getHighest(anyInt(), anyInt(), any(), anyBoolean())).thenAnswer(call -> heights.getHighest(call.getArgument(0), call.getArgument(1), world.data(), call.<Boolean>getArgument(3)));
        Mantle<Matter> mantle = mock(Mantle.class);
        MantleChunk<Matter> chunk = mock(MantleChunk.class);
        when(mantle.getWorldHeight()).thenReturn(256);
        when(mantle.getChunk(0, 0)).thenReturn(chunk);
        when(mantle.useChunk(0, 0)).thenAnswer(call -> chunk.use());
        when(chunk.use()).thenReturn(chunk);
        when(chunk.getOrCreate(anyInt())).thenAnswer(call -> section(call.getArgument(0)));
        writer = new MantleWriter(engineMantle, mantle, 0, 0, 0, false);
    }

    @After
    public void tearDown() {
        writer.close();
        IrisSettings.settings = previousSettings;
    }

    @Test
    public void objectsThatForcePlaceThemselvesWriteThroughUnevenWater() {
        world.water(WaterRole.CHANNEL, 9, 13);
        world.column(X + 1, Z, WaterRole.CHANNEL, 9, 16);
        IrisObject object = HydrologyWaterFixture.raft();
        IrisObjectPlacement config = new IrisObjectPlacement().setForcePlace(true);

        writer.beginObjectPlacement(config.waterRule());
        int result = object.place(X, Z, writer, config, new RNG(7L), world.data());
        writer.endObjectPlacement();

        assertTrue(result >= 0);
        assertEquals("every block lands over the channel", 10, writes.size());
        assertEquals(world.headAt(X, Z), lowestWriteAt(X, Z));
    }

    @Test
    public void piecesStayOutOfWaterUnlessThePlacementAllowsIt() {
        world.water(WaterRole.CHANNEL, 9, 13);
        IrisStructure structure = new IrisStructure();
        int head = world.headAt(X, Z);
        PlacedStructurePiece raft = new PlacedStructurePiece(HydrologyWaterFixture.raft(), X, head + 1, Z, IrisObjectRotation.of(0, 0, 0),
                X - 1, head, Z - 1, X + 1, head + 2, Z + 1);
        for (IrisStructureAnchorMode anchor : IrisStructureAnchorMode.values()) {
            writes.clear();
            place(new IrisStructurePlacement().setAnchor(anchor), structure, raft);

            assertFalse("the block above the water places", writes.isEmpty());
            assertNoWaterOverwritten();
            writes.clear();

            place(new IrisStructurePlacement().setAnchor(anchor).setAllowWater(true), structure, raft);
            assertTrue("allowWater fills the water", writes.stream().anyMatch(write -> write.y() == head));
        }
    }

    @Test
    public void aPieceOnKeptLandGoesIntoWaterToo() {
        world.water(WaterRole.CHANNEL, 9, 13);
        IrisStructure structure = new IrisStructure();
        structure.setLayout(new IrisStructureLayout().setSite(new IrisSiteLayout().setGround(SiteGround.KEEP)));
        int head = world.headAt(X, Z);

        place(new IrisStructurePlacement(), structure, new PlacedStructurePiece(HydrologyWaterFixture.raft(), X, head + 1, Z, IrisObjectRotation.of(0, 0, 0),
                X - 1, head, Z - 1, X + 1, head + 2, Z + 1));

        assertTrue(writes.stream().anyMatch(write -> write.y() == head));
    }

    @Test
    public void thePiecesOfAChunkAreWrittenByTheWaterRuleOfTheirPlacementEvenWhenThatFails() {
        PlacedStructurePiece raft = new PlacedStructurePiece(HydrologyWaterFixture.raft(), X, 40, Z, IrisObjectRotation.of(0, 0, 0),
                X - 1, 39, Z - 1, X + 1, 41, Z + 1);
        for (boolean allowWater : new boolean[]{false, true}) {
            for (IllegalStateException failure : new IllegalStateException[]{null, new IllegalStateException("broken chunk")}) {
                MantleWriter chunk = mock(MantleWriter.class);
                if (failure != null) {
                    doThrow(failure).when(chunk).set(anyInt(), anyInt(), anyInt(), any(NativeBlockState.class));
                }
                IrisStructurePlacement placement = new IrisStructurePlacement().setAllowWater(allowWater);
                RNG rng = new RNG(7L);
                StructureWork.Pieces pieces = StructureWork.Pieces.record(engineMantle, placement, new IrisStructure(), new KList<>(raft), rng);

                try {
                    pieces.write(chunk, engineMantle, placement, rng, 0, 0);
                    assertNull(failure);
                } catch (IllegalStateException thrown) {
                    assertSame(failure, thrown);
                }

                InOrder order = inOrder(chunk);
                order.verify(chunk).beginObjectPlacement(allowWater ? ObjectWaterRule.ENTERS_WATER : ObjectWaterRule.KEEP_OUT);
                order.verify(chunk, atLeastOnce()).set(anyInt(), anyInt(), anyInt(), any(NativeBlockState.class));
                order.verify(chunk).endObjectPlacement();
            }
        }
    }

    @Test
    public void unforcedObjectsStayOffRiverWater() {
        world.water(WaterRole.CHANNEL, 9, 13);
        IrisObject object = HydrologyWaterFixture.raft();

        int result = object.place(X, Z, writer, new IrisObjectPlacement(), new RNG(7L), world.data());

        assertEquals(-1, result);
        assertTrue(writes.isEmpty());
    }

    private void place(IrisStructurePlacement placement, IrisStructure structure, PlacedStructurePiece piece) {
        RNG rng = new RNG(7L);
        StructureWork.Pieces pieces = StructureWork.Pieces.record(engineMantle, placement, structure, new KList<>(piece), rng);
        assertEquals(0, pieces.failed());
        pieces.write(writer, engineMantle, placement, rng, 0, 0);
    }

    private void assertNoWaterOverwritten() {
        for (Write write : writes) {
            WaterRole role = world.complex().getWaterRoleStream().get((double) write.x(), (double) write.z());
            if (role.wet()) {
                assertFalse(write + " overwrites river water",
                        write.y() > world.floorAt(write.x(), write.z()) && write.y() <= world.headAt(write.x(), write.z()));
            }
        }
    }

    private int lowestWriteAt(int x, int z) {
        int lowest = Integer.MAX_VALUE;
        for (Write write : writes) {
            if (write.x() == x && write.z() == z) {
                lowest = Math.min(lowest, write.y());
            }
        }
        return lowest;
    }

    @SuppressWarnings("unchecked")
    private Matter section(int index) {
        return sections.computeIfAbsent(index, ignored -> {
            Matter matter = mock(Matter.class);
            MatterSlice<NativeBlockState> blocks = mock(MatterSlice.class);
            doAnswer(call -> {
                writes.add(new Write(call.getArgument(0), (index << 4) | call.<Integer>getArgument(1), call.getArgument(2)));
                return null;
            }).when(blocks).set(anyInt(), anyInt(), anyInt(), any());
            when(matter.getClass(any())).thenAnswer(call -> call.getArgument(0).getClass());
            doReturn(blocks).when(matter).slice(NativeBlockState.class);
            doReturn(mock(MatterSlice.class)).when(matter).getSlice(Identifier.class);
            return matter;
        });
    }

    private static int block(Object coordinate) {
        return (int) Math.floor(((Number) coordinate).doubleValue());
    }

    private record Write(int x, int y, int z) {
    }
}
