package art.arcane.iris.generation.mantle;

import art.arcane.iris.configuration.IrisSettings;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.structure.layout.LayoutBounds;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.placement.IrisStructureTerrain;
import art.arcane.iris.structure.placement.PlacedStructurePiece;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.matter.MatterCavern;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.structure.StructureCarveShape;
import art.arcane.volmlib.util.structure.StructureTerrainMode;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class StructureCarveTest {
    private static final int RIVER_BED = 60;
    private static final int RIVER_HEAD = 64;
    private static final int LAND = 70;

    @Rule
    public final PlatformBinding platform = PlatformBinding.mockPlatform();

    private Engine engine;
    private MantleWriter writer;
    private IrisSettings previousSettings;

    @Before
    @SuppressWarnings("unchecked")
    public void setUp() {
        previousSettings = IrisSettings.settings;
        IrisSettings.settings = new IrisSettings();
        engine = mock(Engine.class);
        IrisComplex complex = mock(IrisComplex.class);
        ProceduralStream<WaterRole> roles = mock(ProceduralStream.class);
        ProceduralStream<Integer> heights = mock(ProceduralStream.class);
        ProceduralStream<Double> heads = mock(ProceduralStream.class);
        when(engine.getComplex()).thenReturn(complex);
        when(engine.getMinHeight()).thenReturn(-64);
        when(engine.getHeight()).thenReturn(384);
        when(roles.get(anyDouble(), anyDouble())).thenAnswer(call -> river(call.getArgument(0)) ? WaterRole.CHANNEL : WaterRole.NONE);
        when(heights.get(anyDouble(), anyDouble())).thenAnswer(call -> river(call.getArgument(0)) ? RIVER_BED : LAND);
        when(heads.getDouble(anyDouble(), anyDouble())).thenAnswer(call -> river(call.getArgument(0)) ? (double) RIVER_HEAD : 63D);
        when(complex.getWaterRoleStream()).thenReturn(roles);
        when(complex.getRoundedHeighteightStream()).thenReturn(heights);
        when(complex.getWaterHeadStream()).thenReturn(heads);
        writer = mock(MantleWriter.class);
    }

    @After
    public void tearDown() {
        IrisSettings.settings = previousSettings;
    }

    @Test
    public void boreSkipsRiverColumnsAndTheirBanks() {
        carve(box(), terrain(StructureTerrainMode.BORE, StructureCarveShape.BOX));

        assertRiverKept();
    }

    @Test
    public void forceCarveBoxSkipsRiverColumnsAndTheirBanks() {
        carve(box(), terrain(StructureTerrainMode.FORCE_CARVE, StructureCarveShape.BOX));

        assertRiverKept();
    }

    @Test
    public void roundedForceCarveSkipsRiverColumnsAndTheirBanks() {
        carve(slab(), terrain(StructureTerrainMode.FORCE_CARVE, StructureCarveShape.ROUNDED));

        verify(writer, never()).setForcedCarve(eq(3), eq(60), eq(1), any(MatterCavern.class));
        verify(writer, never()).setForcedCarve(eq(1), eq(60), eq(1), any(MatterCavern.class));
        verify(writer).setForcedCarve(eq(3), eq(55), eq(1), any(MatterCavern.class));
        verify(writer).setForcedCarve(eq(0), eq(60), eq(1), any(MatterCavern.class));
        verify(writer).setForcedCarve(eq(8), eq(60), eq(1), any(MatterCavern.class));
    }

    @Test
    public void theChunksOfAStructureCarveWhatItWouldAtOnce() {
        for (StructureCarveShape shape : StructureCarveShape.values()) {
            for (StructureTerrainMode mode : new StructureTerrainMode[]{StructureTerrainMode.BORE, StructureTerrainMode.FORCE_CARVE}) {
                StructureCarve carve = StructureCarve.of(engine, "test", slab(), terrain(mode, shape).setHorizontalPadding(12), 5L);
                Set<String> whole = carved(carve, List.of(carve.columns()));
                List<LayoutBounds> chunks = new ArrayList<>();
                for (int x = 2; x >= -2; x--) {
                    for (int z = -2; z <= 2; z++) {
                        chunks.add(new LayoutBounds(x * 16, z * 16, x * 16 + 15, z * 16 + 15));
                    }
                }

                assertFalse(whole.isEmpty());
                assertEquals(shape + " " + mode, whole, carved(carve, chunks));
            }
        }
    }

    @Test
    public void aStructureThatKeepsItsTerrainCarvesNothing() {
        assertNull(StructureCarve.of(engine, "test", slab(), terrain(StructureTerrainMode.PRESERVE, StructureCarveShape.BOX), 5L));
        assertNull(StructureCarve.of(engine, "test", slab(), terrain(StructureTerrainMode.SOURCE, StructureCarveShape.BOX), 5L));
    }

    private void carve(KList<PlacedStructurePiece> pieces, IrisStructureTerrain terrain) {
        StructureCarve carve = StructureCarve.of(engine, "test", pieces, terrain, 5L);
        carve.write(writer, carve.columns());
    }

    private static Set<String> carved(StructureCarve carve, List<LayoutBounds> parts) {
        Set<String> carved = new HashSet<>();
        MantleWriter taking = mock(MantleWriter.class);
        doAnswer(call -> {
            assertTrue("carved twice", carved.add(call.getArgument(0) + "," + call.getArgument(1) + "," + call.getArgument(2)));
            return null;
        }).when(taking).setForcedCarve(anyInt(), anyInt(), anyInt(), any(MatterCavern.class));
        parts.forEach(part -> carve.write(taking, part));
        return carved;
    }

    private void assertRiverKept() {
        verify(writer, never()).setForcedCarve(eq(3), eq(62), eq(1), any(MatterCavern.class));
        verify(writer, never()).setForcedCarve(eq(4), eq(68), eq(1), any(MatterCavern.class));
        verify(writer, never()).setForcedCarve(eq(1), eq(58), eq(1), any(MatterCavern.class));
        verify(writer, never()).setForcedCarve(eq(6), eq(64), eq(1), any(MatterCavern.class));
        verify(writer).setForcedCarve(eq(3), eq(55), eq(1), any(MatterCavern.class));
        verify(writer).setForcedCarve(eq(1), eq(66), eq(1), any(MatterCavern.class));
        verify(writer).setForcedCarve(eq(0), eq(62), eq(1), any(MatterCavern.class));
        verify(writer).setForcedCarve(eq(7), eq(62), eq(1), any(MatterCavern.class));
    }

    private static boolean river(Object x) {
        int blockX = (int) Math.floor(((Number) x).doubleValue());
        return blockX == 3 || blockX == 4;
    }

    private static IrisStructureTerrain terrain(StructureTerrainMode mode, StructureCarveShape shape) {
        return new IrisStructureTerrain()
                .setMode(mode)
                .setShape(shape)
                .setFloorPadding(10)
                .setCeilingPadding(4);
    }

    private static KList<PlacedStructurePiece> box() {
        return new KList<>(new PlacedStructurePiece(null, 4, -4, 1, IrisObjectRotation.of(0, 0, 0),
                0, -4, 0, 8, 0, 2));
    }

    private static KList<PlacedStructurePiece> slab() {
        int y = -4;
        NativeBlockState stone = mock(NativeBlockState.class);
        when(stone.isSolid()).thenReturn(true);
        when(stone.key()).thenReturn("minecraft:stone");
        when(stone.materialKey()).thenReturn("minecraft:stone");
        IrisObject object = new IrisObject(9, 1, 3);
        for (int x = 0; x < 9; x++) {
            for (int z = 0; z < 3; z++) {
                object.setUnsigned(x, 0, z, stone);
            }
        }
        return new KList<>(new PlacedStructurePiece(object, 4, y, 1, IrisObjectRotation.of(0, 0, 0),
                0, y, 0, 8, y, 2));
    }
}
