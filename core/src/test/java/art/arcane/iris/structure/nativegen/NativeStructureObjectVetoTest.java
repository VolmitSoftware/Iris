package art.arcane.iris.structure.nativegen;

import art.arcane.iris.testsupport.EnginePlacementMocks;
import art.arcane.volmlib.nativelib.terrain.structure.NativeStructureVolume;

import art.arcane.iris.generation.block.TileData;
import art.arcane.iris.generation.hydrology.raster.WaterRole;
import art.arcane.iris.generation.terrain.IrisDimension;
import art.arcane.iris.structure.object.IObjectPlacer;
import art.arcane.iris.structure.object.IrisObject;
import art.arcane.iris.structure.object.IrisObjectPlacement;
import art.arcane.iris.structure.object.IrisObjectRotation;
import art.arcane.iris.structure.object.IrisObjectTranslate;
import art.arcane.iris.structure.object.ObjectPlaceMode;

import art.arcane.iris.pack.loading.IrisData;
import art.arcane.iris.generation.runtime.IrisComplex;
import art.arcane.iris.generation.runtime.Engine;
import art.arcane.iris.generation.mantle.EngineMantle;
import art.arcane.volmlib.nativelib.terrain.NativeBlockState;
import art.arcane.iris.testsupport.PlatformBinding;
import art.arcane.volmlib.util.math.Vector3i;
import art.arcane.volmlib.util.stream.ProceduralStream;
import art.arcane.volmlib.util.collection.KList;
import art.arcane.volmlib.util.math.RNG;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class NativeStructureObjectVetoTest {
    @Rule
    public final PlatformBinding platform = PlatformBinding.mockPlatform();

    private static final int SURFACE_Y = 80;

    private IrisData data;
    private Engine engine;
    private NativeBlockState log;

    @Before
    public void bindPlatform() {
        log = state("minecraft:oak_log", true);
        @SuppressWarnings("unchecked")
        ProceduralStream<Double> heightStream = mock(ProceduralStream.class);
        @SuppressWarnings("unchecked")
        ProceduralStream<WaterRole> roles = mock(ProceduralStream.class);
        when(roles.get(anyDouble(), anyDouble())).thenReturn(WaterRole.NONE);
        IrisComplex complex = mock(IrisComplex.class);
        when(complex.getHeightStream()).thenReturn(heightStream);
        when(complex.getWaterRoleStream()).thenReturn(roles);
        engine = EnginePlacementMocks.answerPlacementFromStubs(mock(Engine.class));
        when(engine.getHeight()).thenReturn(256);
        when(engine.getHeight(anyInt(), anyInt())).thenReturn(SURFACE_Y);
        when(engine.getHeight(anyInt(), anyInt(), eq(true))).thenAnswer(invocation ->
                engine.getHeight(invocation.getArgument(0), invocation.getArgument(1)));
        when(engine.getComplex()).thenReturn(complex);
        when(engine.getDimension()).thenReturn(mock(IrisDimension.class));
        volumes();
        data = mock(IrisData.class);
        when(data.getEngine()).thenReturn(engine);
    }

    @Test
    public void objectPlacesWhenNoNativeStructureIsNear() {
        RecordingPlacer placer = new RecordingPlacer(engine);

        assertTrue(place(placer) >= 0);
        assertFalse(placer.written().isEmpty());
    }

    @Test
    public void flattenSkirtRejectsATreeWhoseGroundWillBeLoweredOutsideThePiece() {
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(new NativeStructureVolume("minecraft:village_plains", 1, 64, -1, 11, 65, 7,
                new NativeStructureVolume.SurfaceAdjustment(List.of(
                        new NativeStructureVolume.SurfaceAnchor(1, 11, -1, 7, 64, 2)), 24, 64)));

        assertEquals(-1, place(placer));
        assertTrue(placer.written().isEmpty());
    }

    @Test
    public void flattenSkirtKeepsATreeWhereTheGradeDoesNotLowerItsGround() {
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(new NativeStructureVolume("minecraft:village_plains", 1, 96, -1, 11, 97, 7,
                new NativeStructureVolume.SurfaceAdjustment(List.of(
                        new NativeStructureVolume.SurfaceAnchor(1, 11, -1, 7, 96, 2)), 24, 64)));

        assertTrue(place(placer) >= 0);
        assertFalse(placer.written().isEmpty());
    }

    @Test
    public void flattenCutKeepsObjectsBelowTheRemainingCaveRoof() {
        when(engine.getHeight(anyInt(), anyInt())).thenReturn(140);
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(new NativeStructureVolume("minecraft:village_plains", 1, 120, -1, 11, 121, 7,
                new NativeStructureVolume.SurfaceAdjustment(List.of(
                        new NativeStructureVolume.SurfaceAnchor(1, 11, -1, 7, 120, 2)), 24, 64)));

        assertTrue(place(placer) >= 0);
        assertFalse(placer.written().isEmpty());
        verify(engine, times(1)).getHeight(0, 0);
    }

    @Test
    public void flattenCutKeepsObjectsAboveTheRemovedSurfaceBand() {
        when(engine.getHeight(anyInt(), anyInt())).thenReturn(40);
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(new NativeStructureVolume("minecraft:village_plains", 1, 20, -1, 11, 21, 7,
                new NativeStructureVolume.SurfaceAdjustment(List.of(
                        new NativeStructureVolume.SurfaceAnchor(1, 11, -1, 7, 20, 2)), 24, 64)));

        assertTrue(place(placer) >= 0);
        assertFalse(placer.written().isEmpty());
    }

    @Test
    public void flattenCutUsesHostGroundBelowAnUpperTerrainLayer() {
        EngineMantle mantle = mock(EngineMantle.class);
        when(engine.getMantle()).thenReturn(mantle);
        when(mantle.trueHeight(anyInt(), anyInt())).thenReturn(40);
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(new NativeStructureVolume("minecraft:village_plains", 1, 20, -1, 11, 21, 7,
                new NativeStructureVolume.SurfaceAdjustment(List.of(
                        new NativeStructureVolume.SurfaceAnchor(1, 11, -1, 7, 20, 2)), 24, 64)));

        assertTrue(place(placer) >= 0);
        assertFalse(placer.written().isEmpty());
    }

    @Test
    public void flattenCutConvertsTheHostGroundToNegativeWorldCoordinates() {
        when(engine.getMinHeight()).thenReturn(-256);
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(new NativeStructureVolume("minecraft:village_plains", 1, -190, -1, 11, -189, 7,
                new NativeStructureVolume.SurfaceAdjustment(List.of(
                        new NativeStructureVolume.SurfaceAnchor(1, 11, -1, 7, -190, 2)), 24, 64)));

        assertEquals(-1, place(placer));
        assertTrue(placer.written().isEmpty());
    }

    @Test
    public void canopyBlockInsideAPieceRejectsTheWholeObject() {
        int canopyY = plantedTopY();
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(volume(-1, canopyY, -1, 1, canopyY + 4, 1));

        assertEquals(-1, place(placer));
        assertTrue(placer.written().isEmpty());
    }

    @Test
    public void trunkBlockInsideAPieceRejectsTheWholeObject() {
        int baseY = plantedBottomY();
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(volume(0, baseY, 0, 0, baseY, 0));

        assertEquals(-1, place(placer));
        assertTrue(placer.written().isEmpty());
    }

    @Test
    public void negativeWorldMinimumConvertsMantleCoordinatesBeforeVeto() {
        when(engine.getMinHeight()).thenReturn(-256);
        int worldBaseY = plantedBottomY() - 256;
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(volume(0, worldBaseY, 0, 0, worldBaseY, 0));

        assertEquals(-1, place(placer));
        assertTrue(placer.written().isEmpty());
    }

    @Test
    public void obliqueRotationRejectsNativePiecesBeyondTheUnrotatedRadius() {
        IrisObject object = new IrisObject(21, 1, 21);
        object.setUnsigned(20, 0, 20, log);
        IrisObjectPlacement placement = placement();
        placement.setBottom(false);
        placement.setRotation(IrisObjectRotation.of(0, 45, 0));
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(volume(14, SURFACE_Y, 0, 14, SURFACE_Y, 0));

        assertEquals(-1, object.place(0, SURFACE_Y, 0, placer, placement, new RNG(1234L), data));
        assertTrue(placer.written().isEmpty());
    }

    @Test
    public void offCenterOriginRejectsNativePiecesAtTheFarEdge() {
        IrisObject object = new IrisObject(9, 1, 1);
        object.setCenter(new Vector3i(0, 0, 0));
        object.setUnsigned(8, 0, 0, log);
        IrisObjectPlacement placement = placement();
        placement.setBottom(false);
        placement.setRotation(IrisObjectRotation.of(0, 0, 0));
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(volume(8, SURFACE_Y, 0, 8, SURFACE_Y, 0));

        assertEquals(-1, object.place(0, SURFACE_Y, 0, placer, placement, new RNG(1234L), data));
        assertTrue(placer.written().isEmpty());
    }

    @Test
    public void pieceOverlappingOnlyTheEnvelopeStillPlaces() {
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(volume(2, plantedBottomY(), 2, 4, plantedTopY(), 4));

        assertTrue(place(placer) >= 0);
        assertFalse(placer.written().isEmpty());
    }

    @Test
    public void pieceBelowTheObjectStillPlaces() {
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(volume(-32, -60, -32, 32, plantedBottomY() - 1, 32));

        assertTrue(place(placer) >= 0);
        assertFalse(placer.written().isEmpty());
    }

    @Test
    public void rejectionWritesNoBlocksTilesOrMarkers() {
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(volume(-64, -64, -64, 64, 320, 64));

        assertEquals(-1, place(placer));
        assertTrue(placer.written().isEmpty());
        assertEquals(0, placer.tiles());
        assertEquals(0, placer.markers());
    }

    /**
     * Iris authored structure pieces are arbitrated by the jigsaw placement scope, not by this veto: rejecting them
     * one piece at a time would publish a partial structure. The sibling placement pins the test to the exemption
     * rather than to geometry that simply misses every volume.
     */
    @Test
    public void irisStructurePiecesBypassTheVetoUnlikeTheirSiblings() {
        volumes(volume(-64, -64, -64, 64, 320, 64));

        RecordingPlacer vetoed = new RecordingPlacer(engine);
        assertEquals(-1, tree().place(0, SURFACE_Y, 0, vetoed, placement(), new RNG(1234L), data));
        assertTrue(vetoed.written().isEmpty());

        RecordingPlacer exempt = new RecordingPlacer(engine);
        IrisObjectPlacement structurePiece = placement();
        structurePiece.setMode(ObjectPlaceMode.STRUCTURE_PIECE);

        assertTrue(tree().place(0, SURFACE_Y, 0, exempt, structurePiece, new RNG(1234L), data) >= 0);
        assertFalse(exempt.written().isEmpty());
    }

    @Test
    public void forcePlaceStillObeysTheVeto() {
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(volume(-64, -64, -64, 64, 320, 64));
        IrisObjectPlacement placement = placement();
        placement.setForcePlace(true);

        assertEquals(-1, tree().place(0, 0, placer, placement, new RNG(1234L), data));
        assertTrue(placer.written().isEmpty());
    }

    @Test
    public void structurePiecePlacementsBypassTheVeto() {
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(volume(-64, -64, -64, 64, 320, 64));
        IrisObjectPlacement placement = placement();
        placement.setMode(ObjectPlaceMode.STRUCTURE_PIECE);

        assertTrue(tree().place(0, 100, 0, placer, placement, new RNG(1234L), data) >= 0);
        assertFalse(placer.written().isEmpty());
    }

    @Test
    public void translatedObjectIsVetoedWhereItLands() {
        int[] trunk = plantedPositions().get(0);
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(volume(trunk[0] + 8, plantedBottomY(), trunk[2], trunk[0] + 8, plantedTopY(), trunk[2]));

        assertEquals(-1, tree().place(0, 0, placer, translatedPlacement(), new RNG(1234L), data));
        assertTrue(placer.written().isEmpty());
    }

    @Test
    public void translatedObjectIgnoresPiecesAtItsUntranslatedSpot() {
        int[] trunk = plantedPositions().get(0);
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(volume(trunk[0], plantedBottomY(), trunk[2], trunk[0], plantedTopY(), trunk[2]));

        assertTrue(tree().place(0, 0, placer, translatedPlacement(), new RNG(1234L), data) >= 0);
        assertFalse(placer.written().isEmpty());
    }

    @Test
    public void airInsideAPieceDoesNotVeto() {
        IrisObject object = new IrisObject(3, 3, 3);
        object.setUnsigned(1, 0, 1, log);
        object.setUnsigned(1, 1, 1, state("minecraft:air", false));
        object.setUnsigned(1, 2, 1, log);
        RecordingPlacer planted = new RecordingPlacer(engine);
        assertTrue(object.place(0, 0, planted, placement(), new RNG(1234L), data) >= 0);
        int bottom = planted.written().stream().mapToInt(position -> position[1]).min().orElseThrow();
        int[] column = planted.written().get(0);
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes(volume(column[0], bottom + 1, column[2], column[0], bottom + 1, column[2]));

        assertTrue(object.place(0, 0, placer, placement(), new RNG(1234L), data) >= 0);
        assertFalse(placer.written().isEmpty());
    }

    private IrisObjectPlacement translatedPlacement() {
        IrisObjectPlacement placement = placement();
        placement.setTranslate(new IrisObjectTranslate().setX(8));
        return placement;
    }

    private int plantedTopY() {
        int top = Integer.MIN_VALUE;
        for (int[] position : plantedPositions()) {
            top = Math.max(top, position[1]);
        }
        return top;
    }

    private int plantedBottomY() {
        int bottom = Integer.MAX_VALUE;
        for (int[] position : plantedPositions()) {
            bottom = Math.min(bottom, position[1]);
        }
        return bottom;
    }

    private List<int[]> plantedPositions() {
        RecordingPlacer placer = new RecordingPlacer(engine);
        volumes();
        assertTrue(place(placer) >= 0);
        assertFalse(placer.written().isEmpty());
        return placer.written();
    }

    private int place(RecordingPlacer placer) {
        return tree().place(0, 0, placer, placement(), new RNG(1234L), data);
    }

    private IrisObjectPlacement placement() {
        IrisObjectPlacement placement = new IrisObjectPlacement();
        placement.setMode(ObjectPlaceMode.CENTER_HEIGHT);
        return placement;
    }

    private IrisObject tree() {
        IrisObject object = new IrisObject(3, 7, 3);
        for (int y = 0; y < 7; y++) {
            object.setUnsigned(1, y, 1, log);
        }
        return object;
    }

    private void volumes(NativeStructureVolume... volumes) {
        KList<NativeStructureVolume> list = new KList<>();
        for (NativeStructureVolume volume : volumes) {
            list.add(volume);
        }
        when(engine.getNativeStructureVolumes(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(list);
    }

    private NativeStructureVolume volume(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        return new NativeStructureVolume("minecraft:village_plains", minX, minY, minZ, maxX, maxY, maxZ, null);
    }

    private static NativeBlockState state(String key, boolean solid) {
        NativeBlockState state = mock(NativeBlockState.class);
        when(state.isSolid()).thenReturn(solid);
        when(state.key()).thenReturn(key);
        when(state.materialKey()).thenReturn(key);
        return state;
    }

    private static final class RecordingPlacer implements IObjectPlacer {
        private final List<int[]> written = new ArrayList<>();
        private final NativeBlockState air = state("minecraft:air", false);
        private final Engine engine;
        private int tiles;
        private int markers;

        private RecordingPlacer(Engine engine) {
            this.engine = engine;
        }

        private List<int[]> written() {
            return written;
        }

        private int tiles() {
            return tiles;
        }

        private int markers() {
            return markers;
        }

        @Override
        public int getHighest(int x, int z, IrisData data) {
            return SURFACE_Y;
        }

        @Override
        public int getHighest(int x, int z, IrisData data, boolean ignoreFluid) {
            return SURFACE_Y;
        }

        @Override
        public void set(int x, int y, int z, NativeBlockState state) {
            written.add(new int[]{x, y, z});
        }

        @Override
        public NativeBlockState get(int x, int y, int z) {
            return air;
        }

        @Override
        public boolean isPreventingDecay() {
            return false;
        }

        @Override
        public boolean isCarved(int x, int y, int z) {
            return false;
        }

        @Override
        public boolean isSolid(int x, int y, int z) {
            return false;
        }

        @Override
        public boolean isUnderwater(int x, int z) {
            return false;
        }

        @Override
        public int getFluidHeight() {
            return 0;
        }

        @Override
        public boolean isDebugSmartBore() {
            return false;
        }

        @Override
        public void setTile(int x, int y, int z, TileData tile) {
            tiles++;
        }

        @Override
        public <T> void setData(int x, int y, int z, T data) {
            markers++;
        }

        @Override
        public <T> T getData(int x, int y, int z, Class<T> type) {
            return null;
        }

        @Override
        public Engine getEngine() {
            return engine;
        }
    }
}
